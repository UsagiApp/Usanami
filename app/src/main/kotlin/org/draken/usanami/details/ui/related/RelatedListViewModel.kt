package org.draken.usanami.details.ui.related

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.R
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.require
import org.draken.usanami.list.domain.MediaListMapper
import org.draken.usanami.list.ui.MediaListViewModel
import org.draken.usanami.list.ui.model.EmptyState
import org.draken.usanami.list.ui.model.LoadingState
import org.draken.usanami.list.ui.model.toErrorState
import org.draken.usanami.local.data.LocalStorageChanges
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.Media
import javax.inject.Inject

@HiltViewModel
class RelatedListViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	mediaRepositoryFactory: MediaRepository.Factory,
	settings: AppSettings,
	private val mangaListMapper: MediaListMapper,
	mediaDataRepository: MediaDataRepository,
	@LocalStorageChanges localStorageChanges: SharedFlow<LocalMedia?>,
) : MediaListViewModel(settings, mediaDataRepository, localStorageChanges) {

	private val seed = savedStateHandle.require<ParcelableMedia>(AppRouter.KEY_MANGA).manga
	private val repository = mediaRepositoryFactory.create(seed.source)
	private val mangaList = MutableStateFlow<List<Media>?>(null)
	private val listError = MutableStateFlow<Throwable?>(null)
	private var loadingJob: Job? = null

	override val content = combine(
		mangaList,
		observeListModeWithTriggers(),
		listError,
	) { list, mode, error ->
		when {
			list.isNullOrEmpty() && error != null -> listOf(error.toErrorState(canRetry = true))
			list == null -> listOf(LoadingState)
			list.isEmpty() -> listOf(createEmptyState())
			else -> mangaListMapper.toListModelList(list, mode)
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, listOf(LoadingState))

	init {
		loadList()
	}

	override fun onRefresh() {
		loadList()
	}

	override fun onRetry() {
		loadList()
	}

	private fun loadList(): Job {
		loadingJob?.let {
			if (it.isActive) return it
		}
		return launchLoadingJob(Dispatchers.Default) {
			try {
				listError.value = null
				mangaList.value = repository.getRelated(seed)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Throwable) {
				e.printStackTraceDebug()
				listError.value = e
				if (!mangaList.value.isNullOrEmpty()) {
					errorEvent.call(e)
				}
			}
		}.also { loadingJob = it }
	}

	private fun createEmptyState() = EmptyState(
		icon = R.drawable.ic_empty_common,
		textPrimary = R.string.nothing_found,
		textSecondary = 0,
		actionStringRes = 0,
	)
}

