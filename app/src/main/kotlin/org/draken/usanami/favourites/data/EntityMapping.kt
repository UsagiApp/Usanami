package org.draken.usanami.favourites.data

import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.core.model.FavouriteCategory
import org.draken.usanami.list.domain.ListSortOrder
import java.time.Instant

fun FavouriteCategoryEntity.toFavouriteCategory(id: Long = categoryId.toLong()) = FavouriteCategory(
	id = id,
	title = title,
	sortKey = sortKey,
	order = ListSortOrder(order, ListSortOrder.NEWEST),
	createdAt = Instant.ofEpochMilli(createdAt),
	isTrackingEnabled = track,
	isVisibleInLibrary = isVisibleInLibrary,
)

fun FavouriteMedia.toMedia() = manga.toMedia(tags.toMediaTags(), null)

fun Collection<FavouriteMedia>.toMediaList() = map { it.toMedia() }
