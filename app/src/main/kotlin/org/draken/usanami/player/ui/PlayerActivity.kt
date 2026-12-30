package org.draken.usanami.player.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Rational
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.TextureView
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.BaseFullscreenActivity
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.databinding.ActivityPlayerBinding
import org.draken.usanami.player.playlist.PlaylistItem
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import com.google.android.material.R as materialR

@UnstableApi
@AndroidEntryPoint
class PlayerActivity : BaseFullscreenActivity<ActivityPlayerBinding>() {

	@Inject
	lateinit var settings: AppSettings

	private val viewModel: PlayerViewModel by viewModels()
	private var player: Player? = null
	private lateinit var gestureDetector: GestureDetectorCompat

	private var isPipSupported = false
	private var isLandscape = false
	private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
	private var fullscreenDragCandidate = false
	private var fullscreenDragActive = false
	private var fullscreenDragStartX = 0f
	private var fullscreenDragStartY = 0f
	private var originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

	private val mainHandler = Handler(Looper.getMainLooper())
	private var controlsVisible = false
	private var isSeeking = false
	private var resumeOnStart = false
	private var descriptionExpanded = false
	private var playCornerTargetPx = -1
	private var cornerAnimator: ValueAnimator? = null
	private var currentDownloadState: PlayerViewModel.DownloadState = PlayerViewModel.DownloadState.Idle

	private var episodesSheet: EpisodesBottomSheet? = null
	private var bookmarkSheet: BookmarkSheet? = null
	private var inlineEpisodesController: EpisodesPanelController? = null

	// Hold-to-2x / drag-down-to-lock gesture state
	private var holdSpeedCandidate = false
	private var holdSpeedTriggered = false
	private var holdSpeedLocked = false
	private var holdSpeedDraggedLock = false
	private var lockedSpeedTapCandidate = false
	private var holdSpeedTapStartX = 0f
	private var holdSpeedTapStartY = 0f
	private var speedBeforeHold = 1.0f
	private var lastVideoError: String? = null
	private var videoErrorExpanded = false

	private val hideControlsRunnable = Runnable {
		if (player?.isPlaying == true && !isSeeking) hideControls()
	}

	private val progressRunnable = object : Runnable {
		override fun run() {
			updateProgress()
			mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
		}
	}

	private val hideIndicatorRunnable = Runnable {
		viewBinding.gestureIndicator.visibility = View.GONE
	}

	private val holdSpeedRunnable = Runnable { activateHoldSpeed() }

	private val hideSeekFeedbackRunnable = Runnable {
		viewBinding.tvSeekBack.visibility = View.GONE
		viewBinding.tvSeekForward.visibility = View.GONE
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		applyPlayerTheme()
		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

		isPipSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
			packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
		originalOrientation = requestedOrientation

		bindUi()
		observeViewModel()
		loadPlaylistFromIntent()
	}

	private fun applyPlayerTheme() {
		if (DynamicColors.isDynamicColorAvailable()) {
			DynamicColors.applyToActivityIfAvailable(
				this,
				DynamicColorsOptions.Builder()
					.setThemeOverlay(materialR.style.ThemeOverlay_Material3_DynamicColors_Dark)
					.build(),
			)
		} else {
			theme.applyStyle(R.style.ThemeOverlay_Usanami_Player, true)
		}
		WindowInsetsControllerCompat(window, window.decorView).apply {
			isAppearanceLightStatusBars = false
			isAppearanceLightNavigationBars = false
		}
	}

	// ───── Bind / rotation ─────

	private fun bindUi() {
		isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
		episodesSheet = null
		inlineEpisodesController = null
		playCornerTargetPx = -1
		cornerAnimator?.cancel()

		val b = ActivityPlayerBinding.inflate(layoutInflater)
		setContentView(b)
		b.videoContainer.clipChildren = false
		b.videoContainer.clipToPadding = false
		b.playerView.player = player
		applyResizeMode(viewModel.resizeMode.value)

		if (isLandscape) {
			b.contentScroll.visibility = View.GONE
			b.bottomBar.chipScroll.visibility = View.VISIBLE
			b.bottomBar.btnFullscreenIcon.visibility = View.GONE
		} else {
			b.contentScroll.visibility = View.VISIBLE
			b.bottomBar.chipScroll.visibility = View.GONE
			b.bottomBar.btnFullscreenIcon.visibility = View.VISIBLE
			applyVideoAspectRatio()
		}

		applyOrientationInsets()
		setupControls()
		setupGestures()
		setupPortraitContent()
		updateLockUi()
		refreshAllState()
		applySystemBars()
		applySubtitleStyle()
		viewBinding.videoError.btnErrorMore.setOnClickListener { toggleVideoErrorExpanded() }
		lastVideoError?.let { showVideoError(it) }
		if (viewModel.isLocked.value) {
			updateLockUi()
		} else if (controlsVisible) {
			showControls()
		}
	}

	override fun onConfigurationChanged(newConfig: Configuration) {
		super.onConfigurationChanged(newConfig)
		if (viewModel.isInPipMode.value) return
		val newLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
		if (newLandscape == isLandscape) return
		dismissTransientSheets()
		controlsVisible = false
		bindUi()
	}

	private fun dismissTransientSheets() {
		(supportFragmentManager.findFragmentByTag(TAG_EPISODES_SHEET) as? EpisodesBottomSheet)
			?.dismissAllowingStateLoss()
		listOf(TAG_SPEED_SHEET, TAG_QUALITY_SHEET, TAG_SUBTITLE_SHEET).forEach { tag ->
			(supportFragmentManager.findFragmentByTag(tag) as? OptionSheet)?.dismissAllowingStateLoss()
		}
		(supportFragmentManager.findFragmentByTag(TAG_SUBTITLE_STYLE_SHEET) as? SubtitleStyleSheet)
			?.dismissAllowingStateLoss()
		(supportFragmentManager.findFragmentByTag(TAG_BOOKMARK_SHEET) as? BookmarkSheet)
			?.dismissAllowingStateLoss()
		episodesSheet = null
		bookmarkSheet = null
	}

	private fun applyVideoAspectRatio() {
		viewBinding.videoContainer.doOnLayout { v ->
			if (isLandscape) return@doOnLayout
			val width = v.width
			if (width <= 0) return@doOnLayout
			val target = width * 9 / 16
			if (v.layoutParams.height != target) {
				v.post {
					if (isLandscape) return@post
					val lp = v.layoutParams
					if (lp.height != target) {
						lp.height = target
						v.layoutParams = lp
					}
				}
			}
		}
	}

	// ───── Insets / system bars ─────

