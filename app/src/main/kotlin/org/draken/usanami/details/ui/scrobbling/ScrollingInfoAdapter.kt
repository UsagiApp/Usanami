package org.draken.usanami.details.ui.scrobbling

import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.list.ui.model.ListModel

class ScrollingInfoAdapter(
	router: AppRouter,
) : BaseListAdapter<ListModel>() {

	init {
		delegatesManager.addDelegate(scrobblingInfoAD(router))
	}
}
