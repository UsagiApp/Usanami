package org.draken.usanami.player.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.draken.usanami.R
import org.draken.usanami.core.util.ext.getThemeColor
import org.draken.usanami.databinding.ItemPlayerEpisodeBinding
import org.draken.usanami.databinding.ItemPlayerEpisodeGridBinding
import org.draken.usanami.image.ui.CoverImageView
import tsuki.model.MediaSource
import androidx.appcompat.R as appcompatR
import com.google.android.material.R as materialR

enum class EpisodeFilter(val value: Int) {
	ALL(0),
	DOWNLOADED(1),
	UNWATCHED(2);

	companion object {
		fun fromValue(value: Int): EpisodeFilter = values().firstOrNull { it.value == value } ?: ALL
	}
}

data class EpisodeDisplayItem(
	val episode: PlayerEpisode,
	val isCurrent: Boolean,
	val isWatched: Boolean,
	val isDownloaded: Boolean,
	val progress: Int = 0,
)

class PlayerEpisodesAdapter(
	private val onClick: (PlayerEpisode) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

	var items: List<EpisodeDisplayItem> = emptyList()
	var grid: Boolean = false
	var currentProgress: Int = 0

	fun submit(newItems: List<EpisodeDisplayItem>, isGrid: Boolean) {
		val previous = items
		val gridChanged = grid != isGrid
		if (!gridChanged && previous == newItems) return
		items = newItems
		grid = isGrid
		if (gridChanged || previous.size != newItems.size) {
			@Suppress("NotifyDataSetChanged")
			notifyDataSetChanged()
			return
		}
		for (i in newItems.indices) {
			if (previous[i] != newItems[i]) notifyItemChanged(i)
		}
	}

	fun append(newItems: List<EpisodeDisplayItem>) {
		if (newItems.isEmpty()) return
		val start = items.size
		items = items + newItems
		notifyItemRangeInserted(start, newItems.size)
	}

	fun setProgress(progress: Int) {
		val coerced = progress.coerceIn(0, 100)
		if (currentProgress == coerced) return
		currentProgress = coerced
		val pos = items.indexOfFirst { it.isCurrent }
		if (pos >= 0) notifyItemChanged(pos)
	}

	override fun getItemCount(): Int = items.size

	override fun getItemViewType(position: Int): Int = if (grid) TYPE_GRID else TYPE_LIST

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
		val inflater = LayoutInflater.from(parent.context)
		return if (viewType == TYPE_GRID) {
			GridHolder(ItemPlayerEpisodeGridBinding.inflate(inflater, parent, false))
		} else {
			ListHolder(ItemPlayerEpisodeBinding.inflate(inflater, parent, false))
		}
	}

	override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
		val item = items[position]
		when (holder) {
			is ListHolder -> holder.bind(item, position)
			is GridHolder -> holder.bind(item, position)
		}
	}

	private fun rawNumber(item: EpisodeDisplayItem, position: Int): String =
		item.episode.numberLabel() ?: (position + 1).toString()

	private fun statusIcon(item: EpisodeDisplayItem): Int = when {
		item.isCurrent -> R.drawable.ic_p_equalizer
		item.isWatched -> R.drawable.ic_p_check
		item.isDownloaded -> R.drawable.ic_p_downloaded
		else -> R.drawable.ic_p_play
	}

	private fun statusIconColor(item: EpisodeDisplayItem, context: Context): Int = when {
		item.isCurrent || item.isWatched || item.isDownloaded -> context.getThemeColor(appcompatR.attr.colorPrimary)
		else -> context.getThemeColor(materialR.attr.colorOnSurfaceVariant)
	}

	private fun CoverImageView.loadArtwork(url: String?, source: MediaSource?) {
		if (url.isNullOrBlank()) {
			disposeImage()
			return
		}
		if (source != null) setImageAsync(url, source) else setImageAsync(url)
	}

	inner class ListHolder(
		private val binding: ItemPlayerEpisodeBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		fun bind(item: EpisodeDisplayItem, position: Int) {
			val context = binding.root.context
			val episode = item.episode
			val raw = rawNumber(item, position)
			val number = PlayerFormat.padEpisodeNumber(raw)
			val cleanTitle = PlayerFormat.cleanEpisodeTitle(episode.title, raw)
			val artwork = episode.artworkUrl?.takeIf { it.isNotBlank() }

			binding.ivThumbnail.contentDescription = context.getString(R.string.player_episodes_thumbnail_cd)
			if (artwork != null) {
				binding.ivThumbnail.visibility = View.VISIBLE
				binding.tvThumbNumber.visibility = View.GONE
				binding.ivThumbnail.loadArtwork(artwork, episode.tsukiEpisode?.source)
			} else {
				binding.ivThumbnail.visibility = View.GONE
				binding.ivThumbnail.disposeImage()
				binding.tvThumbNumber.visibility = View.VISIBLE
			}

			binding.tvThumbNumber.text = number
			binding.tvEpisodeNumber.text = number
			binding.tvEpisodeTitle.text = if (cleanTitle.isNotEmpty()) {
				cleanTitle
			} else {
				context.getString(R.string.player_episode_label, raw)
			}

			binding.tvEpisodeStatus.visibility = if (item.isCurrent) View.VISIBLE else View.GONE
			if (item.isCurrent) binding.tvEpisodeStatus.setText(R.string.player_watching)

			binding.ivStatusIcon.setImageResource(statusIcon(item))
			binding.ivStatusIcon.imageTintList = ColorStateList.valueOf(statusIconColor(item, context))

			val showProgress = item.isCurrent || item.isWatched || item.progress > 0
			binding.progressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
			if (showProgress) {
				binding.progressBar.setProgressCompat(
					if (item.isCurrent) currentProgress else item.progress,
					false,
				)
			}

			binding.root.isActivated = item.isCurrent
			binding.thumbCard.isActivated = item.isCurrent
			binding.tvThumbNumber.isActivated = item.isCurrent
			binding.tvEpisodeNumber.isActivated = item.isCurrent
			binding.tvEpisodeTitle.isActivated = item.isCurrent

			binding.root.setOnClickListener { onClick(episode) }
		}
	}

	inner class GridHolder(
		private val binding: ItemPlayerEpisodeGridBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		fun bind(item: EpisodeDisplayItem, position: Int) {
			val context = binding.root.context
			val episode = item.episode
			val raw = rawNumber(item, position)
			val number = PlayerFormat.padEpisodeNumber(raw)
			val cleanTitle = PlayerFormat.cleanEpisodeTitle(episode.title, raw)
			val artwork = episode.artworkUrl?.takeIf { it.isNotBlank() }

			binding.ivGridThumbnail.contentDescription = context.getString(R.string.player_episodes_thumbnail_cd)
			if (artwork != null) {
				binding.ivGridThumbnail.visibility = View.VISIBLE
				binding.ivGridThumbnail.loadArtwork(artwork, episode.tsukiEpisode?.source)
				binding.tvGridNumberBadge.visibility = View.GONE
			} else {
				binding.ivGridThumbnail.visibility = View.GONE
				binding.ivGridThumbnail.disposeImage()
				binding.tvGridNumberBadge.visibility = View.VISIBLE
			}

			binding.tvGridNumberBadge.text = number
			binding.tvGridWatchingBadge.visibility = if (item.isCurrent) View.VISIBLE else View.GONE
			binding.tvGridEpisodeLabel.text = context.getString(R.string.player_episode_label, raw)
			binding.tvGridTitle.text = cleanTitle
			binding.tvGridTitle.visibility = if (cleanTitle.isNotEmpty()) View.VISIBLE else View.GONE
			binding.ivGridWatched.visibility = if (item.isWatched) View.VISIBLE else View.GONE
			binding.ivGridDownload.visibility = if (item.isDownloaded) View.VISIBLE else View.GONE

			val showProgress = item.isCurrent || item.isWatched || item.progress > 0
			binding.progressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
			if (showProgress) {
				binding.progressBar.setProgressCompat(
					if (item.isCurrent) currentProgress else item.progress,
					false,
				)
			}

			binding.root.isActivated = item.isCurrent
			binding.tvGridNumberBadge.isActivated = item.isCurrent
			binding.tvGridEpisodeLabel.isActivated = item.isCurrent
			binding.tvGridTitle.isActivated = item.isCurrent

			binding.root.setOnClickListener { onClick(episode) }
		}
	}

	companion object {
		private const val TYPE_LIST = 0
		private const val TYPE_GRID = 1
	}
}
