package org.draken.usanami.details.ui.pager.pages

import android.net.Uri
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.plus
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsStateFlow
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.firstNotNull
import org.draken.usanami.core.util.ext.requireValue
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.reader.domain.EpisodesLoader
import org.draken.usanami.reader.ui.PageSaveHelper
import org.draken.usanami.reader.ui.ReaderState
import org.draken.usanami.reader.ui.pager.ReaderPage
import javax.inject.Inject

@HiltViewModel
class PagesViewModel @Inject constructor(
	private val chaptersLoader: EpisodesLoader,
	settings: AppSettings,
) : BaseViewModel() {

	private var loadingJob: Job? = null
	private var loadingPrevJob: Job? = null
	private var loadingNextJob: Job? = null

	private val state = MutableStateFlow<State?>(null)
	val thumbnails = MutableStateFlow<List<ListModel>>(emptyList())
	val isLoadingUp = MutableStateFlow(false)
	val isLoadingDown = MutableStateFlow(false)
	val onPageSaved = MutableEventFlow<Collection<Uri>>()

	val gridScale = settings.observeAsStateFlow(
		scope = viewModelScope + Dispatchers.Default,
		key = AppSettings.KEY_GRID_SIZE_PAGES,
		valueProducer = { gridSizePages / 100f },
	)

	init {
		launchJob(Dispatchers.Default) {
			state.filterNotNull()
				.collect {
					val prevJob = loadingJob
					loadingJob = launchLoadingJob(Dispatchers.Default) {
						prevJob?.cancelAndJoin()
						doInit(it)
					}
				}
		}
	}

	fun updateState(newState: State?) {
		if (newState != null) {
			state.value = newState
		}
	}

	fun loadPrevEpisode() {
		if (loadingJob?.isActive == true || loadingPrevJob?.isActive == true) {
			return
		}
		loadingPrevJob = loadPrevNextEpisode(isNext = false)
	}

	fun loadNextEpisode() {
		if (loadingJob?.isActive == true || loadingNextJob?.isActive == true) {
			return
		}
		loadingNextJob = loadPrevNextEpisode(isNext = true)
	}

	fun savePages(
		pageSaveHelper: PageSaveHelper,
		pages: Set<ReaderPage>,
	) {
		launchLoadingJob(Dispatchers.Default) {
			val manga = state.requireValue().details.toMedia()
			val tasks = pages.map {
				PageSaveHelper.Task(
					manga = manga,
					episodeId = it.episodeId,
					pageNumber = it.index + 1,
					page = it.toMediaPage(),
				)
			}
			val dest = pageSaveHelper.save(tasks)
			onPageSaved.call(dest)
		}
	}

	private suspend fun doInit(state: State) {
		chaptersLoader.init(state.details)
		val initialEpisodeId = state.readerState?.episodeId?.takeIf {
			chaptersLoader.peekEpisode(it) != null
		} ?: state.details.allEpisodes.firstOrNull()?.id ?: return
		if (!chaptersLoader.hasPages(initialEpisodeId)) {
			var hasPages = chaptersLoader.loadSingleEpisode(initialEpisodeId)
			while (!hasPages) {
				if (chaptersLoader.loadPrevNextEpisode(state.details, initialEpisodeId, isNext = true)) {
					hasPages = chaptersLoader.snapshot().isNotEmpty()
				} else {
					break
				}
			}
		}
		updateList(state.readerState)
	}

	private fun loadPrevNextEpisode(isNext: Boolean): Job = launchJob(Dispatchers.Default) {
		val indicator = if (isNext) isLoadingDown else isLoadingUp
		indicator.value = true
		try {
			val currentState = state.firstNotNull()
			val currentId = (if (isNext) chaptersLoader.last() else chaptersLoader.first()).episodeId
			chaptersLoader.loadPrevNextEpisode(currentState.details, currentId, isNext)
			updateList(currentState.readerState)
		} finally {
			indicator.value = false
		}
	}

	private fun updateList(readerState: ReaderState?) {
		val snapshot = chaptersLoader.snapshot()
		val pages = buildList(snapshot.size + chaptersLoader.size + 2) {
			var previousEpisodeId = 0L
			for (page in snapshot) {
				if (page.episodeId != previousEpisodeId) {
					chaptersLoader.peekEpisode(page.episodeId)?.let {
						add(ListHeader(it))
					}
					previousEpisodeId = page.episodeId
				}
				this += PageThumbnail(
					isCurrent = readerState?.let {
						page.episodeId == it.episodeId && page.index == it.page
					} == true,
					page = page,
				)
			}
		}
		thumbnails.value = pages
	}

	data class State(
		val details: MediaDetails,
		val readerState: ReaderState?,
		val branch: String?
	)
}
