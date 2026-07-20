package org.draken.usanami.bookmarks.domain

import android.database.SQLException
import androidx.room.withTransaction
import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.draken.usanami.bookmarks.data.BookmarkEntity
import org.draken.usanami.bookmarks.data.toBookmark
import org.draken.usanami.bookmarks.data.toBookmarks
import org.draken.usanami.bookmarks.data.toEntity
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toEntities
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.ui.util.ReversibleHandle
import org.draken.usanami.core.util.ext.mapItems
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.model.Media
import javax.inject.Inject

@Reusable
class BookmarksRepository @Inject constructor(
	private val db: MediaDatabase,
) {

	fun observeBookmark(manga: Media, episodeId: Long, page: Int): Flow<Bookmark?> {
		return db.getBookmarksDao().observe(manga.id, episodeId, page).map { it?.toBookmark(manga) }
	}

	fun observeBookmarks(manga: Media): Flow<List<Bookmark>> {
		return db.getBookmarksDao().observe(manga.id).mapItems { it.toBookmark(manga) }
	}

	fun observeBookmarks(): Flow<Map<Media, List<Bookmark>>> {
		return db.getBookmarksDao().observe().map { map ->
			val res = LinkedHashMap<Media, List<Bookmark>>(map.size)
			for ((k, v) in map) {
				val manga = k.toMedia()
				res[manga] = v.toBookmarks(manga)
			}
			res
		}
	}

	suspend fun addBookmark(bookmark: Bookmark) {
		db.withTransaction {
			val tags = bookmark.manga.tags.toEntities()
			db.getTagsDao().upsert(tags)
			db.getMediaDao().upsert(bookmark.manga.toEntity(), tags)
			db.getBookmarksDao().insert(bookmark.toEntity())
		}
	}

	suspend fun updateBookmark(bookmark: Bookmark, imageUrl: String) {
		val entity = bookmark.toEntity().copy(
			imageUrl = imageUrl,
		)
		db.getBookmarksDao().upsert(listOf(entity))
	}

	suspend fun removeBookmark(mediaId: Long, episodeId: Long, page: Int) {
		check(db.getBookmarksDao().delete(mediaId, episodeId, page) != 0) {
			"Bookmark not found"
		}
	}

	suspend fun removeBookmark(bookmark: Bookmark) {
		removeBookmark(bookmark.manga.id, bookmark.episodeId, bookmark.page)
	}

	suspend fun removeBookmarks(ids: Set<Long>): ReversibleHandle {
		val entities = ArrayList<BookmarkEntity>(ids.size)
		db.withTransaction {
			val dao = db.getBookmarksDao()
			for (pageId in ids) {
				val e = dao.find(pageId)
				if (e != null) {
					entities.add(e)
				}
				dao.delete(pageId)
			}
		}
		return BookmarksRestorer(entities)
	}

	private inner class BookmarksRestorer(
		private val entities: Collection<BookmarkEntity>,
	) : ReversibleHandle {

		override suspend fun reverse() {
			db.withTransaction {
				for (e in entities) {
					try {
						db.getBookmarksDao().insert(e)
					} catch (e: SQLException) {
						e.printStackTraceDebug()
					}
				}
			}
		}
	}
}
