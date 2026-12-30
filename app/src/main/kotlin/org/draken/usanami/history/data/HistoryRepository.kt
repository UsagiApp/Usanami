package org.draken.usanami.history.data

import androidx.room.withTransaction
import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaList
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.core.db.entity.toMediaTagsList
import org.draken.usanami.core.model.MediaHistory
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.model.toMediaSources
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.ProgressIndicatorMode
import org.draken.usanami.core.ui.util.ReversibleHandle
import org.draken.usanami.core.util.ext.mapItems
import org.draken.usanami.history.domain.model.MediaWithHistory
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.ListSortOrder
import org.draken.usanami.list.domain.ReadingProgress
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import tsuki.util.findById
import tsuki.util.levenshteinDistance
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.tryScrobble
import org.draken.usanami.search.domain.SearchKind
import org.draken.usanami.tracker.domain.CheckNewEpisodesUseCase
import javax.inject.Inject
import javax.inject.Provider

@Reusable
class HistoryRepository @Inject constructor(
	private val db: MediaDatabase,
	private val settings: AppSettings,
	private val scrobblers: Set<@JvmSuppressWildcards Scrobbler>,
	private val mediaRepository: MediaDataRepository,
	private val localObserver: HistoryLocalObserver,
	private val newEpisodesUseCaseProvider: Provider<CheckNewEpisodesUseCase>,
) {

	suspend fun getList(offset: Int, limit: Int): List<Media> {
		val entities = db.getHistoryDao().findAll(offset, limit)
		return entities.map { it.toMedia() }
	}

	suspend fun search(query: String, kind: SearchKind, limit: Int): List<Media> {
		val dao = db.getHistoryDao()
		val q = "%$query%"
		val entities = when (kind) {
			SearchKind.SIMPLE,
			SearchKind.TITLE -> dao.searchByTitle(q, limit).sortedBy { it.manga.title.levenshteinDistance(query) }

			SearchKind.AUTHOR -> dao.searchByAuthor(q, limit)
			SearchKind.TAG -> dao.searchByTag(q, limit)
		}
		return entities.toMediaList()
	}

	suspend fun getLastOrNull(): Media? {
		val entity = db.getHistoryDao().findAll(0, 1).firstOrNull() ?: return null
		return entity.toMedia()
	}

	fun observeLast(): Flow<Media?> {
		return db.getHistoryDao().observeAll(1).map {
			val first = it.firstOrNull()
			first?.toMedia()
		}
	}

	fun observeAll(): Flow<List<Media>> {
		return db.getHistoryDao().observeAll().mapItems {
			it.toMedia()
		}
	}

	fun observeAll(limit: Int): Flow<List<Media>> {
		return db.getHistoryDao().observeAll(limit).mapItems {
			it.toMedia()
		}
	}

	fun observeAllWithHistory(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<MediaWithHistory>> {
		if (ListFilterOption.Downloaded in filterOptions) {
			return localObserver.observeAll(order, filterOptions, limit)
		}
		return db.getHistoryDao().observeAll(order, filterOptions, limit).mapItems {
			MediaWithHistory(
				it.toMedia(),
				it.history.toMediaHistory(),
			)
		}
	}

	fun observeOne(id: Long): Flow<MediaHistory?> {
		return db.getHistoryDao().observe(id).map {
			it?.toMediaHistory()
		}
	}

	suspend fun addOrUpdate(manga: Media, episodeId: Long, page: Int, scroll: Float, percent: Float, force: Boolean) {
		if (!force && shouldSkip(manga)) {
			return
		}
		assert(manga.episodes != null)
		db.withTransaction {
			mediaRepository.storeMedia(manga, replaceExisting = true)
			val branch = manga.episodes?.findById(episodeId)?.branch
			db.getHistoryDao().upsert(
				HistoryEntity(
					mediaId = manga.id,
					createdAt = System.currentTimeMillis(),
					updatedAt = System.currentTimeMillis(),
					episodeId = episodeId,
					page = page,
					scroll = scroll.toFloat(), // we migrate to int, but decide to not update database
					percent = percent,
					episodesCount = manga.episodes?.count { it.branch == branch } ?: 0,
					deletedAt = 0L,
				),
			)
			newEpisodesUseCaseProvider.get()(manga, episodeId)
			scrobblers.forEach { it.tryScrobble(manga, episodeId) }
		}
	}

	suspend fun getOne(manga: Media): MediaHistory? {
		return db.getHistoryDao().find(manga.id)?.recoverIfNeeded(manga)?.toMediaHistory()
	}

	suspend fun getProgress(mediaId: Long, mode: ProgressIndicatorMode): ReadingProgress? {
		val entity = db.getHistoryDao().find(mediaId) ?: return null
		val fixedPercent = if (ReadingProgress.isCompleted(entity.percent)) 1f else entity.percent
		return ReadingProgress(
			percent = fixedPercent,
			totalEpisodes = entity.episodesCount,
			mode = mode,
		).takeIf { it.isValid() }
	}

	suspend fun clear() {
		db.getHistoryDao().clear()
	}

	suspend fun delete(manga: Media) = db.withTransaction {
		db.getHistoryDao().delete(manga.id)
		mediaRepository.gcEpisodesCache()
	}

	suspend fun deleteAfter(minDate: Long) = db.withTransaction {
		db.getHistoryDao().deleteAfter(minDate)
		mediaRepository.gcEpisodesCache()
	}

	suspend fun deleteNotFavorite() = db.withTransaction {
		db.getHistoryDao().deleteNotFavorite()
		mediaRepository.gcEpisodesCache()
	}

	suspend fun delete(ids: Collection<Long>): ReversibleHandle {
		db.withTransaction {
			for (id in ids) {
				db.getHistoryDao().delete(id)
			}
			mediaRepository.gcEpisodesCache()
		}
		return ReversibleHandle {
			recover(ids)
		}
	}

	/**
	 * Try to replace one manga with another one
	 * Useful for replacing saved manga on deleting it with remote source
	 */
	suspend fun deleteOrSwap(manga: Media, alternative: Media?) {
		if (alternative == null || db.getMediaDao().update(alternative.toEntity()) <= 0) {
			delete(manga)
		}
	}

	suspend fun getPopularTags(limit: Int): List<MediaTag> {
		return db.getHistoryDao().findPopularTags(limit).toMediaTagsList()
	}

	suspend fun getPopularSources(limit: Int): List<MediaSource> {
		return db.getHistoryDao().findPopularSources(limit).toMediaSources()
	}

	fun shouldSkip(manga: Media): Boolean = settings.isIncognitoModeEnabled(manga.isNsfw())

	fun observeShouldSkip(manga: Media): Flow<Boolean> {
		return settings.observe(AppSettings.KEY_INCOGNITO_MODE, AppSettings.KEY_INCOGNITO_NSFW)
			.map { shouldSkip(manga) }
			.distinctUntilChanged()
	}

	private suspend fun recover(ids: Collection<Long>) {
		db.withTransaction {
			for (id in ids) {
				db.getHistoryDao().recover(id)
			}
		}
	}

	private suspend fun HistoryEntity.recoverIfNeeded(manga: Media): HistoryEntity {
		val episodes = manga.episodes
		if (manga.isLocal || episodes.isNullOrEmpty() || episodes.findById(episodeId) != null) {
			return this
		}
		val newEpisodeId = episodes.getOrNull(
			(episodes.size * percent).toInt(),
		)?.id ?: return this
		val newEntity = copy(episodeId = newEpisodeId)
		db.getHistoryDao().update(newEntity)
		return newEntity
	}

	private fun HistoryWithMedia.toMedia() = manga.toMedia(tags.toMediaTags(), null)
}
