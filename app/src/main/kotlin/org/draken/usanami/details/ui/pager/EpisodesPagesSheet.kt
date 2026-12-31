package org.draken.usanami.details.ui.pager

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.R as appcompatR
import androidx.appcompat.view.ActionMode
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.nav.router
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.DetailsUiMode
import org.draken.usanami.core.ui.sheet.AdaptiveSheetBehavior.Companion.STATE_COLLAPSED
import org.draken.usanami.core.ui.sheet.AdaptiveSheetBehavior.Companion.STATE_DRAGGING
import org.draken.usanami.core.ui.sheet.AdaptiveSheetBehavior.Companion.STATE_EXPANDED
import org.draken.usanami.core.ui.sheet.AdaptiveSheetBehavior.Companion.STATE_SETTLING
import org.draken.usanami.core.ui.sheet.AdaptiveSheetCallback
import org.draken.usanami.core.ui.sheet.BaseAdaptiveSheet
import org.draken.usanami.core.ui.util.ActionModeListener
import org.draken.usanami.core.ui.util.MenuInvalidator
import org.draken.usanami.core.ui.util.RecyclerViewOwner
import org.draken.usanami.core.ui.util.ReversibleActionObserver
import org.draken.usanami.core.util.ext.doOnPageChanged
import org.draken.usanami.core.util.ext.findCurrentPagerFragment
import org.draken.usanami.core.util.ext.menuView
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.core.util.ext.recyclerView
import org.draken.usanami.core.util.ext.smoothScrollToTop
import org.draken.usanami.databinding.SheetEpisodesPagesBinding
import org.draken.usanami.details.ui.DetailsViewModel
import org.draken.usanami.details.ui.ReadButtonDelegate
import org.draken.usanami.download.ui.worker.DownloadStartedObserver
import javax.inject.Inject

