package org.draken.usanami.favourites.ui.categories.select.adapter

import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.favourites.ui.categories.select.model.MediaCategoryItem
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.emptyStateListAD
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel

class MediaCategoriesAdapter(
	clickListener: OnListItemClickListener<MediaCategoryItem>,
) : BaseListAdapter<ListModel>() {

	init {
		addDelegate(ListItemType.NAV_ITEM, mangaCategoryAD(clickListener))
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(null))
	}
}
