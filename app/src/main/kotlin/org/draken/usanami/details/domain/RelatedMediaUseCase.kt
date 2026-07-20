package org.draken.usanami.details.domain

import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.model.Media
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class RelatedMediaUseCase @Inject constructor(
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {

	suspend operator fun invoke(seed: Media) = runCatchingCancellable {
		mediaRepositoryFactory.create(seed.source).getRelated(seed)
	}.onFailure {
		it.printStackTraceDebug()
	}.getOrNull()
}
