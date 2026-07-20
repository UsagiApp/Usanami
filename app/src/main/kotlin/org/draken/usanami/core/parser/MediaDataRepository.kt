package org.draken.usanami.core.parser

import androidx.collection.LongObjectMap
import androidx.collection.MutableLongObjectMap
import androidx.core.net.toUri
import androidx.room.withTransaction
import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.TABLE_FAVOURITES
import org.draken.usanami.core.db.TABLE_FAVOURITE_CATEGORIES
import org.draken.usanami.core.db.TABLE_PREFERENCES
import org.draken.usanami.core.db.entity.ContentRating
import org.draken.usanami.core.db.entity.MediaPrefsEntity
import org.draken.usanami.core.db.entity.toEntities
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaEpisodes
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.nav.MediaIntent
import org.draken.usanami.core.os.AppShortcutManager
import org.draken.usanami.core.prefs.ReaderMode
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.core.util.ext.toFileOrNull
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import tsuki.util.nullIfEmpty
import org.draken.usanami.reader.domain.ReaderColorFilter
import javax.inject.Inject
import javax.inject.Provider

@Reusable
class MediaDataRepository @Inject constructor(
	private val db: MediaDatabase,
	private val resolverProvider: Provider<MediaLinkResolver>,
	private val appShortcutManagerProvider: Provider<AppShortcutManager>,
) {

	suspend fun saveReaderMode(manga: Media, mode: ReaderMode) {
		db.withTransaction {
			storeMedia(manga, replaceExisting = false)
			val entity = db.getPreferencesDao().find(manga.id) ?: newEntity(manga.id)
			db.getPreferencesDao().upsert(entity.copy(mode = mode.id))
		}
	}

	suspend fun saveColorFilter(manga: Media, colorFilter: ReaderColorFilter?) {
		db.withTransaction {
			storeMedia(manga, replaceExisting = false)
			val entity = db.getPreferencesDao().find(manga.id) ?: newEntity(manga.id)
			db.getPreferencesDao().upsert(
				entity.copy(
					cfBrightness = colorFilter?.brightness ?: 0f,
					cfContrast = colorFilter?.contrast ?: 0f,
					cfInvert = colorFilter?.isInverted == true,
					cfGrayscale = colorFilter?.isGrayscale == true,
				),
			)
		}
	}

	suspend fun resetColorFilters() {
		db.getPreferencesDao().resetColorFilters()
	}

	suspend fun getReaderMode(mediaId: Long): ReaderMode? {
		return db.getPreferencesDao().find(mediaId)?.let { ReaderMode.valueOf(it.mode) }
	}

	suspend fun getColorFilter(mediaId: Long): ReaderColorFilter? {
		return db.getPreferencesDao().find(mediaId)?.getColorFilterOrNull()
	}

	suspend fun getOverride(mediaId: Long): MediaOverride? {
		return db.getPreferencesDao().find(mediaId)?.getOverrideOrNull()
	}

	suspend fun getOverrides(): LongObjectMap<MediaOverride> {
		val entities = db.getPreferencesDao().getOverrides()
		val map = MutableLongObjectMap<MediaOverride>(entities.size)
		for (entity in entities) {
			map[entity.mediaId] = entity.getOverrideOrNull() ?: continue
		}
		return map
	}

	suspend fun setOverride(manga: Media, override: MediaOverride?) {
		db.withTransaction {
			storeMedia(manga, replaceExisting = false)
			val dao = db.getPreferencesDao()
			val entity = dao.find(manga.id) ?: newEntity(manga.id)
			dao.upsert(
				entity.copy(
					titleOverride = override?.title?.nullIfEmpty(),
					coverUrlOverride = override?.coverUrl?.nullIfEmpty(),
					contentRatingOverride = override?.contentRating?.name,
				),
			)
		}
	}

	fun observeColorFilter(mediaId: Long): Flow<ReaderColorFilter?> {
		return db.getPreferencesDao().observe(mediaId)
			.map { it?.getColorFilterOrNull() }
			.distinctUntilChanged()
	}

	suspend fun findMediaById(mediaId: Long, withEpisodes: Boolean): Media? {
		val episodes = if (withEpisodes) {
			db.getEpisodesDao().findAll(mediaId).takeUnless { it.isEmpty() }
		} else {
			null
		}
		return db.getMediaDao().find(mediaId)?.toMedia(episodes)
	}

	suspend fun findMediaByPublicUrl(publicUrl: String): Media? {
		return db.getMediaDao().findByPublicUrl(publicUrl)?.toMedia()
	}

	suspend fun resolveIntent(intent: MediaIntent, withEpisodes: Boolean): Media? = when {
		intent.manga != null -> intent.manga.withCachedEpisodesIfNeeded(withEpisodes)
		intent.mediaId != 0L -> findMediaById(intent.mediaId, withEpisodes)
		intent.uri != null -> resolverProvider.get().resolve(intent.uri).withCachedEpisodesIfNeeded(withEpisodes)
		else -> null
	}

	suspend fun storeMedia(manga: Media, replaceExisting: Boolean) {
		if (!replaceExisting && db.getMediaDao().find(manga.id) != null) {
			return
		}
		db.withTransaction {
			// avoid storing local manga if remote one is already stored
			val existing = if (manga.isLocal) {
				db.getMediaDao().find(manga.id)?.manga
			} else {
				null
			}
			if (existing == null || existing.source == manga.source.name) {
				val tags = manga.tags.toEntities()
				db.getTagsDao().upsert(tags)
				db.getMediaDao().upsert(manga.toEntity(), tags)
				if (!manga.isLocal) {
					manga.episodes?.let { episodes ->
						db.getEpisodesDao().replaceAll(manga.id, episodes.withIndex().toEntities(manga.id))
					}
				}
			}
		}
	}

	suspend fun updateEpisodes(manga: Media) {
		val episodes = manga.episodes
		if (!episodes.isNullOrEmpty() && manga.id in db.getMediaDao()) {
			db.getEpisodesDao().replaceAll(manga.id, episodes.withIndex().toEntities(manga.id))
		}
	}

	suspend fun gcEpisodesCache() {
		db.getEpisodesDao().gc()
	}

	suspend fun findTags(source: MediaSource): Set<MediaTag> {
		return db.getTagsDao().findTags(source.name).toMediaTags()
	}

	suspend fun cleanupLocalMedia() {
		val dao = db.getMediaDao()
		val broken = dao.findAllBySource(LocalMediaSource.name)
			.filter { x -> x.manga.url.toUri().toFileOrNull()?.exists() == false }
		if (broken.isNotEmpty()) {
			dao.delete(broken.map { it.manga })
		}
	}

	suspend fun cleanupDatabase() {
		db.withTransaction {
			gcEpisodesCache()
			val idsFromShortcuts = appShortcutManagerProvider.get().getMediaShortcuts()
			db.getMediaDao().cleanup(idsFromShortcuts)
		}
	}

	fun observeOverridesTrigger(emitInitialState: Boolean) = db.invalidationTracker.createFlow(
		tables = arrayOf(TABLE_PREFERENCES),
		emitInitialState = emitInitialState,
	)

	fun observeFavoritesTrigger(emitInitialState: Boolean) = db.invalidationTracker.createFlow(
		tables = arrayOf(TABLE_FAVOURITES, TABLE_FAVOURITE_CATEGORIES),
		emitInitialState = emitInitialState,
	)

	private suspend fun Media.withCachedEpisodesIfNeeded(flag: Boolean): Media = if (flag && !isLocal && episodes.isNullOrEmpty()) {
		val cachedEpisodes = db.getEpisodesDao().findAll(id)
		if (cachedEpisodes.isEmpty()) {
			this
		} else {
			copy(episodes = cachedEpisodes.toMediaEpisodes())
		}
	} else {
		this
	}

	private fun MediaPrefsEntity.getColorFilterOrNull(): ReaderColorFilter? {
		return if (cfBrightness != 0f || cfContrast != 0f || cfInvert || cfGrayscale || cfBookEffect) {
			ReaderColorFilter(
				brightness = cfBrightness,
				contrast = cfContrast,
				isInverted = cfInvert,
				isGrayscale = cfGrayscale,
				isBookBackground = cfBookEffect
			)
		} else {
			null
		}
	}

	private fun MediaPrefsEntity.getOverrideOrNull(): MediaOverride? {
		return if (titleOverride.isNullOrEmpty() && coverUrlOverride.isNullOrEmpty() && contentRatingOverride.isNullOrEmpty()) {
			null
		} else {
			MediaOverride(
				coverUrl = coverUrlOverride?.nullIfEmpty(),
				title = titleOverride?.nullIfEmpty(),
				contentRating = ContentRating(contentRatingOverride),
			)
		}
	}

	private fun newEntity(mediaId: Long) = MediaPrefsEntity(
		mediaId = mediaId,
		mode = -1,
		cfBrightness = ReaderColorFilter.EMPTY.brightness,
		cfContrast = ReaderColorFilter.EMPTY.contrast,
		cfInvert = ReaderColorFilter.EMPTY.isInverted,
		cfGrayscale = ReaderColorFilter.EMPTY.isGrayscale,
		cfBookEffect = ReaderColorFilter.EMPTY.isBookBackground,
		titleOverride = null,
		coverUrlOverride = null,
		contentRatingOverride = null,
	)
}
