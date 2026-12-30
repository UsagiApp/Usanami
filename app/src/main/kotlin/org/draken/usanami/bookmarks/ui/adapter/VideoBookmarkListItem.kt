package org.draken.usanami.bookmarks.ui.adapter

import android.graphics.BitmapFactory
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.databinding.ItemVideoBookmarkBinding
import org.draken.usanami.details.ui.pager.bookmarks.VideoBookmarkRow
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.player.ui.PlayerFormat
import tsuki.model.Media

/** A player (video) bookmark shown on the global bookmarks screen, tagged with its media. */
data class VideoBookmarkListItem(
	val media: Media,
	val row: VideoBookmarkRow,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean =
		other is VideoBookmarkListItem &&
			other.media.id == media.id &&
			other.row.episodePart == row.episodePart &&
			other.row.bookmark.id == row.bookmark.id
}

fun videoBookmarkAD(
	onClick: (VideoBookmarkListItem) -> Unit,
	onDelete: (VideoBookmarkListItem) -> Unit,
) = adapterDelegateViewBinding<VideoBookmarkListItem, ListModel, ItemVideoBookmarkBinding>(
	{ inflater, parent -> ItemVideoBookmarkBinding.inflate(inflater, parent, false) },
) {
	bind {
		binding.tvVideoBookmarkEpisode.text = item.row.episodeTitle
		binding.tvVideoBookmarkTitle.text = item.row.bookmark.title
		binding.tvVideoBookmarkTime.text = PlayerFormat.formatTime(item.row.bookmark.positionMs)
		binding.ivVideoBookmarkThumb.setImageBitmap(null)
		item.row.bookmark.imagePath?.let { path ->
			val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
			if (bitmap != null) {
				binding.ivVideoBookmarkThumb.setImageBitmap(bitmap)
			}
		}
		binding.root.setOnClickListener { onClick(item) }
		binding.btnVideoBookmarkDelete.setOnClickListener { onDelete(item) }
	}
}
