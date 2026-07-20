package org.draken.usanami.search.ui.multi.adapter

import android.content.Context
import androidx.recyclerview.widget.RecyclerView.RecycledViewPool
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.list.fastscroll.FastScroller
import org.draken.usanami.list.ui.MediaSelectionDecoration
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.MediaListListener
import org.draken.usanami.list.ui.adapter.buttonFooterAD
import org.draken.usanami.list.ui.adapter.emptyStateListAD
import org.draken.usanami.list.ui.adapter.errorStateListAD
import org.draken.usanami.list.ui.adapter.loadingFooterAD
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.size.ItemSizeResolver
import org.draken.usanami.search.ui.multi.SearchResultsListModel

class SearchAdapter(
	listener: MediaListListener,
	itemClickListener: OnListItemClickListener<SearchResultsListModel>,
	sizeResolver: ItemSizeResolver,
	selectionDecoration: MediaSelectionDecoration,
) : BaseListAdapter<ListModel>(), FastScroller.SectionIndexer {

	init {
		val pool = RecycledViewPool()
		addDelegate(
			ListItemType.MANGA_NESTED_GROUP,
			searchResultsAD(
				sharedPool = pool,
				sizeResolver = sizeResolver,
				selectionDecoration = selectionDecoration,
				listener = listener,
				itemClickListener = itemClickListener,
			),
		)
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
		addDelegate(ListItemType.FOOTER_LOADING, loadingFooterAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(listener))
		addDelegate(ListItemType.STATE_ERROR, errorStateListAD(listener))
		addDelegate(ListItemType.FOOTER_BUTTON, buttonFooterAD(listener))
	}

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return (items.getOrNull(position) as? SearchResultsListModel)?.getTitle(context)
	}
}
