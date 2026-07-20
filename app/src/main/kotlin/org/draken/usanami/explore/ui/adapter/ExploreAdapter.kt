package org.draken.usanami.explore.ui.adapter

import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.explore.ui.model.MediaSourceItem
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.emptyHintAD
import org.draken.usanami.list.ui.adapter.listHeaderAD
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel
import tsuki.model.Media

class ExploreAdapter(
	listener: ExploreListEventListener,
	clickListener: OnListItemClickListener<MediaSourceItem>,
	mangaClickListener: OnListItemClickListener<Media>,
) : BaseListAdapter<ListModel>() {

	init {
		addDelegate(ListItemType.EXPLORE_BUTTONS, exploreButtonsAD(listener))
		addDelegate(
			ListItemType.EXPLORE_SUGGESTION,
			exploreRecommendationItemAD(mangaClickListener),
		)
		addDelegate(ListItemType.HEADER, listHeaderAD(listener))
		addDelegate(ListItemType.EXPLORE_SOURCE_LIST, exploreSourceListItemAD(clickListener))
		addDelegate(ListItemType.EXPLORE_SOURCE_GRID, exploreSourceGridItemAD(clickListener))
		addDelegate(ListItemType.HINT_EMPTY, emptyHintAD(listener))
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
	}
}
