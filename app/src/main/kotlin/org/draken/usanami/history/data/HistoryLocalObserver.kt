package org.draken.usanami.history.data

import dagger.Reusable
import org.draken.usanami.core.db.MangaDatabase
import org.draken.usanami.core.db.entity.toManga
import org.draken.usanami.core.db.entity.toMangaTags
import org.draken.usanami.history.domain.model.MangaWithHistory
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.ListSortOrder
import org.draken.usanami.local.data.index.LocalMangaIndex
import org.draken.usanami.local.domain.LocalObserveMapper
import tsuki.model.Manga
import javax.inject.Inject

@Reusable
class HistoryLocalObserver @Inject constructor(
	localMangaIndex: LocalMangaIndex,
	private val db: MangaDatabase,
) : LocalObserveMapper<HistoryWithManga, MangaWithHistory>(localMangaIndex) {

	fun observeAll(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	) = db.getHistoryDao().observeAll(order, filterOptions, limit).mapToLocal()

	override fun toManga(e: HistoryWithManga) = e.manga.toManga(e.tags.toMangaTags(), null)

	override fun toResult(e: HistoryWithManga, manga: Manga) = MangaWithHistory(
		manga = manga,
		history = e.history.toMangaHistory(),
	)
}
