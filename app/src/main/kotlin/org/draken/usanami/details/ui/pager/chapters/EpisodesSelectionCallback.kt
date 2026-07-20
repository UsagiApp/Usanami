package org.draken.usanami.details.ui.pager.episodes

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.view.ActionMode
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import org.draken.usanami.R
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.ui.list.BaseListSelectionCallback
import org.draken.usanami.core.ui.list.ListSelectionController
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.toCollection
import org.draken.usanami.core.util.ext.toSet
import org.draken.usanami.details.ui.pager.EpisodesPagesViewModel
import org.draken.usanami.local.ui.LocalEpisodesRemoveService

class EpisodesSelectionCallback(
	private val viewModel: EpisodesPagesViewModel,
	private val router: AppRouter,
	recyclerView: RecyclerView,
) : BaseListSelectionCallback(recyclerView) {

	override fun onCreateActionMode(
		controller: ListSelectionController,
		menuInflater: MenuInflater,
		menu: Menu
	): Boolean {
		menuInflater.inflate(R.menu.mode_chapters, menu)
		return true
	}

	override fun onPrepareActionMode(controller: ListSelectionController, mode: ActionMode?, menu: Menu): Boolean {
		val selectedIds = controller.peekCheckedIds()
		val allItems = viewModel.episodes.value
		val items = allItems.withIndex().filter { it.value.chapter.id in selectedIds }
		var canSave = true
		var canDelete = true
		items.forEach { (_, x) ->
			val isLocal = x.isDownloaded || x.chapter.source == LocalMediaSource
			if (isLocal) canSave = false else canDelete = false
		}
		menu.findItem(R.id.action_save).isVisible = canSave
		menu.findItem(R.id.action_delete).isVisible = canDelete
		menu.findItem(R.id.action_select_all).isVisible = items.size < allItems.size
		menu.findItem(R.id.action_mark_current).isVisible = items.size == 1
		mode?.title = items.size.toString()
		var hasGap = false
		for (i in 0 until items.size - 1) {
			if (items[i].index + 1 != items[i + 1].index) {
				hasGap = true
				break
			}
		}
		menu.findItem(R.id.action_select_range).isVisible = hasGap
		return true
	}

	override fun onActionItemClicked(controller: ListSelectionController, mode: ActionMode?, item: MenuItem): Boolean {
		return when (item.itemId) {
			R.id.action_save -> {
				val snapshot = controller.snapshot()
				mode?.finish()
				if (snapshot.isNotEmpty()) {
					router.askForDownloadOverMeteredNetwork {
						viewModel.download(snapshot, it)
					}
				}
				true
			}

			R.id.action_delete -> {
				val ids = controller.peekCheckedIds()
				val manga = viewModel.getMediaOrNull()
				when {
					ids.isEmpty() || manga == null -> Unit
					ids.size == manga.episodes?.size -> viewModel.deleteLocal()
					else -> {
						LocalEpisodesRemoveService.start(recyclerView.context, manga, ids.toSet())
						try {
							Snackbar.make(
								recyclerView,
								R.string.chapters_will_removed_background,
								Snackbar.LENGTH_LONG,
							).show()
						} catch (e: IllegalArgumentException) {
							e.printStackTraceDebug()
							Toast.makeText(
								recyclerView.context,
								R.string.chapters_will_removed_background,
								Toast.LENGTH_SHORT,
							).show()
						}
					}
				}
				mode?.finish()
				true
			}

			R.id.action_select_range -> {
				val items = viewModel.episodes.value
				val ids = controller.peekCheckedIds().toCollection(HashSet())
				val buffer = HashSet<Long>()
				var isAdding = false
				for (x in items) {
					if (x.chapter.id in ids) {
						isAdding = true
						if (buffer.isNotEmpty()) {
							ids.addAll(buffer)
							buffer.clear()
						}
					} else if (isAdding) {
						buffer.add(x.chapter.id)
					}
				}
				controller.addAll(ids)
				true
			}

			R.id.action_select_all -> {
				val ids = viewModel.episodes.value.map {
					it.chapter.id
				}
				controller.addAll(ids)
				true
			}

			R.id.action_mark_current -> {
				val ids = controller.peekCheckedIds()
				if (ids.size == 1) {
					viewModel.markEpisodeAsCurrent(ids.first())
				} else {
					return false
				}
				mode?.finish()
				true
			}

			else -> false
		}
	}
}
