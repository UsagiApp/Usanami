package org.draken.usanami.list.ui.adapter

import androidx.core.view.isVisible
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.util.ext.setTooltipCompat
import org.draken.usanami.databinding.ItemMediaGridBinding
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_PROGRESS_CHANGED
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaGridModel
import org.draken.usanami.list.ui.model.MediaListModel
import org.draken.usanami.list.ui.size.ItemSizeResolver

fun mangaGridItemAD(
	sizeResolver: ItemSizeResolver,
	clickListener: OnListItemClickListener<MediaListModel>,
) = adapterDelegateViewBinding<MediaGridModel, ListModel, ItemMediaGridBinding>(
	{ inflater, parent -> ItemMediaGridBinding.inflate(inflater, parent, false) },
) {

	AdapterDelegateClickListenerAdapter(this, clickListener).attach(itemView)
	sizeResolver.attachToView(itemView, binding.textViewTitle, binding.progressView)

	bind { payloads ->
		itemView.setTooltipCompat(item.getSummary(context))
		binding.textViewTitle.text = item.title
		binding.textViewTitle.isVisible = !item.isTitleHidden
		binding.progressView.setProgress(item.progress, PAYLOAD_PROGRESS_CHANGED in payloads)
		with(binding.iconsView) {
			clearIcons()
			if (item.isSaved) addIcon(R.drawable.ic_storage)
			if (item.isFavorite) addIcon(R.drawable.ic_heart_outline)
			isVisible = iconsCount > 0
		}
		binding.imageViewCover.setImageAsync(item.coverUrl, item.manga)
		binding.badge.number = item.counter
		binding.badge.isVisible = item.counter > 0
	}
}
