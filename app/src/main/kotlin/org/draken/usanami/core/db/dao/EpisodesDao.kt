package org.draken.usanami.core.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import org.draken.usanami.core.db.entity.EpisodeEntity

@Dao
abstract class EpisodesDao {

	@Query("UPDATE episodes SET source = :newKey WHERE source = :oldKey")
	abstract suspend fun rewriteStoredSourceKey(oldKey: String, newKey: String)

	@Query("SELECT * FROM episodes WHERE manga_id = :mediaId ORDER BY `index` ASC")
	abstract suspend fun findAll(mediaId: Long): List<EpisodeEntity>

	@Query("DELETE FROM episodes WHERE manga_id = :mediaId")
	abstract suspend fun deleteAll(mediaId: Long)

	@Query("DELETE FROM episodes WHERE manga_id NOT IN (SELECT manga_id FROM history WHERE deleted_at = 0) AND manga_id NOT IN (SELECT manga_id FROM favourites WHERE deleted_at = 0)")
	abstract suspend fun gc()

	@Transaction
	open suspend fun replaceAll(mediaId: Long, entities: Collection<EpisodeEntity>) {
		deleteAll(mediaId)
		insert(entities)
	}

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	protected abstract suspend fun insert(entities: Collection<EpisodeEntity>)
}
