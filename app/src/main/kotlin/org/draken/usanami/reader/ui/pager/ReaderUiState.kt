package org.draken.usanami.reader.ui.pager

import android.content.res.Resources
import org.draken.usanami.core.model.UnknownMediaSource
import org.draken.usanami.core.model.getLocalizedTitle
import tsuki.model.Episode

/**
 * Stub data class kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
data class ReaderUiState(
	val mangaName: String = "",
	val currentPage: Int = 0,
	val totalPages: Int = 0,
	val chapter: Episode = Episode(
		id = 0,
		title = null,
		number = 0f,
		url = "",
		uploadDate = 0L,
		source = UnknownMediaSource,
	),
	val chapterNumber: Int = 0,
	val chaptersTotal: Int = 0,
) {
	fun getEpisodeTitle(resources: Resources): String = chapter.getLocalizedTitle(resources)
}
