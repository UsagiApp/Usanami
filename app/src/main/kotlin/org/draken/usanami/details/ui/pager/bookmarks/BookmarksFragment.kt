package org.draken.usanami.details.ui.pager.bookmarks

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.view.ActionMode
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.bookmarks.ui.BookmarksSelectionDecoration
import org.draken.usanami.bookmarks.ui.adapter.BookmarksAdapter
import org.draken.usanami.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usanami.core.nav.ReaderIntent
import org.draken.usanami.core.nav.dismissParentDialog
import org.draken.usanami.core.nav.router
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.BaseFragment
import org.draken.usanami.core.ui.list.ListSelectionController
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.util.PagerNestedScrollHelper
import org.draken.usanami.core.ui.util.RecyclerViewOwner
import org.draken.usanami.core.ui.util.ReversibleActionObserver
import org.draken.usanami.core.util.ext.consumeAllSystemBarsInsets
import org.draken.usanami.core.util.ext.findAppCompatDelegate
import org.draken.usanami.core.util.ext.findParentCallback
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.core.util.ext.systemBarsInsets
import org.draken.usanami.databinding.FragmentMediaBookmarksBinding
import org.draken.usanami.details.ui.pager.EpisodesPagesViewModel
import org.draken.usanami.list.ui.GridSpanResolver
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.TypedListSpacingDecoration
import org.draken.usanami.reader.ui.PageSaveHelper
import org.draken.usanami.reader.ui.ReaderNavigationCallback
import org.draken.usanami.reader.ui.ReaderState
import javax.inject.Inject

