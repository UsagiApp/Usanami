package org.draken.usanami.backups.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.scrobbling.common.data.ScrobblingEntity

@Serializable
class ScrobblingBackup(
	@SerialName("scrobbler") val scrobbler: Int,
	@SerialName("id") val id: Int,
	@SerialName("manga_id") val mediaId: Long,
	@SerialName("target_id") val targetId: Long,
	@SerialName("status") val status: String?,
	@SerialName("chapter") val chapter: Int,
	@SerialName("comment") val comment: String?,
	@SerialName("rating") val rating: Float,
) {

	constructor(entity: ScrobblingEntity) : this(
		scrobbler = entity.scrobbler,
		id = entity.id,
		mediaId = entity.mediaId,
		targetId = entity.targetId,
		status = entity.status,
		chapter = entity.chapter,
		comment = entity.comment,
		rating = entity.rating,
	)

	fun toEntity() = ScrobblingEntity(
		scrobbler = scrobbler,
		id = id,
		mediaId = mediaId,
		targetId = targetId,
		status = status,
		chapter = chapter,
		comment = comment,
		rating = rating,
	)
}
