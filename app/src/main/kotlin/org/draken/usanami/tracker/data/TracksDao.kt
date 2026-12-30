package org.draken.usanami.tracker.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow
import org.draken.usanami.core.db.MediaQueryBuilder
import org.draken.usanami.list.domain.ListFilterOption

@Dao
abstract class TracksDao : MediaQueryBuilder.ConditionCallback {

	@Transaction
	@Query("SELECT * FROM tracks ORDER BY last_check_time ASC LIMIT :limit OFFSET :offset")
	abstract suspend fun findAll(offset: Int, limit: Int): List<TrackWithMedia>

	@Transaction
	@Query("SELECT * FROM tracks ORDER BY last_check_time DESC")
	abstract fun observeAll(): Flow<List<TrackWithMedia>>

	@Query("SELECT manga_id FROM tracks")
	abstract suspend fun findAllIds(): List<Long>

	@Query("SELECT * FROM tracks WHERE manga_id = :mediaId")
	abstract suspend fun find(mediaId: Long): TrackEntity?

	@Query("SELECT IFNULL((SELECT chapters_new FROM tracks WHERE manga_id = :mediaId), 0)")
	abstract suspend fun findNewEpisodes(mediaId: Long): Int

	@Query("SELECT COUNT(*) FROM tracks")
	abstract suspend fun getTracksCount(): Int

	@Query("SELECT COUNT(*) FROM tracks WHERE chapters_new > 0")
	abstract fun observeUpdateMediaCount(): Flow<Int>

	@Query("SELECT IFNULL((SELECT chapters_new FROM tracks WHERE manga_id = :mediaId), 0)")
	abstract fun observeNewEpisodes(mediaId: Long): Flow<Int>

	@Transaction
	@Query("SELECT * FROM tracks WHERE chapters_new > 0 ORDER BY last_chapter_date DESC")
	abstract fun observeUpdatedMedia(): Flow<List<MediaWithTrack>>

	fun observeUpdatedMedia(
		limit: Int,
		filterOptions: Set<ListFilterOption>,
	): Flow<List<MediaWithTrack>> = observeMediaImpl(
		MediaQueryBuilder("tracks", this)
			.where("chapters_new > 0")
			.filters(filterOptions)
			.limit(limit)
			.orderBy("last_chapter_date DESC")
			.build(),
	)

	@Query("DELETE FROM tracks")
	abstract suspend fun clear()

	@Query("UPDATE tracks SET chapters_new = 0")
	abstract suspend fun clearCounters()

	@Query("UPDATE tracks SET chapters_new = 0 WHERE manga_id = :mediaId")
	abstract suspend fun clearCounter(mediaId: Long)

	@Query("DELETE FROM tracks WHERE manga_id = :mediaId")
	abstract suspend fun delete(mediaId: Long)

	@Query("DELETE FROM tracks WHERE manga_id NOT IN (SELECT manga_id FROM history WHERE history.deleted_at = 0 UNION SELECT manga_id FROM favourites WHERE favourites.deleted_at = 0 AND category_id IN (SELECT category_id FROM favourite_categories WHERE favourite_categories.deleted_at = 0 AND track = 1))")
	abstract suspend fun gc()

	@Upsert
	abstract suspend fun upsert(entity: TrackEntity)

	@Transaction
	@RawQuery(observedEntities = [TrackEntity::class])
	protected abstract fun observeMediaImpl(query: SupportSQLiteQuery): Flow<List<MediaWithTrack>>

	override fun getCondition(option: ListFilterOption): String? = when (option) {
		ListFilterOption.Macro.FAVORITE -> "EXISTS(SELECT * FROM favourites WHERE favourites.manga_id = tracks.manga_id)"
		is ListFilterOption.Favorite -> "EXISTS(SELECT * FROM favourites WHERE favourites.manga_id = tracks.manga_id AND favourites.category_id = ${option.category.id})"
		is ListFilterOption.Tag -> "EXISTS(SELECT * FROM manga_tags WHERE manga_tags.manga_id = tracks.manga_id AND tag_id = ${option.tagId})"
		ListFilterOption.Macro.NSFW -> "(SELECT nsfw FROM manga WHERE manga.manga_id = tracks.manga_id) = 1"
		else -> null
	}
}
