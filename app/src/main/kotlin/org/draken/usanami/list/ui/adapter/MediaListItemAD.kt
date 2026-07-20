package org.draken.usanami.list.ui.adapter

import androidx.core.view.isVisible
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.util.ext.setTooltipCompat
import org.draken.usanami.core.util.ext.textAndVisible
import org.draken.usanami.databinding.ItemMediaListBinding
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaCompactListModel
import org.draken.usanami.list.ui.model.MediaListModel

fun mangaListItemAD(
	clickListener: OnListItemClickListener<MediaListModel>,
) = adapterDelegateViewBinding<MediaCompactListModel, ListModel, ItemMediaListBinding>(
	{ inflater, parent -> ItemMediaListBinding.inflate(inflater, parent, false) },
) {

	AdapterDelegateClickListenerAdapter(this, clickListener).attach(itemView)

	bind {
		itemView.setTooltipCompat(item.getSummary(context))
		binding.textViewTitle.text = item.title
		binding.textViewSubtitle.textAndVisible = item.subtitle
		binding.imageViewCover.setImageAsync(item.coverUrl, item.manga)
		binding.badge.number = item.counter
		binding.badge.isVisible = item.counter > 0
	}
}
