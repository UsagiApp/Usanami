package org.draken.usanami.player.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.PopupMenu
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.databinding.ViewEpisodesPanelBinding
import kotlin.math.abs
import kotlin.math.roundToInt

data class EpisodeWatchState(
	val progress: Float = 0f,
	val watched: Boolean = false,
)

data class EpisodesPanelState(
	val episodes: List<PlayerEpisode>,
	val currentIndex: Int,
	val downloadedIds: Set<Long>,
	val episodeStates: Map<Long, EpisodeWatchState> = emptyMap(),
)

/**
 * Shared episodes panel logic used by the inline portrait panel and the
 * landscape side sheet.
 */
class EpisodesPanelController(
	private val context: Context,
	private val binding: ViewEpisodesPanelBinding,
	private val settings: AppSettings,
	private val isSheet: Boolean,
	private val onEpisodeClick: (PlayerEpisode) -> Unit,
	private val onClose: (() -> Unit)? = null,
	private val contentScroll: NestedScrollView? = null,
) {

	private val adapter = PlayerEpisodesAdapter { episode ->
		onEpisodeClick(episode)
		if (isSheet) onClose?.invoke()
	}

	private val density = context.resources.displayMetrics.density

	private var episodes: List<PlayerEpisode> = emptyList()
	private var currentIndex: Int = -1
	private var downloadedIds: Set<Long> = emptySet()
	private var episodeStates: Map<Long, EpisodeWatchState> = emptyMap()
	private var currentProgress: Int = 0

	private var filter: EpisodeFilter = EpisodeFilter.fromValue(settings.playerEpisodesFilter)
	private var reversed: Boolean = settings.isPlayerEpisodesReversed
	// The side sheet always uses the compact list layout; the inline panel defaults to the grid.
	private var grid: Boolean = if (isSheet) false else settings.isPlayerEpisodesGridView

	// The inline panel lives inside a NestedScrollView, so a wrap_content RecyclerView
	// would bind every episode at once. Show one range of 40 episodes at a time, and
	// lazily append rows inside that range as the page scrolls near the bottom.
	private val lazyChunking: Boolean get() = !isSheet && contentScroll != null
	private var allItems: List<EpisodeDisplayItem> = emptyList()
	private var selectedRange: Int = 0
	private var rangeStart: Int = 0
	private var rangeEnd: Int = 0
	private var shownCount: Int = 0
	private var autoFollowCurrent: Boolean = true
	private var lastState: EpisodesPanelState? = null

	init {
		binding.btnEpisodesClose.visibility = if (isSheet) View.VISIBLE else View.GONE
		if (isSheet) {
			binding.btnEpisodesClose.setOnClickListener { onClose?.invoke() }
			val pad = (12f * density).toInt()
			binding.root.setPadding(pad, pad, pad, 0)
			val rvParams = binding.rvEpisodes.layoutParams as? android.widget.LinearLayout.LayoutParams
			if (rvParams != null) {
				rvParams.height = 0
				rvParams.weight = 1f
				binding.rvEpisodes.layoutParams = rvParams
			}
			binding.rvEpisodes.isNestedScrollingEnabled = true
			binding.btnEpisodeOrder.visibility = View.GONE
			binding.btnEpisodeRange.visibility = View.GONE
			binding.btnViewList.visibility = View.GONE
			binding.btnViewGrid.visibility = View.GONE
			attachSwipeToClose()
		} else {
			binding.rvEpisodes.isNestedScrollingEnabled = false
		}
		binding.rvEpisodes.adapter = adapter
		binding.rvEpisodes.itemAnimator = null
		adapter.grid = grid
		binding.rvEpisodes.layoutManager = createLayoutManager()

		binding.chipFilterAll.setOnClickListener { setFilter(EpisodeFilter.ALL) }
		binding.chipFilterDownloaded.setOnClickListener { setFilter(EpisodeFilter.DOWNLOADED) }
		binding.chipFilterUnwatched.setOnClickListener { setFilter(EpisodeFilter.UNWATCHED) }
		binding.btnEpisodeOrder.setOnClickListener {
			reversed = !reversed
			settings.isPlayerEpisodesReversed = reversed
			shownCount = INITIAL_CHUNK_SIZE
			autoFollowCurrent = true
			refresh()
		}
		binding.btnEpisodeRange.setOnClickListener { showRangeMenu() }
		if (!isSheet) {
			binding.btnViewList.setOnClickListener { setGrid(false) }
			binding.btnViewGrid.setOnClickListener { setGrid(true) }
		}

		if (lazyChunking) {
			contentScroll?.setOnScrollChangeListener { _, _, scrollY, _, _ ->
				maybeLoadMore(scrollY)
			}
		}

		updateControls()
	}

	private fun maybeLoadMore(scrollY: Int) {
		if (!lazyChunking || shownCount >= rangeEnd - rangeStart) return
		val view = contentScroll ?: return
		val child = view.getChildAt(0) ?: return
		val remaining = child.bottom - (scrollY + view.height)
		if (remaining <= view.height) appendChunk()
	}

	private fun appendChunk() {
		val old = shownCount
		val next = minOf(rangeEnd - rangeStart, old + CHUNK_SIZE)
		if (next <= old) return
		shownCount = next
		adapter.append(allItems.subList(rangeStart + old, rangeStart + next))
	}

	private fun attachSwipeToClose() {
		val slop = ViewConfiguration.get(context).scaledTouchSlop
		binding.rvEpisodes.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
			private var downX = 0f
			private var downY = 0f
			private var triggered = false

			override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
				when (e.actionMasked) {
					MotionEvent.ACTION_DOWN -> {
						downX = e.rawX
						downY = e.rawY
						triggered = false
					}
					MotionEvent.ACTION_MOVE -> {
						if (triggered) return false
						val dx = e.rawX - downX
						val dy = e.rawY - downY
						if (dx > slop * 2 && dx > abs(dy) * 1.5f) {
							triggered = true
							onClose?.invoke()
						}
					}
				}
				return false
			}

			override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) = Unit
			override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
		})
	}

	fun submit(state: EpisodesPanelState) {
		if (state == lastState) return
		lastState = state
		val previousKey = episodes.getOrNull(currentIndex)?.key
		val newKey = state.episodes.getOrNull(state.currentIndex)?.key
		val listChanged = episodes != state.episodes
		episodes = state.episodes
		currentIndex = state.currentIndex
		downloadedIds = state.downloadedIds
		episodeStates = state.episodeStates
		if (listChanged) {
			shownCount = INITIAL_CHUNK_SIZE
			autoFollowCurrent = true
		} else if (previousKey != newKey) {
			autoFollowCurrent = true
		}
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
		if (filter == newFilter) return
		filter = newFilter
		settings.playerEpisodesFilter = newFilter.value
		shownCount = INITIAL_CHUNK_SIZE
		autoFollowCurrent = true
		refresh()
		scrollToCurrent()
	}

	private fun showRangeMenu() {
		if (!lazyChunking || allItems.isEmpty()) return
		val menu = PopupMenu(context, binding.btnEpisodeRange)
		val count = rangeCount(allItems.size)
		for (range in 0 until count) {
			val start = range * RANGE_SIZE
			val end = minOf(allItems.size, start + RANGE_SIZE) - 1
			val label = context.getString(
				R.string.player_order_range,
				itemLabel(allItems[start], start),
				itemLabel(allItems[end], end),
			)
			menu.menu.add(0, range, range, label)
		}
		menu.setOnMenuItemClickListener { item ->
			selectRange(item.itemId)
			true
		}
		menu.show()
	}

	private fun selectRange(range: Int) {
		if (range == selectedRange) {
			scrollToPanel()
			return
		}
		selectedRange = range
		autoFollowCurrent = false
		shownCount = INITIAL_CHUNK_SIZE
		refresh()
		scrollToPanel()
	}

	private fun scrollToPanel() {
		val scroll = contentScroll ?: return
		scroll.post { scroll.smoothScrollTo(0, binding.root.top) }
	}

	private fun itemLabel(item: EpisodeDisplayItem, index: Int): String =
		item.episode.numberLabel() ?: (index + 1).toString()

	private fun rangeCount(total: Int): Int =
		if (total <= 0) 0 else (total + RANGE_SIZE - 1) / RANGE_SIZE

	private fun setGrid(newGrid: Boolean) {
		if (isSheet || grid == newGrid) return
		grid = newGrid
		settings.isPlayerEpisodesGridView = newGrid
		adapter.grid = grid
		binding.rvEpisodes.layoutManager = createLayoutManager()
		shownCount = INITIAL_CHUNK_SIZE
		updateControls()
		refresh()
	}

	private fun createLayoutManager(): LinearLayoutManager =
		if (grid) GridLayoutManager(context, 2) else LinearLayoutManager(context)

	private fun refresh() {
		val items = buildItems()
		allItems = items
		if (lazyChunking) {
			if (autoFollowCurrent) {
				val currentPos = items.indexOfFirst { it.isCurrent }
				if (currentPos >= 0) {
					val targetRange = currentPos / RANGE_SIZE
					if (targetRange != selectedRange) {
						selectedRange = targetRange
						shownCount = INITIAL_CHUNK_SIZE
					}
				}
				autoFollowCurrent = false
			}
			val count = rangeCount(items.size)
			selectedRange = if (count == 0) 0 else selectedRange.coerceIn(0, count - 1)
			rangeStart = selectedRange * RANGE_SIZE
			rangeEnd = if (items.isEmpty()) 0 else minOf(items.size, rangeStart + RANGE_SIZE)
			val maxShown = rangeEnd - rangeStart
			if (shownCount < INITIAL_CHUNK_SIZE) shownCount = INITIAL_CHUNK_SIZE
			shownCount = shownCount.coerceIn(0, maxShown)
			adapter.submit(items.subList(rangeStart, rangeStart + shownCount), grid)
		} else {
			rangeStart = 0
			rangeEnd = items.size
			shownCount = items.size
			adapter.submit(items, grid)
		}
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
			val watchState = episodeStates[episode.episodeId]
			val isWatched = watchState?.watched == true
			val progress = if (isWatched) 100 else ((watchState?.progress ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
			val isDownloaded = episode.episodeId != 0L && episode.episodeId in downloadedIds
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
				progress = progress,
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

		if (isSheet) {
			binding.btnEpisodeOrder.visibility = View.GONE
			binding.btnEpisodeRange.visibility = View.GONE
			binding.btnViewList.visibility = View.GONE
			binding.btnViewGrid.visibility = View.GONE
			return
		}

		if (episodes.isEmpty()) {
			binding.btnEpisodeOrder.text = ""
			binding.btnEpisodeOrder.visibility = View.GONE
			binding.btnEpisodeRange.text = ""
			binding.btnEpisodeRange.visibility = View.GONE
		} else {
			binding.btnEpisodeOrder.visibility = View.VISIBLE
			val first = episodes.first().numberLabel() ?: "1"
			val last = episodes.last().numberLabel() ?: episodes.size.toString()
			binding.btnEpisodeOrder.text = if (reversed) {
				context.getString(R.string.player_order_range, last, first)
			} else {
				context.getString(R.string.player_order_range, first, last)
			}
			if (lazyChunking && rangeEnd > rangeStart) {
				binding.btnEpisodeRange.visibility = View.VISIBLE
				binding.btnEpisodeRange.text = context.getString(
					R.string.player_order_range,
					itemLabel(allItems[rangeStart], rangeStart),
					itemLabel(allItems[rangeEnd - 1], rangeEnd - 1),
				)
			} else {
				binding.btnEpisodeRange.visibility = View.GONE
			}
		}
	}

	private companion object {
		private const val INITIAL_CHUNK_SIZE = 12
		private const val CHUNK_SIZE = 30
		private const val RANGE_SIZE = 40
	}
}
