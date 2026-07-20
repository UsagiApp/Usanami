package org.draken.usanami.scrobbling.common.ui.config.adapter

import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.emptyStateListAD
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingInfo

class ScrobblingMediaAdapter(
	clickListener: OnListItemClickListener<ScrobblingInfo>,
) : BaseListAdapter<ListModel>() {

	init {
		addDelegate(ListItemType.HEADER, scrobblingHeaderAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(null))
		addDelegate(ListItemType.MANGA_SCROBBLING, scrobblingMediaAD(clickListener))
	}
}
