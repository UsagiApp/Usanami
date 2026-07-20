package org.draken.usanami.scrobbling.common.ui.selector.adapter

import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.util.ext.textAndVisible
import org.draken.usanami.databinding.ItemMediaListBinding
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerMedia

fun scrobblingMediaAD(
	clickListener: OnListItemClickListener<ScrobblerMedia>,
) = adapterDelegateViewBinding<ScrobblerMedia, ListModel, ItemMediaListBinding>(
	{ inflater, parent -> ItemMediaListBinding.inflate(inflater, parent, false) },
) {
	itemView.setOnClickListener {
		clickListener.onItemClick(item, it)
	}

	bind {
		binding.textViewTitle.text = item.name
		val endIcon = if (item.isBestMatch) R.drawable.ic_star_small else 0
		binding.textViewTitle.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, endIcon, 0)
		binding.textViewSubtitle.textAndVisible = item.altName
		binding.imageViewCover.setImageAsync(item.cover, null)
	}
}
