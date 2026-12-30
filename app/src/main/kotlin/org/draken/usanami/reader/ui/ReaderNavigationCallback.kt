package org.draken.usanami.reader.ui

import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.reader.ui.pager.ReaderPage
import tsuki.model.Episode

/**
 * Stub interface kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 * Returning true means the selection was handled by the callback.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
interface ReaderNavigationCallback {

	fun onEpisodeSelected(episode: Episode): Boolean = false

	fun onPageSelected(page: ReaderPage): Boolean = false

	fun onBookmarkSelected(bookmark: Bookmark): Boolean = false
}
