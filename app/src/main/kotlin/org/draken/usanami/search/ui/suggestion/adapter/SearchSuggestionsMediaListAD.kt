package org.draken.usanami.search.ui.suggestion.adapter

import androidx.core.view.updatePadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.hannesdorfmann.adapterdelegates4.AsyncListDifferDelegationAdapter
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegate
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.ui.list.decor.SpacingItemDecoration
import org.draken.usanami.core.util.RecyclerViewScrollCallback
import org.draken.usanami.core.util.ext.setTooltipCompat
import org.draken.usanami.databinding.ItemSearchSuggestionMediaGridBinding
import tsuki.model.Media
import org.draken.usanami.search.ui.suggestion.SearchSuggestionListener
import org.draken.usanami.search.ui.suggestion.model.SearchSuggestionItem

fun searchSuggestionMediaListAD(
	listener: SearchSuggestionListener,
) = adapterDelegate<SearchSuggestionItem.MediaList, SearchSuggestionItem>(R.layout.item_search_suggestion_media_list) {
	val adapter = AsyncListDifferDelegationAdapter(
		SuggestionMediaDiffCallback(),
		searchSuggestionMediaGridAD(listener),
	)
	val recyclerView = itemView as RecyclerView
	recyclerView.adapter = adapter
	val spacing = context.resources.getDimensionPixelOffset(R.dimen.search_suggestions_manga_spacing)
	recyclerView.updatePadding(
		left = recyclerView.paddingLeft - spacing,
		right = recyclerView.paddingRight - spacing,
	)
	recyclerView.addItemDecoration(SpacingItemDecoration(spacing, withBottomPadding = true))
	val scrollResetCallback = RecyclerViewScrollCallback(recyclerView, 0, 0)

	bind {
		adapter.setItems(item.items, scrollResetCallback)
	}
}

private fun searchSuggestionMediaGridAD(
	listener: SearchSuggestionListener,
) = adapterDelegateViewBinding<Media, Media, ItemSearchSuggestionMediaGridBinding>(
	{ layoutInflater, parent -> ItemSearchSuggestionMediaGridBinding.inflate(layoutInflater, parent, false) },
) {
	itemView.setOnClickListener {
		listener.onMediaClick(item)
	}

	bind {
		itemView.setTooltipCompat(item.title)
		binding.imageViewCover.setImageAsync(item.coverUrl, item.source)
		binding.textViewTitle.text = item.title
	}
}

private class SuggestionMediaDiffCallback : DiffUtil.ItemCallback<Media>() {

	override fun areItemsTheSame(oldItem: Media, newItem: Media): Boolean {
		return oldItem.id == newItem.id
	}

	override fun areContentsTheSame(oldItem: Media, newItem: Media): Boolean {
		return oldItem.title == newItem.title && oldItem.coverUrl == newItem.coverUrl
	}
}
