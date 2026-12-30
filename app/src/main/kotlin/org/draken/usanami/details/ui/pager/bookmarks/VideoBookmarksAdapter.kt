package org.draken.usanami.details.ui.pager.bookmarks

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.draken.usanami.databinding.ItemVideoBookmarkBinding
import org.draken.usanami.player.ui.PlayerFormat

/** Lists player (video) bookmarks with captured frame, episode, title and timestamp. */
class VideoBookmarksAdapter(
	private val onClick: (VideoBookmarkRow) -> Unit,
	private val onDelete: (VideoBookmarkRow) -> Unit,
) : RecyclerView.Adapter<VideoBookmarksAdapter.Holder>() {

	private val items = mutableListOf<VideoBookmarkRow>()

	fun submit(list: List<VideoBookmarkRow>) {
		items.clear()
		items.addAll(list)
		notifyDataSetChanged()
	}

	override fun getItemCount(): Int = items.size

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
		val binding = ItemVideoBookmarkBinding.inflate(
			LayoutInflater.from(parent.context),
			parent,
			false,
		)
		return Holder(binding)
	}

	override fun onBindViewHolder(holder: Holder, position: Int) {
		holder.bind(items[position])
	}

	inner class Holder(
		private val binding: ItemVideoBookmarkBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		fun bind(row: VideoBookmarkRow) {
			binding.tvVideoBookmarkEpisode.text = row.episodeTitle
			binding.tvVideoBookmarkTitle.text = row.bookmark.title
			binding.tvVideoBookmarkTime.text = PlayerFormat.formatTime(row.bookmark.positionMs)
			binding.ivVideoBookmarkThumb.setImageBitmap(null)
			row.bookmark.imagePath?.let { path ->
				val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
				if (bitmap != null) {
					binding.ivVideoBookmarkThumb.setImageBitmap(bitmap)
				}
			}
			binding.root.setOnClickListener { onClick(row) }
			binding.btnVideoBookmarkDelete.setOnClickListener { onDelete(row) }
		}
	}
}
