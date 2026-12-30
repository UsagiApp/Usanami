package org.draken.usanami.player.ui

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
)

class PlayerEpisodesAdapter(
	private val onClick: (PlayerEpisode) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

	var items: List<EpisodeDisplayItem> = emptyList()
	var grid: Boolean = false
	var currentProgress: Int = 0

	fun submit(newItems: List<EpisodeDisplayItem>, isGrid: Boolean) {
		items = newItems
		grid = isGrid
		@Suppress("NotifyDataSetChanged")
		notifyDataSetChanged()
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
			is ListHolder -> holder.bind(item)
			is GridHolder -> holder.bind(item)
		}
	}

	private fun numberFor(item: EpisodeDisplayItem, position: Int): String =
		item.episode.numberLabel() ?: (position + 1).toString()

	private fun statusText(item: EpisodeDisplayItem): Int = when {
		item.isCurrent -> R.string.player_watching
		item.isWatched -> R.string.player_watched
		item.isDownloaded -> R.string.player_downloaded_status
		else -> 0
	}

	private fun statusIcon(item: EpisodeDisplayItem): Int = when {
		item.isCurrent -> R.drawable.ic_p_equalizer
		item.isWatched -> R.drawable.ic_p_check
		item.isDownloaded -> R.drawable.ic_p_downloaded
		else -> R.drawable.ic_p_play
	}

	private fun statusIconColor(item: EpisodeDisplayItem, context: android.content.Context): Int = when {
		item.isCurrent || item.isDownloaded -> context.getThemeColor(appcompatR.attr.colorPrimary)
		else -> context.getThemeColor(materialR.attr.colorOnSurfaceVariant)
	}

	private fun metaFor(context: android.content.Context, item: EpisodeDisplayItem): String {
		val duration = if (item.episode.durationMs > 0L) PlayerFormat.formatTime(item.episode.durationMs) else ""
		val statusRes = statusText(item)
		val status = if (statusRes != 0) context.getString(statusRes) else ""
		return listOf(duration, status).filter { it.isNotEmpty() }.joinToString(" · ")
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

		fun bind(item: EpisodeDisplayItem) {
			val context = binding.root.context
			val episode = item.episode
			val number = numberFor(item, bindingAdapterPosition.coerceAtLeast(0))
			val title = episode.title.trim()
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
			binding.tvEpisodeTitle.text = if (title.isNotEmpty()) {
				context.getString(R.string.player_episode_title_pattern, number, title)
			} else {
				context.getString(R.string.player_episode_label, number)
			}

			val duration = if (episode.durationMs > 0L) PlayerFormat.formatTime(episode.durationMs) else ""
			binding.tvEpisodeMeta.text = duration
			binding.tvEpisodeMeta.visibility = if (duration.isEmpty()) View.GONE else View.VISIBLE

			val statusRes = statusText(item)
			if (statusRes != 0) {
				binding.tvEpisodeStatus.setText(statusRes)
				binding.tvEpisodeStatus.visibility = View.VISIBLE
			} else {
				binding.tvEpisodeStatus.visibility = View.GONE
			}

			binding.ivStatusIcon.setImageResource(statusIcon(item))
			binding.ivStatusIcon.imageTintList =
				ColorStateList.valueOf(statusIconColor(item, context))

			val showProgress = item.isCurrent || item.isWatched
			binding.progressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
			if (showProgress) {
				binding.progressBar.setProgressCompat(
					if (item.isCurrent) currentProgress else 100,
					false,
				)
			}

			binding.root.isActivated = item.isCurrent
			binding.thumbCard.isActivated = item.isCurrent
			binding.tvThumbNumber.isActivated = item.isCurrent
			binding.tvEpisodeTitle.isActivated = item.isCurrent
			binding.tvEpisodeMeta.isActivated = item.isCurrent
			binding.tvEpisodeStatus.isActivated = item.isCurrent

			binding.root.setOnClickListener { onClick(episode) }
		}
	}

	inner class GridHolder(
		private val binding: ItemPlayerEpisodeGridBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		fun bind(item: EpisodeDisplayItem) {
			val context = binding.root.context
			val episode = item.episode
			val number = numberFor(item, bindingAdapterPosition.coerceAtLeast(0))
			val artwork = episode.artworkUrl?.takeIf { it.isNotBlank() }

			if (artwork != null) {
				binding.gridThumbCard.visibility = View.VISIBLE
				binding.ivGridThumbnail.loadArtwork(artwork, episode.tsukiEpisode?.source)
			} else {
				binding.gridThumbCard.visibility = View.GONE
				binding.ivGridThumbnail.disposeImage()
			}

			binding.tvGridNumber.text = number
			binding.tvGridTitle.text = episode.title.trim().ifEmpty {
				context.getString(R.string.player_episode_label, number)
			}
			val meta = metaFor(context, item)
			binding.tvGridMeta.text = meta
			binding.tvGridMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

			binding.ivGridStatusIcon.setImageResource(statusIcon(item))
			binding.ivGridStatusIcon.imageTintList =
				ColorStateList.valueOf(statusIconColor(item, context))

			binding.root.isActivated = item.isCurrent
			binding.tvGridNumber.isActivated = item.isCurrent
			binding.tvGridTitle.isActivated = item.isCurrent
			binding.tvGridMeta.isActivated = item.isCurrent

			binding.root.setOnClickListener { onClick(episode) }
		}
	}

	companion object {
		private const val TYPE_LIST = 0
		private const val TYPE_GRID = 1
	}
}
