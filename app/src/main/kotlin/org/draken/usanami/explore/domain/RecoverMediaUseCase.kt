package org.draken.usanami.explore.domain

import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.model.Media
import tsuki.model.MediaListFilter
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class RecoverMediaUseCase @Inject constructor(
	private val mediaDataRepository: MediaDataRepository,
	private val repositoryFactory: MediaRepository.Factory,
) {

	suspend operator fun invoke(manga: Media): Media? = runCatchingCancellable {
		if (manga.isLocal) {
			return@runCatchingCancellable null
		}
		val repository = repositoryFactory.create(manga.source)
		val list = repository.getList(offset = 0, null, MediaListFilter(query = manga.title))
		val newMedia = list.find { x -> x.title == manga.title }?.let {
			repository.getDetails(it)
		} ?: return@runCatchingCancellable null
		val merged = merge(manga, newMedia)
		mediaDataRepository.storeMedia(merged, replaceExisting = true)
		merged
	}.onFailure {
		it.printStackTraceDebug()
	}.getOrNull()

	private fun merge(
		broken: Media,
		current: Media,
	) = Media(
		id = broken.id,
		title = current.title,
		altTitles = current.altTitles,
		url = current.url,
		publicUrl = current.publicUrl,
		rating = current.rating,
		contentRating = current.contentRating,
		coverUrl = current.coverUrl,
		tags = current.tags,
		state = current.state,
		authors = current.authors,
		largeCoverUrl = current.largeCoverUrl,
		description = current.description,
		episodes = current.episodes,
		source = current.source,
	)
}
