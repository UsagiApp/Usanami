package org.draken.usanami.download.video

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import org.draken.usanami.player.source.VideoSource
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages local video file storage and ExoPlayer cache integration.
 *
 * Two-tier storage:
 * 1. **Streaming cache** — ExoPlayer SimpleCache for progressive playback caching.
 *    Automatically caches segments during playback. Managed by LRU eviction.
 * 2. **Downloaded episodes** — Persisted video files saved via [VideoDownloadWorker].
 *    These survive cache eviction and are stored in a dedicated directory.
 */
@UnstableApi
@Singleton
class VideoCacheManager @Inject constructor(
	@ApplicationContext private val context: Context,
) {

	// ── Streaming cache (ExoPlayer SimpleCache) ──

	private val streamingCacheDir: File by lazy {
		File(context.cacheDir, "video_cache").also { it.mkdirs() }
	}

	private val cacheEvictor = LeastRecentlyUsedCacheEvictor(DEFAULT_CACHE_MAX_BYTES)

	private val _simpleCache: SimpleCache by lazy {
		SimpleCache(streamingCacheDir, cacheEvictor).also { cache ->
			cache.let {}
		}
	}
	val simpleCache: SimpleCache get() = _simpleCache

	/**
	 * Creates a [CacheDataSource.Factory] for use with ExoPlayer.
	 * Wraps [DefaultHttpDataSource.Factory] so streams are cached during playback.
	 */
	fun createCacheDataSourceFactory(headers: Map<String, String>? = null): CacheDataSource.Factory {
		val httpFactory = DefaultHttpDataSource.Factory()
		if (!headers.isNullOrEmpty()) {
			headers["User-Agent"]?.takeIf { it.isNotBlank() }?.let { httpFactory.setUserAgent(it) }
			val requestProperties = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
			if (requestProperties.isNotEmpty()) {
				httpFactory.setDefaultRequestProperties(requestProperties)
			}
		}
		return CacheDataSource.Factory()
			.setCache(simpleCache)
			.setUpstreamDataSourceFactory(httpFactory)
			.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
	}

	// ── Persisted download directory ──

	private val downloadDir: File by lazy {
		val dir = File(context.filesDir, "video_downloads")
		dir.mkdirs()
		dir
	}

	/**
	 * Generate filename for a downloaded episode.
	 */
	fun getDownloadFilename(episodeId: Long, videoUrl: String): String {
		val ext = videoUrl.substringAfterLast('.', "mp4")
			.takeWhile { it.isLetter() }
			.ifBlank { "mp4" }
		return "episode_${episodeId}.$ext"
	}

	/**
	 * Get the local file for a downloaded episode.
	 */
	fun getDownloadFile(episodeId: Long, videoUrl: String): File {
		return File(downloadDir, getDownloadFilename(episodeId, videoUrl))
	}

	/**
	 * Check if an episode is fully downloaded.
	 */
	fun isDownloaded(episodeId: Long, videoUrl: String): Boolean {
		val file = getDownloadFile(episodeId, videoUrl)
		return file.exists() && file.length() > 0L
	}

	/**
	 * Get the local [Uri] for a downloaded episode, or null if not cached.
	 */
	fun getDownloadUri(episodeId: Long, videoUrl: String): Uri? {
		val file = getDownloadFile(episodeId, videoUrl)
		return if (file.exists() && file.length() > 0L) {
			Uri.fromFile(file)
		} else {
			null
		}
	}

	/**
	 * Get all completed downloads as a list of (episodeId, file, title) tuples.
	 */
	fun getAllDownloads(): List<DownloadedVideo> {
		val files = downloadDir.listFiles() ?: return emptyList()
		return files.filter { it.isFile && it.length() > 0L }
			.mapNotNull { file ->
				val name = file.nameWithoutExtension
				val episodeId = name.removePrefix("episode_").toLongOrNull() ?: return@mapNotNull null
				DownloadedVideo(
					episodeId = episodeId,
					file = file,
					title = "", // populated from metadata if available
				)
			}
	}

	/**
	 * Ids of all episodes with a completed local download.
	 */
	fun getDownloadedEpisodeIds(): Set<Long> {
		val files = downloadDir.listFiles() ?: return emptySet()
		return files.asSequence()
			.filter { it.isFile && it.length() > 0L }
			.mapNotNull { it.nameWithoutExtension.removePrefix("episode_").toLongOrNull() }
			.toSet()
	}

	/**
	 * Delete a downloaded episode.
	 */
	fun deleteDownload(episodeId: Long, videoUrl: String): Boolean {
		return getDownloadFile(episodeId, videoUrl).delete()
	}

	/**
	 * Delete all downloaded episodes.
	 */
	fun deleteAllDownloads(): Boolean {
		val files = downloadDir.listFiles() ?: return true
		var allDeleted = true
		for (file in files) {
			if (!file.delete()) allDeleted = false
		}
		return allDeleted
	}

	/**
	 * Get total disk space used by downloaded episodes (in bytes).
	 */
	fun getDownloadSizeBytes(): Long {
		val files = downloadDir.listFiles() ?: return 0L
		return files.sumOf { it.length() }
	}

	/**
	 * Get the download directory, creating it if necessary.
	 */
	fun getDownloadsDir(): File = downloadDir

	companion object {
		/**
		 * Default max cache size: 1 GB.
		 */
		const val DEFAULT_CACHE_MAX_BYTES = 1024L * 1024L * 1024L
	}
}

data class DownloadedVideo(
	val episodeId: Long,
	val file: File,
	val title: String,
)
