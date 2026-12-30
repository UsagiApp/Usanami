package org.draken.usanami.download.video

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.work.WorkManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import org.draken.usanami.R
import org.draken.usanami.core.LocalizedAppContext
import org.draken.usanami.download.ui.list.DownloadsActivity
import java.util.UUID

private const val CHANNEL_ID_VIDEO = "video_download"
private const val CHANNEL_ID_VIDEO_SILENT = "video_download_bg"
private const val GROUP_ID_VIDEO = "video_downloads"

class VideoDownloadNotificationFactory @AssistedInject constructor(
	@LocalizedAppContext private val context: Context,
	private val workManager: WorkManager,
	@Assisted private val uuid: UUID,
	@Assisted val isSilent: Boolean,
) {

	private val builder = NotificationCompat.Builder(context, if (isSilent) CHANNEL_ID_VIDEO_SILENT else CHANNEL_ID_VIDEO)

	private val queueIntent = PendingIntentCompat.getActivity(
		context,
		VIDEO_INTENT_REQUEST_CODE,
		Intent(context, DownloadsActivity::class.java),
		PendingIntent.FLAG_UPDATE_CURRENT,
		false,
	)

	private val actionCancel by lazy {
		NotificationCompat.Action(
			android.R.drawable.ic_menu_close_clear_cancel,
			context.getString(android.R.string.cancel),
			workManager.createCancelPendingIntent(uuid),
		)
	}

	private val actionPause by lazy {
		NotificationCompat.Action(
			R.drawable.ic_stat_paused,
			context.getString(R.string.pause),
			PausingReceiverCompat.createPausePendingIntent(context, uuid),
		)
	}

	private val actionResume by lazy {
		NotificationCompat.Action(
			R.drawable.ic_action_resume,
			context.getString(R.string.resume),
			PausingReceiverCompat.createResumePendingIntent(context, uuid),
		)
	}

	init {
		createChannels()
		builder.setOnlyAlertOnce(true)
		builder.setDefaults(0)
		builder.foregroundServiceBehavior = if (isSilent) {
			NotificationCompat.FOREGROUND_SERVICE_DEFERRED
		} else {
			NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
		}
		builder.setSilent(true)
		builder.setGroup(GROUP_ID_VIDEO)
		builder.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
		builder.priority = if (isSilent) NotificationCompat.PRIORITY_MIN else NotificationCompat.PRIORITY_DEFAULT
	}

	suspend fun create(progress: VideoDownloadProgress, title: String?): Notification {
		builder.setContentTitle(title ?: context.getString(R.string.media_downloading_))
		builder.setSmallIcon(android.R.drawable.stat_sys_download)
		builder.setContentIntent(queueIntent)
		builder.clearActions()
		builder.setOngoing(true)

		when {
			progress.isComplete -> {
				builder.setProgress(0, 0, false)
				builder.setContentText(context.getString(R.string.download_complete))
				builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
				builder.setAutoCancel(true)
				builder.setOngoing(false)
			}
			progress.errorMessage != null && progress.isPaused -> {
				builder.setProgress(0, 0, false)
				builder.setContentText(progress.errorMessage)
				builder.setSmallIcon(R.drawable.ic_stat_paused)
				builder.addAction(actionCancel)
				builder.addAction(actionResume)
			}
			progress.isPaused -> {
				builder.setProgress(
					if (progress.totalBytes > 0L) progress.totalBytes.toInt() else 0,
					progress.bytesDownloaded.toInt(),
					progress.totalBytes <= 0L,
				)
				builder.setContentText(progressString(progress))
				builder.setSmallIcon(R.drawable.ic_stat_paused)
				builder.addAction(actionCancel)
				builder.addAction(actionResume)
			}
			else -> {
				// downloading
				val max = if (progress.totalBytes > 0L) progress.totalBytes.toInt() else 0
				val cur = progress.bytesDownloaded.toInt()
				builder.setProgress(max, cur, progress.totalBytes <= 0L)
				builder.setContentText(progressString(progress))
				builder.addAction(actionCancel)
				builder.addAction(actionPause)
			}
		}
		return builder.build()
	}

	private fun progressString(p: VideoDownloadProgress): CharSequence? {
		val percent = if (p.percent >= 0f) {
			context.getString(R.string.percent_string_pattern, (p.percent * 100).format(1))
		} else {
			null
		}
		val eta = when {
			p.eta <= 0L -> null
			p.isStuck -> context.getString(R.string.stuck)
			else -> DateUtils.getRelativeTimeSpanString(
				p.eta,
				System.currentTimeMillis(),
				DateUtils.SECOND_IN_MILLIS,
			)
		}
		return when {
			percent != null && eta != null -> context.getString(R.string.download_summary_pattern, percent, eta)
			percent != null -> percent
			eta != null -> eta
			else -> null
		}
	}

	private fun createChannels() {
		val manager = NotificationManagerCompat.from(context)
		manager.createNotificationChannel(
			NotificationChannelCompat.Builder(CHANNEL_ID_VIDEO, NotificationManagerCompat.IMPORTANCE_LOW)
				.setName(context.getString(R.string.downloads))
				.setVibrationEnabled(false)
				.setLightsEnabled(false)
				.setSound(null, null)
				.build(),
		)
		manager.createNotificationChannel(
			NotificationChannelCompat.Builder(CHANNEL_ID_VIDEO_SILENT, NotificationManagerCompat.IMPORTANCE_MIN)
				.setName(context.getString(R.string.downloads_background))
				.setVibrationEnabled(false)
				.setLightsEnabled(false)
				.setSound(null, null)
				.setShowBadge(false)
				.build(),
		)
	}

	@AssistedFactory
	interface Factory {
		fun create(uuid: UUID, isSilent: Boolean): VideoDownloadNotificationFactory
	}

	companion object {
		private const val VIDEO_INTENT_REQUEST_CODE = 9001

		private fun Float.format(decimals: Int): String = String.format("%.${decimals}f", this)
	}
}
