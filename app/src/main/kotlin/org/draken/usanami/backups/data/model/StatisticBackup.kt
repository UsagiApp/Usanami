package org.draken.usanami.backups.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.stats.data.StatsEntity

@Serializable
class StatisticBackup(
	@SerialName("manga_id") val mediaId: Long,
	@SerialName("started_at") val startedAt: Long,
	@SerialName("duration") val duration: Long,
	@SerialName("pages") val pages: Int,
) {

	constructor(entity: StatsEntity) : this(
		mediaId = entity.mediaId,
		startedAt = entity.startedAt,
		duration = entity.duration,
		pages = entity.pages,
	)

	fun toEntity() = StatsEntity(
		mediaId = mediaId,
		startedAt = startedAt,
		duration = duration,
		pages = pages,
	)
}
