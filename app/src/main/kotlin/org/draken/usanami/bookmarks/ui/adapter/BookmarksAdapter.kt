package org.draken.usanami.bookmarks.ui.adapter

import android.content.Context
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.list.fastscroll.FastScroller
import org.draken.usanami.list.ui.adapter.ListHeaderClickListener
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.emptyStateListAD
import org.draken.usanami.list.ui.adapter.errorStateListAD
import org.draken.usanami.list.ui.adapter.listHeaderAD
import org.draken.usanami.list.ui.adapter.loadingFooterAD
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel

class BookmarksAdapter(
	clickListener: OnListItemClickListener<Bookmark>,
	headerClickListener: ListHeaderClickListener?,
	onVideoBookmarkClick: ((VideoBookmarkListItem) -> Unit)? = null,
	onVideoBookmarkDelete: ((VideoBookmarkListItem) -> Unit)? = null,
) : BaseListAdapter<ListModel>(), FastScroller.SectionIndexer {

	init {
		addDelegate(ListItemType.PAGE_THUMB, bookmarkLargeAD(clickListener))
		addDelegate(ListItemType.HEADER, listHeaderAD(headerClickListener))
		if (onVideoBookmarkClick != null && onVideoBookmarkDelete != null) {
			addDelegate(
				ListItemType.VIDEO_BOOKMARK,
				videoBookmarkAD(onVideoBookmarkClick, onVideoBookmarkDelete),
			)
		}
		addDelegate(ListItemType.STATE_ERROR, errorStateListAD(null))
		addDelegate(ListItemType.FOOTER_LOADING, loadingFooterAD())
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(null))
	}

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return findHeader(position)?.getText(context)
	}
}
