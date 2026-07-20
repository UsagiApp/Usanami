package org.draken.usanami.download.ui.dialog

import androidx.collection.ArrayMap
import androidx.collection.ArraySet
import androidx.collection.MutableLongLongMap
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import org.draken.usanami.R
import org.draken.usanami.core.model.getPreferredBranch
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.DownloadFormat
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.require
import org.draken.usanami.download.ui.worker.DownloadTask
import org.draken.usanami.download.ui.worker.DownloadWorker
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.data.LocalStorageManager
import tsuki.model.Media
import tsuki.util.mapToSet
import tsuki.util.runCatchingCancellable
import tsuki.util.sizeOrZero
import tsuki.util.suspendlazy.suspendLazy
import org.draken.usanami.settings.storage.DirectoryModel
import javax.inject.Inject

@HiltViewModel
class DownloadDialogViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val scheduler: DownloadWorker.Scheduler,
	private val localStorageManager: LocalStorageManager,
	private val localMediaRepository: LocalMediaRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val historyRepository: HistoryRepository,
	private val settings: AppSettings,
) : BaseViewModel() {

	val manga = savedStateHandle.require<Array<ParcelableMedia>>(AppRouter.KEY_MANGA).map {
		it.manga
	}
	private val mangaDetails = suspendLazy {
		coroutineScope {
			manga.map { m ->
				async { m.getDetails() }
			}.awaitAll()
		}
	}
	val onScheduled = MutableEventFlow<Boolean>()
	val defaultFormat = MutableStateFlow<DownloadFormat?>(null)
	val availableDestinations = MutableStateFlow(listOf(defaultDestination()))
	val chaptersSelectOptions = MutableStateFlow(
		EpisodeSelectOptions(
			wholeMedia = EpisodesSelectMacro.WholeMedia(0),
			wholeBranch = null,
			firstEpisodes = null,
			unreadEpisodes = null,
		),
	)
	val isOptionsLoading = MutableStateFlow(true)

	init {
		launchJob(Dispatchers.Default) {
			defaultFormat.value = settings.preferredDownloadFormat
		}
		launchJob(Dispatchers.Default) {
			try {
				loadAvailableOptions()
			} finally {
				isOptionsLoading.value = false
			}
		}
		loadAvailableDestinations()
	}

	fun confirm(
		startNow: Boolean,
		chaptersMacro: EpisodesSelectMacro,
		format: DownloadFormat?,
		destination: DirectoryModel?,
		allowMetered: Boolean,
	) {
		launchLoadingJob(Dispatchers.Default) {
			val tasks = mangaDetails.get().map { m ->
				val episodes = checkNotNull(m.episodes) { "Media \"${m.title}\" cannot be loaded" }
				m to DownloadTask(
					mediaId = m.id,
					isPaused = !startNow,
					isSilent = false,
					chaptersIds = chaptersMacro.getEpisodesIds(m.id, episodes)?.toLongArray(),
					destination = destination?.file,
					format = format,
					allowMeteredNetwork = allowMetered,
				)
			}
			scheduler.schedule(tasks)
			onScheduled.call(startNow)
		}
	}

	fun setSelectedBranch(branch: String?) {
		val snapshot = chaptersSelectOptions.value
		chaptersSelectOptions.value = snapshot.copy(
			wholeBranch = snapshot.wholeBranch?.copy(branch),
		)
	}

	fun setFirstEpisodesCount(count: Int) {
		val snapshot = chaptersSelectOptions.value
		chaptersSelectOptions.value = snapshot.copy(
			firstEpisodes = snapshot.firstEpisodes?.copy(count),
		)
	}

	fun setUnreadEpisodesCount(count: Int) {
		val snapshot = chaptersSelectOptions.value
		chaptersSelectOptions.value = snapshot.copy(
			unreadEpisodes = snapshot.unreadEpisodes?.copy(count),
		)
	}

	private fun defaultDestination() = DirectoryModel(
		title = null,
		titleRes = R.string.system_default,
		file = null,
		isRemovable = false,
		isChecked = true,
		isAvailable = true,
	)

	private suspend fun loadAvailableOptions() {
		val details = mangaDetails.get()
		var totalEpisodes = 0
		val branches = ArrayMap<String?, Int>()
		var maxEpisodes = 0
		var maxUnreadEpisodes = 0
		val preferredBranches = ArraySet<String?>(details.size)
		val currentEpisodesIds = MutableLongLongMap(details.size)

		details.forEach { m ->
			val history = historyRepository.getOne(m)
			if (history != null) {
				currentEpisodesIds[m.id] = history.episodeId
				val unreadEpisodesCount = m.episodes?.dropWhile { it.id != history.episodeId }.sizeOrZero()
				maxUnreadEpisodes = maxOf(maxUnreadEpisodes, unreadEpisodesCount)
			} else {
				maxUnreadEpisodes = maxOf(maxUnreadEpisodes, m.episodes.sizeOrZero())
			}
			maxEpisodes = maxOf(maxEpisodes, m.episodes.sizeOrZero())
			preferredBranches.add(m.getPreferredBranch(history))
			m.episodes?.forEach { c ->
				totalEpisodes++
				branches.increment(c.branch)
			}
		}
		val defaultBranch = preferredBranches.firstOrNull()
		chaptersSelectOptions.value = EpisodeSelectOptions(
			wholeMedia = EpisodesSelectMacro.WholeMedia(totalEpisodes),
			wholeBranch = if (branches.size > 1) {
				EpisodesSelectMacro.WholeBranch(
					branches = branches,
					selectedBranch = defaultBranch,
				)
			} else {
				null
			},
			firstEpisodes = if (maxEpisodes > 0) {
				EpisodesSelectMacro.FirstEpisodes(
					episodesCount = minOf(5, maxEpisodes),
					maxAvailableCount = maxEpisodes,
					branch = defaultBranch,
				)
			} else {
				null
			},
			unreadEpisodes = if (currentEpisodesIds.isNotEmpty()) {
				EpisodesSelectMacro.UnreadEpisodes(
					episodesCount = minOf(5, maxUnreadEpisodes),
					maxAvailableCount = maxUnreadEpisodes,
					currentEpisodesIds = currentEpisodesIds,
				)
			} else {
				null
			},
		)
	}

	private fun loadAvailableDestinations() = launchJob(Dispatchers.Default) {
		val defaultDir = manga.mapToSet {
			localMediaRepository.getOutputDir(it, null)
		}.singleOrNull()
		val dirs = localStorageManager.getWriteableDirs()
		availableDestinations.value = buildList(dirs.size + 1) {
			if (defaultDir == null) {
				add(defaultDestination())
			} else if (defaultDir !in dirs) {
				add(
					DirectoryModel(
						title = localStorageManager.getDirectoryDisplayName(defaultDir, isFullPath = false),
						titleRes = 0,
						file = defaultDir,
						isChecked = true,
						isAvailable = true,
						isRemovable = false,
					),
				)
			}
			dirs.mapTo(this) { dir ->
				DirectoryModel(
					title = localStorageManager.getDirectoryDisplayName(dir, isFullPath = false),
					titleRes = 0,
					file = dir,
					isChecked = dir == defaultDir,
					isAvailable = true,
					isRemovable = false,
				)
			}
		}
	}

	private suspend fun Media.getDetails(): Media = runCatchingCancellable {
		mediaRepositoryFactory.create(source).getDetails(this)
	}.onFailure { e ->
		e.printStackTraceDebug()
	}.getOrDefault(this)

	private fun <T> MutableMap<T, Int>.increment(key: T) {
		put(key, getOrDefault(key, 0) + 1)
	}
}
