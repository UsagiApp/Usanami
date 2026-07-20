package org.draken.usanami.alternatives.domain

import androidx.room.withTransaction
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.model.getPreferredBranch
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.details.domain.ProgressUpdateUseCase
import org.draken.usanami.history.data.HistoryEntity
import org.draken.usanami.history.data.toMediaHistory
import org.draken.usanami.list.domain.ReadingProgress.Companion.PROGRESS_NONE
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingStatus
import org.draken.usanami.scrobbling.common.domain.tryScrobble
import org.draken.usanami.tracker.data.TrackEntity
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class MigrateUseCase
@Inject
constructor(
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val mediaDataRepository: MediaDataRepository,
	private val database: MediaDatabase,
	private val progressUpdateUseCase: ProgressUpdateUseCase,
	private val scrobblers: Set<@JvmSuppressWildcards Scrobbler>,
) {
	suspend operator fun invoke(
		oldMedia: Media,
		newMedia: Media,
	) {
		val (oldDetails, newDetails) = coroutineScope {
			val oldDeferred = async {
				if (oldMedia.episodes.isNullOrEmpty()) {
					runCatchingCancellable {
						mediaRepositoryFactory.create(oldMedia.source).getDetails(oldMedia)
					}.getOrDefault(oldMedia)
				} else { oldMedia }
			}
			val newDeferred = async {
				if (newMedia.episodes.isNullOrEmpty()) {
					mediaRepositoryFactory.create(newMedia.source).getDetails(newMedia)
				} else { newMedia }
			}
			oldDeferred.await() to newDeferred.await()
		}
		mediaDataRepository.storeMedia(newDetails, replaceExisting = true)
		var newHistory: HistoryEntity? = null
		database.withTransaction {
			// replace favorites
			val favoritesDao = database.getFavouritesDao()
			val oldFavourites = favoritesDao.findAllRaw(oldDetails.id)
			if (oldFavourites.isNotEmpty()) {
				favoritesDao.delete(oldMedia.id)
				for (f in oldFavourites) {
					val e =
						f.copy(
							mediaId = newMedia.id,
						)
					favoritesDao.upsert(e)
				}
			}
			// replace history
			val historyDao = database.getHistoryDao()
			val oldHistory = historyDao.find(oldDetails.id)
			if (oldHistory != null) {
				val history = makeNewHistory(oldDetails, newDetails, oldHistory)
				historyDao.delete(oldDetails.id)
				historyDao.upsert(history)
				newHistory = history
			}
			// track
			val tracksDao = database.getTracksDao()
			val oldTrack = tracksDao.find(oldDetails.id)
			if (oldTrack != null) {
				val lastEpisode = newDetails.episodes?.lastOrNull()
				val newTrack =
					TrackEntity(
						mediaId = newDetails.id,
						lastEpisodeId = lastEpisode?.id ?: 0L,
						newEpisodes = 0,
						lastCheckTime = System.currentTimeMillis(),
						lastEpisodeDate = lastEpisode?.uploadDate ?: 0L,
						lastResult = TrackEntity.RESULT_EXTERNAL_MODIFICATION,
						lastError = null,
					)
				tracksDao.delete(oldDetails.id)
				tracksDao.upsert(newTrack)
			}
		}

		// scrobbling
		val scrobblerJobs = scrobblers.filter { it.isEnabled }.mapNotNull { scrobbler ->
			val prevInfo = scrobbler.getScrobblingInfoOrNull(oldDetails.id) ?: return@mapNotNull null
			scrobbler to prevInfo
		}
		if (scrobblerJobs.isNotEmpty()) {
			coroutineScope {
				scrobblerJobs.map { (scrobbler, prevInfo) ->
					async {
						runCatchingCancellable {
							scrobbler.unregisterScrobbling(oldDetails.id)
							scrobbler.linkMedia(newDetails.id, prevInfo.targetId)
							scrobbler.updateScrobblingInfo(newDetails.id, prevInfo.rating,
								status = prevInfo.status ?: when {
									newHistory == null -> ScrobblingStatus.PLANNED
									newHistory.percent == 1f -> ScrobblingStatus.COMPLETED
									else -> ScrobblingStatus.READING
								}, prevInfo.comment,
							)
							if (newHistory != null) {
								scrobbler.tryScrobble(newDetails, newHistory.episodeId)
							}
						}
					}
				}.awaitAll()
			}
		}
		progressUpdateUseCase(newMedia)
	}

	private fun makeNewHistory(
		oldMedia: Media,
		newMedia: Media,
		history: HistoryEntity,
	): HistoryEntity {
		if (oldMedia.episodes.isNullOrEmpty()) { // probably broken manga/source
			val branch = newMedia.getPreferredBranch(null)
			val episodes = checkNotNull(newMedia.getEpisodes(branch))
			val currentEpisode =
				if (history.percent in 0f..1f) {
					episodes[(episodes.lastIndex * history.percent).toInt()]
				} else {
					episodes.first()
				}
			return HistoryEntity(
				mediaId = newMedia.id,
				createdAt = history.createdAt,
				updatedAt = history.updatedAt,
				episodeId = currentEpisode.id,
				page = history.page,
				scroll = history.scroll,
				percent = history.percent,
				deletedAt = 0,
				episodesCount = episodes.count { it.branch == currentEpisode.branch },
			)
		}
		val branch = oldMedia.getPreferredBranch(history.toMediaHistory())
		val oldEpisodes = checkNotNull(oldMedia.getEpisodes(branch))
		var index = oldEpisodes.indexOfFirst { it.id == history.episodeId }
		if (index < 0) {
			index =
				if (history.percent in 0f..1f) {
					(oldEpisodes.lastIndex * history.percent).toInt()
				} else {
					0
				}
		}
		val newEpisodes = checkNotNull(newMedia.episodes).groupBy { it.branch }
		val newBranch =
			if (newEpisodes.containsKey(branch)) {
				branch
			} else {
				newMedia.getPreferredBranch(null)
			}
		val newEpisodeId =
			checkNotNull(newEpisodes[newBranch])
				.let {
					val oldEpisode = oldEpisodes[index]
					it.findByNumber(oldEpisode.volume, oldEpisode.number) ?: it.getOrNull(index) ?: it.last()
				}.id

		return HistoryEntity(
			mediaId = newMedia.id,
			createdAt = history.createdAt,
			updatedAt = history.updatedAt,
			episodeId = newEpisodeId,
			page = history.page,
			scroll = history.scroll,
			percent = PROGRESS_NONE,
			deletedAt = 0,
			episodesCount = checkNotNull(newEpisodes[newBranch]).size,
		)
	}

	private fun List<Episode>.findByNumber(
		volume: Int,
		number: Float,
	): Episode? =
		if (number <= 0f) {
			null
		} else {
			firstOrNull { it.volume == volume && it.number == number }
		}
}
