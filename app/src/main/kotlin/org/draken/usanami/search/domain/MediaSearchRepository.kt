package org.draken.usanami.search.domain

import android.app.SearchManager
import android.content.Context
import android.provider.SearchRecentSuggestions
import dagger.Reusable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTag
import org.draken.usanami.core.db.entity.toMediaTagsList
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.explore.data.MediaSourcesRepository
import tsuki.model.ContentType
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import tsuki.util.levenshteinDistance
import tsuki.util.mapToSet
import org.draken.usanami.search.ui.MediaSuggestionsProvider
import javax.inject.Inject

@Reusable
class MediaSearchRepository @Inject constructor(
	private val db: MediaDatabase,
	private val sourcesRepository: MediaSourcesRepository,
	@ApplicationContext private val context: Context,
	private val recentSuggestions: SearchRecentSuggestions,
	private val settings: AppSettings,
) {

	suspend fun getMediaSuggestion(query: String, limit: Int, source: MediaSource?): List<Media> = when {
		query.isEmpty() -> db.getSuggestionDao().getTopMedia(limit)
		source != null -> db.getMediaDao().searchByTitle("%$query%", source.name, limit)
		else -> db.getMediaDao().searchByTitle("%$query%", limit)
	}.let {
		if (settings.isNsfwContentDisabled) it.filterNot { x -> x.manga.isNsfw } else it
	}.map {
		it.toMedia()
	}.sortedBy { x ->
		x.title.levenshteinDistance(query)
	}

	suspend fun getQuerySuggestion(
		query: String,
		limit: Int,
	): List<String> = withContext(Dispatchers.IO) {
		context.contentResolver.query(
			MediaSuggestionsProvider.QUERY_URI,
			arrayOf(SearchManager.SUGGEST_COLUMN_QUERY),
			"${SearchManager.SUGGEST_COLUMN_QUERY} LIKE ?",
			arrayOf("%$query%"),
			"date DESC",
		)?.use { cursor ->
			val count = minOf(cursor.count, limit)
			if (count == 0) {
				return@withContext emptyList()
			}
			val result = ArrayList<String>(count)
			if (cursor.moveToFirst()) {
				val index = cursor.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_QUERY)
				do {
					result += cursor.getString(index)
				} while (currentCoroutineContext().isActive && cursor.moveToNext())
			}
			result
		}.orEmpty()
	}

	suspend fun getQueryHintSuggestion(
		query: String,
		limit: Int,
	): List<String> {
		if (query.isEmpty()) {
			return emptyList()
		}
		val titles = db.getSuggestionDao().getTitles("$query%")
		if (titles.isEmpty()) {
			return emptyList()
		}
		return titles.shuffled().take(limit)
	}

	suspend fun getAuthorsSuggestion(
		query: String,
		limit: Int,
	): List<String> {
		if (query.isEmpty()) {
			return emptyList()
		}
		return db.getMediaDao().findAuthors("$query%", limit)
	}

	suspend fun getTagsSuggestion(query: String, limit: Int, source: MediaSource?): List<MediaTag> {
		return when {
			query.isNotEmpty() && source != null -> db.getTagsDao()
				.findTags(source.name, "%$query%", limit)

			query.isNotEmpty() -> db.getTagsDao().findTags("%$query%", limit)
			source != null -> db.getTagsDao().findPopularTags(source.name, limit)
			else -> db.getTagsDao().findPopularTags(limit)
		}.toMediaTagsList()
	}

	suspend fun getTagsSuggestion(tags: Set<MediaTag>): List<MediaTag> {
		val ids = tags.mapToSet { it.toEntity().id }
		return if (ids.size == 1) {
			db.getTagsDao().findRelatedTags(ids.first())
		} else {
			db.getTagsDao().findRelatedTags(ids)
		}.mapNotNull { x ->
			if (x.id in ids) null else x.toMediaTag()
		}
	}

	suspend fun getRareTags(source: MediaSource, limit: Int): List<MediaTag> {
		return db.getTagsDao().findRareTags(source.name, limit).toMediaTagsList()
	}

	suspend fun getTopTags(source: MediaSource, limit: Int): List<MediaTag> {
		return db.getTagsDao().findPopularTags(source.name, limit).toMediaTagsList()
	}

	suspend fun getSourcesSuggestion(limit: Int): List<MediaSource> = sourcesRepository.getTopSources(limit)

	fun getSourcesSuggestion(query: String, limit: Int): List<MediaSource> {
		if (query.length < 3) {
			return emptyList()
		}
		val skipNsfw = settings.isNsfwContentDisabled
		val sources = sourcesRepository.allMediaSources
			.filter { x ->
				((x.contentType != ContentType.HENTAI && x.contentType != ContentType.ADULT_MOVIE) || !skipNsfw) && x.title.contains(query, ignoreCase = true)
			}
		return if (limit == 0) {
			sources
		} else {
			sources.take(limit)
		}
	}

	fun saveSearchQuery(query: String) {
		recentSuggestions.saveRecentQuery(query, null)
	}

	suspend fun clearSearchHistory(): Unit = withContext(Dispatchers.IO) {
		recentSuggestions.clearHistory()
	}

	suspend fun deleteSearchQuery(query: String) = withContext(Dispatchers.IO) {
		context.contentResolver.delete(
			MediaSuggestionsProvider.URI,
			"display1 = ?",
			arrayOf(query),
		)
	}

	suspend fun getSearchHistoryCount(): Int = withContext(Dispatchers.IO) {
		context.contentResolver.query(
			MediaSuggestionsProvider.QUERY_URI,
			arrayOf(SearchManager.SUGGEST_COLUMN_QUERY),
			null,
			arrayOfNulls(1),
			null,
		)?.use { cursor -> cursor.count } ?: 0
	}

    suspend fun getAuthors(source: MediaSource, limit: Int): List<String> {
        return db.getMediaDao().findAuthorsBySource(source.name, limit)
    }
}
