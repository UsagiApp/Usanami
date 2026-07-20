package org.draken.usanami.suggestions.domain

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toEntities
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTagsList
import org.draken.usanami.core.model.toMediaSources
import org.draken.usanami.core.util.ext.mapItems
import org.draken.usanami.list.domain.ListFilterOption
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import org.draken.usanami.suggestions.data.SuggestionEntity
import org.draken.usanami.suggestions.data.SuggestionWithMedia
import javax.inject.Inject

class SuggestionRepository @Inject constructor(
	private val db: MediaDatabase,
) {

	fun observeAll(): Flow<List<Media>> {
		return db.getSuggestionDao().observeAll().mapItems {
			it.toMedia()
		}
	}

	fun observeAll(limit: Int, filterOptions: Set<ListFilterOption>): Flow<List<Media>> {
		return db.getSuggestionDao().observeAll(limit, filterOptions).mapItems {
			it.toMedia()
		}
	}

	suspend fun getRandomList(limit: Int): List<Media> {
		return db.getSuggestionDao().getRandom(limit).map {
			it.toMedia()
		}
	}

	suspend fun clear() {
		db.getSuggestionDao().deleteAll()
	}

	suspend fun isEmpty(): Boolean {
		return db.getSuggestionDao().count() == 0
	}

	suspend fun getTopTags(limit: Int): List<MediaTag> {
		return db.getSuggestionDao().getTopTags(limit)
			.toMediaTagsList()
	}

	suspend fun getTopSources(limit: Int): List<MediaSource> {
		return db.getSuggestionDao().getTopSources(limit)
			.toMediaSources()
	}

	suspend fun replace(suggestions: Iterable<MediaSuggestion>) {
		db.withTransaction {
			db.getSuggestionDao().deleteAll()
			suggestions.forEach { (manga, relevance) ->
				val tags = manga.tags.toEntities()
				db.getTagsDao().upsert(tags)
				db.getMediaDao().upsert(manga.toEntity(), tags)
				db.getSuggestionDao().upsert(
					SuggestionEntity(
						mediaId = manga.id,
						relevance = relevance,
						createdAt = System.currentTimeMillis(),
					),
				)
			}
		}
	}

	private fun SuggestionWithMedia.toMedia() = manga.toMedia(emptySet(), null)
}
