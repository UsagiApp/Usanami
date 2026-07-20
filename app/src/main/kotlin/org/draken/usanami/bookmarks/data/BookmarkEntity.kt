package org.draken.usanami.bookmarks.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import org.draken.usanami.core.db.entity.MediaEntity

@Entity(
	tableName = "bookmarks",
	primaryKeys = ["manga_id", "page_id"],
	foreignKeys = [
		ForeignKey(
			entity = MediaEntity::class,
			parentColumns = ["manga_id"],
			childColumns = ["manga_id"],
			onDelete = ForeignKey.CASCADE
		),
	]
)
data class BookmarkEntity(
	@ColumnInfo(name = "manga_id", index = true) val mediaId: Long,
	@ColumnInfo(name = "page_id", index = true) val pageId: Long,
	@ColumnInfo(name = "chapter_id") val episodeId: Long,
	@ColumnInfo(name = "page") val page: Int,
	@ColumnInfo(name = "scroll") val scroll: Int,
	@ColumnInfo(name = "image") val imageUrl: String,
	@ColumnInfo(name = "created_at") val createdAt: Long,
	@ColumnInfo(name = "percent") val percent: Float,
)