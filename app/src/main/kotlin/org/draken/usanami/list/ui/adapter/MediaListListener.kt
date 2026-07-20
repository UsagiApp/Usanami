package org.draken.usanami.list.ui.adapter

import android.view.View
import org.draken.usanami.core.ui.widgets.TipView

interface MediaListListener : MediaDetailsClickListener, ListStateHolderListener, ListHeaderClickListener,
	TipView.OnButtonClickListener, QuickFilterClickListener {

	fun onFilterClick(view: View?)
}
