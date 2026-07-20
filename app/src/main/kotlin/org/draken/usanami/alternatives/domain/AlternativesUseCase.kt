package org.draken.usanami.alternatives.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.ext.toLocale
import org.draken.usanami.explore.data.MediaSourcesRepository
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.util.runCatchingCancellable
import org.draken.usanami.search.domain.SearchKind
import org.draken.usanami.search.domain.SearchV2Helper
import java.util.Locale
import javax.inject.Inject

private const val MAX_PARALLELISM = 4

class AlternativesUseCase @Inject constructor(
	private val sourcesRepository: MediaSourcesRepository,
	private val searchHelperFactory: SearchV2Helper.Factory,
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {

	suspend operator fun invoke(manga: Media, throughDisabledSources: Boolean): Flow<Media> {
		val sources = getSources(manga.source, throughDisabledSources)
		if (sources.isEmpty()) {
			return emptyFlow()
		}
		val semaphore = Semaphore(MAX_PARALLELISM)
		return channelFlow {
			for (source in sources) {
				launch {
					val searchHelper = searchHelperFactory.create(source)
					val list = runCatchingCancellable {
						semaphore.withPermit {
							searchHelper(manga.title, SearchKind.TITLE)?.manga
						}
					}.getOrNull()
					list?.forEach { m ->
						if (m.id != manga.id) {
							launch {
								val details = runCatchingCancellable {
									mediaRepositoryFactory.create(m.source).getDetails(m)
								}.getOrDefault(m)
								send(details)
							}
						}
					}
				}
			}
		}
	}

	private suspend fun getSources(ref: MediaSource, disabled: Boolean): List<MediaSource> = if (disabled) {
		sourcesRepository.getDisabledSources()
	} else {
		sourcesRepository.getEnabledSources()
	}.sortedByDescending { it.priority(ref) }

	private fun MediaSource.priority(ref: MediaSource): Int {
		var res = 0
        if (locale == ref.locale) {
            res += 4
        } else if (locale.toLocale() == Locale.getDefault()) {
            res += 2
        }
        if (contentType == ref.contentType) {
            res++
        }
		return res
	}
}
