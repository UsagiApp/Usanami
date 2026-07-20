package org.draken.usanami.player.playlist

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch
import org.draken.usanami.R
import org.draken.usanami.databinding.BottomSheetPlaylistBinding
import org.draken.usanami.databinding.ItemPlaylistEntryBinding
import org.draken.usanami.player.ui.PlayerViewModel

class PlaylistBottomSheet : BottomSheetDialogFragment() {

	private var _binding: BottomSheetPlaylistBinding? = null
	private val binding get() = _binding!!

	var viewModel: PlayerViewModel? = null
	var onItemClick: ((Int) -> Unit)? = null
	var onPlayPauseClick: (() -> Unit)? = null

	private var adapter: PlaylistAdapter? = null

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		_binding = BottomSheetPlaylistBinding.inflate(inflater, container, false)
		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		adapter = PlaylistAdapter(
			currentIndex = viewModel?.currentIndex?.value ?: -1,
			onItemClick = { idx -> onItemClick?.invoke(idx); dismiss() },
		)
		binding.playlistRecycler.layoutManager = LinearLayoutManager(context)
		binding.playlistRecycler.adapter = adapter

		binding.btnPlaylistPrev.setOnClickListener { viewModel?.playPrevious() }
		binding.btnPlaylistNext.setOnClickListener { viewModel?.playNext() }
		binding.btnPlaylistPlayPause.setOnClickListener { onPlayPauseClick?.invoke() }

		binding.btnRepeat.setOnClickListener {
			viewModel?.toggleRepeatMode()
			updateRepeatIcon()
		}

		binding.btnShuffle.setOnClickListener {
			viewModel?.toggleShuffle()
			updateShuffleIcon()
		}

		observePlaylist()
		updateRepeatIcon()
		updateShuffleIcon()
	}

	private fun observePlaylist() {
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
				viewModel?.playlist?.collect { items ->
					adapter?.updateList(items, viewModel?.currentIndex?.value ?: -1)
					binding.tvPlaylistSubtitle.text = "${items.size} episodes"
					binding.tvPlaylistSubtitle.visibility = View.VISIBLE
				}
			}
		}

		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
				viewModel?.currentIndex?.collect { idx ->
					adapter?.updateCurrentIndex(idx)
					binding.playlistRecycler.post {
						val pos = idx.coerceAtLeast(0)
						(binding.playlistRecycler.layoutManager as? LinearLayoutManager)
							?.scrollToPositionWithOffset(pos, 200)
					}
					val items = viewModel?.playlist?.value
					if (items != null && idx in items.indices) {
						binding.tvPlaylistTitle.text = items[idx].title
					}
				}
			}
		}
	}

	@Suppress("DEPRECATION")
	private fun updateRepeatIcon() {
		val mode = viewModel?.repeatMode?.value ?: androidx.media3.common.Player.REPEAT_MODE_OFF
		val icon = when (mode) {
			androidx.media3.common.Player.REPEAT_MODE_ALL -> R.drawable.ic_action_repeat
			androidx.media3.common.Player.REPEAT_MODE_ONE -> R.drawable.ic_action_repeat_one
			else -> R.drawable.ic_action_repeat
		}
		binding.btnRepeat.setImageResource(icon)
		val tint = if (mode != androidx.media3.common.Player.REPEAT_MODE_OFF) Color.WHITE else 0xff888888.toInt()
		binding.btnRepeat.imageTintList = android.content.res.ColorStateList.valueOf(tint)
	}

	@Suppress("DEPRECATION")
	private fun updateShuffleIcon() {
		val active = viewModel?.isShuffled?.value == true
		binding.btnShuffle.imageTintList = android.content.res.ColorStateList.valueOf(
			if (active) Color.WHITE else 0xff888888.toInt(),
		)
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}
}

class PlaylistAdapter(
	private var items: List<PlaylistItem> = emptyList(),
	private var currentIndex: Int = -1,
	private val onItemClick: (Int) -> Unit,
) : RecyclerView.Adapter<PlaylistAdapter.ViewHolder>() {

	fun updateList(newItems: List<PlaylistItem>, newIndex: Int) {
		items = newItems
		currentIndex = newIndex
		notifyDataSetChanged()
	}

	fun updateCurrentIndex(newIndex: Int) {
		val oldIndex = currentIndex
		currentIndex = newIndex
		notifyItemChanged(oldIndex)
		notifyItemChanged(newIndex)
	}

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val binding = ItemPlaylistEntryBinding.inflate(
			LayoutInflater.from(parent.context), parent, false,
		)
		return ViewHolder(binding)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		holder.bind(items[position], position == currentIndex)
	}

	override fun getItemCount() = items.size

	inner class ViewHolder(
		private val binding: ItemPlaylistEntryBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		fun bind(item: PlaylistItem, isCurrent: Boolean) {
			binding.tvEpisodeNumber.text = item.episodeNumber.toInt().toString()
			binding.tvEpisodeTitle.text = item.title
			binding.tvEpisodeDuration.text = formatDuration(item.duration)
			binding.ivNowPlayingIndicator.visibility = if (isCurrent) View.VISIBLE else View.GONE
			binding.root.isSelected = isCurrent
			binding.root.setOnClickListener { onItemClick(bindingAdapterPosition) }
		}

		private fun formatDuration(ms: Long): String {
			if (ms <= 0) return ""
			val totalSec = ms / 1000
			val min = totalSec / 60
			val sec = totalSec % 60
			return "%d:%02d".format(min, sec)
		}
	}
}