@AndroidEntryPoint
class BookmarksFragment : BaseFragment<FragmentMediaBookmarksBinding>(),
	OnListItemClickListener<Bookmark>,
	RecyclerViewOwner,
	ListSelectionController.Callback {

	private val activityViewModel by EpisodesPagesViewModel.ActivityVMLazy(this)
	private val viewModel by viewModels<BookmarksViewModel>()

	@Inject
	lateinit var settings: AppSettings

	@Inject
	lateinit var pageSaveHelperFactory: PageSaveHelper.Factory

	override val recyclerView: RecyclerView?
		get() = viewBinding?.recyclerView

	private lateinit var pageSaveHelper: PageSaveHelper
	private var bookmarksAdapter: BookmarksAdapter? = null
	private var videoBookmarksAdapter: VideoBookmarksAdapter? = null
	private var videoMode = false
	private var spanResolver: GridSpanResolver? = null
	private var selectionController: ListSelectionController? = null

	private val spanSizeLookup = SpanSizeLookup()
	private val listCommitCallback = Runnable {
		spanSizeLookup.invalidateCache()
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		pageSaveHelper = pageSaveHelperFactory.create(this)
		activityViewModel.mangaDetails.observe(this, viewModel)
	}

	override fun onCreateViewBinding(inflater: LayoutInflater, container: ViewGroup?): FragmentMediaBookmarksBinding {
		return FragmentMediaBookmarksBinding.inflate(inflater, container, false)
	}

	override fun onViewBindingCreated(binding: FragmentMediaBookmarksBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		spanResolver = GridSpanResolver(binding.root.resources)
		selectionController = ListSelectionController(
			appCompatDelegate = checkNotNull(findAppCompatDelegate()),
			decoration = BookmarksSelectionDecoration(binding.root.context),
			registryOwner = this,
			callback = this,
		)
		bookmarksAdapter = BookmarksAdapter(
			clickListener = this@BookmarksFragment,
			headerClickListener = null,
		)
		videoBookmarksAdapter = VideoBookmarksAdapter(
			onClick = { row -> openVideoBookmark(row) },
			onDelete = { row -> viewModel.deleteVideoBookmark(row) },
		)
		binding.tvEmpty.text = getString(R.string.no_bookmarks_yet) +
			"\n" + getString(R.string.no_bookmarks_summary)
		viewModel.gridScale.observe(viewLifecycleOwner, ::onGridScaleChanged) // before rv initialization
		with(binding.recyclerView) {
			addItemDecoration(TypedListSpacingDecoration(context, false))
			setHasFixedSize(true)
			PagerNestedScrollHelper(this).bind(viewLifecycleOwner)
			adapter = bookmarksAdapter
			addOnLayoutChangeListener(spanResolver)
			(layoutManager as GridLayoutManager).let {
				it.spanSizeLookup = spanSizeLookup
				it.spanCount = checkNotNull(spanResolver).spanCount
			}
			selectionController?.attachToRecyclerView(this)
		}
		viewModel.content.observe(viewLifecycleOwner) { bookmarksAdapter?.setItems(it, listCommitCallback) }

		viewModel.onError.observeEvent(
			viewLifecycleOwner,
			SnackbarErrorObserver(binding.recyclerView, this),
		)
		viewModel.onActionDone.observeEvent(viewLifecycleOwner, ReversibleActionObserver(binding.recyclerView))
		viewModel.isVideoMedia.observe(viewLifecycleOwner) { isVideo -> applyMediaMode(isVideo) }
		viewModel.videoBookmarks.observe(viewLifecycleOwner) { rows -> onVideoBookmarksChanged(rows) }
	}

	override fun onResume() {
		super.onResume()
		if (videoMode) {
			viewModel.reloadVideoBookmarks()
		}
	}

	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat {
		val barsInsets = insets.systemBarsInsets
		viewBinding?.recyclerView?.setPadding(
			barsInsets.left,
			barsInsets.top,
			barsInsets.right,
			barsInsets.bottom,
		)
		return insets.consumeAllSystemBarsInsets()
	}

	override fun onDestroyView() {
		spanResolver = null
		bookmarksAdapter = null
		videoBookmarksAdapter = null
		selectionController = null
		spanSizeLookup.invalidateCache()
		super.onDestroyView()
	}

	/** Video (anime) media use in-player bookmarks instead of reader page bookmarks. */
	private fun applyMediaMode(isVideo: Boolean) {
		videoMode = isVideo
		val binding = viewBinding ?: return
		if (isVideo) {
			binding.recyclerView.layoutManager = LinearLayoutManager(binding.recyclerView.context)
			binding.recyclerView.adapter = videoBookmarksAdapter
			viewModel.reloadVideoBookmarks()
			updateVideoEmptyState()
		} else {
			binding.recyclerView.layoutManager = GridLayoutManager(
				binding.recyclerView.context,
				spanResolver?.spanCount ?: 3,
			).also {
				it.spanSizeLookup = spanSizeLookup
			}
			binding.recyclerView.adapter = bookmarksAdapter
			binding.tvEmpty.visibility = View.GONE
		}
	}

	private fun onVideoBookmarksChanged(rows: List<VideoBookmarkRow>) {
		if (!videoMode) return
		videoBookmarksAdapter?.submit(rows)
		updateVideoEmptyState()
	}

	private fun updateVideoEmptyState() {
		val binding = viewBinding ?: return
		if (!videoMode) {
			binding.tvEmpty.visibility = View.GONE
			return
		}
		val empty = (videoBookmarksAdapter?.itemCount ?: 0) == 0
		binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
	}

	private fun openVideoBookmark(row: VideoBookmarkRow) {
		val media = activityViewModel.getMediaOrNull() ?: return
		val builder = ReaderIntent.Builder(requireContext())
			.manga(media)
			.seekTo(row.bookmark.positionMs)
		if (row.episodeId > 0L) {
			builder.state(ReaderState(row.episodeId, 0, 0))
		}
		router.openReader(builder.build())
		dismissParentDialog()
	}

	override fun onItemClick(item: Bookmark, view: View) {
		if (selectionController?.onItemClick(item.pageId) == true) {
			return
		}
		val listener = findParentCallback(ReaderNavigationCallback::class.java)
		if (listener != null && listener.onBookmarkSelected(item)) {
			dismissParentDialog()
		} else {
			val intent = ReaderIntent.Builder(view.context)
				.manga(activityViewModel.getMediaOrNull() ?: return)
				.bookmark(item)
				.incognito()
				.build()
			router.openReader(intent)
		}
	}

	override fun onItemLongClick(item: Bookmark, view: View): Boolean {
		return selectionController?.onItemLongClick(view, item.pageId) == true
	}

	override fun onItemContextClick(item: Bookmark, view: View): Boolean {
		return selectionController?.onItemContextClick(view, item.pageId) == true
	}

	override fun onSelectionChanged(controller: ListSelectionController, count: Int) {
		requireViewBinding().recyclerView.invalidateItemDecorations()
	}

	override fun onCreateActionMode(
		controller: ListSelectionController,
		menuInflater: MenuInflater,
		menu: Menu,
	): Boolean {
		menuInflater.inflate(R.menu.mode_bookmarks, menu)
		return true
	}

	override fun onActionItemClicked(
		controller: ListSelectionController,
		mode: ActionMode?,
		item: MenuItem,
	): Boolean {
		return when (item.itemId) {
			R.id.action_remove -> {
				val ids = selectionController?.snapshot() ?: return false
				viewModel.removeBookmarks(ids)
				mode?.finish()
				true
			}

			R.id.action_save -> {
				viewModel.savePages(pageSaveHelper, selectionController?.snapshot() ?: return false)
				mode?.finish()
				true
			}

			else -> false
		}
	}

	private fun onGridScaleChanged(scale: Float) {
		spanSizeLookup.invalidateCache()
		spanResolver?.setGridSize(scale, requireViewBinding().recyclerView)
	}

	private inner class SpanSizeLookup : GridLayoutManager.SpanSizeLookup() {

		init {
			isSpanIndexCacheEnabled = true
			isSpanGroupIndexCacheEnabled = true
		}

		override fun getSpanSize(position: Int): Int {
			val total = (viewBinding?.recyclerView?.layoutManager as? GridLayoutManager)?.spanCount ?: return 1
			return when (bookmarksAdapter?.getItemViewType(position)) {
				ListItemType.PAGE_THUMB.ordinal -> 1
				else -> total
			}
		}

		fun invalidateCache() {
			invalidateSpanGroupIndexCache()
			invalidateSpanIndexCache()
		}
	}
}

