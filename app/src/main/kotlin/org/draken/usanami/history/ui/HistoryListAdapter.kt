package org.draken.usanami.history.ui

import android.content.Context
import org.draken.usanami.core.ui.list.fastscroll.FastScroller
import org.draken.usanami.list.ui.adapter.MediaListAdapter
import org.draken.usanami.list.ui.adapter.MediaListListener
import org.draken.usanami.list.ui.size.ItemSizeResolver

class HistoryListAdapter(
	listener: MediaListListener,
	sizeResolver: ItemSizeResolver,
) : MediaListAdapter(listener, sizeResolver), FastScroller.SectionIndexer {

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return findHeader(position)?.getText(context)
	}
}
