package org.draken.usanami.details.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.graphics.Rect
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.R as appcompatR
import androidx.appcompat.view.ActionMode
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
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
 * Persistent wave-top bottom sheet hosted inline by [DetailsActivity]. In its
 * collapsed state only the wave edge and the action bar controls are visible;
 * dragging the sheet grows it 1:1 with the finger to reveal the episodes/pages/
 * bookmarks pager, and releasing settles it open or closed.
 */
class DetailsWaveSheet(
	private val activity: BaseActivity<*>,
	private val binding: ViewDetailsWaveSheetBinding,
	private val viewModel: EpisodesPagesViewModel,
	private val settings: AppSettings,
	private val exceptionResolver: ExceptionResolver,
) : EpisodesSheetController, ActionModeListener, TabLayout.OnTabSelectedListener, View.OnTouchListener {

	private val root get() = binding.root
	private val panel get() = binding.sheetPanel
	private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
	private val decelerate = DecelerateInterpolator(1.6f)
	private val accelerate = AccelerateInterpolator(1.4f)
	private val density = activity.resources.displayMetrics.density
	private val scrimMaxAlpha = 0.55f
	private val flingThreshold: Float
		get() = 500f * density

	private var isExpanded = false
	private var settleAnimator: ValueAnimator? = null
	private var animationGeneration = 0

	private var topInset = 0
	private var bottomInset = 0
	private var expandedHeight = 0
	private var collapsedHeight = 0
	private var lastReportedCollapsedHeight = -1

	/** Called whenever the collapsed sheet height changes (used to pad the details scroll view). */
	var onCollapsedHeightChanged: ((Int) -> Unit)? = null

	private var dragStartRawY = 0f
	private var dragStartHeight = 0
	private var dragging = false
	private var dragStartedExpanded = false
	private var velocityTracker: VelocityTracker? = null

	private val sheetBackCallback = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = collapse()
	}

	init {
		setupView()
	}

	private fun setupView() {
		binding.sheetWaveEdge.fillColor = MaterialColors.getColor(
			binding.root,
			materialR.attr.colorSurfaceContainer,
		)
		binding.sheetWaveEdge.positionProvider = { SystemClock.uptimeMillis() }
		binding.sheetWaveEdge.setReducedMotion(!activity.isAnimationsEnabled)
		binding.sheetWaveEdge.setActive(true)
		binding.sheetClose.setOnClickListener { collapse() }
		binding.scrim.setOnClickListener { collapse() }
		binding.sheetWaveEdge.setOnTouchListener(this)
		binding.barControls.setOnTouchListener(this)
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
		binding.btnDetailsPages.isVisible = adapter.isPagesTabEnabled
		binding.pager.setCurrentItem(defaultTab.coerceIn(0, adapter.itemCount - 1), false)
		updateTabButtons()

		binding.toolbar.title = null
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

		binding.barControls.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
			refreshMetrics(report = true)
		}
		panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
			applyExclusion()
		}
		root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
			refreshMetrics(report = true)
		}
		binding.barControls.post { refreshMetrics(report = true) }
		adjustLockState()
	}

	/** Applies window insets to the header and the bottom controls row. */
	fun updateInsets(top: Int, bottom: Int) {
		topInset = top
		bottomInset = bottom
		binding.barControls.updatePadding(
			top = dp(10),
			bottom = bottom + dp(10),
		)
		root.post { refreshMetrics(report = true) }
	}

	private fun refreshMetrics(report: Boolean) {
		val rootHeight = root.height
		val barHeight = binding.barControls.height
		val waveHeight = binding.sheetWaveEdge.height
		if (rootHeight <= 0 || barHeight <= 0 || waveHeight <= 0) return
		val newExpanded = (rootHeight - topInset).coerceAtLeast(0)
		val newCollapsed = waveHeight + barHeight
		if (newExpanded == expandedHeight && newCollapsed == collapsedHeight) {
			applyExclusion()
			return
		}
		expandedHeight = newExpanded
		collapsedHeight = newCollapsed
		if (report && collapsedHeight != lastReportedCollapsedHeight) {
			lastReportedCollapsedHeight = collapsedHeight
			onCollapsedHeightChanged?.invoke(collapsedHeight)
		}
		applyExclusion()
		if (!dragging) {
			settleAnimator?.cancel()
			settleAnimator = null
			val target = if (isExpanded) expandedHeight else collapsedHeight
			applyHeight(target)
			updateScrim(progressFor(target))
		}
	}

	private fun applyExclusion() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
		val sheet = binding.sheetPanel
		if (sheet.width <= 0 || sheet.height <= 0) return
		sheet.systemGestureExclusionRects = listOf(Rect(0, 0, sheet.width, sheet.height))
	}

	/** Expands the sheet to the given tab. */
	fun expand(tab: Int) {
		binding.pager.setCurrentItem(tabToPosition(tab), false)
		if (isExpanded && !dragging) return
		settleTo(expanded = true)
	}

	fun collapse() {
		if (!isExpanded && !dragging) return
		if (activity.actionModeDelegate.isActionModeStarted) {
			activity.actionModeDelegate.finishActionMode()
		}
		hideKeyboard()
		settleTo(expanded = false)
	}

	private fun settleTo(expanded: Boolean) {
		val target = if (expanded) expandedHeight else collapsedHeight
		if (expandedHeight <= 0 || collapsedHeight <= 0 || target <= 0) {
			isExpanded = expanded
			return
		}
		isExpanded = expanded
		sheetBackCallback.isEnabled = expanded
		binding.toolbar.menuView?.isVisible = expanded && !activity.actionModeDelegate.isActionModeStarted
		settleAnimator?.cancel()
		val generation = ++animationGeneration
		val start = currentHeight().coerceIn(collapsedHeight, expandedHeight)
		if (start == target || !activity.isAnimationsEnabled) {
			applyHeight(target)
			updateScrim(progressFor(target))
			return
		}
		val fraction = kotlin.math.abs(target - start).toFloat() / (expandedHeight - collapsedHeight).coerceAtLeast(1)
		val duration = (240f * fraction).toLong().coerceIn(120L, 260L)
		val interpolator: Interpolator = if (expanded) decelerate else accelerate
		val animator = ValueAnimator.ofInt(start, target)
		animator.duration = duration
		animator.interpolator = interpolator
		animator.addUpdateListener { animation ->
			if (generation != animationGeneration) return@addUpdateListener
			val h = animation.animatedValue as Int
			applyHeight(h)
			updateScrim(progressFor(h))
		}
		animator.addListener(object : android.animation.AnimatorListenerAdapter() {
			override fun onAnimationEnd(animation: android.animation.Animator) {
				if (generation != animationGeneration) return
				settleAnimator = null
				applyHeight(target)
				updateScrim(progressFor(target))
				if (!expanded && !dragging) {
					binding.toolbar.menuView?.isVisible = false
				}
			}
		})
		settleAnimator = animator
		animator.start()
	}

	private fun currentHeight(): Int {
		val h = panel.layoutParams.height
		return if (h > 0) h else collapsedHeight
	}

	private fun applyHeight(height: Int) {
		val h = height.coerceIn(if (collapsedHeight > 0) collapsedHeight else 0, if (expandedHeight > 0) expandedHeight else height)
		panel.updateLayoutParams<ViewGroup.LayoutParams> {
			this.height = h
		}
		val progress = progressFor(h)
		binding.sheetExpandedContent.alpha = progress.coerceIn(0f, 1f)
		if (progress > 0f && binding.toolbar.title != null) binding.toolbar.title = null
		applyExclusion()
	}

	private fun progressFor(height: Int): Float {
		if (expandedHeight <= collapsedHeight) return if (height >= expandedHeight && expandedHeight > 0) 1f else 0f
		return ((height - collapsedHeight).toFloat() / (expandedHeight - collapsedHeight)).coerceIn(0f, 1f)
	}

	private fun updateScrim(progress: Float) {
		val p = progress.coerceIn(0f, 1f)
		if (p <= 0.001f) {
			binding.scrim.alpha = 0f
			binding.scrim.visibility = View.GONE
		} else {
			if (binding.scrim.visibility != View.VISIBLE) binding.scrim.visibility = View.VISIBLE
			binding.scrim.alpha = scrimMaxAlpha * p
		}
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
		updateTabButtons()
	}

	/** Highlights only the action-bar button matching the pager's current tab. */
	private fun updateTabButtons() {
		val position = binding.pager.currentItem
		val pages = settings.isPagesTabEnabled
		val episodesSelected = position == 0
		val pagesSelected = pages && position == 1
		val bookmarksSelected = position == (if (pages) 2 else 1)
		styleTabButton(binding.btnEpisodesList, episodesSelected)
		styleTabButton(binding.btnDetailsPages, pagesSelected)
		styleTabButton(binding.btnDetailsBookmark, bookmarksSelected)
	}

	private fun styleTabButton(button: android.widget.Button, selected: Boolean) {
		val bgAttr = if (selected) appcompatR.attr.colorPrimary else com.google.android.material.R.attr.colorPrimaryContainer
		val fgAttr = if (selected) com.google.android.material.R.attr.colorOnPrimary else com.google.android.material.R.attr.colorOnPrimaryContainer
		val bg = MaterialColors.getColor(button, bgAttr)
		val fg = MaterialColors.getColor(button, fgAttr)
		button.backgroundTintList = ColorStateList.valueOf(bg)
		(button as? com.google.android.material.button.MaterialButton)?.iconTint = ColorStateList.valueOf(fg)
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

	private var lockCounter = 0
	private var isLocked = false

	private fun adjustLockState() {
		binding.pager.isUserInputEnabled = !isLocked
		binding.tabs.visibility = View.GONE
		binding.btnEpisodesList.isEnabled = !isLocked
		binding.btnDetailsPages.isEnabled = !isLocked
		binding.btnDetailsBookmark.isEnabled = !isLocked
	}

	override fun onActionModeStarted(mode: ActionMode) {
		binding.toolbar.menuView?.isVisible = false
		root.post {
			if (isExpanded) expandAndLock() else unlock()
		}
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
		if (expandedHeight <= collapsedHeight) return false
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				settleAnimator?.cancel()
				settleAnimator = null
				animationGeneration++
				dragging = false
				dragStartedExpanded = isExpanded
				dragStartRawY = event.rawY
				dragStartHeight = currentHeight()
				velocityTracker?.recycle()
				velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
				return true
			}

			MotionEvent.ACTION_MOVE -> {
				velocityTracker?.addMovement(event)
				val delta = event.rawY - dragStartRawY
				if (!dragging && kotlin.math.abs(delta) > touchSlop) {
					dragging = true
				}
				if (dragging) {
					val newHeight = (dragStartHeight - delta.toInt())
						.coerceIn(collapsedHeight, expandedHeight)
					applyHeight(newHeight)
					updateScrim(progressFor(newHeight))
					return true
				}
			}

			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				val tracker = velocityTracker
				velocityTracker = null
				if (tracker != null) {
					tracker.addMovement(event)
					tracker.computeCurrentVelocity(1000)
				}
				val velocityY = tracker?.yVelocity ?: 0f
				tracker?.recycle()
				if (dragging) {
					dragging = false
					val height = currentHeight()
					val progress = progressFor(height)
					val targetExpanded = if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
						dragStartedExpanded
					} else if (dragStartedExpanded) {
						!(progress < 0.65f || velocityY > flingThreshold)
					} else {
						progress > 0.35f || velocityY < -flingThreshold
					}
					settleTo(targetExpanded)
					return true
				}
			}
		}
		return false
	}

	private fun dp(value: Int): Int = (value * density).toInt()
}
