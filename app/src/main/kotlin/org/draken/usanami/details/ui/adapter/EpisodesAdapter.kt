package org.draken.usanami.details.ui.adapter

import android.content.Context
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.list.fastscroll.FastScroller
import org.draken.usanami.details.ui.model.EpisodeListItem
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.listHeaderAD
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel

class EpisodesAdapter(
	onItemClickListener: OnListItemClickListener<EpisodeListItem>,
) : BaseListAdapter<ListModel>(), FastScroller.SectionIndexer {

	private var hasVolumes = false

	init {
		addDelegate(ListItemType.HEADER, listHeaderAD(null))
		addDelegate(ListItemType.CHAPTER_LIST, chapterListItemAD(onItemClickListener))
		addDelegate(ListItemType.CHAPTER_GRID, chapterGridItemAD(onItemClickListener))
	}

	override suspend fun emit(value: List<ListModel>?) {
		super.emit(value)
		hasVolumes = value != null && value.any { it is ListHeader }
	}

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return if (hasVolumes) {
			findHeader(position)?.getText(context)
		} else {
			val chapter = (items.getOrNull(position) as? EpisodeListItem)?.chapter ?: return null
			chapter.numberString()
		}
	}
}
