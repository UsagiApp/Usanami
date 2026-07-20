package org.draken.usanami.stats.ui

import android.content.res.ColorStateList
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.util.UsagiColors
import org.draken.usanami.databinding.ItemStatsBinding
import tsuki.model.Media
import org.draken.usanami.stats.domain.StatsRecord

fun statsAD(
	listener: OnListItemClickListener<Media>,
) = adapterDelegateViewBinding<StatsRecord, StatsRecord, ItemStatsBinding>(
	{ layoutInflater, parent -> ItemStatsBinding.inflate(layoutInflater, parent, false) },
) {

	binding.root.setOnClickListener { v ->
		listener.onItemClick(item.manga ?: return@setOnClickListener, v)
	}

	bind {
		binding.textViewTitle.text = item.manga?.title ?: getString(R.string.other_manga)
		binding.textViewSummary.text = item.time.format(context.resources)
		binding.imageViewBadge.imageTintList = ColorStateList.valueOf(UsagiColors.ofMedia(context, item.manga))
		binding.root.isClickable = item.manga != null
	}
}
