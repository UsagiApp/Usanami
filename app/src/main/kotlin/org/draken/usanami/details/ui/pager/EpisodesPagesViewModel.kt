package org.draken.usanami.details.ui.pager

import android.app.Activity
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.plus
import okio.FileNotFoundException
import org.draken.usanami.bookmarks.domain.BookmarksRepository
import org.draken.usanami.core.model.toChipModel
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsStateFlow
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.util.LocaleStringComparator
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.combine
import org.draken.usanami.core.util.ext.requireValue
import org.draken.usanami.core.util.ext.sortedWithSafe
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.details.domain.DetailsInteractor
import org.draken.usanami.details.ui.DetailsActivity
import org.draken.usanami.details.ui.DetailsClassicActivity
import org.draken.usanami.player.ui.PlayerViewModel
import org.draken.usanami.details.ui.DetailsViewModel
import org.draken.usanami.details.ui.mapEpisodes
import org.draken.usanami.details.ui.model.EpisodeListItem
import org.draken.usanami.download.ui.worker.DownloadTask
import org.draken.usanami.download.ui.worker.DownloadWorker
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.local.domain.DeleteLocalMediaUseCase
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.Media
import tsuki.model.MediaState
import org.draken.usanami.player.ui.PlayerActivity
import org.draken.usanami.reader.ui.ReaderState
import org.draken.usanami.reader.ui.ReaderViewModel

