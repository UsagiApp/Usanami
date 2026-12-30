package org.draken.usanami.history.domain

import dagger.Reusable
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.history.data.HistoryRepository
import tsuki.model.Media
import javax.inject.Inject

@Reusable
class MarkAsReadUseCase @Inject constructor(
	private val historyRepository: HistoryRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {

	suspend operator fun invoke(manga: Media) {
		val repo = mediaRepositoryFactory.create(manga.source)
		val details = if (manga.episodes.isNullOrEmpty()) {
			repo.getDetails(manga)
		} else {
			manga
		}
		val lastEpisode = checkNotNull(details.episodes).last()
		val pages = repo.getPages(lastEpisode)
		historyRepository.addOrUpdate(
			manga = details,
			episodeId = lastEpisode.id,
			page = pages.lastIndex,
			scroll = 0f,
			percent = 1f,
			force = true,
		)
	}

	suspend operator fun invoke(manga: Collection<Media>) {
		when (manga.size) {
			0 -> Unit
			1 -> invoke(manga.first())
			else -> supervisorScope {
				manga.map {
					launch {
						invoke(it)
					}
				}.joinAll()
			}
		}
	}
}
