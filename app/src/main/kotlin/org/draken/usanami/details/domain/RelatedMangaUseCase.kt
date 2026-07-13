package org.draken.usanami.details.domain

import org.draken.usanami.core.parser.MangaRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.model.Manga
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class RelatedMangaUseCase @Inject constructor(
	private val mangaRepositoryFactory: MangaRepository.Factory,
) {

	suspend operator fun invoke(seed: Manga) = runCatchingCancellable {
		mangaRepositoryFactory.create(seed.source).getRelated(seed)
	}.onFailure {
		it.printStackTraceDebug()
	}.getOrNull()
}
