package org.draken.usanami.player.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
) : ViewModel() {

	private val _mediaItem = MutableStateFlow<MediaItem?>(null)
	val mediaItem: StateFlow<MediaItem?> = _mediaItem

	private val _title = MutableStateFlow("")
	val title: StateFlow<String> = _title

	private val _isLoading = MutableStateFlow(false)
	val isLoading: StateFlow<Boolean> = _isLoading

	init {
		val videoUrl: String? = savedStateHandle["video_url"]
		val videoTitle: String? = savedStateHandle["video_title"]
		_title.value = videoTitle ?: ""

		if (videoUrl != null) {
			_mediaItem.value = MediaItem.Builder()
				.setUri(videoUrl)
				.setTitle(videoTitle ?: "")
				.build()
		}
	}

	fun createPlayer(context: Context): Player {
		return ExoPlayer.Builder(context).build().apply {
			repeatMode = Player.REPEAT_MODE_OFF
			playWhenReady = true
		}
	}

	companion object {
		const val EXTRA_VIDEO_URL = "video_url"
		const val EXTRA_VIDEO_TITLE = "video_title"
	}
}
