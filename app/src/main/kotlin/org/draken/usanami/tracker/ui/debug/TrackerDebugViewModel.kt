package org.draken.usanami.tracker.ui.debug

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.util.ext.toInstantOrNull
import org.draken.usanami.tracker.data.TrackWithMedia
import javax.inject.Inject

@HiltViewModel
class TrackerDebugViewModel @Inject constructor(
	db: MediaDatabase
) : BaseViewModel() {

	val content = db.getTracksDao().observeAll()
		.map { it.toUiList() }
		.withErrorHandling()
		.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, emptyList())

	private fun List<TrackWithMedia>.toUiList(): List<TrackDebugItem> = map {
		TrackDebugItem(
			manga = it.manga.toMedia(emptySet(), null),
			lastEpisodeId = it.track.lastEpisodeId,
			newEpisodes = it.track.newEpisodes,
			lastCheckTime = it.track.lastCheckTime.toInstantOrNull(),
			lastEpisodeDate = it.track.lastEpisodeDate.toInstantOrNull(),
			lastResult = it.track.lastResult,
			lastError = it.track.lastError,
		)
	}
}
