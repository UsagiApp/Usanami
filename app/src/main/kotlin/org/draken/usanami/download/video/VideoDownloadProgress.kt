package org.draken.usanami.download.video

/**
 * Progress for a single video download (one episode, one file).
 */
data class VideoDownloadProgress(
	val bytesDownloaded: Long = 0L,
	val totalBytes: Long = 0L,
	val isIndeterminate: Boolean = false,
	val isPaused: Boolean = false,
	val isComplete: Boolean = false,
	val errorMessage: String? = null,
	val eta: Long = -1L,
	val isStuck: Boolean = false,
) {
	val percent: Float
		get() = if (totalBytes > 0L) bytesDownloaded.toFloat() / totalBytes else -1f
}
