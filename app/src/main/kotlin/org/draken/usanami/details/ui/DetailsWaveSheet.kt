package org.draken.usanami.details.ui

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.R as appcompatR
import androidx.appcompat.view.ActionMode
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.resolve.ExceptionResolver
import org.draken.usanami.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.DetailsUiMode
import org.draken.usanami.core.ui.BaseActivity
import org.draken.usanami.core.ui.util.ActionModeListener
import org.draken.usanami.core.ui.util.MenuInvalidator
import org.draken.usanami.core.ui.util.RecyclerViewOwner
import org.draken.usanami.core.ui.util.ReversibleActionObserver
import org.draken.usanami.core.util.ext.doOnPageChanged
import org.draken.usanami.core.util.ext.findCurrentPagerFragment
import org.draken.usanami.core.util.ext.isAnimationsEnabled
import org.draken.usanami.core.util.ext.menuView
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.core.util.ext.recyclerView
import org.draken.usanami.core.util.ext.smoothScrollToTop
import org.draken.usanami.databinding.ViewDetailsWaveSheetBinding
import org.draken.usanami.details.ui.pager.EpisodePagesMenuProvider
import org.draken.usanami.details.ui.pager.EpisodesPagesAdapter
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet.Companion.TAB_BOOKMARKS
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet.Companion.TAB_PAGES
import org.draken.usanami.details.ui.pager.EpisodesPagesViewModel
import org.draken.usanami.details.ui.pager.EpisodesSheetController
import org.draken.usanami.download.ui.worker.DownloadStartedObserver
import com.google.android.material.R as materialR

/**
 * Inline wave-shaped bottom sheet hosted directly by [DetailsActivity]. It owns
 * the episodes/pages/bookmarks pager, so dragging the floating bar up expands
 * this sheet in place instead of summoning a separate dialog sheet.
 */
