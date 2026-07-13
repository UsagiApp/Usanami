package org.draken.usanami.favourites.ui.categories.adapter

import org.draken.usanami.core.ui.ReorderableListAdapter
import org.draken.usanami.favourites.ui.categories.FavouriteCategoriesListListener
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.ListStateHolderListener
import org.draken.usanami.list.ui.adapter.emptyStateListAD
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel

class CategoriesAdapter(
	onItemClickListener: FavouriteCategoriesListListener,
	listListener: ListStateHolderListener,
) : ReorderableListAdapter<ListModel>() {

	init {
		addDelegate(ListItemType.CATEGORY_LARGE, categoryAD(onItemClickListener))
		addDelegate(ListItemType.NAV_ITEM, allCategoriesAD(onItemClickListener))
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(listListener))
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
	}
}