@AndroidEntryPoint
class EpisodesPagesSheet : BaseAdaptiveSheet<SheetEpisodesPagesBinding>(),
	EpisodesSheetController,
	TabLayout.OnTabSelectedListener,
	ActionModeListener,
	AdaptiveSheetCallback {

	@Inject
	lateinit var settings: AppSettings

	private val viewModel by EpisodesPagesViewModel.ActivityVMLazy(this)

	override fun onCreateViewBinding(inflater: LayoutInflater, container: ViewGroup?): SheetEpisodesPagesBinding {
		return SheetEpisodesPagesBinding.inflate(inflater, container, false)
	}

	override fun onViewBindingCreated(binding: SheetEpisodesPagesBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		disableFitToContents()

		val args = arguments ?: Bundle.EMPTY
		val isClassicUi = settings.detailsUiMode == DetailsUiMode.CLASSIC
		var defaultTab = args.getInt(AppRouter.KEY_TAB, settings.defaultDetailsTab)
		val adapter = EpisodesPagesAdapter(this, settings.isPagesTabEnabled, isClassicUi)
		if (!adapter.isPagesTabEnabled) {
			defaultTab = (defaultTab - 1).coerceAtLeast(TAB_CHAPTERS)
		}
		// The read split button now lives on the details screen's floating bottom bar;
		// the sheet only hosts the episodes/bookmarks pages.
		binding.splitButtonRead.isVisible = false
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
		binding.pager.setCurrentItem(defaultTab, false)
		binding.tabs.isVisible = adapter.itemCount > 1

		val menuProvider = EpisodePagesMenuProvider(viewModel, this, binding.pager, settings)
		onBackPressedDispatcher.addCallback(viewLifecycleOwner, menuProvider)
		binding.toolbar.addMenuProvider(menuProvider)

		val menuInvalidator = MenuInvalidator(binding.toolbar)
		viewModel.isEpisodesReversed.observe(viewLifecycleOwner, menuInvalidator)
		viewModel.isEpisodesInGridView.observe(viewLifecycleOwner, menuInvalidator)
		viewModel.isDownloadedOnly.observe(viewLifecycleOwner, menuInvalidator)

		actionModeDelegate?.addListener(this, viewLifecycleOwner)
		addSheetCallback(this, viewLifecycleOwner)

		viewModel.newEpisodesCount.observe(viewLifecycleOwner, ::onNewEpisodesChanged)
		if (dialog != null) {
			viewModel.onError.observeEvent(viewLifecycleOwner, SnackbarErrorObserver(binding.pager, this))
			viewModel.onActionDone.observeEvent(viewLifecycleOwner, ReversibleActionObserver(binding.pager))
			viewModel.onDownloadStarted.observeEvent(viewLifecycleOwner, DownloadStartedObserver(binding.pager))
		}
		// Set the collapsed peek height for both dialog and embedded presentations so the
		// handle/tabs stay visible and the sheet can be dragged up to full height.
		PeekHeightController(arrayOf(binding.headerBar, binding.toolbar)).attach()
		behavior?.let { it.isDraggable = true }
		if (args.getBoolean(KEY_EXPANDED, false)) {
			val root = binding.root
			root.alpha = 0f
			root.scaleX = 0.92f
			root.scaleY = 0.92f
			root.post {
				root.pivotX = root.width / 2f
				root.pivotY = root.height.toFloat()
				behavior?.state = STATE_EXPANDED
				root.animate()
					.alpha(1f)
					.scaleX(1f)
					.scaleY(1f)
					.setDuration(260)
					.setInterpolator(DecelerateInterpolator(1.5f))
					.start()
			}
		}
	}

	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat = insets

	override fun onStateChanged(sheet: View, newState: Int) {
        val binding = viewBinding ?: return
        binding.layoutTouchBlock.isTouchEventsAllowed = dialog != null || newState != STATE_COLLAPSED
        if (newState == STATE_DRAGGING || newState == STATE_SETTLING) {
            return
        }
		val isActionModeStarted = actionModeDelegate?.isActionModeStarted == true
		binding.toolbar.menuView?.isVisible = newState == STATE_EXPANDED && !isActionModeStarted
	}

	override fun onActionModeStarted(mode: ActionMode) {
		viewBinding?.toolbar?.menuView?.isVisible = false
		view?.post(::expandAndLock)
	}

	override fun onActionModeFinished(mode: ActionMode) {
		unlock()
		val state = behavior?.state ?: STATE_EXPANDED
		viewBinding?.toolbar?.menuView?.isVisible = state != STATE_COLLAPSED
	}

	override fun onTabSelected(tab: TabLayout.Tab?) = Unit

	override fun onTabUnselected(tab: TabLayout.Tab?) = Unit

	override fun onTabReselected(tab: TabLayout.Tab?) {
		val f = childFragmentManager.findCurrentPagerFragment(
			viewBinding?.pager ?: return,
		) as? RecyclerViewOwner ?: return
		f.recyclerView?.smoothScrollToTop()
	}

	override fun expandAndLock() {
		super.expandAndLock()
		adjustLockState()
	}

	override fun unlock() {
		super.unlock()
		adjustLockState()
	}

	private fun adjustLockState() {
		viewBinding?.run {
			pager.isUserInputEnabled = !isLocked
			tabs.visibility = when {
				(pager.adapter?.itemCount ?: 0) <= 1 -> View.GONE
				isLocked -> View.INVISIBLE
				else -> View.VISIBLE
			}
		}
	}

	private fun onPageChanged(position: Int) {
		viewBinding?.toolbar?.invalidateMenu()
		settings.lastDetailsTab = position
	}

	private fun onNewEpisodesChanged(counter: Int) {
		val tab = viewBinding?.tabs?.getTabAt(0) ?: return
		if (counter == 0) {
			tab.removeBadge()
		} else {
			val badge = tab.orCreateBadge
			badge.number = counter
		}
	}

	companion object {

		const val TAB_CHAPTERS = 0
		const val TAB_PAGES = 1
		const val TAB_BOOKMARKS = 2
		const val KEY_EXPANDED = "expanded"
	}
}
