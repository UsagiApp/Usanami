package org.draken.usanami.history.data

import dagger.Reusable
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.history.domain.model.MediaWithHistory
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.ListSortOrder
import org.draken.usanami.local.data.index.LocalMediaIndex
import org.draken.usanami.local.domain.LocalObserveMapper
import tsuki.model.Media
import javax.inject.Inject

@Reusable
class HistoryLocalObserver @Inject constructor(
	localMediaIndex: LocalMediaIndex,
	private val db: MediaDatabase,
) : LocalObserveMapper<HistoryWithMedia, MediaWithHistory>(localMediaIndex) {

	fun observeAll(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	) = db.getHistoryDao().observeAll(order, filterOptions, limit).mapToLocal()

	override fun toMedia(e: HistoryWithMedia) = e.manga.toMedia(e.tags.toMediaTags(), null)

	override fun toResult(e: HistoryWithMedia, manga: Media) = MediaWithHistory(
		manga = manga,
		history = e.history.toMediaHistory(),
	)
}
