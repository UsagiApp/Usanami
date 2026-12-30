package org.draken.usanami.reader.domain

import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.reader.ui.pager.ReaderPage
import tsuki.model.Episode
import javax.inject.Inject

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality,
 * so no pages are ever loaded.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
class EpisodesLoader @Inject constructor() {

	private var details: MediaDetails? = null

	val size: Int
		get() = 0

	fun init(details: MediaDetails) {
		this.details = details
	}

	fun peekEpisode(episodeId: Long): Episode? =
		details?.allEpisodes?.firstOrNull { it.id == episodeId }

	fun hasPages(episodeId: Long): Boolean = false

	suspend fun loadSingleEpisode(episodeId: Long): Boolean = false

	suspend fun loadPrevNextEpisode(
		details: MediaDetails,
		episodeId: Long,
		isNext: Boolean,
	): Boolean = false

	fun snapshot(): List<ReaderPage> = emptyList()

	fun first(): ReaderPage = throw NoSuchElementException("Reader feature removed")

	fun last(): ReaderPage = throw NoSuchElementException("Reader feature removed")
}
