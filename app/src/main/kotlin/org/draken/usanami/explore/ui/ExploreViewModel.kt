package org.draken.usanami.explore.ui

import androidx.collection.LongSet
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.usanami.R
import org.draken.usanami.core.model.MediaSourceInfo
import org.draken.usanami.core.os.AppShortcutManager
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsFlow
import org.draken.usanami.core.prefs.observeAsStateFlow
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.ui.util.ReversibleHandle
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.combine
import org.draken.usanami.explore.data.MediaSourcesRepository
import org.draken.usanami.explore.domain.ExploreRepository
import org.draken.usanami.explore.ui.model.ExploreButtons
import org.draken.usanami.explore.ui.model.MediaSourceItem
import org.draken.usanami.explore.ui.model.RecommendationsItem
import org.draken.usanami.list.ui.model.EmptyHint
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingState
import org.draken.usanami.list.ui.model.MediaCompactListModel
import org.draken.usanami.settings.sources.manage.plugins.UpdatePluginsProvider
import org.draken.usanami.suggestions.domain.SuggestionRepository
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

@HiltViewModel
class ExploreViewModel
	@Inject
	constructor(
		private val settings: AppSettings,
		private val suggestionRepository: SuggestionRepository,
		private val exploreRepository: ExploreRepository,
		private val sourcesRepository: MediaSourcesRepository,
		private val extRuntime: ExtRuntime,
		private val shortcutManager: AppShortcutManager,
		private val updatePluginsProvider: UpdatePluginsProvider,
	) : BaseViewModel() {
		val isGrid =
			settings.observeAsStateFlow(
				key = AppSettings.KEY_SOURCES_GRID,
				scope = viewModelScope + Dispatchers.IO,
				valueProducer = { isSourcesGridMode },
			)

		val isAllSourcesEnabled =
			settings.observeAsStateFlow(
				scope = viewModelScope + Dispatchers.IO,
				key = AppSettings.KEY_SOURCES_ENABLED_ALL,
				valueProducer = { isAllSourcesEnabled },
			)

		private val isSuggestionsEnabled =
			settings.observeAsFlow(
				key = AppSettings.KEY_SUGGESTIONS,
				valueProducer = { isSuggestionsEnabled },
			)

		val onOpenMedia = MutableEventFlow<Media>()
		val onActionDone = MutableEventFlow<ReversibleAction>()
		val onShowSuggestionsTip = MutableEventFlow<Unit>()
		private val isRandomLoading = MutableStateFlow(false)

		val content: StateFlow<List<ListModel>> =
			isLoading
				.flatMapLatest { loading ->
					if (loading) {
						flowOf(getLoadingStateList())
					} else {
						createContentFlow()
					}
				}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, getLoadingStateList())

		init {
			launchJob(Dispatchers.Default) {
				if (!settings.isSuggestionsEnabled && settings.isTipEnabled(TIP_SUGGESTIONS)) {
					onShowSuggestionsTip.call(Unit)
				}
			}
		}

		fun openRandom() {
			if (isRandomLoading.value) {
				return
			}
			launchJob(Dispatchers.Default) {
				isRandomLoading.value = true
				try {
					val media = exploreRepository.findRandomMedia(tagsLimit = 8)
					onOpenMedia.call(media)
				} finally {
					isRandomLoading.value = false
				}
			}
		}

		fun disableSources(sources: Collection<MediaSource>) {
			launchJob(Dispatchers.Default) {
				val rollback = sourcesRepository.setSourcesEnabled(sources, isEnabled = false)
				extRuntime.ensureReady(forceRefresh = true)
				val synchronizedRollback =
					ReversibleHandle {
						rollback.reverse()
						extRuntime.ensureReady(forceRefresh = true)
					}
				val message = if (sources.size == 1) R.string.source_disabled else R.string.sources_disabled
				onActionDone.call(ReversibleAction(message, synchronizedRollback))
			}
		}

		fun requestPinShortcut(source: MediaSource) {
			launchLoadingJob(Dispatchers.Default) {
				shortcutManager.requestPinShortcut(source)
			}
		}

		fun setSourcesPinned(
			sources: Collection<MediaSource>,
			isPinned: Boolean,
		) {
			launchJob(Dispatchers.Default) {
				sourcesRepository.setIsPinned(sources, isPinned)
				val message =
					if (sources.size == 1) {
						if (isPinned) R.string.source_pinned else R.string.source_unpinned
					} else {
						if (isPinned) R.string.sources_pinned else R.string.sources_unpinned
					}
				onActionDone.call(ReversibleAction(message, null))
			}
		}

		fun respondSuggestionTip(isAccepted: Boolean) {
			settings.isSuggestionsEnabled = isAccepted
			settings.closeTip(TIP_SUGGESTIONS)
		}

		fun runAutoUpdate() {
			if (settings.isAutoPluginsEnabled) {
				launchJob(Dispatchers.Default) {
					updatePluginsProvider.runAutoUpdate(settings)
				}
			}
		}

		fun sourcesSnapshot(ids: LongSet): List<MediaSourceInfo> =
			content.value.mapNotNull {
				(it as? MediaSourceItem)?.takeIf { x -> x.id in ids }?.source
			}

		private fun createContentFlow() =
			combine(
				sourcesRepository.observeEnabledSources(),
				getSuggestionFlow(),
				isGrid,
				isRandomLoading,
				isAllSourcesEnabled,
				sourcesRepository.observeHasNewSourcesForBadge(),
			) { content, suggestions, grid, randomLoading, allSourcesEnabled, newSources ->
				buildList(content, suggestions, grid, randomLoading, allSourcesEnabled, newSources)
			}.withErrorHandling()

		private fun buildList(
			sources: List<MediaSourceInfo>,
			recommendation: List<Media>,
			isGrid: Boolean,
			randomLoading: Boolean,
			allSourcesEnabled: Boolean,
			hasNewSources: Boolean,
		): List<ListModel> {
			val result = ArrayList<ListModel>(sources.size + 3)
			result += ExploreButtons(randomLoading)
			if (recommendation.isNotEmpty()) {
				result += ListHeader(R.string.suggestions, R.string.more, R.id.nav_suggestions)
				result += RecommendationsItem(recommendation.toRecommendationList())
			}
			if (sources.isNotEmpty()) {
				result +=
					ListHeader(
						textRes = R.string.remote_sources,
						buttonTextRes = if (allSourcesEnabled) R.string.manage else R.string.catalog,
						badge = if (!allSourcesEnabled && hasNewSources) "" else null,
					)
				sources.mapTo(result) { MediaSourceItem(it, isGrid) }
			} else {
				result +=
					EmptyHint(
						icon = R.drawable.ic_empty_common,
						textPrimary = R.string.no_media_sources,
						textSecondary = R.string.no_media_sources_text,
						actionStringRes = R.string.catalog,
					)
			}
			return result
		}

		private fun getLoadingStateList() =
			listOf(
				ExploreButtons(isRandomLoading.value),
				LoadingState,
			)

		private fun getSuggestionFlow() =
			isSuggestionsEnabled.mapLatest { isEnabled ->
				if (isEnabled) {
					runCatchingCancellable {
						suggestionRepository.getRandomList(SUGGESTIONS_COUNT)
					}.getOrDefault(emptyList())
				} else {
					emptyList()
				}
			}

		private fun List<Media>.toRecommendationList() =
			map { media ->
				MediaCompactListModel(
					manga = media,
					override = null,
					subtitle = media.tags.joinToString { it.title },
					counter = 0,
				)
			}

		companion object {
			private const val TIP_SUGGESTIONS = "suggestions"
			private const val SUGGESTIONS_COUNT = 8
		}
	}
