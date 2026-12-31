package org.draken.usanami.details.ui.pager

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SearchView
import androidx.core.view.MenuProvider
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import com.google.android.material.slider.TickVisibilityMode
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.util.ext.setValueRounded
import org.draken.usanami.core.util.progress.IntPercentLabelFormatter
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet.Companion.TAB_BOOKMARKS
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet.Companion.TAB_CHAPTERS
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet.Companion.TAB_PAGES
import java.lang.ref.WeakReference

/** Lets the episodes menu lock the surrounding sheet (inline or dialog) while a search/slider is open. */
interface EpisodesSheetController {
	fun expandAndLock()
	fun unlock()
}

class EpisodePagesMenuProvider(
	private val viewModel: EpisodesPagesViewModel,
	private val sheet: EpisodesSheetController,
	private val pager: ViewPager2,
	private val settings: AppSettings,
) : OnBackPressedCallback(false), MenuProvider, SearchView.OnQueryTextListener, MenuItem.OnActionExpandListener,
	Slider.OnChangeListener {

	private var expandedItemRef: WeakReference<MenuItem>? = null

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		val tab = getCurrentTab()
		when (tab) {
			TAB_CHAPTERS -> {
				menuInflater.inflate(R.menu.opt_chapters, menu)
				menu.findItem(R.id.action_search)?.run {
					setOnActionExpandListener(this@EpisodePagesMenuProvider)
					(actionView as? SearchView)?.setupEpisodesSearchView()
				}
				menu.findItem(R.id.action_search)?.isVisible = viewModel.emptyReason.value == null
				menu.findItem(R.id.action_reversed)?.isChecked = viewModel.isEpisodesReversed.value == true
				menu.findItem(R.id.action_grid_view)?.isChecked = viewModel.isEpisodesInGridView.value == true
				menu.findItem(R.id.action_downloaded)?.let { menuItem ->
					menuItem.isVisible = viewModel.mangaDetails.value?.local != null
					menuItem.isChecked = viewModel.isDownloadedOnly.value == true
				}
			}

			TAB_PAGES, TAB_BOOKMARKS -> {
				menuInflater.inflate(R.menu.opt_pages, menu)
				menu.findItem(R.id.action_grid_size)?.run {
					setOnActionExpandListener(this@EpisodePagesMenuProvider)
					(actionView as? Slider)?.setupPagesSizeSlider()
				}
			}
		}
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean = when (menuItem.itemId) {
		R.id.action_reversed -> {
			viewModel.setEpisodesReversed(!menuItem.isChecked)
			true
		}

		R.id.action_grid_view -> {
			viewModel.setEpisodesInGridView(!menuItem.isChecked)
			true
		}

		R.id.action_downloaded -> {
			viewModel.isDownloadedOnly.value = !menuItem.isChecked
			true
		}

		else -> false
	}

	override fun handleOnBackPressed() {
		expandedItemRef?.get()?.collapseActionView()
	}

	override fun onMenuItemActionExpand(item: MenuItem): Boolean {
		expandedItemRef = WeakReference(item)
		sheet.expandAndLock()
		isEnabled = true
		return true
	}

	override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
		expandedItemRef = null
		isEnabled = false
		(item.actionView as? SearchView)?.setQuery("", false)
		viewModel.performEpisodeSearch(null)
		sheet.unlock()
		return true
	}

	override fun onQueryTextSubmit(query: String?): Boolean = false

	override fun onQueryTextChange(newText: String?): Boolean {
		viewModel.performEpisodeSearch(newText)
		return true
	}

	override fun onValueChange(slider: Slider, value: Float, fromUser: Boolean) {
		if (fromUser) {
			settings.gridSizePages = value.toInt()
		}
	}

	private fun SearchView.setupEpisodesSearchView() {
		setOnQueryTextListener(this@EpisodePagesMenuProvider)
		setIconifiedByDefault(false)
		queryHint = context.getString(R.string.search_episodes)
	}

	private fun Slider.setupPagesSizeSlider() {
		valueFrom = 50f
		valueTo = 150f
		stepSize = 5f
		tickVisibilityMode = TickVisibilityMode.TICK_VISIBILITY_HIDDEN
		labelBehavior = LabelFormatter.LABEL_FLOATING
		setLabelFormatter(IntPercentLabelFormatter(context))
		setValueRounded(settings.gridSizePages.toFloat())
		addOnChangeListener(this@EpisodePagesMenuProvider)
	}

	private fun getCurrentTab(): Int {
		var page = pager.currentItem
		if (page > 0 && pager.adapter?.itemCount == 2) { // no Pages page
			page++ // shift
		}
		return page
	}
}
