package org.draken.usanami.tracker.domain

import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.util.ext.mapItems
import org.draken.usanami.core.util.ext.toInstantOrNull
import org.draken.usanami.details.domain.ProgressUpdateUseCase
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.tracker.data.TrackEntity
import org.draken.usanami.tracker.data.TrackLogEntity
import org.draken.usanami.tracker.data.toTrackingLogItem
import org.draken.usanami.tracker.domain.model.MediaTracking
import org.draken.usanami.tracker.domain.model.MediaUpdates
import org.draken.usanami.tracker.domain.model.TrackingLogItem
import tsuki.model.Media
import tsuki.util.ifZero
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

private const val NO_ID = 0L
private const val MAX_LOG_SIZE = 120

@Reusable
class TrackingRepository @Inject constructor(
	private val db: MediaDatabase,
	private val settings: AppSettings,
	private val progressUpdateUseCase: ProgressUpdateUseCase,
) {

	private var isGcCalled = AtomicBoolean(false)

	suspend fun getNewEpisodesCount(mediaId: Long): Int {
		return db.getTracksDao().findNewEpisodes(mediaId)
	}

	fun observeNewEpisodesCount(mediaId: Long): Flow<Int> {
		return db.getTracksDao().observeNewEpisodes(mediaId)
	}

	@Deprecated("")
	fun observeUpdatedMediaCount(): Flow<Int> {
		return db.getTracksDao().observeUpdateMediaCount()
			.onStart { gcIfNotCalled() }
	}

	fun observeUnreadUpdatesCount(): Flow<Int> {
		return db.getTrackLogsDao().observeUnreadCount()
	}

	fun observeUpdatedMedia(limit: Int, filterOptions: Set<ListFilterOption>): Flow<List<MediaTracking>> {
		return db.getTracksDao().observeUpdatedMedia(limit, filterOptions)
			.mapItems {
				MediaTracking(
					manga = it.manga.toMedia(it.tags.toMediaTags(), null),
					lastEpisodeId = it.track.lastEpisodeId,
					lastCheck = it.track.lastCheckTime.toInstantOrNull(),
					lastEpisodeDate = it.track.lastEpisodeDate.toInstantOrNull(),
					newEpisodes = it.track.newEpisodes,
				)
			}.distinctUntilChanged()
			.onStart { gcIfNotCalled() }
	}

	suspend fun getTracks(offset: Int, limit: Int): List<MediaTracking> {
		return db.getTracksDao().findAll(offset = offset, limit = limit).map {
			MediaTracking(
				manga = it.manga.toMedia(emptySet(), null),
				lastEpisodeId = it.track.lastEpisodeId,
				lastCheck = it.track.lastCheckTime.toInstantOrNull(),
				lastEpisodeDate = it.track.lastEpisodeDate.toInstantOrNull(),
				newEpisodes = it.track.newEpisodes,
			)
		}
	}

	@Deprecated("")
	suspend fun getTrack(manga: Media): MediaTracking {
		return getTrackOrNull(manga) ?: MediaTracking(
			manga = manga,
			lastEpisodeId = NO_ID,
			lastCheck = null,
			lastEpisodeDate = null,
			newEpisodes = 0,
		)
	}

	suspend fun getTrackOrNull(manga: Media): MediaTracking? {
		val track = db.getTracksDao().find(manga.id) ?: return null
		return MediaTracking(
			manga = manga,
			lastEpisodeId = track.lastEpisodeId,
			lastCheck = track.lastCheckTime.toInstantOrNull(),
			lastEpisodeDate = track.lastEpisodeDate.toInstantOrNull(),
			newEpisodes = track.newEpisodes,
		)
	}

	@VisibleForTesting
	@Suppress("unused")
	suspend fun deleteTrack(mediaId: Long) {
		db.getTracksDao().delete(mediaId)
	}

	fun observeTrackingLog(limit: Int, filterOptions: Set<ListFilterOption>): Flow<List<TrackingLogItem>> {
		return db.getTrackLogsDao().observeAll(limit, filterOptions)
			.mapItems { it.toTrackingLogItem() }
			.onStart { gcIfNotCalled() }
	}

	suspend fun getLogsCount() = db.getTrackLogsDao().count()

	suspend fun clearLogs() = db.getTrackLogsDao().clear()

	suspend fun clearCounters() = db.getTracksDao().clearCounters()

	suspend fun markAsRead(trackLogId: Long) = db.getTrackLogsDao().markAsRead(trackLogId)

	suspend fun gc() = db.withTransaction {
		db.getTracksDao().gc()
		db.getTrackLogsDao().run {
			gc()
			trim(MAX_LOG_SIZE)
		}
	}

	@Suppress("DEPRECATION")
	suspend fun saveUpdates(updates: MediaUpdates): Boolean {
		return db.withTransaction {
			val track = getOrCreateTrack(updates.manga.id)
			if (updates is MediaUpdates.Success && updates.isValid && updates.isNotEmpty()) {
				val chaptersText = updates.newEpisodes.joinToString("\n") { x -> x.name }
				if (db.getTrackLogsDao().findLast(updates.manga.id)?.episodes == chaptersText) {
					db.getTracksDao().upsert(
						track.copy(
							lastCheckTime = System.currentTimeMillis(),
							lastEpisodeId = updates.lastEpisodeId(),
							lastEpisodeDate = updates.lastEpisodeDate().ifZero { track.lastEpisodeDate },
							lastResult = TrackEntity.RESULT_NO_UPDATE,
						),
					)
					return@withTransaction false
				}
				progressUpdateUseCase(updates.manga)
				db.getTrackLogsDao().insert(
					TrackLogEntity(
						mediaId = updates.manga.id,
						episodes = chaptersText,
						createdAt = System.currentTimeMillis(),
						isUnread = true,
					),
				)
			}
			db.getTracksDao().upsert(track.mergeWith(updates))
			updates is MediaUpdates.Success && updates.isNotEmpty()
		}
	}

	suspend fun clearUpdates(ids: Collection<Long>) {
		when {
			ids.isEmpty() -> return
			ids.size == 1 -> db.getTracksDao().clearCounter(ids.single())
			else -> db.withTransaction {
				for (id in ids) {
					db.getTracksDao().clearCounter(id)
				}
			}
		}
	}

	suspend fun mergeWith(tracking: MediaTracking) {
		val entity = TrackEntity(
			mediaId = tracking.manga.id,
			lastEpisodeId = tracking.lastEpisodeId,
			newEpisodes = tracking.newEpisodes,
			lastCheckTime = tracking.lastCheck?.toEpochMilli() ?: 0L,
			lastEpisodeDate = tracking.lastEpisodeDate?.toEpochMilli() ?: 0L,
			lastResult = TrackEntity.RESULT_EXTERNAL_MODIFICATION,
			lastError = null,
		)
		db.getTracksDao().upsert(entity)
	}

	suspend fun getCategoriesCount(): IntArray {
		val categories = db.getFavouriteCategoriesDao().findAll()
		return intArrayOf(
			categories.count { it.track },
			categories.size,
		)
	}

	suspend fun updateTracks() = db.withTransaction {
		val dao = db.getTracksDao()
		dao.gc()
		val ids = dao.findAllIds().toMutableSet()
		val size = ids.size
		// history
		if (AppSettings.TRACK_HISTORY in settings.trackSources) {
			val historyIds = db.getHistoryDao().findAllIds()
			for (mediaId in historyIds) {
				if (!ids.remove(mediaId)) {
					dao.upsert(TrackEntity.create(mediaId))
				}
			}
		}
		// favorites
		if (AppSettings.TRACK_FAVOURITES in settings.trackSources) {
			val favoritesIds = db.getFavouritesDao().findIdsWithTrack()
			for (mediaId in favoritesIds) {
				if (!ids.remove(mediaId)) {
					dao.upsert(TrackEntity.create(mediaId))
				}
			}
		}
		// remove unused
		for (mediaId in ids) {
			dao.delete(mediaId)
		}
		size - ids.size
	}

	private suspend fun getOrCreateTrack(mediaId: Long): TrackEntity {
		return db.getTracksDao().find(mediaId) ?: TrackEntity.create(mediaId)
	}

	private fun TrackEntity.mergeWith(updates: MediaUpdates): TrackEntity {
		return when (updates) {
			is MediaUpdates.Failure -> TrackEntity(
				mediaId = mediaId,
				lastEpisodeId = lastEpisodeId,
				newEpisodes = newEpisodes,
				lastCheckTime = System.currentTimeMillis(),
				lastEpisodeDate = lastEpisodeDate,
				lastResult = TrackEntity.RESULT_FAILED,
				lastError = updates.error?.toString(),
			)

			is MediaUpdates.Success -> TrackEntity(
				mediaId = mediaId,
				lastEpisodeId = updates.lastEpisodeId(),
				newEpisodes = if (updates.isValid) newEpisodes + updates.newEpisodes.size else 0,
				lastCheckTime = System.currentTimeMillis(),
				lastEpisodeDate = updates.lastEpisodeDate().ifZero { lastEpisodeDate },
				lastResult = if (updates.isNotEmpty()) TrackEntity.RESULT_HAS_UPDATE else TrackEntity.RESULT_NO_UPDATE,
				lastError = null,
			)
		}
	}

	private suspend fun gcIfNotCalled() {
		if (isGcCalled.compareAndSet(false, true)) {
			gc()
		}
	}
}
