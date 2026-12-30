package org.draken.usanami.reader.ui.pager

import org.draken.usanami.core.model.UnknownMediaSource
import tsuki.model.MediaPage
import tsuki.model.MediaSource

/**
 * Stub data class kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
data class ReaderPage(
	val id: Long = 0,
	val episodeId: Long = 0,
	val index: Int = 0,
	val url: String = "",
	val preview: String? = null,
	val source: MediaSource = UnknownMediaSource,
) {
	fun toMediaPage(): MediaPage = MediaPage(
		id = id,
		url = url,
		preview = preview,
		source = source,
	)
}
