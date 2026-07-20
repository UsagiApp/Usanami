package org.draken.usanami.tracker.domain

import coil3.request.CachePolicy
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.model.getPreferredBranch
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.parser.CachingMediaRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.MultiMutex
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.toInstantOrNull
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.tracker.domain.model.MediaTracking
import org.draken.usanami.tracker.domain.model.MediaUpdates
import tsuki.model.Media
import tsuki.util.findById
import tsuki.util.runCatchingCancellable
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CheckNewEpisodesUseCase @Inject constructor(
	private val repository: TrackingRepository,
	private val historyRepository: HistoryRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val localMediaRepository: LocalMediaRepository,
	private val database: MediaDatabase,
) {

	private val mutex = MultiMutex<Long>()

	suspend operator fun invoke(manga: Media): MediaUpdates = mutex.withLock(manga.id) {
		repository.updateTracks()
		val tracking = repository.getTrackOrNull(manga) ?: return@withLock MediaUpdates.Failure(
			manga = manga,
			error = null,
		)
		invokeImpl(tracking)
	}

	suspend operator fun invoke(track: MediaTracking): MediaUpdates = mutex.withLock(track.manga.id) {
		// re-fetch from repository (db) -> get latest state
		val track = repository.getTrackOrNull(track.manga)?.takeUnless { it.isEmpty() } ?: track
		invokeImpl(track)
	}

	suspend operator fun invoke(manga: Media, currentEpisodeId: Long) = mutex.withLock(manga.id) {
		runCatchingCancellable {
			repository.updateTracks()
			val details = getFullMedia(manga)
			val track = repository.getTrackOrNull(manga) ?: return@withLock
			val branch = checkNotNull(details.episodes?.findById(currentEpisodeId)).branch
			val episodes = details.getEpisodes(branch).sortedBy { it.number }
			val chapterIndex = episodes.indexOfFirst { x -> x.id == currentEpisodeId }
			val lastNewEpisodeIndex = episodes.size - track.newEpisodes
			val lastEpisode = episodes.lastOrNull()
			val tracking = MediaTracking(
				manga = details,
				lastEpisodeId = lastEpisode?.id ?: 0L,
				lastCheck = Instant.now(),
				lastEpisodeDate = lastEpisode?.uploadDate?.toInstantOrNull() ?: track.lastEpisodeDate,
				newEpisodes = when {
					track.newEpisodes == 0 -> 0
					chapterIndex < 0 -> track.newEpisodes
					chapterIndex >= lastNewEpisodeIndex -> episodes.lastIndex - chapterIndex
					else -> track.newEpisodes
				},
			)
			repository.mergeWith(tracking)
		}.onFailure { e ->
			e.printStackTraceDebug()
		}.isSuccess
	}

	private suspend fun invokeImpl(track: MediaTracking): MediaUpdates = runCatchingCancellable {
		val details = getFullMedia(track.manga)
		val updates = compare(track, details, getBranch(details, track.lastEpisodeId))
		if (repository.saveUpdates(updates)) { updates } else {
			updates.copy(newEpisodes = emptyList())
		}
	}.getOrElse { error ->
		val updates = MediaUpdates.Failure(
			manga = track.manga,
			error = error,
		)
		repository.saveUpdates(updates)
		updates
	}

	private suspend fun getBranch(manga: Media, trackEpisodeId: Long): String? {
		historyRepository.getOne(manga)?.let {
			manga.episodes?.findById(it.episodeId)
		}?.let {
			return it.branch
		}
		manga.episodes?.findById(trackEpisodeId)?.let {
			return it.branch
		}
		// fallback
		return manga.getPreferredBranch(null)
	}

	private suspend fun <T> retry(
		times: Int = 3,
		initialDelay: Long = 1000,
		maxDelay: Long = 4000,
		factor: Double = 2.0,
		shouldRetry: (Throwable) -> Boolean = {
			it is java.io.IOException || it is android.os.DeadObjectException
		},
		block: suspend () -> T
	): T {
		var currentDelay = initialDelay
		repeat(times - 1) {
			try {
				return block()
			} catch (e: Throwable) {
				if (!shouldRetry(e)) {
					throw e
				}
				kotlinx.coroutines.delay(currentDelay)
				currentDelay = (currentDelay * factor).toLong().coerceAtMost(maxDelay)
			}
		}
		return block()
	}

	private suspend fun getFullMedia(manga: Media): Media = retry {
		if (manga.isLocal) {
			localMediaRepository.getRemoteMedia(manga)?.let { fetchDetails(it) } ?: manga
		} else { fetchDetails(manga) }
	}

	private suspend fun fetchDetails(manga: Media): Media {
		val repo = mediaRepositoryFactory.create(manga.source)
		return if (repo is CachingMediaRepository) {
			repo.getDetails(manga, CachePolicy.WRITE_ONLY)
		} else {
			repo.getDetails(manga)
		}
	}

	/**
	 * The main functionality of tracker: check new episodes in [manga] comparing to the [track]
	 */
	private suspend fun compare(track: MediaTracking, manga: Media, branch: String?): MediaUpdates.Success {
		if (track.isEmpty()) {
			// first check or manga was empty on last check
			val last = historyRepository.getOne(manga)?.episodesCount ?: 0
			if (last > 0) {
				val episodes = manga.getEpisodes(branch).sortedBy { it.number }
				if (episodes.isNotEmpty() && episodes.size > last) {
					val new = episodes.size - last
					return MediaUpdates.Success(manga, branch, episodes.takeLast(new), true)
				}
				return MediaUpdates.Success(manga, branch, emptyList(), true)
			}
			return MediaUpdates.Success(manga, branch, emptyList(), false)
		}
		val episodes = requireNotNull(manga.getEpisodes(branch)).sortedBy { it.number }
		if (episodes.isEmpty()) {
			return MediaUpdates.Success(manga, branch, emptyList(), false)
		}

		val directMatchIndex = episodes.indexOfLast { it.id == track.lastEpisodeId }
		if (directMatchIndex >= 0) {
			return MediaUpdates.Success(manga, branch, episodes.subList(directMatchIndex + 1, episodes.size), true)
		}

		val cachedEpisodes = database.getEpisodesDao().findAll(manga.id)
		val lastEpisodeCached = cachedEpisodes.firstOrNull { it.episodeId == track.lastEpisodeId }

		if (lastEpisodeCached != null) {
			val urlMatchIndex = episodes.indexOfLast { it.url == lastEpisodeCached.url }
			if (urlMatchIndex >= 0) {
				return MediaUpdates.Success(manga, branch, episodes.subList(urlMatchIndex + 1, episodes.size), true)
			}

			val numberMatchIndex = episodes.indexOfLast {
				it.number == lastEpisodeCached.number && (lastEpisodeCached.volume <= 0 || it.volume == lastEpisodeCached.volume)
			}
			if (numberMatchIndex >= 0) {
				return MediaUpdates.Success(manga, branch, episodes.subList(numberMatchIndex + 1, episodes.size), true)
			}

			val newEpisodes = episodes.filter { it.number > lastEpisodeCached.number }
			return MediaUpdates.Success(manga, branch, newEpisodes, true)
		}

		if (cachedEpisodes.isNotEmpty() && episodes.size > cachedEpisodes.size) {
			val newCount = episodes.size - cachedEpisodes.size
			return MediaUpdates.Success(manga, branch, episodes.takeLast(newCount), true)
		}

		if (cachedEpisodes.isNotEmpty()) {
			return MediaUpdates.Success(manga, branch, emptyList(), true)
		}

		return MediaUpdates.Success(manga, branch, emptyList(), false)
	}
}