	private fun applyOrientationInsets() {
		val root = viewBinding.root
		if (!isLandscape) {
			ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
				val bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
				)
				v.updatePadding(top = bars.top, left = bars.left, right = bars.right)
				insets
			}
			val scroll = viewBinding.contentScroll
			ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
				val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
				v.updatePadding(bottom = bars.bottom)
				insets
			}
		} else {
			ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets -> insets }
			val topBar = viewBinding.topBar.root
			val baseTop = topBar.paddingTop
			val baseStart = topBar.paddingStart
			val baseEnd = topBar.paddingEnd
			ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
				val bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
				)
				val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
				v.updatePadding(
					top = baseTop + maxOf(bars.top, cutout.top),
					left = baseStart + maxOf(bars.left, cutout.left),
					right = baseEnd + maxOf(bars.right, cutout.right),
				)
				insets
			}
			val bottomBar = viewBinding.bottomBar.root
			val baseBottom = bottomBar.paddingBottom
			ViewCompat.setOnApplyWindowInsetsListener(bottomBar) { v, insets ->
				val bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
				)
				val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
				v.updatePadding(
					bottom = baseBottom + maxOf(bars.bottom, cutout.bottom),
					left = maxOf(bars.left, cutout.left),
					right = maxOf(bars.right, cutout.right),
				)
				insets
			}
		}
	}

	private fun applySystemBars() {
		val controller = WindowInsetsControllerCompat(window, window.decorView)
		if (isLandscape) {
			controller.systemBarsBehavior =
				WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
			controller.hide(WindowInsetsCompat.Type.systemBars())
		} else {
			controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
			controller.show(WindowInsetsCompat.Type.systemBars())
		}
		ViewCompat.requestApplyInsets(viewBinding.root)
	}

	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat = insets

	// ───── Controls wiring ─────

	private fun setupControls() {
		val top = viewBinding.topBar
		val bottom = viewBinding.bottomBar
		val content = viewBinding.playerContent

		top.btnBack.setOnClickListener { finish() }
		top.btnPip.visibility = if (isPipSupported) View.VISIBLE else View.GONE
		top.btnPip.setOnClickListener { enterPipMode() }
		top.btnDownload.setOnClickListener { onDownloadClicked() }
		top.episodesPill.root.setOnClickListener { onEpisodesPillClick() }

		viewBinding.btnPlayPause.setOnClickListener {
			togglePlayPause()
			scheduleHideControls()
		}
		viewBinding.btnSkipPrev.setOnClickListener {
			if (viewModel.playPrevious()) scheduleHideControls()
		}
		viewBinding.btnSkipNext.setOnClickListener {
			if (viewModel.playNext()) scheduleHideControls()
		}
		viewBinding.btnUnlock.setOnClickListener { unlockControls() }

		bottom.seekBar.onSeekStart = {
			isSeeking = true
			mainHandler.removeCallbacks(hideControlsRunnable)
		}
		bottom.seekBar.onSeekProgress = { fraction ->
			val duration = player?.duration ?: 0L
			if (duration > 0L && duration != C.TIME_UNSET) {
				bottom.tvPosition.text = PlayerFormat.formatTime((fraction * duration).toLong())
			}
		}
		bottom.seekBar.onSeekEnd = { fraction ->
			isSeeking = false
			val duration = player?.duration ?: 0L
			if (duration > 0L && duration != C.TIME_UNSET) {
				player?.seekTo((fraction * duration).toLong())
			}
			updateProgress()
			scheduleHideControls()
		}

		bottom.btnFullscreenIcon.setOnClickListener { enterFullscreen() }

		viewBinding.topBar.btnTopBookmark?.let { btn ->
			// Tap saves a bookmark instantly; hold opens the management sheet.
			btn.contentDescription = getString(R.string.player_bookmark_button_cd)
			btn.setOnClickListener { addBookmarkAtCurrentPosition() }
			btn.setOnLongClickListener {
				showBookmarkSheet()
				true
			}
		}

		bottom.chipSpeed.setOnClickListener { showSpeedSheet() }
		bottom.chipQuality.setOnClickListener { showQualitySheet() }
		bottom.chipSubtitles.setOnClickListener { showSubtitleSheet() }
		bottom.chipResize.setOnClickListener {
			viewModel.cycleResizeMode()
			scheduleHideControls()
		}
		bottom.chipFullscreen.setOnClickListener { exitFullscreen() }
		bottom.chipLock.setOnClickListener { lockControls() }

		content.btnContentEpisodes.root.setOnClickListener { onEpisodesPillClick() }
		content.btnActionDownload.setOnClickListener { onDownloadClicked() }
		content.btnActionSubtitles.setOnClickListener { showSubtitleSheet() }
		content.btnActionSpeed.setOnClickListener { showSpeedSheet() }
		content.btnActionQuality.setOnClickListener { showQualitySheet() }
		content.btnDescriptionToggle.setOnClickListener { toggleDescription() }

		viewBinding.root.post { setupTouchTargets() }
	}

	private fun setupTouchTargets() {
		val min = dp(48)
		val top = viewBinding.topBar
		top.root.touchDelegate = TouchDelegateGroup(top.root).apply {
			addHitArea(top.btnBack, min)
			addHitArea(top.btnPip, min)
			addHitArea(top.btnDownload, min)
		}

		val bottom = viewBinding.bottomBar
		if (bottom.chipScroll.visibility == View.VISIBLE) {
			val chipRow = bottom.chipScroll.getChildAt(0) as? ViewGroup
			if (chipRow != null) {
				chipRow.touchDelegate = TouchDelegateGroup(chipRow).apply {
					addHitArea(bottom.chipSpeed, min)
					addHitArea(bottom.chipQuality, min)
					addHitArea(bottom.chipSubtitles, min)
					addHitArea(bottom.chipResize, min)
					addHitArea(bottom.chipFullscreen, min)
					addHitArea(bottom.chipLock, min)
				}
			}
		}

		val seekRow = bottom.btnFullscreenIcon.parent as? ViewGroup
		if (seekRow != null) {
			seekRow.touchDelegate = TouchDelegateGroup(seekRow).apply {
				addHitArea(bottom.btnFullscreenIcon, min)
			}
		}
	}

	private fun setupPortraitContent() {
		val content = viewBinding.playerContent
		if (isLandscape) {
			inlineEpisodesController = null
			return
		}
		inlineEpisodesController = EpisodesPanelController(
			context = this,
			binding = content.episodesPanel,
			settings = settings,
			isSheet = false,
			onEpisodeClick = { episode -> onEpisodeSelected(episode, fromSheet = false) },
		)
	}

	private fun loadPlaylistFromIntent() {
		@Suppress("DEPRECATION")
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

	// ───── Observers ─────

	private fun observeViewModel() {
		viewModel.mediaItem.observe(this) { item ->
			if (item != null) initializePlayer(item)
		}
		viewModel.title.observe(this) { updateHeaderUi() }
		viewModel.seriesTitle.observe(this) { updateHeaderUi() }
		viewModel.seriesDescription.observe(this) { bindDescription() }
		viewModel.episodes.observe(this) { submitEpisodes() }
		viewModel.currentIndex.observe(this) {
			submitEpisodes()
			updateSkipButtons()
		}
		viewModel.downloadedIds.observe(this) { submitEpisodes() }
		viewModel.playbackSpeed.observe(this) { updateSpeedUi() }
		viewModel.resizeMode.observe(this) {
			applyResizeMode(it)
			updateResizeUi()
		}
		viewModel.availableQualities.observe(this) { updateQualityUi() }
		viewModel.selectedQualityIndex.observe(this) { updateQualityUi() }
		viewModel.subtitleTracks.observe(this) { updateSubtitleUi() }
		viewModel.selectedSubtitleIndex.observe(this) { updateSubtitleUi() }
		viewModel.subtitleStyle.observe(this) { applySubtitleStyle() }
		viewModel.downloadState.observe(this) { state ->
			currentDownloadState = state
			updateDownloadUi(state)
		}
		viewModel.isLocked.observe(this) { updateLockUi() }
		viewModel.onError.observeEvent(this) { error ->
			showVideoError(error)
		}
	}

	// ───── In-video error overlay ─────

	private fun showVideoError(detail: String) {
		lastVideoError = detail
		videoErrorExpanded = false
		val err = viewBinding.videoError
		err.tvErrorDetail.text = detail
		err.tvErrorFull.text = detail
		err.tvErrorDetail.visibility = View.VISIBLE
		err.svErrorFull.visibility = View.GONE
		err.btnErrorMore.setText(R.string.player_error_more)
		err.videoErrorOverlay.visibility = View.VISIBLE
		viewBinding.bufferingIndicator.visibility = View.GONE
		viewBinding.gestureIndicator.visibility = View.GONE
	}

	private fun toggleVideoErrorExpanded() {
		videoErrorExpanded = !videoErrorExpanded
		val err = viewBinding.videoError
		err.tvErrorDetail.visibility = if (videoErrorExpanded) View.GONE else View.VISIBLE
		err.svErrorFull.visibility = if (videoErrorExpanded) View.VISIBLE else View.GONE
		err.btnErrorMore.setText(if (videoErrorExpanded) R.string.player_error_less else R.string.player_error_more)
	}

	private fun refreshAllState() {
		updateHeaderUi()
		updateQualityUi()
		updateSubtitleUi()
		updateSpeedUi()
		updateResizeUi()
		updateSkipButtons()
		updateDownloadUi(currentDownloadState)
		updatePlayPauseState(animate = false)
		updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
		bindDescription()
		submitEpisodes()
	}

	// ───── Player ─────

	private fun initializePlayer(mediaItem: MediaItem) {
		if (player == null) {
			val created = viewModel.createPlayer(this)
			created.playbackParameters = PlaybackParameters(viewModel.playbackSpeed.value)
			created.volume = viewModel.volume.value
			player = created
			viewBinding.playerView.player = created
			setupPlayerListeners()
		}
		lastVideoError = null
		viewBinding.videoError.videoErrorOverlay.visibility = View.GONE
		player?.setMediaItem(mediaItem)
		player?.prepare()
		val resumeMs = viewModel.consumePendingSeek()
		if (resumeMs > 0L) {
			player?.seekTo(resumeMs)
		}
		player?.play()
		updateBufferingState(true)
		updateSkipButtons()
		updatePlayPauseState(animate = false)
		if (viewModel.isLocked.value) updateLockUi() else showControls()
	}

	private fun setupPlayerListeners() {
		player?.addListener(object : Player.Listener {
			override fun onPlaybackStateChanged(playbackState: Int) {
				updateBufferingState(playbackState == Player.STATE_BUFFERING)
				if (playbackState == Player.STATE_READY) refreshTracks()
				if (playbackState == Player.STATE_ENDED) {
					viewModel.onEpisodeEnded()
					if (viewModel.isLocked.value) updateLockUi() else showControls()
				}
				updatePlayPauseState()
			}

			override fun onIsPlayingChanged(isPlaying: Boolean) {
				updatePlayPauseState()
				if (isPlaying) {
					scheduleHideControls()
				} else {
					mainHandler.removeCallbacks(hideControlsRunnable)
					if (!viewModel.isLocked.value) showControls()
				}
			}

			override fun onTracksChanged(tracks: Tracks) {
				if (player?.playbackState == Player.STATE_READY) refreshTracks()
			}

			override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
				if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
					viewModel.playNext()
				}
			}

			override fun onPlayerError(error: PlaybackException) {
				showVideoError(formatErrorDetail(error, error.errorCodeName))
			}
		})
	}

	private fun refreshTracks() {
		viewModel.setAvailableQualities(extractQualityOptions())
		val subtitleList = extractSubtitleTracks()
		val previousSelection = viewModel.selectedSubtitleIndex.value
		viewModel.setSubtitleTracks(subtitleList)
		if (viewModel.selectedQualityIndex.value >= viewModel.availableQualities.value.size) {
			viewModel.resetQualitySelection()
		}
		if (previousSelection !in subtitleList.indices) {
			// Keep the user's pick (including an explicit "Off") when it still applies;
			// otherwise prefer a track matching the app language, then a track marked default.
			val chosen = if (viewModel.wasSubtitleChosenByUser()) {
				-1
			} else {
				val languageIndex = viewModel.selectSubtitleForLanguage(appLanguageTags())
				if (languageIndex >= 0) languageIndex else subtitleList.indexOfFirst { it.isDefault }
			}
			viewModel.selectSubtitleTrack(chosen)
			applySubtitleTrack(chosen)
		}
		applySubtitleStyle()
		updateQualityUi()
		updateSubtitleUi()
	}

	/** Current app language(s), preferring the per-app language list over system locale. */
	private fun appLanguageTags(): List<String> {
		val configured = settings.appLocales.toLanguageTags()
			.split(',')
			.map { it.trim() }
			.filter { it.isNotEmpty() }
		if (configured.isNotEmpty()) return configured
		val locales = resources.configuration.locales
		return buildList {
			for (i in 0 until locales.size()) {
				val tag = locales[i].toLanguageTag()
				if (tag.isNotBlank() && tag != "und") add(tag)
			}
		}
	}

	private fun extractQualityOptions(): List<QualityOption> {
		val p = player ?: return emptyList()
		val tracks = p.currentTracks
		if (tracks.groups.isEmpty()) return emptyList()
		val qualities = mutableListOf<QualityOption>()
		val seen = mutableSetOf<Int>()
		for (group in tracks.groups) {
			if (group.type != C.TRACK_TYPE_VIDEO) continue
			for (i in 0 until group.length) {
				val format = group.getTrackFormat(i)
				val height = format.height
				if (height > 0 && seen.add(height)) {
					val label = format.label?.takeIf { it.isNotBlank() } ?: "${height}p"
					qualities += QualityOption(label, height, format.bitrate)
				}
			}
		}
		return qualities.sortedByDescending { it.height }
	}

	private fun extractSubtitleTracks(): List<SubtitleTrack> {
		val p = player ?: return emptyList()
		val tracks = p.currentTracks
		if (tracks.groups.isEmpty()) return emptyList()
		val subtitles = mutableListOf<SubtitleTrack>()
		for ((groupIndex, group) in tracks.groups.withIndex()) {
			if (group.type != C.TRACK_TYPE_TEXT) continue
			for (i in 0 until group.length) {
				val format = group.getTrackFormat(i)
				val label = format.label?.takeIf { it.isNotBlank() }
					?: format.language?.takeIf { it.isNotBlank() }
					?: getString(R.string.subtitles)
				subtitles += SubtitleTrack(
					index = subtitles.size,
					label = label,
					language = format.language,
					isForced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
					groupIndex = groupIndex,
					trackIndex = i,
					isDefault = format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
				)
			}
		}
		return subtitles
	}

	// ───── Playback / controls ─────

	private fun togglePlayPause() {
		val p = player ?: return
		if (p.isPlaying) {
			p.pause()
		} else {
			if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
			p.play()
		}
		updatePlayPauseState()
	}

	private fun updateBufferingState(buffering: Boolean) {
		val inPip = viewModel.isInPipMode.value
		viewBinding.bufferingIndicator.visibility = if (buffering && !inPip) View.VISIBLE else View.GONE
		if (!viewModel.isLocked.value && !inPip) {
			viewBinding.centerControls.visibility = if (buffering) View.INVISIBLE else View.VISIBLE
		}
	}

	private fun updatePlayPauseState(animate: Boolean = true) {
		val playing = player?.isPlaying == true
		val btn = viewBinding.btnPlayPause
		btn.setIconResource(if (playing) R.drawable.ic_p_pause else R.drawable.ic_p_play)
		btn.contentDescription = getString(if (playing) R.string.pause else R.string.resume)
		val target = if (playing) {
			minOf(btn.width, btn.height).takeIf { it > 0 }?.div(2) ?: 0
		} else {
			dp(22)
		}
		if (target <= 0) return
		if (playCornerTargetPx == target) return
		playCornerTargetPx = target
		cornerAnimator?.cancel()
		if (!animate || btn.width == 0) {
			btn.cornerRadius = target
			return
		}
		cornerAnimator = ValueAnimator.ofInt(btn.cornerRadius, target).apply {
			duration = 300L
			addUpdateListener { anim -> btn.cornerRadius = anim.animatedValue as Int }
			start()
		}
	}

	private fun updateSkipButtons() {
		val prev = viewBinding.btnSkipPrev
		val next = viewBinding.btnSkipNext
		val hasPrev = viewModel.hasPrevious()
		val hasNext = viewModel.hasNext()
		prev.isEnabled = hasPrev
		prev.alpha = if (hasPrev) 1f else 0.38f
		next.isEnabled = hasNext
		next.alpha = if (hasNext) 1f else 0.38f
	}

	private fun updateProgress() {
		val p = player
		val bottom = viewBinding.bottomBar
		if (p == null) {
			bottom.tvPosition.text = PlayerFormat.formatTime(0L)
			bottom.tvDuration.text = "--:--"
			bottom.seekBar.progress = 0f
			return
		}
		val duration = p.duration
		val hasDuration = duration > 0L && duration != C.TIME_UNSET
		viewModel.onPlaybackProgress()
		if (!isSeeking) {
			if (hasDuration) {
				val pos = p.currentPosition.coerceIn(0L, duration)
				bottom.seekBar.progress = (pos.toFloat() / duration).coerceIn(0f, 1f)
				val buffered = p.bufferedPosition.coerceIn(0L, duration)
				bottom.seekBar.bufferedProgress = (buffered.toFloat() / duration).coerceIn(0f, 1f)
				bottom.tvPosition.text = PlayerFormat.formatTime(pos)
				bottom.tvDuration.text = PlayerFormat.formatTime(duration)
			} else {
				bottom.seekBar.progress = 0f
				bottom.seekBar.bufferedProgress = 0f
				bottom.tvPosition.text = PlayerFormat.formatTime(0L)
				bottom.tvDuration.text = "--:--"
			}
		}
		val progress = currentEpisodeProgress()
		inlineEpisodesController?.setCurrentProgress(progress)
		episodesSheet?.setProgress(progress)
		updatePlayPauseState()
		updateSkipButtons()
	}

	private fun currentEpisodeProgress(): Int {
		val p = player ?: return 0
		val duration = p.duration
		if (duration <= 0L || duration == C.TIME_UNSET) return 0
		return ((p.currentPosition.coerceAtLeast(0L) * 100L) / duration).toInt().coerceIn(0, 100)
	}

	private fun showControls() {
		if (viewModel.isLocked.value || viewModel.isInPipMode.value) return
		controlsVisible = true
		mainHandler.removeCallbacks(hideControlsRunnable)
		val root = viewBinding.controlsRoot
		val top = viewBinding.topBar.root
		val bottom = viewBinding.bottomBar.root
		root.animate().cancel()
		top.animate().cancel()
		bottom.animate().cancel()
		if (root.visibility != View.VISIBLE) {
			root.alpha = 0f
			root.visibility = View.VISIBLE
			top.translationY = -dp(12).toFloat()
			bottom.translationY = dp(12).toFloat()
		}
		root.animate().alpha(1f).setDuration(240L).start()
		top.animate().translationY(0f).setDuration(240L).start()
		bottom.animate().translationY(0f).setDuration(240L).start()
		updateProgress()
		scheduleHideControls()
	}

	private fun hideControls() {
		if (viewModel.isLocked.value) return
		controlsVisible = false
		mainHandler.removeCallbacks(hideControlsRunnable)
		val root = viewBinding.controlsRoot
		val top = viewBinding.topBar.root
		val bottom = viewBinding.bottomBar.root
		root.animate().cancel()
		root.animate().alpha(0f).setDuration(200L).withEndAction {
			if (!controlsVisible && !viewModel.isLocked.value) {
				viewBinding.controlsRoot.visibility = View.GONE
			}
		}.start()
		top.animate().cancel()
		top.animate().translationY(-dp(12).toFloat()).setDuration(200L).start()
		bottom.animate().cancel()
		bottom.animate().translationY(dp(12).toFloat()).setDuration(200L).start()
	}

	private fun scheduleHideControls() {
		mainHandler.removeCallbacks(hideControlsRunnable)
		if (controlsVisible && player?.isPlaying == true && !isSeeking &&
			!viewModel.isLocked.value && !viewModel.isInPipMode.value
		) {
			mainHandler.postDelayed(hideControlsRunnable, CONTROLS_HIDE_DELAY_MS)
		}
	}

	private fun toggleControls() {
		if (viewModel.isLocked.value) return
		if (controlsVisible) hideControls() else showControls()
	}

	// ───── Lock ─────

	private fun updateLockUi() {
		val locked = viewModel.isLocked.value
		if (locked) {
			controlsVisible = false
			mainHandler.removeCallbacks(hideControlsRunnable)
			viewBinding.controlsRoot.animate().cancel()
			viewBinding.controlsRoot.visibility = View.GONE
			viewBinding.contentScroll.visibility = View.GONE
			viewBinding.btnUnlock.visibility = View.VISIBLE
			viewBinding.gestureIndicator.visibility = View.GONE
			viewBinding.tvSeekBack.visibility = View.GONE
			viewBinding.tvSeekForward.visibility = View.GONE
			viewBinding.bufferingIndicator.visibility = View.GONE
		} else {
			viewBinding.btnUnlock.visibility = View.GONE
			if (!isLandscape && !viewModel.isInPipMode.value) {
				viewBinding.contentScroll.visibility = View.VISIBLE
			}
			updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
			if (holdSpeedLocked) showHoldSpeedLockedIndicator()
		}
	}

	private fun lockControls() {
		if (!viewModel.isLocked.value) viewModel.toggleLock()
		updateLockUi()
	}

	private fun unlockControls() {
		if (viewModel.isLocked.value) viewModel.toggleLock()
		updateLockUi()
		showControls()
	}

	// ───── Gestures ─────

	@SuppressLint("ClickableViewAccessibility")
	private fun setupGestures() {
		gestureDetector = GestureDetectorCompat(this, object : GestureDetector.SimpleOnGestureListener() {
			override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
				if (viewModel.isLocked.value) return true
				toggleControls()
				return true
			}

			override fun onDoubleTap(e: MotionEvent): Boolean {
				if (viewModel.isLocked.value) return false
				val p = player ?: return true
				val width = viewBinding.playerView.width.toFloat()
				if (width <= 0f) return true
				when {
					e.x < width / 3f -> {
						p.seekTo((p.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))
						showSeekFeedback(forward = false)
					}
					e.x > width * 2f / 3f -> {
						val target = p.currentPosition + SEEK_STEP_MS
						val duration = p.duration
						p.seekTo(if (duration > 0L && duration != C.TIME_UNSET) target.coerceAtMost(duration) else target)
						showSeekFeedback(forward = true)
					}
					else -> togglePlayPause()
				}
				updateProgress()
				return true
			}

			override fun onScroll(
				e1: MotionEvent?,
				e2: MotionEvent,
				distanceX: Float,
				distanceY: Float,
			): Boolean {
				if (e1 == null || viewModel.isLocked.value) return false
				val height = viewBinding.playerView.height.toFloat()
				if (height <= 0f) return false
				val third = viewBinding.playerView.width / 3f
				if (e1.x >= third && e1.x <= third * 2f) return false
				val delta = distanceY / height

				if (e1.x < third) {
					val newBrightness = (viewModel.brightness.value + delta).coerceIn(0f, 1f)
					viewModel.setBrightness(this@PlayerActivity, newBrightness)
					showVerticalIndicator(
						getString(R.string.player_gesture_brightness, (newBrightness * 100).toInt()),
					)
				} else {
					val newVolume = (viewModel.volume.value + delta).coerceIn(0f, 1f)
					viewModel.setVolume(newVolume)
					showVerticalIndicator(
						getString(R.string.player_gesture_volume, (newVolume * 100).toInt()),
					)
				}
				return true
			}
		})

		viewBinding.playerView.setOnTouchListener { _, event -> handleVideoTouch(event) }
	}

	/**
	 * Routes touches on the video surface: long-press enables a temporary 2x speed,
	 * keeping the finger down and dragging past a threshold locks that 2x until tapped,
	 * otherwise releasing restores the previous speed. All other gestures are forwarded
	 * to the fullscreen drag handler and the GestureDetector as before.
	 */
	private fun handleVideoTouch(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				holdSpeedTapStartX = event.x
				holdSpeedTapStartY = event.y
				lockedSpeedTapCandidate = false
				if (holdSpeedLocked) {
					lockedSpeedTapCandidate = true
					return true
				}
				holdSpeedTriggered = false
				holdSpeedDraggedLock = false
				holdSpeedCandidate = player != null && !viewModel.isLocked.value &&
					!viewModel.isInPipMode.value
				mainHandler.removeCallbacks(holdSpeedRunnable)
				if (holdSpeedCandidate) mainHandler.postDelayed(holdSpeedRunnable, HOLD_SPEED_DELAY_MS)
				handleFullscreenDrag(event)
				gestureDetector.onTouchEvent(event)
				return true
			}

			MotionEvent.ACTION_MOVE -> {
				if (holdSpeedLocked) return true
				if (holdSpeedTriggered) {
					if (!holdSpeedDraggedLock) {
						val dy = event.y - holdSpeedTapStartY
						val dx = kotlin.math.abs(event.x - holdSpeedTapStartX)
						if (dy >= dp(HOLD_SPEED_LOCK_DRAG_DP) && dy > dx) {
							lockHoldSpeed()
						}
					}
					return true
				}
				if (holdSpeedCandidate) {
					val dx = kotlin.math.abs(event.x - holdSpeedTapStartX)
					val dy = kotlin.math.abs(event.y - holdSpeedTapStartY)
					if (dx > touchSlop || dy > touchSlop) cancelHoldSpeedCandidate()
				}
				handleFullscreenDrag(event)
				gestureDetector.onTouchEvent(event)
				return true
			}

			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				if (holdSpeedLocked) {
					if (event.actionMasked == MotionEvent.ACTION_UP && lockedSpeedTapCandidate &&
						kotlin.math.abs(event.x - holdSpeedTapStartX) <= touchSlop &&
						kotlin.math.abs(event.y - holdSpeedTapStartY) <= touchSlop
					) {
						releaseLockedHoldSpeed()
					}
					lockedSpeedTapCandidate = false
					return true
				}
				if (holdSpeedTriggered) {
					restoreHoldSpeed()
					holdSpeedTriggered = false
					holdSpeedDraggedLock = false
					return true
				}
				cancelHoldSpeedCandidate()
				handleFullscreenDrag(event)
				gestureDetector.onTouchEvent(event)
				if (event.actionMasked == MotionEvent.ACTION_UP) {
					mainHandler.removeCallbacks(hideIndicatorRunnable)
					viewBinding.gestureIndicator.visibility = View.GONE
				}
				return true
			}
		}
		return false
	}

	private fun activateHoldSpeed() {
		if (!holdSpeedCandidate || holdSpeedTriggered || holdSpeedLocked) return
		if (player == null || viewModel.isLocked.value || viewModel.isInPipMode.value) return
		holdSpeedCandidate = false
		holdSpeedTriggered = true
		holdSpeedDraggedLock = false
		speedBeforeHold = viewModel.playbackSpeed.value
		viewModel.setPlaybackSpeed(HOLD_SPEED)
		fullscreenDragCandidate = false
		fullscreenDragActive = false
		resetFullscreenDragTransform(animated = true)
		val indicator = viewBinding.gestureIndicator
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		indicator.text = getString(R.string.player_hold_speed_active)
		indicator.visibility = View.VISIBLE
		viewBinding.playerView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
		// Cancel the in-flight GestureDetector press so it does not fire a single/double tap.
		val cancel = MotionEvent.obtain(
			eventTimeNow(), eventTimeNow(), MotionEvent.ACTION_CANCEL, holdSpeedTapStartX, holdSpeedTapStartY, 0,
		)
		gestureDetector.onTouchEvent(cancel)
		cancel.recycle()
	}

	private fun eventTimeNow(): Long = android.os.SystemClock.uptimeMillis()

	private fun cancelHoldSpeedCandidate() {
		if (holdSpeedCandidate) {
			holdSpeedCandidate = false
			mainHandler.removeCallbacks(holdSpeedRunnable)
		}
	}

	private fun lockHoldSpeed() {
		holdSpeedDraggedLock = true
		holdSpeedLocked = true
		showHoldSpeedLockedIndicator()
		viewBinding.playerView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
	}

	private fun showHoldSpeedLockedIndicator() {
		val indicator = viewBinding.gestureIndicator
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		indicator.text = getString(
			R.string.player_hold_speed_locked,
			PlayerFormat.formatSpeed(speedBeforeHold),
		)
		indicator.visibility = View.VISIBLE
	}

	private fun restoreHoldSpeed() {
		viewModel.setPlaybackSpeed(speedBeforeHold)
		showSpeedReleasedIndicator()
	}

	private fun releaseLockedHoldSpeed() {
		holdSpeedLocked = false
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		lockedSpeedTapCandidate = false
		viewModel.setPlaybackSpeed(speedBeforeHold)
		showSpeedReleasedIndicator()
	}

	private fun showSpeedReleasedIndicator() {
		val indicator = viewBinding.gestureIndicator
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		indicator.text = getString(
			R.string.player_hold_speed_released,
			PlayerFormat.formatSpeed(viewModel.playbackSpeed.value),
		)
		indicator.visibility = View.VISIBLE
		mainHandler.postDelayed(hideIndicatorRunnable, 800L)
	}

	private fun resetHoldSpeedState() {
		mainHandler.removeCallbacks(holdSpeedRunnable)
		holdSpeedCandidate = false
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		holdSpeedLocked = false
		lockedSpeedTapCandidate = false
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		if (hasViewBinding()) viewBinding.gestureIndicator.visibility = View.GONE
	}

	private fun fullscreenDragThreshold(): Float =
		(viewBinding.playerView.height * FULLSCREEN_DRAG_THRESHOLD_FRACTION)
			.coerceAtLeast(touchSlop * 4f)

	/**
	 * YouTube-style vertical drag on the centre third of the video:
	 * portrait drag up -> fullscreen, landscape drag down -> exit fullscreen.
	 */
	private fun handleFullscreenDrag(event: MotionEvent) {
		if (viewModel.isLocked.value) {
			fullscreenDragCandidate = false
			fullscreenDragActive = false
			return
		}
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				val width = viewBinding.playerView.width.toFloat()
				val third = width / 3f
				fullscreenDragCandidate = width > 0f && event.x >= third && event.x <= third * 2f
				fullscreenDragActive = false
				fullscreenDragStartX = event.x
				fullscreenDragStartY = event.y
				val pv = viewBinding.playerView
				pv.animate().cancel()
				if (pv.scaleX != 1f || pv.scaleY != 1f || pv.translationY != 0f) {
					pv.scaleX = 1f
					pv.scaleY = 1f
					pv.translationY = 0f
				}
			}
			MotionEvent.ACTION_MOVE -> {
				if (!fullscreenDragCandidate) return
				val dy = event.y - fullscreenDragStartY
				val dx = event.x - fullscreenDragStartX
				if (!fullscreenDragActive) {
					if (kotlin.math.abs(dy) > touchSlop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
						fullscreenDragActive = true
					} else {
						return
					}
				}
				// Exclude the touch-slop dead zone so the transform starts smoothly from rest.
				val rawDistance = if (isLandscape) dy else -dy
				val distance = (rawDistance - touchSlop).coerceAtLeast(0f)
				if (distance <= 0f) {
					applyFullscreenDragTransform(0f)
					viewBinding.gestureIndicator.visibility = View.GONE
					return
				}
				val threshold = fullscreenDragThreshold()
				// Smoothstep: gentle start, then eases out to a stop at the threshold.
				val ratio = (distance / threshold).coerceIn(0f, 1f)
				val eased = ratio * ratio * (3f - 2f * ratio)
				applyFullscreenDragTransform(eased * FULLSCREEN_DRAG_MAX_PROGRESS)
				val indicator = viewBinding.gestureIndicator
				mainHandler.removeCallbacks(hideIndicatorRunnable)
				indicator.text = getString(
					if (isLandscape) R.string.player_gesture_fullscreen_exit
					else R.string.player_gesture_fullscreen_enter,
				)
				indicator.visibility = View.VISIBLE
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				if (fullscreenDragActive) {
					val dy = event.y - fullscreenDragStartY
					val rawDistance = if (isLandscape) dy else -dy
					val distance = (rawDistance - touchSlop).coerceAtLeast(0f)
					if (event.actionMasked == MotionEvent.ACTION_UP &&
						distance >= fullscreenDragThreshold()
					) {
						resetFullscreenDragTransform(animated = false)
						if (isLandscape) exitFullscreen() else enterFullscreen()
					} else {
						resetFullscreenDragTransform(animated = true)
					}
				}
				fullscreenDragActive = false
				fullscreenDragCandidate = false
			}
		}
	}

	/**
	 * Both orientations anchor at the bottom-centre of the video.
	 * Portrait: zoom in around that anchor while dragging up.
	 * Landscape: shrink around the same anchor while dragging down.
	 * progress 0 = rest state, 1 = fullscreen threshold reached.
	 */
	private fun applyFullscreenDragTransform(progress: Float) {
		val pv = viewBinding.playerView
		val w = pv.width.toFloat()
		val h = pv.height.toFloat()
		if (w <= 0f || h <= 0f) return
		pv.translationY = 0f
		pv.pivotX = w / 2f
		pv.pivotY = h
		val scale = if (isLandscape) {
			(1f - FULLSCREEN_DRAG_SHRINK_FACTOR * progress).coerceAtLeast(0.78f)
		} else {
			1f + FULLSCREEN_DRAG_ZOOM_FACTOR * progress
		}
		pv.scaleX = scale
		pv.scaleY = scale
	}

	private fun resetFullscreenDragTransform(animated: Boolean) {
		val pv = viewBinding.playerView
		pv.animate().cancel()
		if (animated) {
			pv.animate()
				.scaleX(1f)
				.scaleY(1f)
				.translationY(0f)
				.setDuration(220L)
				.setInterpolator(DecelerateInterpolator())
				.start()
		} else {
			pv.scaleX = 1f
			pv.scaleY = 1f
			pv.translationY = 0f
		}
	}

	private fun showSeekFeedback(forward: Boolean) {
		mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
		viewBinding.tvSeekBack.visibility = if (forward) View.GONE else View.VISIBLE
		viewBinding.tvSeekForward.visibility = if (forward) View.VISIBLE else View.GONE
		mainHandler.postDelayed(hideSeekFeedbackRunnable, 700L)
	}

	private fun showVerticalIndicator(text: String) {
		val indicator = viewBinding.gestureIndicator
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		indicator.text = text
		indicator.visibility = View.VISIBLE
		mainHandler.postDelayed(hideIndicatorRunnable, 900L)
	}

	// ───── Sheets ─────

	private fun showOptionSheet(
		tag: String,
		title: String,
		options: List<String>,
		selectedIndex: Int,
		onSelect: (Int) -> Unit,
	) {
		if (supportFragmentManager.findFragmentByTag(tag) != null) return
		OptionSheet()
			.configure(title, options, selectedIndex, onSelect)
			.show(supportFragmentManager, tag)
	}

	private fun showSpeedSheet() {
		val values = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
		val labels = values.map { PlayerFormat.formatSpeed(it) }
		val current = viewModel.playbackSpeed.value
		val selected = values.indexOfFirst { kotlin.math.abs(it - current) < 0.001f }
		showOptionSheet(
			tag = TAG_SPEED_SHEET,
			title = getString(R.string.player_speed_title),
			options = labels,
			selectedIndex = selected,
		) { index ->
			resetHoldSpeedState()
			viewModel.setPlaybackSpeed(values[index])
			updateSpeedUi()
			scheduleHideControls()
		}
	}

	private fun showQualitySheet() {
		val qualities = viewModel.availableQualities.value
		if (qualities.isEmpty()) {
			Toast.makeText(this, R.string.quality_unavailable, Toast.LENGTH_SHORT).show()
			return
		}
		val labels = buildList {
			add(autoQualityText())
			qualities.forEach { add(it.label) }
		}
		val selectedIdx = viewModel.selectedQualityIndex.value
			.takeIf { it in qualities.indices }?.plus(1) ?: 0
		showOptionSheet(
			tag = TAG_QUALITY_SHEET,
			title = getString(R.string.quality),
			options = labels,
			selectedIndex = selectedIdx,
		) { which ->
			if (which == 0) {
				viewModel.resetQualitySelection()
				applyAutoQuality()
			} else {
				val qi = which - 1
				val quality = qualities.getOrNull(qi)
				if (quality != null) {
					viewModel.selectQuality(qi)
					applyQuality(quality)
				}
			}
			updateQualityUi()
			scheduleHideControls()
		}
	}

	private fun showSubtitleSheet() {
		if (supportFragmentManager.findFragmentByTag(TAG_SUBTITLE_SHEET) != null) return
		val tracks = viewModel.subtitleTracks.value
		val labels = buildList {
			add(getString(R.string.subtitle_off))
			tracks.forEach { add(it.label) }
		}
		val selected = viewModel.selectedSubtitleIndex.value + 1
		OptionSheet()
			.configure(
				title = getString(R.string.subtitles),
				options = labels,
				selectedIndex = selected,
			) { which ->
				val trackIndex = which - 1
				viewModel.selectSubtitleTrack(trackIndex, byUser = true)
				applySubtitleTrack(trackIndex)
				updateSubtitleUi()
				scheduleHideControls()
			}
			.configureFooter(getString(R.string.player_subtitle_customize)) {
				showSubtitleStyleSheet()
			}
			.show(supportFragmentManager, TAG_SUBTITLE_SHEET)
	}

	private fun showSubtitleStyleSheet() {
		if (supportFragmentManager.findFragmentByTag(TAG_SUBTITLE_STYLE_SHEET) != null) return
		SubtitleStyleSheet()
			.configure(viewModel.subtitleStyle.value) { style ->
				viewModel.updateSubtitleStyle(style)
				applySubtitleStyle()
			}
			.show(supportFragmentManager, TAG_SUBTITLE_STYLE_SHEET)
	}

	// ───── Bookmarks ─────

	private fun showBookmarkSheet() {
		if (supportFragmentManager.findFragmentByTag(TAG_BOOKMARK_SHEET) != null) return
		val current = viewModel.episodes.value.getOrNull(viewModel.currentIndex.value)
		val label = if (current != null) {
			episodeLabel(current, viewModel.currentIndex.value)
		} else {
			viewModel.title.value
		}
		val position = (player?.currentPosition ?: 0L).coerceAtLeast(0L)
		val sheet = BookmarkSheet().configure(
			episodeLabel = label,
			addLabel = getString(R.string.player_bookmark_add_at, PlayerFormat.formatTime(position)),
			bookmarks = viewModel.loadBookmarks(),
			onAdd = { addBookmarkAtCurrentPosition() },
			onSeek = { bookmark -> seekToBookmark(bookmark) },
			onDelete = { bookmark -> viewModel.deleteBookmark(bookmark.id) },
		)
		bookmarkSheet = sheet
		sheet.show(supportFragmentManager, TAG_BOOKMARK_SHEET)
	}

	private fun seekToBookmark(bookmark: PlayerBookmark) {
		val p = player ?: return
		p.seekTo(bookmark.positionMs.coerceAtLeast(0L))
		updateProgress()
		showControls()
	}

	/** Saves a bookmark at the current position with a captured frame, no dialog. */
	private fun addBookmarkAtCurrentPosition() {
		val p = player ?: return
		val positionMs = p.currentPosition.coerceAtLeast(0L)
		val bitmap = captureCurrentFrame()
		val imagePath = saveBookmarkBitmap(bitmap)
		val current = viewModel.episodes.value.getOrNull(viewModel.currentIndex.value)
		val title = (
			if (current != null) episodeLabel(current, viewModel.currentIndex.value) else viewModel.title.value
			).trim().ifEmpty { getString(R.string.player_bookmark_default_title) }
		viewModel.addBookmark(title, positionMs, imagePath)
		Toast.makeText(this, R.string.player_bookmark_saved, Toast.LENGTH_SHORT).show()
		// Refresh the open management sheet (if any) right away.
		bookmarkSheet?.submit(viewModel.loadBookmarks())
	}

	/** Grabs the current video frame from the PlayerView's TextureView, downscaled for storage. */
	private fun captureCurrentFrame(): Bitmap? {
		val surface = viewBinding.playerView.videoSurfaceView as? TextureView ?: return null
		val bitmap = runCatching { surface.bitmap }.getOrNull() ?: return null
		if (bitmap.width <= 0 || bitmap.height <= 0) return null
		val maxWidth = 480
		return if (bitmap.width > maxWidth) {
			Bitmap.createScaledBitmap(
				bitmap,
				maxWidth,
				(bitmap.height * maxWidth / bitmap.width).coerceAtLeast(1),
				true,
			)
		} else {
			bitmap
		}
	}

	private fun saveBookmarkBitmap(bitmap: Bitmap?): String? {
		if (bitmap == null) return null
		return runCatching {
			val file = File(viewModel.bookmarkDirectory, "bookmark_${System.currentTimeMillis()}.jpg")
			FileOutputStream(file).use { out ->
				bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
			}
			file.absolutePath
		}.getOrNull()
	}

	private fun applyQuality(quality: QualityOption) {
		player?.let { p ->
			p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
				.setMaxVideoSize(quality.height, quality.height)
				.setPreferredVideoRoleFlags(C.ROLE_FLAG_MAIN)
				.build()
		}
	}

	private fun applyAutoQuality() {
		player?.let { p ->
			p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
				.setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
				.setPreferredVideoRoleFlags(0)
				.build()
		}
	}

	private fun applySubtitleTrack(trackIndex: Int) {
		val p = player ?: return
		val tracks = viewModel.subtitleTracks.value
		val track = tracks.getOrNull(trackIndex)
		val group = track?.let { p.currentTracks.groups.getOrNull(it.groupIndex) }
		val params = p.trackSelectionParameters.buildUpon().apply {
			clearOverridesOfType(C.TRACK_TYPE_TEXT)
			if (track == null || group == null || group.type != C.TRACK_TYPE_TEXT ||
				track.trackIndex !in 0 until group.length
			) {
				setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
			} else {
				setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
				addOverride(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
			}
		}.build()
		// Avoid reassigning identical parameters: setting them fires onTracksChanged,
		// which would call refreshTracks() again.
		if (params != p.trackSelectionParameters) {
			p.trackSelectionParameters = params
		}
	}

	private fun applySubtitleStyle() {
		val subtitleView = viewBinding.playerView.subtitleView ?: return
		SubtitleStyler.apply(subtitleView, viewModel.subtitleStyle.value)
	}

	// ───── UI state updaters ─────

	private fun updateHeaderUi() {
		val list = viewModel.episodes.value
		val index = viewModel.currentIndex.value
		val current = list.getOrNull(index)
		val total = list.size
		val number = current?.let { it.numberLabel() ?: (index + 1).toString() } ?: "0"
		val pillText = if (total > 0) getString(R.string.player_episodes_pill, number, total.toString()) else ""
		val top = viewBinding.topBar
		val content = viewBinding.playerContent

		top.episodesPill.tvEpisodesPill.text = pillText
		top.episodesPill.root.visibility = if (total > 0) View.VISIBLE else View.GONE
		content.btnContentEpisodes.tvEpisodesPill.text = pillText
		content.btnContentEpisodes.root.visibility = if (total > 0) View.VISIBLE else View.GONE

		val title = if (current != null) {
			episodeLabel(current, index)
		} else {
			viewModel.title.value
		}
		top.tvTitle.text = title
		content.tvContentTitle.text = title

		val series = viewModel.seriesTitle.value.trim()
		content.tvSeriesLabel.text = series
		content.tvSeriesLabel.visibility = if (series.isEmpty()) View.GONE else View.VISIBLE
		updateMetaInfo()
	}

	private fun updateMetaInfo() {
		val content = viewBinding.playerContent
		content.tvMetaQuality.text = qualityBadgeText()
		val list = viewModel.episodes.value
		val index = viewModel.currentIndex.value
		val current = list.getOrNull(index)
		val p = player
		val durationMs = current?.durationMs?.takeIf { it > 0L }
			?: p?.duration?.takeIf { it > 0L && it != C.TIME_UNSET }
			?: 0L
		val subtitle = currentSubtitleLabel()
		content.tvMetaInfo.text = if (durationMs > 0L) {
			getString(R.string.player_meta_info, PlayerFormat.formatTime(durationMs), subtitle)
		} else {
			getString(R.string.player_subtitle_label, subtitle)
		}
	}

	private fun episodeLabel(episode: PlayerEpisode, index: Int): String {
		val number = episode.numberLabel() ?: (index + 1).toString()
		val title = episode.title.trim()
		return if (title.isNotEmpty()) {
			getString(R.string.player_episode_title_pattern, number, title)
		} else {
			getString(R.string.player_episode_label, number)
		}
	}

	private fun updateQualityUi() {
		val selected = selectedQuality()
		val isFixed = selected != null && viewModel.selectedQualityIndex.value >= 0
		val badge = if (isFixed) selected?.label.orEmpty() else autoQualityText()
		viewBinding.topBar.tvQualityBadge.text = badge
		viewBinding.playerContent.tvMetaQuality.text = badge
		val bottom = viewBinding.bottomBar
		bottom.chipQuality.text = if (isFixed) selected?.label.orEmpty() else getString(R.string.auto)
		bottom.chipQuality.isSelected = isFixed
		viewBinding.playerContent.btnActionQuality.isSelected = isFixed
	}

	private fun selectedQuality(): QualityOption? =
		viewModel.availableQualities.value.getOrNull(viewModel.selectedQualityIndex.value)

	private fun currentVideoHeight(): Int {
		val p = player ?: return 0
		for (group in p.currentTracks.groups) {
			if (group.type != C.TRACK_TYPE_VIDEO || !group.isSelected) continue
			for (i in 0 until group.length) {
				val h = group.getTrackFormat(i).height
				if (h > 0) return h
			}
		}
		return 0
	}

	private fun autoQualityText(): String {
		val height = currentVideoHeight()
		return if (height > 0) {
			getString(R.string.player_auto_with_resolution, getString(R.string.auto), height)
		} else {
			getString(R.string.auto)
		}
	}

	private fun qualityBadgeText(): String {
		val selected = selectedQuality()
		return if (selected != null && viewModel.selectedQualityIndex.value >= 0) {
			selected.label
		} else {
			autoQualityText()
		}
	}

	private fun selectedSubtitle(): SubtitleTrack? =
		viewModel.subtitleTracks.value.getOrNull(viewModel.selectedSubtitleIndex.value)

	private fun currentSubtitleLabel(): String {
		val selected = selectedSubtitle()
		return if (selected != null && viewModel.selectedSubtitleIndex.value >= 0) {
			selected.label
		} else {
			getString(R.string.subtitle_off)
		}
	}

	private fun updateSubtitleUi() {
		val off = viewModel.selectedSubtitleIndex.value < 0 || selectedSubtitle() == null
		val label = currentSubtitleLabel()
		val bottom = viewBinding.bottomBar
		bottom.chipSubtitles.text = label
		bottom.chipSubtitles.isSelected = !off
		val content = viewBinding.playerContent
		content.btnActionSubtitles.isSelected = !off
		viewBinding.topBar.tvSubtitleLabel.text = getString(R.string.player_subtitle_label, label)
		updateMetaInfo()
	}

	private fun updateSpeedUi() {
		val speed = viewModel.playbackSpeed.value
		val active = kotlin.math.abs(speed - 1.0f) > 0.001f
		val bottom = viewBinding.bottomBar
		bottom.chipSpeed.text = PlayerFormat.formatSpeed(speed)
		bottom.chipSpeed.isSelected = active
		viewBinding.playerContent.btnActionSpeed.isSelected = active
	}

	private fun updateResizeUi() {
		val mode = viewModel.resizeMode.value
		val label = getString(
			when (mode) {
				PlayerViewModel.RESIZE_FILL -> R.string.player_resize_fill
				PlayerViewModel.RESIZE_ZOOM -> R.string.player_resize_zoom
				else -> R.string.player_resize_fit
			},
		)
		viewBinding.bottomBar.chipResize.text = label
	}

	private fun applyResizeMode(mode: Int) {
		viewBinding.playerView.resizeMode = when (mode) {
			PlayerViewModel.RESIZE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
			PlayerViewModel.RESIZE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
			else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
		}
	}

	private fun updateDownloadUi(state: PlayerViewModel.DownloadState) {
		val top = viewBinding.topBar
		val content = viewBinding.playerContent
		val icon: Int
		val label: Int
		val cd: String
		val selected: Boolean
		val alpha: Float
		when (state) {
			is PlayerViewModel.DownloadState.Complete -> {
				icon = R.drawable.ic_p_downloaded
				label = R.string.downloaded
				cd = getString(R.string.player_downloaded_delete_cd)
				selected = true
				alpha = 1f
			}
			is PlayerViewModel.DownloadState.Downloading -> {
				icon = R.drawable.ic_p_download
				label = R.string.downloading
				cd = getString(R.string.downloading)
				selected = true
				alpha = 0.6f
			}
			is PlayerViewModel.DownloadState.Progress -> {
				val pct = if (state.total > 0L) {
					(state.bytes * 100L / state.total).toInt().coerceIn(0, 100)
				} else {
					0
				}
				icon = R.drawable.ic_p_download
				label = R.string.downloading
				cd = "${getString(R.string.downloading)} $pct%"
				selected = true
				alpha = 0.6f
			}
			is PlayerViewModel.DownloadState.Error -> {
				icon = R.drawable.ic_p_download
				label = R.string.download
				cd = getString(R.string.download)
				selected = false
				alpha = 1f
			}
			else -> {
				icon = R.drawable.ic_p_download
				label = R.string.download
				cd = getString(R.string.download)
				selected = false
				alpha = 1f
			}
		}
		top.btnDownload.setIconResource(icon)
		top.btnDownload.contentDescription = cd
		top.btnDownload.alpha = alpha
		content.btnActionDownload.setIconResource(icon)
		content.btnActionDownload.contentDescription = cd
		content.btnActionDownload.isSelected = selected
		content.btnActionDownload.alpha = alpha
		content.tvActionDownload.setText(label)
	}

	private fun onDownloadClicked() {
		when (currentDownloadState) {
			is PlayerViewModel.DownloadState.Complete -> {
				viewModel.deleteDownloadedEpisode()
				Toast.makeText(this, R.string.player_download_removed, Toast.LENGTH_SHORT).show()
			}
			is PlayerViewModel.DownloadState.Downloading,
			is PlayerViewModel.DownloadState.Progress,
			-> Unit
			else -> {
				val started = viewModel.downloadCurrentEpisode()
				Toast.makeText(
					this,
					if (started) R.string.player_download_started else R.string.player_download_unavailable,
					Toast.LENGTH_SHORT,
				).show()
			}
		}
	}

	// ───── Description ─────

	private fun bindDescription() {
		val content = viewBinding.playerContent
		val desc = viewModel.seriesDescription.value.trim()
		if (desc.isEmpty()) {
			content.cardDescription.visibility = View.GONE
			return
		}
		descriptionExpanded = false
		content.cardDescription.visibility = View.VISIBLE
		content.tvDescription.text = android.text.Html.fromHtml(desc, android.text.Html.FROM_HTML_MODE_LEGACY)
		applyDescriptionState()
		content.tvDescription.post { refreshDescriptionToggle() }
	}

	private fun applyDescriptionState() {
		val content = viewBinding.playerContent
		val tv = content.tvDescription
		tv.maxLines = if (descriptionExpanded) Int.MAX_VALUE else 2
		tv.ellipsize = if (descriptionExpanded) null else TextUtils.TruncateAt.END
		content.btnDescriptionToggle.setText(
			if (descriptionExpanded) R.string.player_description_collapse else R.string.player_description_expand,
		)
	}

	private fun refreshDescriptionToggle() {
		val content = viewBinding.playerContent
		if (viewModel.seriesDescription.value.isBlank()) return
		val tv = content.tvDescription
		val layout = tv.layout
		val truncated = layout != null && layout.lineCount > 0 &&
			layout.getEllipsisCount(layout.lineCount - 1) > 0
		content.btnDescriptionToggle.visibility =
			if (descriptionExpanded || truncated) View.VISIBLE else View.GONE
	}

	private fun toggleDescription() {
		descriptionExpanded = !descriptionExpanded
		applyDescriptionState()
		viewBinding.playerContent.tvDescription.post { refreshDescriptionToggle() }
	}

	// ───── Episodes ─────

	private fun submitEpisodes() {
		val state = EpisodesPanelState(
			episodes = viewModel.episodes.value,
			currentIndex = viewModel.currentIndex.value,
			downloadedIds = viewModel.downloadedIds.value,
		)
		inlineEpisodesController?.submit(state)
		episodesSheet?.let { sheet ->
			sheet.submit(state)
			sheet.setProgress(currentEpisodeProgress())
		}
		updateHeaderUi()
	}

	private fun onEpisodesPillClick() {
		if (isLandscape) {
			openEpisodesSheet()
		} else {
			scrollToInlineEpisodes()
		}
	}

	private fun scrollToInlineEpisodes() {
		if (isLandscape) return
		val scroll = viewBinding.contentScroll
		val target = viewBinding.playerContent.episodesPanel.root
		scroll.post {
			scroll.smoothScrollTo(0, target.top)
		}
	}

	private fun openEpisodesSheet() {
		if (!isLandscape) return
		if (supportFragmentManager.findFragmentByTag(TAG_EPISODES_SHEET) != null) return
		val sheet = EpisodesBottomSheet().apply {
			onEpisodeClick = { episode -> onEpisodeSelected(episode, fromSheet = true) }
		}
		episodesSheet = sheet
		val state = EpisodesPanelState(
			episodes = viewModel.episodes.value,
			currentIndex = viewModel.currentIndex.value,
			downloadedIds = viewModel.downloadedIds.value,
		)
		sheet.submit(state)
		sheet.setProgress(currentEpisodeProgress())
		sheet.show(supportFragmentManager, TAG_EPISODES_SHEET)
	}

	private fun onEpisodeSelected(episode: PlayerEpisode, fromSheet: Boolean) {
		val list = viewModel.episodes.value
		val index = list.indexOfFirst { it.key == episode.key }
		if (index < 0) return
		if (holdSpeedLocked || holdSpeedTriggered) viewModel.setPlaybackSpeed(speedBeforeHold)
		resetHoldSpeedState()
		viewModel.playIndex(index)
		if (fromSheet) {
			episodesSheet?.dismissAllowingStateLoss()
			episodesSheet = null
			showControls()
		}
		val label = episodeLabel(episode, index)
		Toast.makeText(
			this,
			getString(R.string.player_now_playing_pattern, label),
			Toast.LENGTH_SHORT,
		).show()
	}

	// ───── Fullscreen / orientation ─────

	private fun enterFullscreen() {
		if (isLandscape) return
		requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
	}

	private fun exitFullscreen() {
		if (!isLandscape) return
		requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
		showControls()
	}

	override fun finish() {
		requestedOrientation = originalOrientation
		super.finish()
	}

	// ───── PiP ─────

	private fun enterPipMode() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported) return
		player?.let { viewModel.savePlayerState(it.currentPosition, it.playWhenReady) }
		val pipParams = PictureInPictureParams.Builder()
			.setAspectRatio(Rational(16, 9))
			.build()
		enterPictureInPictureMode(pipParams)
	}

	override fun onUserLeaveHint() {
		super.onUserLeaveHint()
		if (isPipSupported && player?.isPlaying == true && !viewModel.isInPipMode.value) {
			enterPipMode()
		}
	}

	override fun onPictureInPictureModeChanged(
		isInPictureInPictureMode: Boolean,
		newConfig: Configuration,
	) {
		super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
		viewModel.onPipModeChanged(isInPictureInPictureMode)
		if (isInPictureInPictureMode) {
			mainHandler.removeCallbacks(hideControlsRunnable)
			controlsVisible = false
			viewBinding.controlsRoot.visibility = View.GONE
			viewBinding.btnUnlock.visibility = View.GONE
			viewBinding.gestureIndicator.visibility = View.GONE
			viewBinding.tvSeekBack.visibility = View.GONE
			viewBinding.tvSeekForward.visibility = View.GONE
			viewBinding.contentScroll.visibility = View.GONE
			viewBinding.bufferingIndicator.visibility = View.GONE
		} else {
			updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
			updateLockUi()
			if (!viewModel.isLocked.value) showControls()
			player?.let { p ->
				if (viewModel.restorePosition > 0L) p.seekTo(viewModel.restorePosition)
				p.playWhenReady = viewModel.restorePlayWhenReady
			}
		}
	}

	// ───── Lifecycle ─────

	override fun onStart() {
		super.onStart()
		player?.playbackParameters = PlaybackParameters(viewModel.playbackSpeed.value)
		player?.volume = viewModel.volume.value
		if (resumeOnStart && !viewModel.isInPipMode.value) {
			player?.play()
		}
		resumeOnStart = false
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.post(progressRunnable)
	}

	override fun onStop() {
		super.onStop()
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.removeCallbacks(hideControlsRunnable)
		viewModel.onPlaybackProgress(force = true)
		if (!viewModel.isInPipMode.value) {
			resumeOnStart = player?.isPlaying == true
			player?.pause()
		}
	}

	override fun onDestroy() {
		super.onDestroy()
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.removeCallbacks(hideControlsRunnable)
		mainHandler.removeCallbacks(hideIndicatorRunnable)
		mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
		mainHandler.removeCallbacks(holdSpeedRunnable)
		cornerAnimator?.cancel()
		viewModel.onPlaybackProgress(force = true)
		player?.release()
		player = null
		viewModel.releasePlayer()
		episodesSheet = null
		bookmarkSheet = null
		inlineEpisodesController = null
	}

	private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

	companion object {
		private const val PROGRESS_INTERVAL_MS = 500L
		private const val CONTROLS_HIDE_DELAY_MS = 3000L
		private const val SEEK_STEP_MS = 10_000L
		private const val FULLSCREEN_DRAG_THRESHOLD_FRACTION = 0.20f
		private const val FULLSCREEN_DRAG_MAX_PROGRESS = 1f
		private const val FULLSCREEN_DRAG_ZOOM_FACTOR = 0.30f
		private const val FULLSCREEN_DRAG_SHRINK_FACTOR = 0.16f
		private const val HOLD_SPEED_DELAY_MS = 400L
		private const val HOLD_SPEED = 2.0f
		private const val HOLD_SPEED_LOCK_DRAG_DP = 56
		private const val TAG_EPISODES_SHEET = "episodes_sheet"
		private const val TAG_SPEED_SHEET = "speed_sheet"
		private const val TAG_QUALITY_SHEET = "quality_sheet"
		private const val TAG_SUBTITLE_SHEET = "subtitle_sheet"
		private const val TAG_SUBTITLE_STYLE_SHEET = "subtitle_style_sheet"
		private const val TAG_BOOKMARK_SHEET = "bookmark_sheet"
	}
}
