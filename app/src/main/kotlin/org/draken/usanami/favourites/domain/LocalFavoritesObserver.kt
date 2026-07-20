package org.draken.usanami.favourites.domain

import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.favourites.data.FavouriteMedia
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.ListSortOrder
import org.draken.usanami.local.data.index.LocalMediaIndex
import org.draken.usanami.local.domain.LocalObserveMapper
import tsuki.model.Media
import javax.inject.Inject

@Reusable
class LocalFavoritesObserver @Inject constructor(
	localMediaIndex: LocalMediaIndex,
	private val db: MediaDatabase,
) : LocalObserveMapper<FavouriteMedia, Media>(localMediaIndex) {

	fun observeAll(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Media>> = db.getFavouritesDao().observeAll(order, filterOptions, limit).mapToLocal()

	fun observeAll(
		categoryId: Long,
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Media>> = db.getFavouritesDao().observeAll(categoryId, order, filterOptions, limit).mapToLocal()

	override fun toMedia(e: FavouriteMedia) = e.manga.toMedia(e.tags.toMediaTags(), null)

	override fun toResult(e: FavouriteMedia, manga: Media) = manga
}
