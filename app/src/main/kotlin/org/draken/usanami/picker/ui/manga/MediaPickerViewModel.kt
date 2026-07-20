package org.draken.usanami.picker.ui.manga

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.R
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.favourites.domain.FavouritesRepository
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.list.domain.MediaListMapper
import org.draken.usanami.list.ui.MediaListViewModel
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingState
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow
import org.draken.usanami.local.data.LocalStorageChanges
import org.draken.usanami.local.domain.model.LocalMedia

@HiltViewModel
class MediaPickerViewModel @Inject constructor(
	private val settings: AppSettings,
	mediaDataRepository: MediaDataRepository,
	private val historyRepository: HistoryRepository,
	private val favouritesRepository: FavouritesRepository,
	private val mangaListMapper: MediaListMapper,
	@LocalStorageChanges localStorageChanges: SharedFlow<LocalMedia?>,
) : MediaListViewModel(settings, mediaDataRepository, localStorageChanges) {

	override val content: StateFlow<List<ListModel>>
		get() = flow {
			emit(loadList())
		}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Lazily, listOf(LoadingState))

	override fun onRefresh() = Unit

	override fun onRetry() = Unit

	private suspend fun loadList() = buildList {
		val history = historyRepository.getList(0, Int.MAX_VALUE)
		if (history.isNotEmpty()) {
			add(ListHeader(R.string.history))
			mangaListMapper.toListModelList(this, history, settings.listMode)
		}
		val categories = favouritesRepository.observeCategoriesForLibrary().first()
		for (category in categories) {
			val favorites = favouritesRepository.getMedia(category.id)
			if (favorites.isNotEmpty()) {
				add(ListHeader(category.title))
				mangaListMapper.toListModelList(this, favorites, settings.listMode)
			}
		}
	}
}
