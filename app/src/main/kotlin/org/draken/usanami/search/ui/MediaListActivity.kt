package org.draken.usanami.search.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.drawable.toDrawable
import androidx.core.os.bundleOf
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.google.android.material.appbar.AppBarLayout
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.usanami.R
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.MediaSource
import org.draken.usanami.core.model.UnresolvedMediaSource
import org.draken.usanami.core.model.getSummary
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.model.parcelable.ParcelableMediaListFilter
import org.draken.usanami.core.model.resolve
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.nav.router
import org.draken.usanami.core.ui.BaseActivity
import org.draken.usanami.core.ui.model.titleRes
import org.draken.usanami.core.util.ViewBadge
import org.draken.usanami.core.util.ext.consumeSystemBarsInsets
import org.draken.usanami.core.util.ext.end
import org.draken.usanami.core.util.ext.getParcelableExtraCompat
import org.draken.usanami.core.util.ext.getSerializableExtraCompat
import org.draken.usanami.core.util.ext.getThemeColor
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.setTextAndVisible
import org.draken.usanami.core.util.ext.start
import org.draken.usanami.databinding.ActivityMediaListBinding
import org.draken.usanami.filter.ui.FilterCoordinator
import org.draken.usanami.filter.ui.FilterHeaderFragment
import org.draken.usanami.filter.ui.sheet.FilterSheetFragment
import org.draken.usanami.list.ui.preview.PreviewFragment
import org.draken.usanami.local.ui.LocalListFragment
import org.draken.usanami.main.ui.owners.AppBarOwner
import tsuki.model.Media
import tsuki.model.MediaListFilter
import tsuki.model.MediaSource
import tsuki.model.SortOrder
import org.draken.usanami.remotelist.ui.RemoteListFragment
import javax.inject.Inject
import org.draken.tsukimix.core.parser.external.model.Anime as ExternalSource
import kotlin.math.absoluteValue
import com.google.android.material.R as materialR

