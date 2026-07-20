package org.draken.usanami.download.ui.list.episodes

import androidx.core.content.ContextCompat
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.R
import org.draken.usanami.core.util.ext.drawableEnd
import org.draken.usanami.databinding.ItemEpisodeDownloadBinding

fun downloadEpisodeAD() = adapterDelegateViewBinding<DownloadEpisode, DownloadEpisode, ItemEpisodeDownloadBinding>(
	{ layoutInflater, parent -> ItemEpisodeDownloadBinding.inflate(layoutInflater, parent, false) },
) {

	val iconDone = ContextCompat.getDrawable(context, R.drawable.ic_check)

	bind {
		binding.textViewNumber.text = item.number
		binding.textViewTitle.text = item.name
		binding.textViewTitle.drawableEnd = if (item.isDownloaded) iconDone else null
	}
}
