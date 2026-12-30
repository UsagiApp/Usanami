package org.draken.usanami.player.ui

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.ui.BaseFullscreenActivity
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.databinding.ActivityPlayerBinding
import org.draken.usanami.player.playlist.PlaylistBottomSheet
import org.draken.usanami.player.playlist.PlaylistItem

@UnstableApi
@AndroidEntryPoint
class PlayerActivity : BaseFullscreenActivity<ActivityPlayerBinding>() {

	private val viewModel: PlayerViewModel by viewModels()
	private var player: Player? = null
	private lateinit var gestureDetector: GestureDetectorCompat
	private var seekDelta = 0L
	private var playlistSheet: PlaylistBottomSheet? = null
	private var isPipSupported = false

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityPlayerBinding.inflate(layoutInflater))
		setSupportActionBar(viewBinding.toolbar)
		supportActionBar?.setDisplayHomeAsUpEnabled(true)

		isPipSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
			packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

		setupControls()
		setupGestures()

		viewModel.mediaItem.observe(this) { item ->
			if (item != null) initializePlayer(item)
		}
		viewModel.title.observe(this) { title ->
			supportActionBar?.title = title
		}
		viewModel.onError.observeEvent(this) { error ->
			Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
		}
		viewModel.isFullscreen.observe(this) { fullscreen ->
			updateFullscreenUi(fullscreen)
		}

		// Load playlist from intent if provided
		loadPlaylistFromIntent()
	}

	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat = insets

	@Suppress("DEPRECATION")
	private fun loadPlaylistFromIntent() {
		val playlist: ArrayList<PlaylistItem>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			intent.getParcelableArrayListExtra(PlayerViewModel.EXTRA_PLAYLIST, PlaylistItem::class.java)
		} else {
			intent.getParcelableArrayListExtra(PlayerViewModel.EXTRA_PLAYLIST)
		}
		val startIndex = intent.getIntExtra(PlayerViewModel.EXTRA_START_INDEX, 0)
		if (!playlist.isNullOrEmpty()) {
			viewModel.setPlaylist(playlist, startIndex)
		}
	}

	private fun initializePlayer(mediaItem: MediaItem) {
		if (player == null) {
			player = viewModel.createPlayer(this)
			viewBinding.playerView.player = player
			setupPlayerListeners()
		}
		player?.setMediaItem(mediaItem)
		player?.prepare()
		player?.play()
		updatePlayPauseState()
	}

	private fun setupPlayerListeners() {
		player?.addListener(object : Player.Listener {
			override fun onPlaybackStateChanged(playbackState: Int) {
				if (playbackState == Player.STATE_READY) {
					viewModel.setAvailableQualities(extractQualityOptions())
					viewModel.setSubtitleTracks(extractSubtitleTracks())
					applySubtitleStyle()
				}
			}

			override fun onIsPlayingChanged(isPlaying: Boolean) {
				updatePlayPauseState()
			}

			override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
				if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
					viewModel.playNext()
				}
			}
		})
	}

	private fun extractQualityOptions(): List<QualityOption> {
		val player = player ?: return emptyList()
		val tracks = player.currentTracks
		if (tracks.groups.isEmpty()) return emptyList()

		val qualities = mutableSetOf<QualityOption>()
		for (group in tracks.groups) {
			if (group.type != C.TRACK_TYPE_VIDEO) continue
			for (i in 0 until group.length) {
				val format = group.getTrackFormat(i)
				val height = format.height
				val label = format.label ?: "${height}p"
				if (height > 0) {
					qualities.add(QualityOption(label, height, format.bitrate))
				}
			}
		}
		return qualities.sortedByDescending { it.height }
	}

	// ───── Controls ─────

	private fun setupControls() {
		viewBinding.btnSpeed.setOnClickListener { showSpeedDialog() }
		viewBinding.btnResize.setOnClickListener { cycleAspectRatio() }
		viewBinding.btnQuality.setOnClickListener { showQualityDialog() }
		viewBinding.btnSubtitles.setOnClickListener { showSubtitleMenu() }
		viewBinding.btnFullscreen.setOnClickListener { viewModel.toggleFullscreen() }
		viewBinding.btnLock.setOnClickListener { viewModel.toggleLock() }

		// PiP button
		if (isPipSupported) {
			viewBinding.btnPip.visibility = View.VISIBLE
			viewBinding.btnPip.setOnClickListener { enterPipMode() }
		} else {
			viewBinding.btnPip.visibility = View.GONE
		}

		// Download button
		setupDownloadButton()

		// Playlist button
		viewBinding.btnPlaylist.setOnClickListener { showPlaylist() }

		// Skip buttons
		viewBinding.btnSkipPrev.setOnClickListener { viewModel.playPrevious() }
		viewBinding.btnSkipNext.setOnClickListener { viewModel.playNext() }

		viewBinding.playerView.setControllerVisibilityListener(
			PlayerView.ControllerVisibilityListener { visibility ->
				val visible = visibility == View.VISIBLE
				val alpha = if (visible) 1f else 0f
				viewBinding.toolbar.animate().alpha(alpha).setDuration(200).start()
				viewBinding.toolbar.visibility = if (visible) View.VISIBLE else View.GONE
				viewBinding.layoutControls.visibility = if (visible) View.VISIBLE else View.GONE
			}
		)
	}

	// ───── Gestures ─────

	@SuppressLint("ClickableViewAccessibility")
	private fun setupGestures() {
		gestureDetector = GestureDetectorCompat(this, object : GestureDetector.SimpleOnGestureListener() {
			override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
				if (viewModel.isLocked.value) return true
				toggleController()
				return true
			}

			override fun onDoubleTap(e: MotionEvent): Boolean {
				if (viewModel.isLocked.value) return false
				val width = viewBinding.playerView.width.toFloat()
				val x = e.x
				val seekMs = 10_000L
				when {
					x < width / 3 -> {
						seekDelta = -seekMs
						player?.let {
							val pos = (it.currentPosition - seekMs).coerceAtLeast(0)
							it.seekTo(pos)
						}
						showSeekDelta(-seekMs)
					}
					x > width * 2 / 3 -> {
						seekDelta = seekMs
						player?.let {
							val pos = (it.currentPosition + seekMs).coerceAtMost(it.duration)
							it.seekTo(pos)
						}
						showSeekDelta(seekMs)
					}
					else -> {
						player?.let {
							if (it.isPlaying) it.pause() else it.play()
						}
					}
				}
				return true
			}

			override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
				if (e1 == null || viewModel.isLocked.value) return false
				val height = viewBinding.playerView.height.toFloat()
				val halfWidth = viewBinding.playerView.width / 2f
				val delta = -distanceY / height

				if (e1.x < halfWidth) {
					val newBrightness = (viewModel.brightness.value + delta).coerceIn(0f, 1f)
					viewModel.setBrightness(this@PlayerActivity, newBrightness)
					showVerticalIndicator("Brightness", newBrightness)
				} else {
					val newVolume = (viewModel.volume.value + delta).coerceIn(0f, 1f)
					viewModel.setVolume(newVolume)
					showVerticalIndicator("Volume", newVolume)
				}
				return true
			}
		})

		viewBinding.playerView.setOnTouchListener { _, event ->
			gestureDetector.onTouchEvent(event)
			if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
				viewBinding.gestureIndicator.visibility = View.GONE
			}
			true
		}
	}

	private fun toggleController() {
		val pv = viewBinding.playerView
		if (pv.isControllerFullyVisible) pv.hideController() else pv.showController()
	}

	// ───── Speed Dialog ─────

	private fun showSpeedDialog() {
		val speeds = arrayOf("0.25x", "0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "1.75x", "2.0x", "2.5x", "3.0x")
		val speedValues = floatArrayOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
		val currentSpeed = viewModel.playbackSpeed.value
		val checkedIndex = speedValues.indexOfFirst { it == currentSpeed }.coerceAtLeast(3)

		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.default_speed)
			.setSingleChoiceItems(speeds, checkedIndex) { dialog, which ->
				viewModel.setPlaybackSpeed(speedValues[which])
				viewBinding.btnSpeed.text = speeds[which]
				dialog.dismiss()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	// ───── Quality Dialog ─────

	private fun showQualityDialog() {
		val qualities = viewModel.availableQualities.value
		if (qualities.isEmpty()) {
			Toast.makeText(this, "No quality options available", Toast.LENGTH_SHORT).show()
			return
		}

		val labels = qualities.map { it.label }.toTypedArray()
		val selected = viewModel.selectedQualityIndex.value
		val checkedItem = if (selected in qualities.indices) selected else -1

		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.quality)
			.setSingleChoiceItems(labels, checkedItem) { dialog, which ->
				viewModel.selectQuality(which)
				applyQuality(qualities[which])
				dialog.dismiss()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun applyQuality(quality: QualityOption) {
		player?.let { p ->
			val params = p.trackSelectionParameters
				.buildUpon()
				.setMaxVideoSize(quality.height, quality.height)
				.setPreferredVideoRoleFlags(C.ROLE_FLAG_MAIN)
				.build()
			p.trackSelectionParameters = params
			Toast.makeText(this, "Quality: ${quality.label}", Toast.LENGTH_SHORT).show()
		}
	}

	// ───── Subtitles ─────

	private fun extractSubtitleTracks(): List<SubtitleTrack> {
		val player = player ?: return emptyList()
		val tracks = player.currentTracks
		if (tracks.groups.isEmpty()) return emptyList()

		val subtitles = mutableListOf<SubtitleTrack>()
		for (group in tracks.groups) {
			if (group.type != C.TRACK_TYPE_TEXT) continue
			for (i in 0 until group.length) {
				val format = group.getTrackFormat(i)
				subtitles.add(
					SubtitleTrack(
						index = i,
						label = format.label ?: format.language ?: "Unknown",
						language = format.language,
						isForced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
					),
				)
			}
		}
		return subtitles
	}

	private fun showSubtitleMenu() {
		val items = arrayOf("Off") + viewModel.subtitleTracks.value.map { it.label }
		val checked = viewModel.selectedSubtitleIndex.value + 1 // +1 because index 0 = Off

		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.subtitles)
			.setSingleChoiceItems(items, checked) { dialog, which ->
				val trackIndex = which - 1 // -1 means Off
				viewModel.selectSubtitleTrack(trackIndex)
				applySubtitleTrack(trackIndex)
				dialog.dismiss()
			}
			.setNeutralButton(R.string.subtitle_settings) { _, _ -> showSubtitleSettings() }
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun applySubtitleTrack(trackIndex: Int) {
		player?.let { p ->
			val params = p.trackSelectionParameters
				.buildUpon()
				.apply {
					if (trackIndex < 0) {
						// Disable subtitles
						setPreferredTextLanguage(null)
						setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
					} else {
						// Enable — clear disabled flag and prefer the track's language
						setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
						val tracks = viewModel.subtitleTracks.value
						if (trackIndex in tracks.indices) {
							setPreferredTextLanguage(tracks[trackIndex].language)
						}
					}
				}
				.build()
			p.trackSelectionParameters = params
		}
	}

	private fun showSubtitleSettings() {
		val style = viewModel.subtitleStyle.value
		val fontSizeLabels = arrayOf("50%", "75%", "100%", "125%", "150%", "175%", "200%")
		val fontSizeValues = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
		val currentSizeIndex = fontSizeValues.indexOfFirst { it == style.fontSizeFraction }.coerceAtLeast(2)

		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.subtitle_settings)
			.setItems(
				arrayOf(
					getString(R.string.subtitle_font_size),
					getString(R.string.subtitle_color),
					if (style.isEnabled) getString(R.string.subtitle_disable) else getString(R.string.subtitle_enable),
				),
			) { _, which ->
				when (which) {
					0 -> showFontSizeDialog(fontSizeLabels, fontSizeValues, currentSizeIndex)
					1 -> {
						viewModel.cycleSubtitleColor()
						applySubtitleStyle()
					}
					2 -> {
						viewModel.setSubtitleEnabled(!style.isEnabled)
						applySubtitleStyle()
					}
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun showFontSizeDialog(
		labels: Array<String>,
		values: FloatArray,
		checked: Int,
	) {
		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.subtitle_font_size)
			.setSingleChoiceItems(labels, checked) { dialog, which ->
				viewModel.setSubtitleFontSize(values[which])
				applySubtitleStyle()
				dialog.dismiss()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun applySubtitleStyle() {
		val style = viewModel.subtitleStyle.value
		val subtitleView = viewBinding.playerView.subtitleView ?: return

		subtitleView.setStyle(
			androidx.media3.ui.CaptionStyleCompat(
				style.textColor,
				style.backgroundColor,
				android.graphics.Color.TRANSPARENT,
				androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
				style.textColor,
				null,
			),
		)

		// Font scaling via bottom margin trick — Media3 doesn't expose fontSize directly
		subtitleView.alpha = if (style.isEnabled) 1.0f else 0.0f

		// Apply font size through view scale
		subtitleView.scaleX = style.fontSizeFraction
		subtitleView.scaleY = style.fontSizeFraction
	}

	// ───── Aspect Ratio ─────

	private fun cycleAspectRatio() {
		val mode = viewModel.cycleResizeMode()
		val (label, resizeMode) = when (mode) {
			PlayerViewModel.RESIZE_FIT -> "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT
			PlayerViewModel.RESIZE_FILL -> "Fill" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM
			PlayerViewModel.RESIZE_ZOOM -> "Crop" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM
			PlayerViewModel.RESIZE_16_9 -> "16:9" to AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
			PlayerViewModel.RESIZE_4_3 -> "4:3" to AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
			else -> "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT
		}
		viewBinding.playerView.resizeMode = resizeMode
		viewBinding.btnResize.text = label
	}

	// ───── Fullscreen ─────

	private fun updateFullscreenUi(fullscreen: Boolean) {
		if (fullscreen) {
			supportActionBar?.hide()
			viewBinding.toolbar.visibility = View.GONE
			window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
			WindowCompat.setDecorFitsSystemWindows(window, false)
			val controller = WindowInsetsControllerCompat(window, window.decorView)
			controller.hide(WindowInsetsCompat.Type.systemBars())
			controller.systemBarsBehavior =
				WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
			requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
		} else {
			supportActionBar?.show()
			viewBinding.toolbar.visibility = View.VISIBLE
			window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
			WindowCompat.setDecorFitsSystemWindows(window, true)
			val controller = WindowInsetsControllerCompat(window, window.decorView)
			controller.show(WindowInsetsCompat.Type.systemBars())
			requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
		}
	}

	// ───── PiP ─────

	private fun enterPipMode() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported) return

		player?.let { p ->
			viewModel.savePlayerState(p.currentPosition, p.playWhenReady)
		}

		val pipIntent = Intent(this, PlayerActivity::class.java).apply {
			action = Intent.ACTION_MAIN
		}
		val pendingIntent = PendingIntent.getActivity(
			this, 0, pipIntent,
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
		)

		val pipParams = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			PictureInPictureParams.Builder()
				.setAspectRatio(android.util.Rational(16, 9))
				.setActions(
					listOf(
						android.app.RemoteAction(
							Icon.createWithResource(this, R.drawable.ic_action_play),
							getString(R.string.resume),
							getString(R.string.resume),
							pendingIntent,
						),
					),
				)
				.build()
		} else {
			viewModel.buildPipParams()
		}

		enterPictureInPictureMode(pipParams)
	}

	override fun onUserLeaveHint() {
		super.onUserLeaveHint()
		// Auto-enter PiP when user navigates away during playback
		if (isPipSupported && player?.isPlaying == true && !viewModel.isInPipMode.value) {
			enterPipMode()
		}
	}

	override fun onPictureInPictureModeChanged(
		isInPictureInPictureMode: Boolean,
		newConfig: android.content.res.Configuration,
	) {
		super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
		viewModel.onPipModeChanged(isInPictureInPictureMode)

		if (isInPictureInPictureMode) {
			// Hide controls while in PiP
			supportActionBar?.hide()
			viewBinding.toolbar.visibility = View.GONE
			viewBinding.layoutControls.visibility = View.GONE
		} else {
			// Restore controls when returning from PiP
			supportActionBar?.show()
			viewBinding.toolbar.visibility = View.VISIBLE
			viewBinding.layoutControls.visibility = View.VISIBLE
			player?.let { p ->
				if (viewModel.restorePosition > 0) {
					p.seekTo(viewModel.restorePosition)
				}
				p.playWhenReady = viewModel.restorePlayWhenReady
			}
		}
	}

	// ───── Playlist ─────

	private fun setupDownloadButton() {
		viewModel.downloadState.observe(this) { state ->
			val btn = viewBinding.btnDownload
			when (state) {
				is PlayerViewModel.DownloadState.Idle -> {
					btn.icon = resources.getDrawable(android.R.drawable.ic_menu_save, theme)
					btn.contentDescription = getString(R.string.download)
					btn.setOnClickListener { viewModel.downloadCurrentEpisode() }
				}
				is PlayerViewModel.DownloadState.Downloading -> {
					btn.icon = resources.getDrawable(android.R.drawable.ic_menu_upload, theme)
					btn.contentDescription = getString(R.string.downloading)
					btn.setOnClickListener(null)
				}
				is PlayerViewModel.DownloadState.Progress -> {
					val pct = if (state.total > 0L) (state.bytes * 100 / state.total).toInt() else 0
					btn.icon = resources.getDrawable(android.R.drawable.ic_menu_upload, theme)
					btn.text = "$pct%"
					btn.contentDescription = getString(R.string.downloading)
				}
				is PlayerViewModel.DownloadState.Complete -> {
					btn.icon = resources.getDrawable(android.R.drawable.ic_menu_delete, theme)
					btn.text = ""
					btn.contentDescription = getString(R.string.delete)
					btn.setOnClickListener { viewModel.deleteDownloadedEpisode() }
				}
				is PlayerViewModel.DownloadState.Error -> {
					btn.icon = resources.getDrawable(android.R.drawable.ic_menu_save, theme)
					btn.contentDescription = getString(R.string.download)
					btn.setOnClickListener { viewModel.downloadCurrentEpisode() }
				}
			}
		}
	}

	private fun showPlaylist() {
		if (viewModel.playlist.value.isEmpty()) {
			Toast.makeText(this, R.string.playlist_empty, Toast.LENGTH_SHORT).show()
			return
		}

		if (playlistSheet == null) {
			playlistSheet = PlaylistBottomSheet().apply {
				viewModel = this@PlayerActivity.viewModel
				onItemClick = { index -> this@PlayerActivity.viewModel.playIndex(index) }
				onPlayPauseClick = {
					player?.let { p ->
						if (p.isPlaying) p.pause() else p.play()
					}
				}
			}
		}
		playlistSheet?.show(supportFragmentManager, "playlist")
	}

	private fun updatePlayPauseState() {
		// Update PiP params with play/pause state if needed
	}

	private fun showSeekDelta(deltaMs: Long) {
		val sign = if (deltaMs > 0) "+" else ""
		val secs = deltaMs / 1000
		viewBinding.gestureIndicator.text = "${sign}${secs}s"
		viewBinding.gestureIndicator.visibility = View.VISIBLE
		viewBinding.gestureIndicator.postDelayed({
			viewBinding.gestureIndicator.visibility = View.GONE
		}, 600)
	}

	private fun showVerticalIndicator(label: String, value: Float) {
		val pct = (value * 100).toInt()
		viewBinding.gestureIndicator.text = "$label: $pct%"
		viewBinding.gestureIndicator.visibility = View.VISIBLE
		viewBinding.gestureIndicator.postDelayed({
			viewBinding.gestureIndicator.visibility = View.GONE
		}, 600)
	}

	override fun onStart() {
		super.onStart()
		player?.play()
	}

	override fun onStop() {
		super.onStop()
		if (!viewModel.isInPipMode.value) {
			player?.pause()
		}
	}

	override fun onDestroy() {
		super.onDestroy()
		player?.release()
		player = null
		viewModel.releasePlayer()
		playlistSheet = null
	}
}
