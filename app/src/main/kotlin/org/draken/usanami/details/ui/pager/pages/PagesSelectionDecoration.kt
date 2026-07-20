package org.draken.usanami.details.ui.pager.pages

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.draken.usanami.core.util.ext.getItem
import org.draken.usanami.list.ui.MediaSelectionDecoration

class PagesSelectionDecoration(context: Context) : MediaSelectionDecoration(context) {

	override fun getItemId(parent: RecyclerView, child: View): Long {
		val holder = parent.getChildViewHolder(child) ?: return RecyclerView.NO_ID
		val item = holder.getItem(PageThumbnail::class.java) ?: return RecyclerView.NO_ID
		return item.page.id
	}
}
