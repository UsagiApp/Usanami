package org.draken.usanami.backups.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.core.db.entity.MediaWithTags
import org.draken.usanami.favourites.data.FavouriteEntity
import org.draken.usanami.favourites.data.FavouriteMedia

@Serializable
class FavouriteBackup(
	@SerialName("manga_id") val mediaId: Long,
	@SerialName("category_id") val categoryId: Long,
	@SerialName("sort_key") val sortKey: Int = 0,
	@SerialName("pinned") val isPinned: Boolean = false,
	@SerialName("created_at") val createdAt: Long,
	@SerialName("manga") val manga: MediaBackup,
) {

	constructor(entity: FavouriteMedia) : this(
		mediaId = entity.manga.id,
		categoryId = entity.favourite.categoryId,
		sortKey = entity.favourite.sortKey,
		isPinned = entity.favourite.isPinned,
		createdAt = entity.favourite.createdAt,
		manga = MediaBackup(MediaWithTags(entity.manga, entity.tags)),
	)

	fun toEntity() = FavouriteEntity(
		mediaId = mediaId,
		categoryId = categoryId,
		sortKey = sortKey,
		isPinned = isPinned,
		createdAt = createdAt,
		deletedAt = 0L,
	)
}