@AndroidEntryPoint
class MediaListActivity :
	BaseActivity<ActivityMediaListBinding>(),
	AppBarOwner, View.OnClickListener,
	FilterCoordinator.Owner,
	AppBarLayout.OnOffsetChangedListener {

	override val appBar: AppBarLayout
		get() = viewBinding.appbar

	override val filterCoordinator: FilterCoordinator
		get() = checkNotNull(findFilterOwner()) {
			"Cannot find FilterCoordinator.Owner fragment in ${supportFragmentManager.fragments}"
		}.filterCoordinator

	private lateinit var source: MediaSource

	@Inject
	lateinit var extRuntime: ExtRuntime

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityMediaListBinding.inflate(layoutInflater))
		val filter = intent.getParcelableExtraCompat<ParcelableMediaListFilter>(AppRouter.KEY_FILTER)?.filter
		val sortOrder = intent.getSerializableExtraCompat<SortOrder>(AppRouter.KEY_SORT_ORDER)
		source = resolve(MediaSource(intent.getStringExtra(AppRouter.KEY_SOURCE)))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		if (viewBinding.containerFilterHeader != null) {
			viewBinding.appbar.addOnOffsetChangedListener(this)
		}
		viewBinding.buttonOrder?.setOnClickListener(this)
		title = source.getTitle(this)
		initList(source, filter, sortOrder)
	}

	override fun onResume() {
		super.onResume()
		// should resolve source again after restart / crash
		val active = resolve(source.resolve())
		if (active.name != source.name || source is UnresolvedMediaSource) {
			source = active
			title = source.getTitle(this)
			reload(source)
		}
	}

	private fun reload(source: MediaSource) {
		supportFragmentManager.commit {
			setReorderingAllowed(true)
			replace(R.id.container, RemoteListFragment.newInstance(source))
			if (viewBinding.containerFilterHeader != null) {
				replace(R.id.container_filter_header, FilterHeaderFragment::class.java, null)
			}
			if (viewBinding.containerSide != null) {
				replace(R.id.container_side, FilterSheetFragment::class.java, null)
			}
			runOnCommit { findFilterOwner()?.let { initFilter(it) } }
		}
	}

	private fun resolve(source: MediaSource): MediaSource = (source as? ExternalSource)?.let(extRuntime::resolve) ?: source

	override fun isNsfwContent(): Flow<Boolean> = flowOf(source.isNsfw())

	override fun onOffsetChanged(appBarLayout: AppBarLayout, verticalOffset: Int) {
		val container = viewBinding.containerFilterHeader ?: return
		container.background = if (verticalOffset.absoluteValue < appBarLayout.totalScrollRange) {
			container.context.getThemeColor(materialR.attr.backgroundColor).toDrawable()
		} else {
			viewBinding.collapsingToolbarLayout?.contentScrim
		}
	}

	/**
	 * Only for landscape
	 */
	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		viewBinding.cardSide?.updateLayoutParams<ViewGroup.MarginLayoutParams> {
			marginEnd = barsInsets.end(v) + resources.getDimensionPixelOffset(R.dimen.side_card_offset)
			topMargin = barsInsets.top + resources.getDimensionPixelOffset(R.dimen.grid_spacing_outer_double)
			bottomMargin = barsInsets.bottom + resources.getDimensionPixelOffset(R.dimen.side_card_offset)
		}
		viewBinding.appbar.updatePaddingRelative(
			top = barsInsets.top,
			end = if (viewBinding.cardSide == null) barsInsets.end(v) else 0,
			start = barsInsets.start(v),
		)
		return insets.consumeSystemBarsInsets(v, top = true, end = true)
	}

	override fun onClick(v: View) {
		when (v.id) {
			R.id.button_order -> router.showFilterSheet()
		}
	}

	fun showPreview(manga: Media): Boolean = setSideFragment(
		PreviewFragment::class.java,
		bundleOf(AppRouter.KEY_MANGA to ParcelableMedia(manga)),
	)

	fun hidePreview() = setSideFragment(FilterSheetFragment::class.java, null)

	private fun initList(source: MediaSource, filter: MediaListFilter?, sortOrder: SortOrder?) {
		val fm = supportFragmentManager
		val existingFragment = fm.findFragmentById(R.id.container)
		if (existingFragment is FilterCoordinator.Owner) {
			initFilter(existingFragment)
		} else {
			fm.commit {
				setReorderingAllowed(true)
				val fragment = if (source == LocalMediaSource) {
					LocalListFragment()
				} else {
					RemoteListFragment.newInstance(source)
				}
				replace(R.id.container, fragment)
				runOnCommit { initFilter(fragment) }
				if (filter != null || sortOrder != null) {
					runOnCommit(ApplyFilterRunnable(fragment, filter, sortOrder))
				}
			}
		}
	}

	private fun initFilter(filterOwner: FilterCoordinator.Owner) {
		if (viewBinding.containerSide != null) {
			if (supportFragmentManager.findFragmentById(R.id.container_side) == null) {
				setSideFragment(FilterSheetFragment::class.java, null)
			}
		} else if (viewBinding.containerFilterHeader != null) {
			if (supportFragmentManager.findFragmentById(R.id.container_filter_header) == null) {
				supportFragmentManager.commit {
					setReorderingAllowed(true)
					replace(R.id.container_filter_header, FilterHeaderFragment::class.java, null)
				}
			}
		}
		val filter = filterOwner.filterCoordinator
		val chipSort = viewBinding.buttonOrder
		if (chipSort != null) {
			val filterBadge = ViewBadge(chipSort, this)
			filterBadge.setMaxCharacterCount(0)
			filter.observe().observe(this) { snapshot ->
				chipSort.setTextAndVisible(snapshot.sortOrder.titleRes)
				filterBadge.counter = if (snapshot.listFilter.hasNonSearchOptions()) 1 else 0
			}
		} else {
			filter.observe().map {
				it.listFilter.getSummary()
			}.flowOn(Dispatchers.Default)
				.observe(this) {
					supportActionBar?.subtitle = it
				}
		}
	}

	private fun findFilterOwner(): FilterCoordinator.Owner? {
		return supportFragmentManager.findFragmentById(R.id.container) as? FilterCoordinator.Owner
	}

	private fun setSideFragment(cls: Class<out Fragment>, args: Bundle?) = if (viewBinding.containerSide != null) {
		supportFragmentManager.commit {
			setReorderingAllowed(true)
			replace(R.id.container_side, cls, args)
		}
		true
	} else {
		false
	}

	private class ApplyFilterRunnable(
		private val filterOwner: FilterCoordinator.Owner,
		private val filter: MediaListFilter?,
		private val sortOrder: SortOrder?,
	) : Runnable {

		override fun run() {
			if (sortOrder != null) {
				filterOwner.filterCoordinator.setSortOrder(sortOrder)
			}
			if (filter != null) {
				filterOwner.filterCoordinator.setAdjusted(filter)
			}
		}
	}
}
