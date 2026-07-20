package org.draken.usanami.scrobbling.common.ui.config.adapter

import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.databinding.ItemScrobblingMediaBinding
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingInfo

fun scrobblingMediaAD(
	clickListener: OnListItemClickListener<ScrobblingInfo>,
) = adapterDelegateViewBinding<ScrobblingInfo, ListModel, ItemScrobblingMediaBinding>(
	{ layoutInflater, parent -> ItemScrobblingMediaBinding.inflate(layoutInflater, parent, false) },
) {

	AdapterDelegateClickListenerAdapter(this, clickListener).attach(itemView)

	bind {
		binding.imageViewCover.setImageAsync(item.coverUrl, null)
		binding.textViewTitle.text = item.title
		binding.ratingBar.rating = item.rating * binding.ratingBar.numStars
	}
}
