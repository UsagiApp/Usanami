package org.draken.usanami.reader.ui

import org.draken.usanami.core.model.MediaHistory
import org.draken.usanami.history.data.HistoryEntity

/**
 * Stub data class kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
data class ReaderState(
	val episodeId: Long = 0,
	val page: Int = 0,
	val scroll: Float = 0f,
) {
	constructor(episodeId: Long, page: Int, scroll: Int) : this(episodeId, page, scroll.toFloat())

	constructor(history: MediaHistory) : this(
		episodeId = history.episodeId,
		page = history.page,
		scroll = history.scroll.toFloat(),
	)

	constructor(history: HistoryEntity) : this(
		episodeId = history.episodeId,
		page = history.page,
		scroll = history.scroll,
	)
}