class DetailsWaveSheet(
	private val activity: BaseActivity<*>,
	private val binding: ViewDetailsWaveSheetBinding,
	private val viewModel: EpisodesPagesViewModel,
	private val settings: AppSettings,
	private val exceptionResolver: ExceptionResolver,
) : EpisodesSheetController, ActionModeListener, TabLayout.OnTabSelectedListener, View.OnTouchListener {

	private val root get() = binding.root
	private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
	private val decelerate = DecelerateInterpolator(1.6f)
	private val accelerate = AccelerateInterpolator(1.4f)

	private val density = activity.resources.displayMetrics.density
	private val scrimMaxAlpha = 0.55f

	private var isExpanded = false
	private var lockCounter = 0
	private var isLocked = false
	private var animationGeneration = 0

	private var headerDownY = 0f
	private var headerStartTranslation = 0f
	private var draggingSheet = false

	private val sheetBackCallback = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = collapse()
	}

	init {
		setupView()
	}

	fun setTopInset(top: Int) {
		binding.sheetPanel.updateLayoutParams<ViewGroup.MarginLayoutParams> {
			topMargin = top
		}
	}

	private fun setupView() {
		binding.sheetWaveEdge.fillColor = MaterialColors.getColor(
			binding.root,
			materialR.attr.colorSurface,
		)
		binding.sheetWaveEdge.positionProvider = { SystemClock.uptimeMillis() }
		binding.sheetWaveEdge.setReducedMotion(!activity.isAnimationsEnabled)
		binding.sheetClose.setOnClickListener { collapse() }
		binding.scrim.setOnClickListener { collapse() }
		binding.sheetHeader.setOnTouchListener(this)
		binding.layoutTouchBlock.isTouchEventsAllowed = true

		val isClassicUi = settings.detailsUiMode == DetailsUiMode.CLASSIC
		val adapter = EpisodesPagesAdapter(activity, settings.isPagesTabEnabled, isClassicUi)
		var defaultTab = settings.defaultDetailsTab
		if (!adapter.isPagesTabEnabled) {
			defaultTab = (defaultTab - 1).coerceAtLeast(EpisodesPagesSheet.TAB_CHAPTERS)
		}
		binding.pager.offscreenPageLimit = adapter.itemCount
		binding.pager.recyclerView?.isNestedScrollingEnabled = true
		binding.pager.adapter = adapter
		binding.pager.doOnPageChanged(::onPageChanged)
		TabLayoutMediator(binding.tabs, binding.pager, adapter).attach()
		if (isClassicUi) {
			binding.tabs.setSelectedTabIndicator(R.drawable.tab_indicator_line)
			binding.tabs.setSelectedTabIndicatorColor(
				MaterialColors.getColor(
					binding.tabs,
					appcompatR.attr.colorPrimary,
					MaterialColors.getColor(binding.tabs, android.R.attr.textColorPrimary),
				),
			)
			binding.tabs.setTabIndicatorFullWidth(false)
			binding.tabs.setSelectedTabIndicatorGravity(TabLayout.INDICATOR_GRAVITY_BOTTOM)
			binding.tabs.setTabIndicatorAnimationMode(TabLayout.INDICATOR_ANIMATION_MODE_ELASTIC)
		}
		binding.tabs.addOnTabSelectedListener(this)
		binding.pager.setCurrentItem(defaultTab.coerceIn(0, adapter.itemCount - 1), false)
		binding.tabs.isVisible = adapter.itemCount > 1

		val menuProvider = EpisodePagesMenuProvider(viewModel, this, binding.pager, settings)
		activity.onBackPressedDispatcher.addCallback(activity, menuProvider)
		binding.toolbar.addMenuProvider(menuProvider)
		activity.onBackPressedDispatcher.addCallback(activity, sheetBackCallback)

		val menuInvalidator = MenuInvalidator(binding.toolbar)
		viewModel.isEpisodesReversed.observe(activity, menuInvalidator)
		viewModel.isEpisodesInGridView.observe(activity, menuInvalidator)
		viewModel.isDownloadedOnly.observe(activity, menuInvalidator)
		viewModel.newEpisodesCount.observe(activity, ::onNewEpisodesChanged)
		viewModel.onError.observeEvent(
			activity,
			SnackbarErrorObserver(binding.pager, null, exceptionResolver, null),
		)
		viewModel.onActionDone.observeEvent(activity, ReversibleActionObserver(binding.pager))
		viewModel.onDownloadStarted.observeEvent(activity, DownloadStartedObserver(binding.pager))

		activity.actionModeDelegate.addListener(this, activity)
		adjustLockState()
	}

	/** Expands the sheet to the given tab with the wave slide-up animation. */
	@Suppress("UNUSED_PARAMETER")
	fun expand(tab: Int) {
		binding.pager.setCurrentItem(tabToPosition(tab), false)
		if (root.visibility == View.VISIBLE) {
			settleExpanded(animated = true)
			return
		}
		cancelPanelAnimations()
		root.visibility = View.VISIBLE
		binding.sheetPanel.translationY = panelHeight().toFloat()
		binding.scrim.alpha = 0f
		startWave()
		root.post { settleExpanded(animated = true) }
	}

	/** Called when the floating bar drag begins; the sheet tracks the finger. */
	fun beginDrag() {
		if (isExpanded || root.visibility == View.VISIBLE) return
		cancelPanelAnimations()
		root.visibility = View.VISIBLE
		binding.sheetPanel.translationY = panelHeight().toFloat()
		binding.scrim.alpha = 0f
		startWave()
	}

	fun updateDrag(progress: Float) {
		if (isExpanded) return
		val p = progress.coerceIn(0f, 1f)
		val h = panelHeight().toFloat()
		binding.sheetPanel.translationY = h * (1f - p)
		binding.scrim.alpha = scrimMaxAlpha * p
	}

	/** Called when the drag is released past the trigger threshold. */
	fun expandFromDrag() {
		if (root.visibility != View.VISIBLE) {
			expand(EpisodesPagesSheet.TAB_CHAPTERS)
			return
		}
		settleExpanded(animated = true)
	}

	/** Called when the drag is released below the trigger threshold. */
	fun cancelDrag() {
		if (isExpanded) return
		val generation = ++animationGeneration
		val h = panelHeight().toFloat()
		binding.sheetPanel.animate()
			.translationY(h)
			.setDuration(180)
			.setInterpolator(accelerate)
			.start()
		binding.scrim.animate()
			.alpha(0f)
			.setDuration(160)
			.start()
		root.postDelayed({
			if (generation == animationGeneration && !isExpanded && binding.sheetPanel.translationY >= h - 1f) {
				hideRoot()
			}
		}, 190)
	}

	fun collapse() {
		if (!isExpanded && root.visibility != View.VISIBLE) return
		if (activity.actionModeDelegate.isActionModeStarted) {
			activity.actionModeDelegate.finishActionMode()
		}
		hideKeyboard()
		isExpanded = false
		sheetBackCallback.isEnabled = false
		binding.toolbar.menuView?.isVisible = false
		val generation = ++animationGeneration
		val h = panelHeight().toFloat()
		binding.sheetPanel.animate()
			.translationY(h)
			.setDuration(220)
			.setInterpolator(accelerate)
			.withEndAction {
				if (generation == animationGeneration && !isExpanded) hideRoot()
			}
			.start()
		binding.scrim.animate()
			.alpha(0f)
			.setDuration(200)
			.start()
	}

	private fun settleExpanded(animated: Boolean) {
		val wasExpanded = isExpanded
		isExpanded = true
		sheetBackCallback.isEnabled = true
		startWave()
		binding.toolbar.menuView?.isVisible = activity.actionModeDelegate.isActionModeStarted.not()
		val generation = ++animationGeneration
		if (!animated) {
			binding.sheetPanel.translationY = 0f
			binding.scrim.alpha = scrimMaxAlpha
			return
		}
		val h = panelHeight().toFloat().coerceAtLeast(1f)
		val fraction = (binding.sheetPanel.translationY / h).coerceIn(0f, 1f)
		val duration = (340f * fraction).toLong().coerceIn(120L, 340L)
		binding.sheetPanel.animate()
			.translationY(0f)
			.setDuration(if (wasExpanded) 200 else duration)
			.setInterpolator(decelerate)
			.withEndAction {
				if (generation == animationGeneration && isExpanded) {
					binding.sheetPanel.translationY = 0f
					binding.scrim.alpha = scrimMaxAlpha
				}
			}
			.start()
		binding.scrim.animate()
			.alpha(scrimMaxAlpha)
			.setDuration(220)
			.start()
	}

	private fun hideRoot() {
		cancelPanelAnimations()
		binding.sheetWaveEdge.setActive(false)
		binding.sheetPanel.translationY = panelHeight().toFloat()
		binding.scrim.alpha = 0f
		root.visibility = View.GONE
	}

	private fun startWave() {
		binding.sheetWaveEdge.setActive(true)
		binding.sheetWaveEdge.refresh()
	}

	private fun cancelPanelAnimations() {
		binding.sheetPanel.animate().cancel()
		binding.scrim.animate().cancel()
	}

	private fun panelHeight(): Int {
		val panel = binding.sheetPanel
		if (panel.height > 0) return panel.height
		val rootHeight = root.height
		if (rootHeight > 0) return rootHeight
		return activity.resources.displayMetrics.heightPixels
	}

	private fun hideKeyboard() {
		val controller = androidx.core.view.ViewCompat.getWindowInsetsController(root)
		controller?.hide(androidx.core.view.WindowInsetsCompat.Type.ime())
	}

	private fun tabToPosition(tab: Int): Int {
		val pages = settings.isPagesTabEnabled
		val position = when (tab) {
			EpisodesPagesSheet.TAB_CHAPTERS -> 0
			TAB_PAGES -> if (pages) 1 else 0
			TAB_BOOKMARKS -> if (pages) 2 else 1
			else -> 0
		}
		return position.coerceIn(0, (binding.pager.adapter?.itemCount ?: 1) - 1)
	}

	private fun onPageChanged(position: Int) {
		binding.toolbar.invalidateMenu()
		settings.lastDetailsTab = position
	}

	private fun onNewEpisodesChanged(counter: Int) {
		val tab = binding.tabs.getTabAt(0) ?: return
		if (counter == 0) {
			tab.removeBadge()
		} else {
			tab.orCreateBadge.number = counter
		}
	}

	override fun expandAndLock() {
		lockCounter++
		isLocked = true
		adjustLockState()
	}

	override fun unlock() {
		lockCounter--
		if (lockCounter <= 0) {
			lockCounter = 0
			isLocked = false
		}
		adjustLockState()
	}

	private fun adjustLockState() {
		binding.pager.isUserInputEnabled = !isLocked
		binding.tabs.visibility = when {
			(binding.pager.adapter?.itemCount ?: 0) <= 1 -> View.GONE
			isLocked -> View.INVISIBLE
			else -> View.VISIBLE
		}
	}

	override fun onActionModeStarted(mode: ActionMode) {
		binding.toolbar.menuView?.isVisible = false
		root.post { expandAndLock() }
	}

	override fun onActionModeFinished(mode: ActionMode) {
		unlock()
		binding.toolbar.menuView?.isVisible = isExpanded
	}

	override fun onTabSelected(tab: TabLayout.Tab?) = Unit

	override fun onTabUnselected(tab: TabLayout.Tab?) = Unit

	override fun onTabReselected(tab: TabLayout.Tab?) {
		val fragment = activity.supportFragmentManager.findCurrentPagerFragment(binding.pager) as? RecyclerViewOwner
			?: return
		fragment.recyclerView?.smoothScrollToTop()
	}

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouch(v: View, event: MotionEvent): Boolean {
		if (!isExpanded || v !== binding.sheetHeader) return false
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				headerDownY = event.rawY
				headerStartTranslation = binding.sheetPanel.translationY
				draggingSheet = false
				binding.sheetPanel.animate().cancel()
				binding.scrim.animate().cancel()
				return true
			}
			MotionEvent.ACTION_MOVE -> {
				val dy = event.rawY - headerDownY
				if (!draggingSheet && dy > touchSlop) {
					draggingSheet = true
				}
				if (draggingSheet) {
					val h = panelHeight().toFloat().coerceAtLeast(1f)
					val translation = (headerStartTranslation + dy).coerceIn(0f, h)
					binding.sheetPanel.translationY = translation
					binding.scrim.alpha = scrimMaxAlpha * (1f - translation / h)
					return true
				}
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				if (draggingSheet) {
					draggingSheet = false
					val h = panelHeight().toFloat().coerceAtLeast(1f)
					if (event.actionMasked == MotionEvent.ACTION_UP && binding.sheetPanel.translationY > h * 0.25f) {
						collapse()
					} else {
						settleExpanded(animated = true)
					}
					return true
				}
			}
		}
		return false
	}
}
