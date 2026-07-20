package org.draken.usanami.details.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import org.draken.usanami.core.model.FavouriteCategory
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.TriStateOption
import org.draken.usanami.core.prefs.observeAsFlow
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.favourites.domain.FavouritesRepository
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.Media
import tsuki.util.runCatchingCancellable
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingInfo
import org.draken.usanami.tracker.domain.TrackingRepository
import javax.inject.Inject

/* TODO: remove */
class DetailsInteractor @Inject constructor(
	private val historyRepository: HistoryRepository,
	private val favouritesRepository: FavouritesRepository,
	private val localMediaRepository: LocalMediaRepository,
	private val trackingRepository: TrackingRepository,
	private val settings: AppSettings,
	private val scrobblers: Set<@JvmSuppressWildcards Scrobbler>,
) {

	fun observeFavourite(mediaId: Long): Flow<Set<FavouriteCategory>> {
		return favouritesRepository.observeCategories(mediaId)
	}

	fun observeNewEpisodes(mediaId: Long): Flow<Int> {
		return settings.observeAsFlow(AppSettings.KEY_TRACKER_ENABLED) { isTrackerEnabled }
			.flatMapLatest { isEnabled ->
				if (isEnabled) {
					trackingRepository.observeNewEpisodesCount(mediaId)
				} else {
					flowOf(0)
				}
			}
	}

	fun observeScrobblingInfo(mediaId: Long): Flow<List<ScrobblingInfo>> {
		return combine(
			scrobblers.map { it.observeScrobblingInfo(mediaId) },
		) { scrobblingInfo ->
			scrobblingInfo.filterNotNull()
		}
	}

	fun observeIncognitoMode(mangaFlow: Flow<Media?>): Flow<TriStateOption> {
		return mangaFlow
			.filterNotNull()
			.distinctUntilChangedBy { it.isNsfw() }
			.combine(observeIncognitoMode()) { manga, globalIncognito ->
				when {
					globalIncognito -> TriStateOption.ENABLED
					manga.isNsfw() -> settings.incognitoModeForNsfw
					else -> TriStateOption.DISABLED
				}
			}
	}

	suspend fun updateLocal(subject: MediaDetails?, localMedia: LocalMedia): MediaDetails? {
		subject ?: return null
		return if (subject.id == localMedia.manga.id) {
			if (subject.isLocal) {
				subject.copy(
					manga = localMedia.manga,
				)
			} else {
				subject.copy(
					localMedia = runCatchingCancellable {
						localMedia.copy(
							manga = localMediaRepository.getDetails(localMedia.manga),
						)
					}.getOrNull() ?: subject.local,
				)
			}
		} else {
			subject
		}
	}

	suspend fun findRemote(seed: Media) = localMediaRepository.getRemoteMedia(seed)

	private fun observeIncognitoMode() = settings.observeAsFlow(AppSettings.KEY_INCOGNITO_MODE) {
		isIncognitoModeEnabled
	}
}
