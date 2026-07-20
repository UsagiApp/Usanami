package org.draken.usanami.alternatives.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.R
import org.draken.usanami.alternatives.domain.AlternativesUseCase
import org.draken.usanami.alternatives.domain.MigrateUseCase
import org.draken.usanami.core.model.episodesCount
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.prefs.ListMode
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.append
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.require
import org.draken.usanami.list.domain.MediaListMapper
import org.draken.usanami.list.ui.model.ButtonFooter
import org.draken.usanami.list.ui.model.EmptyState
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingFooter
import org.draken.usanami.list.ui.model.LoadingState
import org.draken.usanami.list.ui.model.MediaGridModel
import tsuki.model.Media
import tsuki.util.suspendlazy.getOrDefault
import tsuki.util.suspendlazy.suspendLazy
import javax.inject.Inject

@HiltViewModel
class AlternativesViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val alternativesUseCase: AlternativesUseCase,
	private val migrateUseCase: MigrateUseCase,
	private val mangaListMapper: MediaListMapper,
) : BaseViewModel() {

	val manga = savedStateHandle.require<ParcelableMedia>(AppRouter.KEY_MANGA).manga

	private var includeDisabledSources = MutableStateFlow(false)
	private val results = MutableStateFlow<List<MediaAlternativeModel>>(emptyList())

	private var migrationJob: Job? = null
	private var searchJob: Job? = null

	private val mangaDetails = suspendLazy {
		mediaRepositoryFactory.create(manga.source).getDetails(manga)
	}

	val onMigrated = MutableEventFlow<Media>()

	val list: StateFlow<List<ListModel>> = combine(
		results,
		isLoading,
		includeDisabledSources,
	) { list, loading, includeDisabled ->
		when {
			list.isEmpty() -> listOf(
				when {
					loading -> LoadingState
					else -> EmptyState(
						icon = R.drawable.ic_empty_common,
						textPrimary = R.string.nothing_found,
						textSecondary = R.string.text_search_holder_secondary,
						actionStringRes = 0,
					)
				},
			)

			loading -> list + LoadingFooter()
			includeDisabled -> list
			else -> list + ButtonFooter(R.string.search_disabled_sources)
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, listOf(LoadingState))

	init {
		doSearch(throughDisabledSources = false)
	}

	fun retry() {
		searchJob?.cancel()
		results.value = emptyList()
		includeDisabledSources.value = false
		doSearch(throughDisabledSources = false)
	}

	fun continueSearch() {
		if (includeDisabledSources.value) {
			return
		}
		val prevJob = searchJob
		searchJob = launchLoadingJob(Dispatchers.Default) {
			includeDisabledSources.value = true
			prevJob?.join()
			doSearch(throughDisabledSources = true)
		}
	}

	fun migrate(target: Media) {
		if (migrationJob?.isActive == true) {
			return
		}
		migrationJob = launchLoadingJob(Dispatchers.Default) {
			migrateUseCase(manga, target)
			onMigrated.call(target)
		}
	}

	private fun doSearch(throughDisabledSources: Boolean) {
		val prevJob = searchJob
		searchJob = launchLoadingJob(Dispatchers.Default) {
			prevJob?.cancelAndJoin()
			val ref = mangaDetails.getOrDefault(manga)
			val refCount = ref.episodesCount()
			alternativesUseCase.invoke(ref, throughDisabledSources)
				.collect {
					val model = MediaAlternativeModel(
						mangaModel = mangaListMapper.toListModel(it, ListMode.GRID) as MediaGridModel,
						referenceEpisodes = refCount,
					)
					results.append(model)
				}
		}
	}
}
