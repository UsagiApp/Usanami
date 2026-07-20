package org.draken.usanami.player.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.util.Rational
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.draken.usanami.player.playlist.PlaylistItem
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

	// -- Playback speed
	private val _playbackSpeed = MutableStateFlow(1.0f)
	val playbackSpeed: StateFlow<Float> = _playbackSpeed

	// -- Resize mode
	private val _resizeMode = MutableStateFlow(RESIZE_FIT)
	val resizeMode: StateFlow<Int> = _resizeMode

	// -- Fullscreen
	private val _isFullscreen = MutableStateFlow(false)
	val isFullscreen: StateFlow<Boolean> = _isFullscreen

	// -- Lock
	private val _isLocked = MutableStateFlow(false)
	val isLocked: StateFlow<Boolean> = _isLocked

	// -- Brightness / Volume
	private val _brightness = MutableStateFlow(0.5f)
	val brightness: StateFlow<Float> = _brightness

	private val _volume = MutableStateFlow(1.0f)
	val volume: StateFlow<Float> = _volume

	// -- PiP
	private val _isInPipMode = MutableStateFlow(false)
	val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

	// -- Playlist
	private val _playlist = MutableStateFlow<List<PlaylistItem>>(emptyList())
	val playlist: StateFlow<List<PlaylistItem>> = _playlist.asStateFlow()

	private val _currentIndex = MutableStateFlow(-1)
	val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

	private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
	val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

	private val _isShuffled = MutableStateFlow(false)
	val isShuffled: StateFlow<Boolean> = _isShuffled.asStateFlow()

	// -- Quality
	private val _availableQualities = MutableStateFlow<List<QualityOption>>(emptyList())
	val availableQualities: StateFlow<List<QualityOption>> = _availableQualities.asStateFlow()

	private val _selectedQualityIndex = MutableStateFlow(-1)
	val selectedQualityIndex: StateFlow<Int> = _selectedQualityIndex.asStateFlow()

	// -- Subtitle tracks
	private val _subtitleTracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
	val subtitleTracks: StateFlow<List<SubtitleTrack>> = _subtitleTracks.asStateFlow()

	private val _selectedSubtitleIndex = MutableStateFlow(-1)
	val selectedSubtitleIndex: StateFlow<Int> = _selectedSubtitleIndex.asStateFlow()

	private val _subtitleStyle = MutableStateFlow(SubtitleStyle())
	val subtitleStyle: StateFlow<SubtitleStyle> = _subtitleStyle.asStateFlow()

	// -- Current position tracking (for PiP resume)
	private var savedPosition: Long = 0L
	private var savedPlayWhenReady: Boolean = true

	private var playerRef: Player? = null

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
		val player = ExoPlayer.Builder(context).build().apply {
			repeatMode = Player.REPEAT_MODE_OFF
			playWhenReady = true
		}
		playerRef = player
		return player
	}

	fun setPlaybackSpeed(speed: Float) {
		_playbackSpeed.value = speed
		playerRef?.let {
			it.playbackParameters = PlaybackParameters(speed)
		}
	}

	fun cycleResizeMode(): Int {
		val next = when (_resizeMode.value) {
			RESIZE_FIT -> RESIZE_FILL
			RESIZE_FILL -> RESIZE_ZOOM
			RESIZE_ZOOM -> RESIZE_16_9
			RESIZE_16_9 -> RESIZE_4_3
			else -> RESIZE_FIT
		}
		_resizeMode.value = next
		return next
	}

	fun toggleFullscreen() {
		_isFullscreen.value = !_isFullscreen.value
	}

	fun toggleLock() {
		_isLocked.value = !_isLocked.value
	}

	fun setBrightness(context: Context, value: Float) {
		_brightness.value = value.coerceIn(0f, 1f)
		try {
			val lp = (context as? android.app.Activity)?.window?.attributes
			lp?.screenBrightness = value.coerceIn(0.01f, 1f)
			(context as? android.app.Activity)?.window?.attributes = lp
		} catch (_: Exception) {}
	}

	fun setVolume(value: Float) {
		_volume.value = value.coerceIn(0f, 1f)
		playerRef?.let {
			val maxVol = it.deviceVolume
			val targetVol = (value * maxVol).toInt().coerceIn(0, maxVol)
			it.deviceVolume = targetVol
		}
	}

	// ───── PiP ─────

	fun onPipModeChanged(isInPip: Boolean) {
		_isInPipMode.value = isInPip
	}

	fun savePlayerState(position: Long, playWhenReady: Boolean) {
		savedPosition = position
		savedPlayWhenReady = playWhenReady
	}

	val restorePosition: Long get() = savedPosition
	val restorePlayWhenReady: Boolean get() = savedPlayWhenReady

	fun buildPipParams(): PictureInPictureParams {
		return PictureInPictureParams.Builder()
			.setAspectRatio(Rational(16, 9))
			.setAutoRotationEnabled(true)
			.build()
	}

	// ───── Playlist ─────

	fun setPlaylist(items: List<PlaylistItem>, startIndex: Int = 0) {
		_playlist.value = items
		_currentIndex.value = startIndex
	}

	fun playIndex(index: Int) {
		val list = _playlist.value
		if (index < 0 || index >= list.size) return
		_currentIndex.value = index
		val item = list[index]
		_title.value = item.title
		_mediaItem.value = MediaItem.Builder()
			.setUri(item.url)
			.setTitle(item.title)
			.build()
	}

	fun playNext(): Boolean {
		val list = _playlist.value
		if (list.isEmpty()) return false
		val next = when (_repeatMode.value) {
			Player.REPEAT_MODE_ONE -> _currentIndex.value
			Player.REPEAT_MODE_ALL -> {
				val idx = _currentIndex.value + 1
				if (idx >= list.size) 0 else idx
			}
			else -> {
				val idx = _currentIndex.value + 1
				if (idx >= list.size) return false
				idx
			}
		}
		playIndex(next)
		return true
	}

	fun playPrevious(): Boolean {
		val list = _playlist.value
		if (list.isEmpty()) return false
		val prev = _currentIndex.value - 1
		if (prev < 0) return false
		playIndex(prev)
		return true
	}

	fun hasNext(): Boolean {
		val list = _playlist.value
		if (list.isEmpty()) return false
		return when (_repeatMode.value) {
			Player.REPEAT_MODE_ALL -> true
			Player.REPEAT_MODE_ONE -> true
			else -> _currentIndex.value + 1 < list.size
		}
	}

	fun hasPrevious(): Boolean {
		val list = _playlist.value
		if (list.isEmpty()) return false
		return _currentIndex.value - 1 >= 0
	}

	fun toggleRepeatMode() {
		_repeatMode.value = when (_repeatMode.value) {
			Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
			Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
			else -> Player.REPEAT_MODE_OFF
		}
	}

	fun toggleShuffle() {
		_isShuffled.value = !_isShuffled.value
	}

	// ───── Quality ─────

	fun setAvailableQualities(qualities: List<QualityOption>) {
		_availableQualities.value = qualities
	}

	fun selectQuality(index: Int) {
		if (index in _availableQualities.value.indices) {
			_selectedQualityIndex.value = index
		}
	}

	fun selectQualityByHeight(targetHeight: Int) {
		val idx = _availableQualities.value.indexOfLast { it.height <= targetHeight }
		if (idx >= 0) {
			_selectedQualityIndex.value = idx
		}
	}

	// ───── Subtitles ─────

	fun setSubtitleTracks(tracks: List<SubtitleTrack>) {
		_subtitleTracks.value = tracks
	}

	fun selectSubtitleTrack(index: Int) {
		_selectedSubtitleIndex.value = index
	}

	fun selectSubtitleByLanguage(targetLanguage: String) {
		val idx = _subtitleTracks.value.indexOfFirst {
			it.language?.startsWith(targetLanguage, ignoreCase = true) == true
		}
		_selectedSubtitleIndex.value = idx
	}

	fun updateSubtitleStyle(style: SubtitleStyle) {
		_subtitleStyle.value = style
	}

	fun setSubtitleFontSize(fraction: Float) {
		_subtitleStyle.value = _subtitleStyle.value.copy(fontSizeFraction = fraction.coerceIn(0.5f, 2.0f))
	}

	fun setSubtitleEnabled(enabled: Boolean) {
		_subtitleStyle.value = _subtitleStyle.value.copy(isEnabled = enabled)
	}

	fun cycleSubtitleColor() {
		val colors = listOf(
			android.graphics.Color.WHITE,
			android.graphics.Color.YELLOW,
			android.graphics.Color.CYAN,
			android.graphics.Color.GREEN,
			0xFFFF8800.toInt(),
		)
		val current = _subtitleStyle.value.textColor
		val nextIndex = (colors.indexOf(current) + 1).coerceAtMost(colors.size - 1)
		val nextColor = if (nextIndex >= colors.size) colors[0] else colors[nextIndex]
		_subtitleStyle.value = _subtitleStyle.value.copy(textColor = nextColor)
	}

	// ───── Player lifecycle ─────

	fun releasePlayer() {
		playerRef = null
	}

	override fun onCleared() {
		super.onCleared()
		playerRef = null
	}

	companion object {
		const val EXTRA_VIDEO_URL = "video_url"
		const val EXTRA_VIDEO_TITLE = "video_title"
		const val EXTRA_PLAYLIST = "playlist"
		const val EXTRA_START_INDEX = "start_index"

		const val RESIZE_FIT = 0
		const val RESIZE_FILL = 1
		const val RESIZE_ZOOM = 2
		const val RESIZE_16_9 = 3
		const val RESIZE_4_3 = 4
	}
}

data class QualityOption(
	val label: String,
	val height: Int,
	val bitrate: Int = 0,
)

data class SubtitleTrack(
	val index: Int,
	val label: String,
	val language: String?,
	val isForced: Boolean = false,
)

data class SubtitleStyle(
	val fontSizeFraction: Float = 1.0f,
	val textColor: Int = android.graphics.Color.WHITE,
	val backgroundColor: Int = 0x99000000.toInt(),
	val isEnabled: Boolean = true,
)
