package org.draken.usanami.local.data.index

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface LocalMediaIndexDao {

	@Query("SELECT path FROM local_index WHERE manga_id = :mediaId")
	suspend fun findPath(mediaId: Long): String?

	@Query("SELECT title FROM local_index LEFT JOIN manga_tags ON manga_tags.manga_id = local_index.manga_id LEFT JOIN tags ON tags.tag_id = manga_tags.tag_id WHERE title IS NOT NULL GROUP BY title")
	suspend fun findTags(): List<String>

	@Query("SELECT title FROM local_index LEFT JOIN manga_tags ON manga_tags.manga_id = local_index.manga_id LEFT JOIN tags ON tags.tag_id = manga_tags.tag_id WHERE (SELECT nsfw FROM manga WHERE manga.manga_id = local_index.manga_id) = :isNsfw AND title IS NOT NULL GROUP BY title")
	suspend fun findTags(isNsfw: Boolean): List<String>

	@Upsert
	suspend fun upsert(entity: LocalMediaIndexEntity)

	@Query("DELETE FROM local_index WHERE manga_id = :mediaId")
	suspend fun delete(mediaId: Long)

	@Query("DELETE FROM local_index")
	suspend fun clear()
}
