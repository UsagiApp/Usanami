package org.draken.usanami.details.ui.pager.episodes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.draken.usanami.R
import org.draken.usanami.core.nav.ReaderIntent
import org.draken.usanami.core.nav.dismissParentDialog
import org.draken.usanami.core.nav.router
import org.draken.usanami.core.ui.BaseFragment
import org.draken.usanami.core.ui.list.ListSelectionController
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.util.PagerNestedScrollHelper
import org.draken.usanami.core.ui.util.RecyclerViewOwner
import org.draken.usanami.core.ui.widgets.ChipsView
import org.draken.usanami.core.util.RecyclerViewScrollCallback
import org.draken.usanami.core.util.ext.findAppCompatDelegate
import org.draken.usanami.core.util.ext.findParentCallback
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.setTextAndVisible
import org.draken.usanami.databinding.FragmentEpisodesBinding
import org.draken.usanami.details.ui.adapter.EpisodesAdapter
import org.draken.usanami.details.ui.adapter.EpisodesSelectionDecoration
import org.draken.usanami.details.ui.model.EpisodeListItem
import org.draken.usanami.details.ui.pager.EpisodesPagesViewModel
import org.draken.usanami.details.ui.withVolumeHeaders
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.ui.adapter.TypedListSpacingDecoration
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.reader.ui.ReaderNavigationCallback
import org.draken.usanami.reader.ui.ReaderState
import kotlin.math.roundToInt

@AndroidEntryPoint
class EpisodesFragment :
	BaseFragment<FragmentEpisodesBinding>(),
	OnListItemClickListener<EpisodeListItem>,
	RecyclerViewOwner,
	ChipsView.OnChipClickListener {

	private val viewModel by EpisodesPagesViewModel.ActivityVMLazy(this)

	private var chaptersAdapter: EpisodesAdapter? = null
	private var selectionController: ListSelectionController? = null

	override val recyclerView: RecyclerView?
		get() = viewBinding?.recyclerViewEpisodes

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	) = FragmentEpisodesBinding.inflate(inflater, container, false)

	override fun onViewBindingCreated(binding: FragmentEpisodesBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		val isClassic = activity is org.draken.usanami.details.ui.DetailsClassicActivity
		chaptersAdapter = EpisodesAdapter(this)
		selectionController = ListSelectionController(
			appCompatDelegate = checkNotNull(findAppCompatDelegate()),
			decoration = EpisodesSelectionDecoration(binding.root.context),
			registryOwner = this,
			callback = EpisodesSelectionCallback(viewModel, router, binding.recyclerViewEpisodes),
		)
		viewModel.isEpisodesInGridView.observe(viewLifecycleOwner) { chaptersInGridView ->
			binding.recyclerViewEpisodes.layoutManager = if (chaptersInGridView) {
				GridLayoutManager(context, EpisodeGridSpanHelper.getSpanCount(binding.recyclerViewEpisodes)).apply {
					spanSizeLookup = EpisodeGridSpanHelper.SpanSizeLookup(binding.recyclerViewEpisodes)
				}
			} else {
				LinearLayoutManager(context)
			}
		}
		with(binding.recyclerViewEpisodes) {
			addItemDecoration(TypedListSpacingDecoration(context, true))
			checkNotNull(selectionController).attachToRecyclerView(this)
			setHasFixedSize(true)
			PagerNestedScrollHelper(this).bind(viewLifecycleOwner)
			adapter = chaptersAdapter
			EpisodeGridSpanHelper.attach(this)
		}
		if (isClassic) {
			binding.scrollViewFilter.isGone = true
		} else {
			binding.chipsFilter.onChipClickListener = this
			viewModel.quickFilter.observe(viewLifecycleOwner, this::onFilterChanged)
		}
		viewModel.isLoading.observe(viewLifecycleOwner, this::onLoadingStateChanged)
		viewModel.episodes
			.map { it.withVolumeHeaders(requireContext()) }
			.flowOn(Dispatchers.Default)
			.observe(viewLifecycleOwner, this::onEpisodesChanged)
		viewModel.emptyReason.observe(viewLifecycleOwner) {
			binding.textViewHolder.setTextAndVisible(it?.msgResId ?: 0)
		}
	}

	override fun onDestroyView() {
		chaptersAdapter = null
		selectionController = null
		super.onDestroyView()
	}

	override fun onItemClick(item: EpisodeListItem, view: View) {
		if (selectionController?.onItemClick(item.chapter.id) == true) {
			return
		}
		val listener = findParentCallback(ReaderNavigationCallback::class.java)
		if (listener != null && listener.onEpisodeSelected(item.chapter)) {
			dismissParentDialog()
		} else {
			router.openReader(
				ReaderIntent.Builder(view.context)
					.manga(viewModel.getMediaOrNull() ?: return)
					.state(ReaderState(item.chapter.id, 0, 0))
					.build(),
			)
		}
	}

	override fun onItemLongClick(item: EpisodeListItem, view: View): Boolean {
		return selectionController?.onItemLongClick(view, item.chapter.id) == true
	}

	override fun onItemContextClick(item: EpisodeListItem, view: View): Boolean {
		return selectionController?.onItemContextClick(view, item.chapter.id) == true
	}

	override fun onChipClick(chip: Chip, data: Any?) {
		if (data !is ListFilterOption.Branch) return
		viewModel.setSelectedBranch(data.titleText)
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat
	): WindowInsetsCompat {
		viewBinding?.run {
			val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
			recyclerViewEpisodes.updatePadding(
				left = bars.left,
				right = bars.right,
				bottom = bars.bottom,
			)
			chipsFilter.updatePadding(
				left = bars.left,
				right = bars.right,
			)
		}
		return WindowInsetsCompat.CONSUMED
	}

	private fun onEpisodesChanged(list: List<ListModel>) {
		val adapter = chaptersAdapter ?: return
		if (adapter.itemCount == 0) {
			val position = list.indexOfFirst { it is EpisodeListItem && it.isCurrent } - 1
			if (position > 0) {
				val offset = (resources.getDimensionPixelSize(R.dimen.chapter_list_item_height) * 0.6).roundToInt()
				adapter.setItems(
					list,
					RecyclerViewScrollCallback(requireViewBinding().recyclerViewEpisodes, position, offset),
				)
			} else {
				adapter.items = list
			}
		} else {
			adapter.items = list
		}
	}

	private fun onFilterChanged(list: List<ChipsView.ChipModel>) {
		viewBinding?.chipsFilter?.run {
			setChips(list)
			isGone = list.isEmpty()
		}
	}

	private fun onLoadingStateChanged(isLoading: Boolean) {
		requireViewBinding().progressBar.isVisible = isLoading
	}
}
