package org.draken.usanami.sync.data.model

import android.database.Cursor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.core.util.ext.buildContentValues

@Serializable
data class HistorySyncDto(
	@SerialName("manga_id") val mediaId: Long,
	@SerialName("created_at") val createdAt: Long,
	@SerialName("updated_at") val updatedAt: Long,
	@SerialName("chapter_id") val episodeId: Long,
	@SerialName("page") val page: Int,
	@SerialName("scroll") val scroll: Float,
	@SerialName("percent") val percent: Float,
	@SerialName("deleted_at") val deletedAt: Long,
	@SerialName("episodes") val episodesCount: Int,
	@SerialName("manga") val manga: MediaSyncDto,
) {

	constructor(cursor: Cursor, manga: MediaSyncDto) : this(
		mediaId = cursor.getLong(cursor.getColumnIndexOrThrow("manga_id")),
		createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
		updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
		episodeId = cursor.getLong(cursor.getColumnIndexOrThrow("chapter_id")),
		page = cursor.getInt(cursor.getColumnIndexOrThrow("page")),
		scroll = cursor.getFloat(cursor.getColumnIndexOrThrow("scroll")),
		percent = cursor.getFloat(cursor.getColumnIndexOrThrow("percent")),
		deletedAt = cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at")),
		episodesCount = cursor.getInt(cursor.getColumnIndexOrThrow("episodes")),
		manga = manga,
	)

	fun toContentValues() = buildContentValues(9) {
		put("manga_id", mediaId)
		put("created_at", createdAt)
		put("updated_at", updatedAt)
		put("chapter_id", episodeId)
		put("page", page)
		put("scroll", scroll)
		put("percent", percent)
		put("deleted_at", deletedAt)
		put("episodes", episodesCount)
	}
}
