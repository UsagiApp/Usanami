package org.draken.usanami.details.ui.pager

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import org.draken.usanami.R
import org.draken.usanami.details.ui.pager.bookmarks.BookmarksFragment
import org.draken.usanami.details.ui.pager.episodes.EpisodesFragment
import org.draken.usanami.details.ui.pager.pages.PagesFragment

class EpisodesPagesAdapter : FragmentStateAdapter, TabLayoutMediator.TabConfigurationStrategy {

	val isPagesTabEnabled: Boolean
	private val isClassicUi: Boolean

	constructor(
		fragment: Fragment,
		isPagesTabEnabled: Boolean,
		isClassicUi: Boolean,
	) : super(fragment) {
		this.isPagesTabEnabled = isPagesTabEnabled
		this.isClassicUi = isClassicUi
	}

	constructor(
		activity: FragmentActivity,
		isPagesTabEnabled: Boolean,
		isClassicUi: Boolean,
	) : super(activity) {
		this.isPagesTabEnabled = isPagesTabEnabled
		this.isClassicUi = isClassicUi
	}

	override fun getItemCount(): Int = if (isPagesTabEnabled) 3 else 2

	override fun createFragment(position: Int): Fragment = when (position) {
		0 -> EpisodesFragment()
		1 -> if (isPagesTabEnabled) PagesFragment() else BookmarksFragment()
		2 -> BookmarksFragment()
		else -> throw IllegalArgumentException("Invalid position $position")
	}

	override fun onConfigureTab(tab: TabLayout.Tab, position: Int) {
		if (isClassicUi) {
			tab.setText(
				when (position) {
					0 -> R.string.episodes
					1 -> if (isPagesTabEnabled) R.string.pages else R.string.bookmarks
					2 -> R.string.bookmarks
					else -> 0
				},
			)
		} else {
			tab.setIcon(
				when (position) {
					0 -> R.drawable.ic_list
					1 -> if (isPagesTabEnabled) R.drawable.ic_grid else R.drawable.ic_bookmark
					2 -> R.drawable.ic_bookmark
					else -> 0
				},
			)
		}
	}
}
