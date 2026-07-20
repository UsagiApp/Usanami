package org.draken.usanami.local.ui.info

import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.computeSize
import org.draken.usanami.core.util.ext.require
import org.draken.usanami.core.util.ext.toFileOrNull
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.data.LocalStorageManager
import org.draken.usanami.local.domain.DeleteReadEpisodesUseCase
import javax.inject.Inject

@HiltViewModel
class LocalInfoViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val localMediaRepository: LocalMediaRepository,
	private val storageManager: LocalStorageManager,
	private val deleteReadEpisodesUseCase: DeleteReadEpisodesUseCase,
) : BaseViewModel() {

	private val manga = savedStateHandle.require<ParcelableMedia>(AppRouter.KEY_MANGA).manga

	val isCleaningUp = MutableStateFlow(false)
	val onCleanedUp = MutableEventFlow<Pair<Int, Long>>()

	val path = MutableStateFlow<String?>(null)
	val size = MutableStateFlow(-1L)
	val availableSize = MutableStateFlow(-1L)

	init {
		computeSize()
	}

	fun cleanup() {
		launchJob(Dispatchers.Default) {
			try {
				isCleaningUp.value = true
				val oldSize = size.value
				val episodesCount = deleteReadEpisodesUseCase.invoke(manga)
				computeSize().join()
				val newSize = size.value
				onCleanedUp.call(episodesCount to oldSize - newSize)
			} finally {
				isCleaningUp.value = false
			}
		}
	}

	private fun computeSize() = launchLoadingJob(Dispatchers.Default) {
		val file = manga.url.toUri().toFileOrNull() ?: localMediaRepository.findSavedMedia(manga)?.file
		requireNotNull(file)
		path.value = file.path
		size.value = file.computeSize()
		availableSize.value = storageManager.computeAvailableSize()
	}
}
