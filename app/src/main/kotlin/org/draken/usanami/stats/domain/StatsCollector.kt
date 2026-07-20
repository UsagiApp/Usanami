package org.draken.usanami.stats.domain

import androidx.collection.LongSparseArray
import androidx.collection.set
import dagger.hilt.android.ViewModelLifecycle
import dagger.hilt.android.scopes.ViewModelScoped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.util.RetainedLifecycleCoroutineScope
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.util.runCatchingCancellable
import org.draken.usanami.reader.ui.ReaderState
import org.draken.usanami.stats.data.StatsEntity
import javax.inject.Inject

@ViewModelScoped
class StatsCollector @Inject constructor(
	private val db: MediaDatabase,
	private val settings: AppSettings,
	lifecycle: ViewModelLifecycle,
) {

	private val viewModelScope = RetainedLifecycleCoroutineScope(lifecycle)
	private val stats = LongSparseArray<Entry>(1)

	@Synchronized
	fun onStateChanged(mediaId: Long, state: ReaderState) {
		if (!settings.isStatsEnabled) {
			return
		}
		val now = System.currentTimeMillis()
		val entry = stats[mediaId]
		if (entry == null) {
			stats[mediaId] = Entry(
				state = state,
				stats = StatsEntity(
					mediaId = mediaId,
					startedAt = now,
					duration = 0,
					pages = 0,
				),
			)
			return
		}
		val pagesDelta = if (entry.state.page != state.page || entry.state.episodeId != state.episodeId) 1 else 0
		val newEntry = entry.copy(
			stats = StatsEntity(
				mediaId = mediaId,
				startedAt = entry.stats.startedAt,
				duration = now - entry.stats.startedAt,
				pages = entry.stats.pages + pagesDelta,
			),
		)
		stats[mediaId] = newEntry
		commit(newEntry.stats)
	}

	@Synchronized
	fun onPause(mediaId: Long) {
		stats.remove(mediaId)
	}

	private fun commit(entity: StatsEntity) {
		viewModelScope.launch(Dispatchers.Default) {
			runCatchingCancellable {
				db.getStatsDao().upsert(entity)
			}.onFailure { e ->
				e.printStackTraceDebug()
			}
		}
	}

	private data class Entry(
		val state: ReaderState,
		val stats: StatsEntity,
	)
}
