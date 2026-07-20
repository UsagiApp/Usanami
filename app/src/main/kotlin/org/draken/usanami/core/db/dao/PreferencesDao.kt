package org.draken.usanami.core.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.draken.usanami.core.db.entity.MediaPrefsEntity

@Dao
abstract class PreferencesDao {

	@Query("SELECT * FROM preferences WHERE manga_id = :mediaId")
	abstract suspend fun find(mediaId: Long): MediaPrefsEntity?

	@Query("SELECT * FROM preferences WHERE manga_id = :mediaId")
	abstract fun observe(mediaId: Long): Flow<MediaPrefsEntity?>

	@Query("SELECT * FROM preferences WHERE title_override IS NOT NULL OR cover_override IS NOT NULL OR content_rating_override IS NOT NULL")
	abstract suspend fun getOverrides(): List<MediaPrefsEntity>

	@Query("UPDATE preferences SET cf_brightness = 0, cf_contrast = 0, cf_invert = 0, cf_grayscale = 0")
	abstract suspend fun resetColorFilters()

	@Upsert
	abstract suspend fun upsert(pref: MediaPrefsEntity)
}
