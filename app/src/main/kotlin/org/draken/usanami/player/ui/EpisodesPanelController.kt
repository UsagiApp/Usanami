package org.draken.usanami.player.ui

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.databinding.ViewEpisodesPanelBinding

data class EpisodesPanelState(
	val episodes: List<PlayerEpisode>,
	val currentIndex: Int,
	val downloadedIds: Set<Long>,
)

/**
 * Shared episodes panel logic used by the inline portrait list and the
 * landscape bottom sheet.
 */
class EpisodesPanelController(
	private val context: Context,
	private val binding: ViewEpisodesPanelBinding,
	private val settings: AppSettings,
	private val isSheet: Boolean,
	private val onEpisodeClick: (PlayerEpisode) -> Unit,
) {

	private val adapter = PlayerEpisodesAdapter(onEpisodeClick)

	private var episodes: List<PlayerEpisode> = emptyList()
	private var currentIndex: Int = -1
	private var downloadedIds: Set<Long> = emptySet()
	private var currentProgress: Int = 0

	private var filter: EpisodeFilter = EpisodeFilter.fromValue(settings.playerEpisodesFilter)
	private var reversed: Boolean = settings.isPlayerEpisodesReversed
	private var grid: Boolean = settings.isPlayerEpisodesGridView

	init {
		binding.btnEpisodesClose.visibility = if (isSheet) View.VISIBLE else View.GONE
		binding.rvEpisodes.adapter = adapter
		binding.rvEpisodes.itemAnimator = null
		if (!isSheet) {
			binding.rvEpisodes.isNestedScrollingEnabled = false
		}
		adapter.grid = grid
		binding.rvEpisodes.layoutManager = createLayoutManager()

		binding.chipFilterAll.setOnClickListener { setFilter(EpisodeFilter.ALL) }
		binding.chipFilterDownloaded.setOnClickListener { setFilter(EpisodeFilter.DOWNLOADED) }
		binding.chipFilterUnwatched.setOnClickListener { setFilter(EpisodeFilter.UNWATCHED) }
		binding.btnEpisodeOrder.setOnClickListener {
			reversed = !reversed
			settings.isPlayerEpisodesReversed = reversed
			refresh()
		}
		binding.btnViewList.setOnClickListener { setGrid(false) }
		binding.btnViewGrid.setOnClickListener { setGrid(true) }

		updateControls()
	}

	fun submit(state: EpisodesPanelState) {
		val previousKey = episodes.getOrNull(currentIndex)?.key
		val newKey = state.episodes.getOrNull(state.currentIndex)?.key
		val listChanged = episodes.map { it.key } != state.episodes.map { it.key }
		episodes = state.episodes
		currentIndex = state.currentIndex
		downloadedIds = state.downloadedIds
		refresh()
		if (listChanged || previousKey != newKey) scrollToCurrent()
	}

	fun setCurrentProgress(progress: Int) {
		currentProgress = progress.coerceIn(0, 100)
		adapter.setProgress(currentProgress)
	}

	fun scrollToCurrent() {
		val pos = adapter.items.indexOfFirst { it.isCurrent }
		if (pos < 0) return
		binding.rvEpisodes.post {
			val manager = binding.rvEpisodes.layoutManager as? LinearLayoutManager ?: return@post
			if (adapter.items.getOrNull(pos)?.isCurrent == true) {
				manager.scrollToPositionWithOffset(pos, 0)
			}
		}
	}

	private fun setFilter(newFilter: EpisodeFilter) {
		filter = newFilter
		settings.playerEpisodesFilter = newFilter.value
		refresh()
		scrollToCurrent()
	}

	private fun setGrid(newGrid: Boolean) {
		if (grid != newGrid) {
			grid = newGrid
			settings.isPlayerEpisodesGridView = newGrid
			adapter.grid = grid
			binding.rvEpisodes.layoutManager = createLayoutManager()
		}
		updateControls()
		refresh()
	}

	private fun createLayoutManager(): LinearLayoutManager =
		if (grid) {
			GridLayoutManager(context, if (isSheet) 3 else 2)
		} else {
			LinearLayoutManager(context)
		}

	private fun refresh() {
		val items = buildItems()
		adapter.submit(items, grid)
		binding.rvEpisodes.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
		updateControls()
		updateSubtitle(items.isEmpty())
	}

	private fun buildItems(): List<EpisodeDisplayItem> {
		if (episodes.isEmpty()) return emptyList()
		val order = episodes.indices.toList().let { if (reversed) it.reversed() else it }
		val result = ArrayList<EpisodeDisplayItem>(order.size)
		for (index in order) {
			val episode = episodes[index]
			val isCurrent = index == currentIndex
			val isWatched = currentIndex >= 0 && index < currentIndex
			val isDownloaded = episode.episodeId > 0L && episode.episodeId in downloadedIds
			when (filter) {
				EpisodeFilter.ALL -> Unit
				EpisodeFilter.DOWNLOADED -> if (!isDownloaded) continue
				EpisodeFilter.UNWATCHED -> if (isWatched) continue
			}
			result += EpisodeDisplayItem(
				episode = episode,
				isCurrent = isCurrent,
				isWatched = isWatched,
				isDownloaded = isDownloaded,
			)
		}
		return result
	}

	private fun updateSubtitle(empty: Boolean) {
		binding.tvEpisodesSubtitle.text = when {
			episodes.isEmpty() -> context.getString(R.string.player_episodes_empty)
			empty -> context.getString(R.string.player_episodes_empty)
			else -> {
				val current = episodes.getOrNull(currentIndex)
				if (current != null) {
					context.getString(
						R.string.player_episodes_subtitle,
						episodes.size,
						current.numberLabel() ?: (currentIndex + 1).toString(),
					)
				} else {
					context.getString(R.string.player_episodes_count, episodes.size)
				}
			}
		}
	}

	private fun updateControls() {
		binding.chipFilterAll.isChecked = filter == EpisodeFilter.ALL
		binding.chipFilterDownloaded.isChecked = filter == EpisodeFilter.DOWNLOADED
		binding.chipFilterUnwatched.isChecked = filter == EpisodeFilter.UNWATCHED
		binding.btnViewList.isChecked = !grid
		binding.btnViewGrid.isChecked = grid

		if (episodes.isEmpty()) {
			binding.btnEpisodeOrder.text = ""
			binding.btnEpisodeOrder.visibility = View.GONE
		} else {
			binding.btnEpisodeOrder.visibility = View.VISIBLE
			val first = episodes.first().numberLabel() ?: "1"
			val last = episodes.last().numberLabel() ?: episodes.size.toString()
			binding.btnEpisodeOrder.text = if (reversed) {
				context.getString(R.string.player_order_range, last, first)
			} else {
				context.getString(R.string.player_order_range, first, last)
			}
		}
	}
}