abstract class EpisodesPagesViewModel(
	@JvmField protected val settings: AppSettings,
	@JvmField protected val interactor: DetailsInteractor,
	private val bookmarksRepository: BookmarksRepository,
	private val historyRepository: HistoryRepository,
	private val downloadScheduler: DownloadWorker.Scheduler,
	private val deleteLocalMediaUseCase: DeleteLocalMediaUseCase,
	private val localStorageChanges: SharedFlow<LocalMedia?>,
) : BaseViewModel() {

	val mangaDetails = MutableStateFlow<MediaDetails?>(null)
	val readingState = MutableStateFlow<ReaderState?>(null)

	val onActionDone = MutableEventFlow<ReversibleAction>()
	val onDownloadStarted = MutableEventFlow<Unit>()
	val onMediaRemoved = MutableEventFlow<Media>()

	private val chaptersQuery = MutableStateFlow("")
	val selectedBranch = MutableStateFlow<String?>(null)

	val manga = mangaDetails.map { x -> x?.toMedia() }
		.withErrorHandling()
		.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, null)

	val coverUrl: StateFlow<String?> = mangaDetails
		.filterNotNull()
		.map { it.coverUrl(preferLarge = !settings.isBackdropEnabled) }
		.stateIn(viewModelScope, SharingStarted.Lazily, null)

	val backdropUrl = mangaDetails.map { x -> x?.backdropUrl }
		.withErrorHandling()
		.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, null)

	val isEpisodesReversed = settings.observeAsStateFlow(
		scope = viewModelScope + Dispatchers.Default,
		key = AppSettings.KEY_REVERSE_CHAPTERS,
		valueProducer = { isEpisodesReverse },
	)

	val isEpisodesInGridView = settings.observeAsStateFlow(
		scope = viewModelScope + Dispatchers.Default,
		key = AppSettings.KEY_GRID_VIEW_CHAPTERS,
		valueProducer = { isEpisodesGridView },
	)

	val isDownloadedOnly = MutableStateFlow(false)

	val newEpisodesCount = mangaDetails.flatMapLatest { d ->
		if (d?.isLocal == false) {
			interactor.observeNewEpisodes(d.id)
		} else {
			flowOf(0)
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, 0)

	val emptyReason: StateFlow<EmptyMediaReason?> = combine(
		mangaDetails,
		isLoading,
		onError.onStart { emit(null) },
	) { details, loading, error ->
		when {
			details == null || loading -> null
			details.episodes.isNotEmpty() -> null
			details.toMedia().state == MediaState.RESTRICTED -> EmptyMediaReason.RESTRICTED
			error != null -> EmptyMediaReason.LOADING_ERROR
			else -> EmptyMediaReason.NO_CHAPTERS
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.WhileSubscribed(), null)

	val bookmarks = mangaDetails.flatMapLatest {
		if (it != null) {
			bookmarksRepository.observeBookmarks(it.toMedia()).withErrorHandling()
		} else {
			flowOf(emptyList())
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Lazily, emptyList())

	val episodes = combine(
		combine(
			mangaDetails,
			readingState.map { it?.episodeId ?: 0L }.distinctUntilChanged(),
			selectedBranch,
			newEpisodesCount,
			bookmarks,
			isEpisodesInGridView,
			isDownloadedOnly,
		) { manga, currentEpisodeId, branch, news, bookmarks, grid, downloadedOnly ->
			manga?.mapEpisodes(
				currentEpisodeId = currentEpisodeId,
				newCount = news,
				branch = branch,
				bookmarks = bookmarks,
				isGrid = grid,
				isDownloadedOnly = downloadedOnly,
			).orEmpty()
		},
		isEpisodesReversed,
		chaptersQuery,
	) { list, reversed, query ->
		(if (reversed) list.asReversed() else list).filterSearch(query)
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, emptyList())

	val quickFilter = combine(
		mangaDetails,
		selectedBranch,
	) { details, branch ->
		val branches = details?.episodes?.toList()?.sortedWithSafe(
			compareBy(LocaleStringComparator()) { it.first },
		).orEmpty()
		if (branches.size > 1) {
			branches.map {
				val option = ListFilterOption.Branch(titleText = it.first, episodesCount = it.second.size)
				option.toChipModel(isChecked = it.first == branch)
			}
		} else {
			emptyList()
		}
	}

	init {
		launchJob(Dispatchers.Default) {
			localStorageChanges
				.collect { onDownloadComplete(it) }
		}
	}

	fun setEpisodesReversed(newValue: Boolean) {
		settings.isEpisodesReverse = newValue
	}

	fun setEpisodesInGridView(newValue: Boolean) {
		settings.isEpisodesGridView = newValue
	}

	fun setSelectedBranch(branch: String?) {
		selectedBranch.value = branch
	}

	fun performEpisodeSearch(query: String?) {
		chaptersQuery.value = query?.trim().orEmpty()
	}

	fun getMediaOrNull(): Media? = mangaDetails.value?.toMedia()

	fun requireMedia() = mangaDetails.requireValue().toMedia()

	fun markEpisodeAsCurrent(episodeId: Long) {
		launchJob(Dispatchers.Default) {
			val manga = mangaDetails.requireValue()
			val episodes = checkNotNull(manga.episodes[selectedBranch.value])
			val chapterIndex = episodes.indexOfFirst { it.id == episodeId }
			check(chapterIndex in episodes.indices) { "Episode not found" }
			val percent = chapterIndex / episodes.size.toFloat()
			historyRepository.addOrUpdate(
				manga = manga.toMedia(),
				episodeId = episodeId,
				page = 0,
				scroll = 0f,
				percent = percent,
				force = true,
			)
		}
	}

	fun download(chaptersIds: Set<Long>?, allowMeteredNetwork: Boolean) {
		launchJob(Dispatchers.Default) {
			val manga = requireMedia()
			val task = DownloadTask(
				mediaId = manga.id,
				isPaused = false,
				isSilent = false,
				chaptersIds = chaptersIds?.toLongArray(),
				destination = null,
				format = null,
				allowMeteredNetwork = allowMeteredNetwork,
			)
			downloadScheduler.schedule(setOf(manga to task))
			onDownloadStarted.call(Unit)
		}
	}

	fun deleteLocal() {
		val m = mangaDetails.value?.local?.manga
		if (m == null) {
			errorEvent.call(FileNotFoundException())
			return
		}
		launchLoadingJob(Dispatchers.Default) {
			deleteLocalMediaUseCase(m)
			onMediaRemoved.call(m)
		}
	}

	private fun List<EpisodeListItem>.filterSearch(query: String): List<EpisodeListItem> {
		if (query.isEmpty() || this.isEmpty()) {
			return this
		}
		return filter { it.contains(query) }
	}

	private suspend fun onDownloadComplete(downloadedMedia: LocalMedia?) {
		downloadedMedia ?: return
		mangaDetails.update {
			interactor.updateLocal(it, downloadedMedia)
		}
	}

	class ActivityVMLazy(
		private val fragment: Fragment,
	) : Lazy<EpisodesPagesViewModel> {
		private var cached: EpisodesPagesViewModel? = null

		override val value: EpisodesPagesViewModel
			get() {
				val viewModel = cached
				return if (viewModel == null) {
					val activity = fragment.requireActivity()
					val vmClass = getViewModelClass(activity)
					(ViewModelProvider.create(
						store = activity.viewModelStore,
						factory = activity.defaultViewModelProviderFactory,
						extras = activity.defaultViewModelCreationExtras,
					)[vmClass] as EpisodesPagesViewModel).also { cached = it }
				} else {
					viewModel
				}
			}

		override fun isInitialized(): Boolean = cached != null

		private fun getViewModelClass(activity: Activity) = when (activity) {
			is PlayerActivity -> PlayerViewModel::class.java
			is DetailsActivity -> DetailsViewModel::class.java
			is DetailsClassicActivity -> DetailsViewModel::class.java
			else -> error("Wrong activity ${activity.javaClass.simpleName} for ${EpisodesPagesViewModel::class.java.simpleName}")
		}
	}
}
