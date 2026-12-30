package org.draken.usanami.download.video

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import dagger.Reusable
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.IOException
import okio.buffer
import okio.sink
import okio.source
import org.draken.usanami.core.network.MediaHttpClient
import org.draken.usanami.core.util.Throttler
import org.draken.usanami.core.util.ext.awaitFinishedWorkInfosByTag
import org.draken.usanami.core.util.ext.awaitWorkInfosByTag
import org.draken.usanami.core.util.ext.deleteWorks
import org.draken.usanami.core.util.ext.getDisplayMessage
import org.draken.usanami.core.util.ext.getWorkInputData
import org.draken.usanami.core.util.ext.getWorkSpec
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.progress.RealtimeEtaEstimator
import org.draken.usanami.download.ui.worker.PausingHandle
import org.draken.usanami.download.video.PausingReceiverCompat
import tsuki.util.mapToSet
import tsuki.util.runCatchingCancellable
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * WorkManager [CoroutineWorker] that downloads a single video episode file
 * with pause/resume support, progress tracking, and foreground notification.
 *
 * Supports resume via HTTP Range headers — if a partial download exists,
 * the worker requests bytes from the last known offset.
 */
@HiltWorker
class VideoDownloadWorker @AssistedInject constructor(
	@Assisted appContext: Context,
	@Assisted private val workerParams: WorkerParameters,
	@MediaHttpClient private val okHttp: OkHttpClient,
	private val cacheManager: VideoCacheManager,
	private val notificationFactoryFactory: VideoDownloadNotificationFactory.Factory,
) : CoroutineWorker(appContext, workerParams) {

	private val task = VideoDownloadTask(workerParams.inputData)
	private val notificationFactory = notificationFactoryFactory.create(uuid = workerParams.id, isSilent = task.isSilent)
	private val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

	private var lastPublishedProgress: VideoDownloadProgress? = null

	private val etaEstimator = RealtimeEtaEstimator()
	private val notificationThrottler = Throttler(400)

	override suspend fun doWork(): Result {
		setForeground(getForegroundInfo(null))
		val destination = cacheManager.getDownloadFile(task.episodeId, task.videoUrl)

		return try {
			val pausingHandle = PausingHandle()
			if (task.isPaused) {
				pausingHandle.pause()
			}
			withContext(pausingHandle) {
				downloadVideo(destination, pausingHandle)
			}
			publishState(
				VideoDownloadProgress(
					isComplete = true,
					totalBytes = destination.length(),
					bytesDownloaded = destination.length(),
				),
			)
			Result.success()
		} catch (_: CancellationException) {
			withContext(NonCancellable) {
				val progress = lastPublishedProgress?.copy(isComplete = false, isPaused = true)
				if (progress != null) {
					val notification = notificationFactory.create(progress, task.episodeTitle)
					notificationManager.notify(workerParams.id.hashCode(), notification)
				}
			}
			Result.failure()
		} catch (e: Exception) {
			e.printStackTraceDebug()
			Result.failure(
				Data.Builder()
					.putString(KEY_ERROR, e.getDisplayMessage(applicationContext.resources))
					.build(),
			)
		} finally {
			withContext(NonCancellable) {
				notificationManager.cancel(workerParams.id.hashCode())
			}
		}
	}

	suspend fun getForegroundInfo(progress: VideoDownloadProgress?): ForegroundInfo {
		val notification = notificationFactory.create(
			progress ?: VideoDownloadProgress(isIndeterminate = true),
			task.episodeTitle,
		)
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			ForegroundInfo(
				workerParams.id.hashCode(),
				notification,
				ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
			)
		} else {
			ForegroundInfo(workerParams.id.hashCode(), notification)
		}
	}

	private suspend fun downloadVideo(destination: File, pausingHandle: PausingHandle) {
		val pausingReceiver = PausingReceiverCompat(workerParams.id, pausingHandle)
		try {
			ContextCompat.registerReceiver(
				applicationContext,
				pausingReceiver,
				PausingReceiverCompat.createIntentFilter(workerParams.id),
				ContextCompat.RECEIVER_NOT_EXPORTED,
			)

			// Determine existing download offset for resume
			var downloadedBytes = if (destination.exists()) destination.length() else 0L
			val totalBytes = task.fileSize.takeIf { it > 0L } ?: run {
				// Probe file size via HEAD request
				getContentLength(task.videoUrl)
			}

			if (totalBytes > 0L && downloadedBytes >= totalBytes) {
				// Already fully downloaded
				publishState(
					VideoDownloadProgress(
						bytesDownloaded = totalBytes,
						totalBytes = totalBytes,
						isComplete = true,
					),
				)
				return
			}

			val request = Request.Builder()
				.url(task.videoUrl)
				.apply {
					if (downloadedBytes > 0L) {
						header("Range", "bytes=$downloadedBytes-")
					}
				}
				.build()

			val response = runInterruptible(Dispatchers.IO) {
				okHttp.newCall(request).execute()
			}.also { resp ->
				if (!resp.isSuccessful && resp.code != 206) {
					// 206 Partial Content is expected when Range header is sent
					resp.close()
					throw IOException("Unexpected response ${resp.code} for ${task.videoUrl}")
				}
			}

			val body = response.body ?: throw IOException("Empty response body")

			// Get actual content length from the response
			val contentLength = if (downloadedBytes > 0L) {
				// For Range requests, Content-Length is the remaining bytes
				downloadedBytes + (body.contentLength().coerceAtLeast(0L))
			} else {
				body.contentLength().coerceAtLeast(0L)
					.takeIf { it > 0L }
					?: totalBytes
			}
			val actualTotal = contentLength.coerceAtLeast(downloadedBytes)

			// Write to file (append mode for resume)
			destination.parentFile?.mkdirs()
			body.source().use { source ->
				destination.sink(append = downloadedBytes > 0L).buffer().use { sink ->
					val buffer = okio.Buffer()
					var lastUpdate = System.currentTimeMillis()
					var bytesSinceLastUpdate = 0L

					while (!isStopped) {
						checkIsPaused(pausingHandle)

						val bytesRead = source.read(buffer, READ_BUFFER_SIZE)
						if (bytesRead == -1L) break

						sink.write(buffer, bytesRead)
						downloadedBytes += bytesRead
						bytesSinceLastUpdate += bytesRead

						val now = System.currentTimeMillis()
						if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
							etaEstimator.onProgressChanged(downloadedBytes.toInt(), actualTotal.toInt())
							publishState(
								VideoDownloadProgress(
									bytesDownloaded = downloadedBytes,
									totalBytes = actualTotal,
									eta = etaEstimator.getEta(),
									isStuck = etaEstimator.isStuck(),
								),
							)
							lastUpdate = now
							bytesSinceLastUpdate = 0L
						}
					}
				}
			}
		} finally {
			withContext(NonCancellable) {
				applicationContext.unregisterReceiver(pausingReceiver)
			}
		}
	}

	private suspend fun getContentLength(url: String): Long = runCatchingCancellable {
		runInterruptible(Dispatchers.IO) {
			val request = Request.Builder()
				.url(url)
				.head()
				.build()
			okHttp.newCall(request).execute().use { response ->
				response.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
			}
		}
	}.getOrDefault(0L)

	private suspend fun checkIsPaused(pausingHandle: PausingHandle) {
		if (pausingHandle.isPaused) {
			publishState(lastPublishedProgress?.copy(isPaused = true))
			pausingHandle.awaitResumed()
			publishState(lastPublishedProgress?.copy(isPaused = false))
		}
	}

	private suspend fun publishState(progress: VideoDownloadProgress?) {
		if (progress != null) {
			lastPublishedProgress = progress
		}
		val p = progress ?: lastPublishedProgress ?: return
		val notification = notificationFactory.create(p, task.episodeTitle)
		if (p.isComplete || p.errorMessage != null) {
			if (!notificationFactory.isSilent) {
				notificationManager.notify(workerParams.id.toString(), workerParams.id.hashCode(), notification)
			}
		} else if (notificationThrottler.throttle()) {
			notificationManager.notify(workerParams.id.hashCode(), notification)
		}
		setProgress(
			Data.Builder()
				.putString(KEY_EPISODE_TITLE, task.episodeTitle)
				.putLong(KEY_BYTES_DOWNLOADED, p.bytesDownloaded)
				.putLong(KEY_TOTAL_BYTES, p.totalBytes)
				.putBoolean(KEY_IS_DOWNLOADED, p.isComplete)
				.putBoolean(KEY_IS_PAUSED, p.isPaused)
				.putString(KEY_ERROR, p.errorMessage)
				.build(),
		)
	}

	@Reusable
	class Scheduler @Inject constructor(
		@ApplicationContext private val context: Context,
		private val cacheManager: VideoCacheManager,
		private val workManager: WorkManager,
	) {
		fun observeWorks(): Flow<List<WorkInfo>> = workManager
			.getWorkInfosByTagFlow(TAG)

		suspend fun getInputData(id: UUID): Data? {
			val spec = workManager.getWorkSpec(id) ?: return null
			return Data.Builder()
				.putAll(spec.input)
				.putLong("timestamp", spec.scheduleRequestedAt)
				.build()
		}

		suspend fun getTask(workId: UUID): VideoDownloadTask? {
			return workManager.getWorkInputData(workId)?.let { VideoDownloadTask(it) }
		}

		suspend fun cancel(id: UUID) {
			workManager.cancelWorkById(id).await()
		}

		suspend fun cancelAll() {
			workManager.cancelAllWorkByTag(TAG).await()
		}

		fun pause(id: UUID) = context.sendBroadcast(
			PausingReceiverCompat.getPauseIntent(context, id),
		)

		fun resume(id: UUID) = context.sendBroadcast(
			PausingReceiverCompat.getResumeIntent(context, id),
		)

		suspend fun delete(id: UUID) {
			workManager.cancelWorkById(id).await()
		}

		suspend fun delete(ids: Collection<UUID>) {
			ids.forEach { id -> workManager.cancelWorkById(id).await() }
			workManager.deleteWorks(ids)
		}

		suspend fun removeCompleted() {
			val finishedWorks = workManager.awaitFinishedWorkInfosByTag(TAG)
			workManager.deleteWorks(finishedWorks.mapToSet { it.id })
		}

		suspend fun schedule(task: VideoDownloadTask): UUID {
			val request = OneTimeWorkRequestBuilder<VideoDownloadWorker>()
				.setConstraints(
					Constraints.Builder()
						.setRequiredNetworkType(
							if (task.allowMeteredNetwork) NetworkType.CONNECTED else NetworkType.UNMETERED,
						)
						.build(),
				)
				.addTag(TAG)
				.keepResultsForAtLeast(30, TimeUnit.DAYS)
				.setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
				.setInputData(task.toData())
				.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
				.build()
			workManager.enqueue(request).await()
			return request.id
		}

		suspend fun isDownloading(episodeId: Long): Boolean {
			val works = workManager.awaitWorkInfosByTag(TAG)
			return works.any { !it.state.isFinished && matchEpisode(it, episodeId) }
		}

		private suspend fun matchEpisode(info: WorkInfo, episodeId: Long): Boolean {
			val task = workManager.getWorkInputData(info.id)?.let { VideoDownloadTask(it) } ?: return false
			return task.episodeId == episodeId
		}
	}

	companion object {
		const val TAG = "video_download"
		private const val READ_BUFFER_SIZE = 8192L
		private const val PROGRESS_INTERVAL_MS = 500L

		const val KEY_EPISODE_TITLE = "ep_title"
		const val KEY_BYTES_DOWNLOADED = "bytes_dl"
		const val KEY_TOTAL_BYTES = "bytes_total"
		const val KEY_IS_DOWNLOADED = "is_downloaded"
		const val KEY_IS_PAUSED = "is_paused"
		const val KEY_ERROR = "dl_error"
	}
}
