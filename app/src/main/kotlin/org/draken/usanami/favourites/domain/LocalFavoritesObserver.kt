package org.draken.usanami.favourites.domain

import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import org.draken.usanami.core.db.MangaDatabase
import org.draken.usanami.core.db.entity.toManga
import org.draken.usanami.core.db.entity.toMangaTags
import org.draken.usanami.favourites.data.FavouriteManga
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.ListSortOrder
import org.draken.usanami.local.data.index.LocalMangaIndex
import org.draken.usanami.local.domain.LocalObserveMapper
import tsuki.model.Manga
import javax.inject.Inject

@Reusable
class LocalFavoritesObserver @Inject constructor(
	localMangaIndex: LocalMangaIndex,
	private val db: MangaDatabase,
) : LocalObserveMapper<FavouriteManga, Manga>(localMangaIndex) {

	fun observeAll(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Manga>> = db.getFavouritesDao().observeAll(order, filterOptions, limit).mapToLocal()

	fun observeAll(
		categoryId: Long,
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Manga>> = db.getFavouritesDao().observeAll(categoryId, order, filterOptions, limit).mapToLocal()

	override fun toManga(e: FavouriteManga) = e.manga.toManga(e.tags.toMangaTags(), null)

	override fun toResult(e: FavouriteManga, manga: Manga) = manga
}
