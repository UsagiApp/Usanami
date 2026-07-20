package org.draken.usanami.picker.ui.page

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.draken.usanami.core.nav.MediaIntent
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsStateFlow
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.firstNotNull
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.details.domain.DetailsLoadUseCase
import org.draken.usanami.details.ui.pager.pages.PageThumbnail
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.reader.domain.EpisodesLoader
import javax.inject.Inject

@HiltViewModel
class PagePickerViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val chaptersLoader: EpisodesLoader,
	private val detailsLoadUseCase: DetailsLoadUseCase,
	settings: AppSettings,
) : BaseViewModel() {

	private val intent = MediaIntent(savedStateHandle)

	private var loadingJob: Job? = null
	private var loadingNextJob: Job? = null

	val thumbnails = MutableStateFlow<List<ListModel>>(emptyList())
	val isLoadingDown = MutableStateFlow(false)
	val manga = MutableStateFlow(intent.manga?.let { MediaDetails(it) })

	val isNoEpisodes = manga.map {
		it != null && it.isLoaded && it.allEpisodes.isEmpty()
	}

	val gridScale = settings.observeAsStateFlow(
		scope = viewModelScope + Dispatchers.Default,
		key = AppSettings.KEY_GRID_SIZE_PAGES,
		valueProducer = { gridSizePages / 100f },
	)

	init {
		loadingJob = launchLoadingJob(Dispatchers.Default) {
			doInit()
		}
	}

	private suspend fun doInit() {
		val details = detailsLoadUseCase.invoke(intent, force = false)
			.onEach { manga.value = it }
			.first { x -> x.isLoaded }
		chaptersLoader.init(details)
		val initialEpisodeId = details.allEpisodes.firstOrNull()?.id ?: return
		if (!chaptersLoader.hasPages(initialEpisodeId)) {
			chaptersLoader.loadSingleEpisode(initialEpisodeId)
		}
		updateList()
	}

	fun loadNextEpisode() {
		if (loadingJob?.isActive == true || loadingNextJob?.isActive == true) {
			return
		}
		loadingNextJob = launchJob(Dispatchers.Default) {
			isLoadingDown.value = true
			try {
				val currentId = chaptersLoader.last().episodeId
				chaptersLoader.loadPrevNextEpisode(manga.firstNotNull(), currentId, isNext = true)
				updateList()
			} finally {
				isLoadingDown.value = false
			}
		}
	}

	private fun updateList() {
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
					isCurrent = false,
					page = page,
				)
			}
		}
		thumbnails.value = pages
	}
}
