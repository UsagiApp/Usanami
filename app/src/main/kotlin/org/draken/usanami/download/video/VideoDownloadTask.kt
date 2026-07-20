package org.draken.usanami.download.video

import androidx.work.Data
import org.draken.usanami.player.playlist.PlaylistItem

/**
 * Task data for a video download (single episode).
 * Mirrors [org.draken.usanami.download.ui.worker.DownloadTask] but for video episodes.
 */
data class VideoDownloadTask(
	val mediaId: Long,
	val episodeId: Long,
	val episodeTitle: String,
	val videoUrl: String,
	val quality: String = "",
	val sourceId: Long = 0L,
	val artworkUrl: String? = null,
	val fileSize: Long = 0L,
	val isPaused: Boolean = false,
	val isSilent: Boolean = false,
	val allowMeteredNetwork: Boolean = true,
) {
	constructor(data: Data) : this(
		mediaId = data.getLong(MEDIA_ID, 0L),
		episodeId = data.getLong(EPISODE_ID, 0L),
		episodeTitle = data.getString(EPISODE_TITLE) ?: "",
		videoUrl = data.getString(VIDEO_URL) ?: "",
		quality = data.getString(QUALITY) ?: "",
		sourceId = data.getLong(SOURCE_ID, 0L),
		artworkUrl = data.getString(ARTWORK_URL),
		fileSize = data.getLong(FILE_SIZE, 0L),
		isPaused = data.getBoolean(START_PAUSED, false),
		isSilent = data.getBoolean(IS_SILENT, false),
		allowMeteredNetwork = data.getBoolean(ALLOW_METERED, true),
	)

	fun toData(): Data = Data.Builder()
		.putLong(MEDIA_ID, mediaId)
		.putLong(EPISODE_ID, episodeId)
		.putString(EPISODE_TITLE, episodeTitle)
		.putString(VIDEO_URL, videoUrl)
		.putString(QUALITY, quality)
		.putLong(SOURCE_ID, sourceId)
		.putString(ARTWORK_URL, artworkUrl)
		.putLong(FILE_SIZE, fileSize)
		.putBoolean(START_PAUSED, isPaused)
		.putBoolean(IS_SILENT, isSilent)
		.putBoolean(ALLOW_METERED, allowMeteredNetwork)
		.build()

	fun toPlaylistItem(): PlaylistItem = PlaylistItem(
		title = episodeTitle,
		url = videoUrl,
		episodeNumber = episodeId.toFloat(),
		artworkUrl = artworkUrl,
		sourceId = sourceId,
	)

	companion object {
		const val MEDIA_ID = "video_media_id"
		const val EPISODE_ID = "video_episode_id"
		const val EPISODE_TITLE = "video_episode_title"
		const val VIDEO_URL = "video_url"
		const val QUALITY = "video_quality"
		const val SOURCE_ID = "video_source_id"
		const val ARTWORK_URL = "video_artwork_url"
		const val FILE_SIZE = "video_file_size"
		const val START_PAUSED = "video_paused"
		const val IS_SILENT = "video_silent"
		const val ALLOW_METERED = "video_metered"
	}
}
