package org.draken.usanami.details.domain

import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.os.NetworkState
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.list.domain.ReadingProgress.Companion.PROGRESS_NONE
import org.draken.usanami.local.data.LocalMediaRepository
import tsuki.model.Media
import javax.inject.Inject

class ProgressUpdateUseCase @Inject constructor(
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val database: MediaDatabase,
	private val localMediaRepository: LocalMediaRepository,
	private val networkState: NetworkState,
) {

	suspend operator fun invoke(manga: Media): Float {
		val history = database.getHistoryDao().find(manga.id) ?: return PROGRESS_NONE
		val seed = if (manga.isLocal) {
			localMediaRepository.getRemoteMedia(manga) ?: manga
		} else {
			manga
		}
		if (!seed.isLocal && !networkState.value) {
			return PROGRESS_NONE
		}
		val repo = mediaRepositoryFactory.create(seed.source)
		val details = if (manga.source != seed.source || seed.episodes.isNullOrEmpty()) {
			repo.getDetails(seed)
		} else {
			seed
		}
		val chapter = details.findEpisodeById(history.episodeId) ?: return PROGRESS_NONE
		val episodes = details.getEpisodes(chapter.branch)
		val chapterRepo = if (repo.source == chapter.source) {
			repo
		} else {
			mediaRepositoryFactory.create(chapter.source)
		}
		val episodesCount = episodes.size
		if (episodesCount == 0) {
			return PROGRESS_NONE
		}
		val chapterIndex = episodes.indexOfFirst { x -> x.id == history.episodeId }
		val pagesCount = chapterRepo.getPages(chapter).size
		if (pagesCount == 0) {
			return PROGRESS_NONE
		}
		val pagePercent = (history.page + 1) / pagesCount.toFloat()
		val ppc = 1f / episodesCount
		val result = ppc * chapterIndex + ppc * pagePercent
		if (result != history.percent) {
			database.getHistoryDao().update(
				history.copy(
					episodeId = chapter.id,
					percent = result,
				),
			)
		}
		return result
	}
}
