package org.draken.usanami.favourites.ui.categories.select.adapter

import androidx.core.text.buildSpannedString
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.model.appendIcon
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.databinding.ItemCategoryCheckableBinding
import org.draken.usanami.favourites.ui.categories.select.model.MediaCategoryItem
import org.draken.usanami.list.ui.ListModelDiffCallback
import org.draken.usanami.list.ui.model.ListModel

fun mangaCategoryAD(
	clickListener: OnListItemClickListener<MediaCategoryItem>,
) = adapterDelegateViewBinding<MediaCategoryItem, ListModel, ItemCategoryCheckableBinding>(
	{ inflater, parent -> ItemCategoryCheckableBinding.inflate(inflater, parent, false) },
) {

	itemView.setOnClickListener {
		clickListener.onItemClick(item, itemView)
	}

	bind { payloads ->
		binding.checkBox.checkedState = item.checkedState
		if (ListModelDiffCallback.PAYLOAD_CHECKED_CHANGED !in payloads) {
			binding.checkBox.text = buildSpannedString {
				append(item.category.title)
				if (item.isTrackerEnabled && item.category.isTrackingEnabled) {
					append(' ')
					appendIcon(binding.checkBox, R.drawable.ic_notification)
				}
				if (!item.category.isVisibleInLibrary) {
					append(' ')
					appendIcon(binding.checkBox, R.drawable.ic_eye_off)
				}
			}
			binding.checkBox.jumpDrawablesToCurrentState()
		}
	}
}
