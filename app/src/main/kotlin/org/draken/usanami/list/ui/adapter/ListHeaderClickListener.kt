package org.draken.usanami.list.ui.adapter

import android.view.View
import org.draken.usanami.list.ui.model.ListHeader

interface ListHeaderClickListener {

	fun onListHeaderClick(item: ListHeader, view: View)
}
