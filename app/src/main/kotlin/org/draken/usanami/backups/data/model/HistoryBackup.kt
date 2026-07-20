package org.draken.usanami.backups.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.core.db.entity.MediaWithTags
import org.draken.usanami.history.data.HistoryEntity
import org.draken.usanami.history.data.HistoryWithMedia
import org.draken.usanami.list.domain.ReadingProgress.Companion.PROGRESS_NONE

@Serializable
class HistoryBackup(
	@SerialName("manga_id") val mediaId: Long,
	@SerialName("created_at") val createdAt: Long,
	@SerialName("updated_at") val updatedAt: Long,
	@SerialName("chapter_id") val episodeId: Long,
	@SerialName("page") val page: Int,
	@SerialName("scroll") val scroll: Float,
	@SerialName("percent") val percent: Float = PROGRESS_NONE,
	@SerialName("episodes") val episodesCount: Int = 0,
	@SerialName("manga") val manga: MediaBackup,
) {

	constructor(entity: HistoryWithMedia) : this(
		mediaId = entity.manga.id,
		createdAt = entity.history.createdAt,
		updatedAt = entity.history.updatedAt,
		episodeId = entity.history.episodeId,
		page = entity.history.page,
		scroll = entity.history.scroll,
		percent = entity.history.percent,
		episodesCount = entity.history.episodesCount,
		manga = MediaBackup(MediaWithTags(entity.manga, entity.tags)),
	)

	fun toEntity() = HistoryEntity(
		mediaId = mediaId,
		createdAt = createdAt,
		updatedAt = updatedAt,
		episodeId = episodeId,
		page = page,
		scroll = scroll,
		percent = percent,
		deletedAt = 0L,
		episodesCount = episodesCount,
	)
}
