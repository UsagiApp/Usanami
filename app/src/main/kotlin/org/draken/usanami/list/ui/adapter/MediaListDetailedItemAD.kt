package org.draken.usanami.list.ui.adapter

import androidx.core.view.isVisible
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usanami.core.util.ext.textAndVisible
import org.draken.usanami.databinding.ItemMediaListDetailsBinding
import org.draken.usanami.list.ui.ListModelDiffCallback
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaDetailedListModel

fun mangaListDetailedItemAD(
	clickListener: MediaDetailsClickListener,
) = adapterDelegateViewBinding<MediaDetailedListModel, ListModel, ItemMediaListDetailsBinding>(
	{ inflater, parent -> ItemMediaListDetailsBinding.inflate(inflater, parent, false) },
) {

	AdapterDelegateClickListenerAdapter(this, clickListener)
		.attach(itemView)

	bind { payloads ->
		binding.textViewTitle.text = item.title
		binding.textViewAuthor.textAndVisible = item.manga.authors.joinToString(", ")
		binding.progressView.setProgress(
			value = item.progress,
			animate = ListModelDiffCallback.PAYLOAD_PROGRESS_CHANGED in payloads,
		)
		with(binding.iconsView) {
			clearIcons()
			if (item.isSaved) addIcon(R.drawable.ic_storage)
			if (item.isFavorite) addIcon(R.drawable.ic_heart_outline)
			isVisible = iconsCount > 0
		}
		binding.imageViewCover.setImageAsync(item.coverUrl, item.manga)
		binding.textViewTags.text = item.tags.joinToString(separator = ", ") { it.title ?: "" }
		binding.badge.number = item.counter
		binding.badge.isVisible = item.counter > 0
	}
}
