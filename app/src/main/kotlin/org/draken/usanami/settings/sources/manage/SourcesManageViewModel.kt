package org.draken.usanami.settings.sources.manage

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.usanami.R
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.removeObserverAsync
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.ui.util.ReversibleHandle
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.explore.data.MediaSourcesRepository
import org.draken.usanami.settings.sources.model.SourceConfigItem
import tsuki.model.MediaSource
import tsuki.util.move
import javax.inject.Inject

@HiltViewModel
class SourcesManageViewModel
	@Inject
	constructor(
		private val database: MediaDatabase,
		private val settings: AppSettings,
		private val repository: MediaSourcesRepository,
		private val listProducer: SourcesListProducer,
		private val extRuntime: ExtRuntime,
	) : BaseViewModel() {
		val content = listProducer.list
		val onActionDone = MutableEventFlow<ReversibleAction>()
		private var commitJob: Job? = null

		init {
			launchJob(Dispatchers.Default) {
				database.invalidationTracker.addObserver(listProducer)
			}
		}

		override fun onCleared() {
			super.onCleared()
			database.invalidationTracker.removeObserverAsync(listProducer)
		}

		fun saveSourcesOrder(snapshot: List<SourceConfigItem>) {
			val prevJob = commitJob
			commitJob =
				launchJob(Dispatchers.Default) {
					prevJob?.cancelAndJoin()
					val newSourcesList =
						snapshot.mapNotNull { x ->
							if (x is SourceConfigItem.SourceItem && x.isDraggable) {
								x.source
							} else {
								null
							}
						}
					repository.setPositions(newSourcesList)
					listProducer.refresh()
				}
		}

		fun setSuspend(isSuspend: Boolean) {
			listProducer.isSuspend = isSuspend
		}

		fun canReorder(
			oldPos: Int,
			newPos: Int,
		): Boolean {
			val snapshot = content.value
			val oldPosItem = snapshot.getOrNull(oldPos) as? SourceConfigItem.SourceItem ?: return false
			val newPosItem = snapshot.getOrNull(newPos) as? SourceConfigItem.SourceItem ?: return false
			return oldPosItem.isEnabled && newPosItem.isEnabled && oldPosItem.isPinned == newPosItem.isPinned
		}

		fun setEnabled(
			source: MediaSource,
			isEnabled: Boolean,
		) {
			launchJob(Dispatchers.Default) {
				val rollback = repository.setSourcesEnabled(setOf(source), isEnabled)
				extRuntime.ensureReady(forceRefresh = true)
				if (!isEnabled) {
					val synchronizedRollback =
						ReversibleHandle {
							rollback.reverse()
							extRuntime.ensureReady(forceRefresh = true)
						}
					onActionDone.call(ReversibleAction(R.string.source_disabled, synchronizedRollback))
				}
			}
		}

		fun setPinned(
			source: MediaSource,
			isPinned: Boolean,
		) {
			launchJob(Dispatchers.Default) {
				val rollback = repository.setIsPinned(setOf(source), isPinned)
				val message = if (isPinned) R.string.source_pinned else R.string.source_unpinned
				onActionDone.call(ReversibleAction(message, rollback))
			}
		}

		fun bringToTop(source: MediaSource) {
			val snapshot = content.value
			launchJob(Dispatchers.Default) {
				var oldPos = -1
				var newPos = -1
				for ((i, x) in snapshot.withIndex()) {
					if (x !is SourceConfigItem.SourceItem) {
						continue
					}
					if (newPos == -1) {
						newPos = i
					}
					if (x.source == source) {
						oldPos = i
						break
					}
				}
				@Suppress("KotlinConstantConditions")
				if (oldPos != -1 && newPos != -1) {
					reorderSources(oldPos, newPos)
					val revert =
						ReversibleAction(R.string.moved_to_top) {
							reorderSources(newPos, oldPos)
						}
					commitJob?.join()
					onActionDone.call(revert)
				}
			}
		}

		fun disableAll() {
			launchJob(Dispatchers.Default) {
				repository.disableAllSources()
				extRuntime.ensureReady(forceRefresh = true)
			}
		}

		fun performSearch(query: String?) {
			listProducer.setQuery(query?.trim().orEmpty())
		}

		fun onTipClosed(item: SourceConfigItem.Tip) {
			launchJob(Dispatchers.Default) {
				settings.closeTip(item.key)
			}
		}

		private fun reorderSources(
			oldPos: Int,
			newPos: Int,
		) {
			val snapshot = content.value.toMutableList()
			if ((snapshot[oldPos] as? SourceConfigItem.SourceItem)?.isDraggable != true) {
				return
			}
			if ((snapshot[newPos] as? SourceConfigItem.SourceItem)?.isDraggable != true) {
				return
			}
			snapshot.move(oldPos, newPos)
			saveSourcesOrder(snapshot)
		}
	}
