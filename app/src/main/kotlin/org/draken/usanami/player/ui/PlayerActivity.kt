package org.draken.usanami.player.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Rational
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.TextureView
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.BaseFullscreenActivity
import org.draken.usanami.core.util.ext.getThemeColor
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.core.util.ext.toBitmapOrNull
import org.draken.usanami.databinding.ActivityPlayerBinding
import org.draken.usanami.player.playlist.PlaylistItem
import org.draken.usanami.player.skip.SkipInterval
import org.draken.usanami.player.skip.SkipType
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import com.google.android.material.R as materialR
import androidx.appcompat.R as appcompatR

@UnstableApi
@AndroidEntryPoint
class PlayerActivity : BaseFullscreenActivity<ActivityPlayerBinding>() {

	@Inject
	lateinit var settings: AppSettings

	@Inject
	lateinit var coil: ImageLoader

	private val viewModel: PlayerViewModel by viewModels()
	private var player: Player? = null
	private var lastHeaderIndex = Int.MIN_VALUE
	private var lastHeaderNumber: Float? = null
	private var lastHeaderTitle: String? = null
	private var titleAnimationToken = 0
	private var titleAnimationRunning = false
	private lateinit var gestureDetector: GestureDetectorCompat

	private var isPipSupported = false
	private var isLandscape = false
	private var isFullscreen = false
	private var isPortraitVideo = false
	private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
	private var originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

	// Wave / rendering state
	private var isForeground = true
	private var reducedMotion = false

	// Ambient mode: tiny frame samples stretched behind the letterboxed video
	private val ambientSample by lazy {
		Bitmap.createBitmap(
			AmbientBackgroundView.SAMPLE_WIDTH,
			AmbientBackgroundView.SAMPLE_HEIGHT,
			Bitmap.Config.ARGB_8888,
		)
	}
	private val ambientRunnable = object : Runnable {
		override fun run() {
			sampleAmbientFrame()
			if (isAmbientEligible() && isForeground) {
				mainHandler.postDelayed(this, AMBIENT_SAMPLE_INTERVAL_MS)
			}
		}
	}

	// Side sheet (landscape)
	private var sideSheetOpen = false
	private var sideSheetController: EpisodesPanelController? = null

	private val mainHandler = Handler(Looper.getMainLooper())
	private var controlsVisible = false
	private var isSeeking = false
	private var resumeOnStart = false
	private var audioOnly = false
	private var mediaSession: MediaSession? = null
	private var mediaArtwork: Bitmap? = null
	private var mediaArtworkUrl: String? = null
	private var mediaArtworkJob: Job? = null
	private var lastNotificationSignature: String? = null
	private var recentlyInPip = false
	private var backgroundAudioOnly = false
	private var pipReceiverRegistered = false
	private var lastPipPlaying: Boolean? = null
	private var lastPipHasNext: Boolean? = null
	private var lastPipAudioOnly: Boolean? = null
	private var descriptionExpanded = false
	private var playCornerTargetPx = -1
	private var cornerAnimator: ValueAnimator? = null
	private var currentDownloadState: PlayerViewModel.DownloadState = PlayerViewModel.DownloadState.Idle

	private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

	private var bookmarkSheet: BookmarkSheet? = null
	private var inlineEpisodesController: EpisodesPanelController? = null
	private var contentSheet: PlayerContentSheet? = null

	// Hold-to-2x / drag-down-to-lock gesture state
	private var holdSpeedCandidate = false
	private var holdSpeedTriggered = false
	private var holdSpeedLocked = false
	private var holdSpeedDraggedLock = false
	private var holdStartedLocked = false
	private var holdLockArmed = false
	private var holdSpeedRestore = 1.0f
	private var speedBeforeHold = 1.0f
	private var lastVideoError: String? = null
	private var videoErrorExpanded = false
	private var currentCaptchaError: CloudFlareProtectedException? = null
	private var captchaSolving = false

	// Touch gesture state machine
	private var gestureMode = GESTURE_NONE
	private var gestureStartX = 0f
	private var gestureStartY = 0f
	private var gestureDownOnLower = false
	private var gestureStartBrightness = 0.5f
	private var gestureStartVolume = 1.0f
	private var seekStartMs = 0L
	private var seekTargetMs = 0L
	private var seekPreviewToken = 0
	// Secondary muted player that renders the frame at the scrub target.
	private var previewPlayer: Player? = null
	private var previewSeekPosted = false
	private var pendingPreviewSeekMs = -1L
	private var currentSkipInterval: SkipInterval? = null

	private val previewSeekRunnable = Runnable {
		previewSeekPosted = false
		val target = pendingPreviewSeekMs
		pendingPreviewSeekMs = -1L
		if (target >= 0L) previewPlayer?.seekTo(target)
	}

	private val hideControlsRunnable = Runnable {
		if (player?.isPlaying == true && !isSeeking) hideControls()
	}

	private val progressRunnable = object : Runnable {
		override fun run() {
			updateProgress()
			mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
		}
	}

	private val pipActionReceiver = object : BroadcastReceiver() {
		override fun onReceive(context: Context?, intent: Intent?) {
			if (intent?.action != ACTION_PIP_CONTROL) return
			if (isFinishing || isDestroyed) return
			when (intent.getIntExtra(EXTRA_PIP_ACTION, 0)) {
				PIP_ACTION_PLAY_PAUSE -> togglePlayPause()
				PIP_ACTION_AUDIO_ONLY -> {
					if (isInPictureInPictureMode || viewModel.isInPipMode.value) {
						enterBackgroundAudioOnly()
					} else {
						setAudioOnly(!audioOnly)
					}
				}
				PIP_ACTION_NEXT -> {
					viewModel.playNext()
					updatePipOverlay()
					refreshPipParams(force = true)
				}
				PIP_ACTION_PREVIOUS -> {
					viewModel.playPrevious()
					updatePipOverlay()
					refreshPipParams(force = true)
				}
				PIP_ACTION_CLOSE -> closePlayerAndExit()
			}
		}
	}

	private val hideVerticalPillRunnable = Runnable { hideVerticalPills() }

	private val hideSeekPreviewRunnable = Runnable { hideSeekPreview() }

	private val holdSpeedRunnable = Runnable { activateHoldSpeed() }

	private val hideSeekFeedbackRunnable = Runnable {
		viewBinding.tvSeekBack.visibility = View.GONE
		viewBinding.tvSeekForward.visibility = View.GONE
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		volumeControlStream = AudioManager.STREAM_MUSIC
		applyPlayerTheme()
		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

		isPipSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
			packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
		originalOrientation = requestedOrientation
		claimActivePlayer()
		registerPipReceiver()

		onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				handleBackPressed()
			}
		})

		bindUi()
		observeViewModel()
		loadPlaylistFromIntent()
	}

	/**
	 * Back leaves fullscreen first; outside fullscreen it goes to PiP while playing,
	 * and saves progress and exits while paused/stopped.
	 */
	private fun handleBackPressed() {
		if (viewBinding.contentSheet.visibility == View.VISIBLE && contentSheet?.collapseIfExpanded() == true) {
			return
		}
		if (isFullscreen) {
			exitFullscreen()
			return
		}
		val p = player
		val playing = p != null && (p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING))
		if (isPipSupported && playing && p.playbackState != Player.STATE_ENDED && !viewModel.isInPipMode.value && !isInPictureInPictureMode) {
			enterPipMode()
			return
		}
		viewModel.onPlaybackProgress(force = true)
		finish()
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
		// Landscape player is always fullscreen; portrait fullscreen is entered explicitly.
		if (isLandscape) isFullscreen = true
		reducedMotion = isReducedMotionEnabled()
		inlineEpisodesController = null
		sideSheetController = null
		sideSheetOpen = false
		lastHeaderIndex = Int.MIN_VALUE
		lastHeaderNumber = null
		lastHeaderTitle = null
		titleAnimationRunning = false
		playCornerTargetPx = -1
		cornerAnimator?.cancel()

		val b = ActivityPlayerBinding.inflate(layoutInflater)
		setContentView(b)
		abortActiveGesture()
		hideVerticalPills()
		hideSeekPreview()
		hideHoldPillImmediate()
		viewBinding.tvSeekBack.visibility = View.GONE
		viewBinding.tvSeekForward.visibility = View.GONE

		b.videoContainer.clipChildren = false
		b.videoContainer.clipToPadding = false
		b.playerView.player = player
		applyResizeMode(viewModel.resizeMode.value)

		applyNamiSurfaceTints()

		if (isFullscreen) {
			b.contentSheet.visibility = View.GONE
			b.bottomBar.chipScroll.visibility = View.VISIBLE
			b.bottomBar.btnFullscreenIcon.setIconResource(R.drawable.ic_p_fullscreen_exit)
			b.bottomBar.btnFullscreenIcon.contentDescription = getString(R.string.player_exit_fullscreen)
			b.waveEdge.visibility = View.GONE
			b.waveEdge.setActive(false)
			if (!isLandscape) {
				val lp = b.videoContainer.layoutParams
				lp.height = ViewGroup.LayoutParams.MATCH_PARENT
				b.videoContainer.layoutParams = lp
				compactChipRow()
			}
		} else {
			b.contentSheet.visibility = View.VISIBLE
			b.bottomBar.chipScroll.visibility = View.GONE
			b.bottomBar.btnFullscreenIcon.setIconResource(R.drawable.ic_p_fullscreen)
			b.bottomBar.btnFullscreenIcon.contentDescription = getString(R.string.player_fullscreen)
			b.bottomBar.root.updatePadding(bottom = dp(24))
			applyVideoAspectRatio()
			setupWaveEdge()
		}
		contentSheet = PlayerContentSheet(
			context = this,
			videoContainer = b.videoContainer,
			episodesHeaderViews = listOf(b.episodesPanel.tvEpisodesHeader, b.episodesPanel.tvEpisodesSubtitle),
			descriptionCard = b.playerContent.cardDescription,
		).also { sheet ->
			sheet.setEnabled(!isFullscreen && !isLandscape && !viewModel.isLocked.value && !viewModel.isInPipMode.value)
			sheet.installDragHandling()
		}
		applyGestureOverlaySizing()
		applySideSheetSizing()

		applyOrientationInsets()
		setupControls()
		setupGestures()
		setupPortraitContent()
		setupSideSheet()
		updateLockUi()
		refreshAllState()
		applySystemBars()
		applySubtitleStyle()
		viewBinding.videoError.btnErrorMore.setOnClickListener { toggleVideoErrorExpanded() }
		viewBinding.videoError.btnErrorRetry.setOnClickListener { retryVideo() }
		viewBinding.videoError.btnErrorResolve.setOnClickListener {
			currentCaptchaError?.let(::solveCaptcha)
		}
		lastVideoError?.let { showVideoError(it) }
		if (viewModel.isLocked.value) {
			updateLockUi()
		} else if (controlsVisible) {
			showControls()
		}
		updateWaveState()
		ensureHeaderTypography()
	}

	/** Keeps the header bold across re-inflation, PiP return and configuration changes. */
	private fun ensureHeaderTypography() {
		val content = viewBinding.playerContent
		val titleAppearance = R.style.TextAppearance_Usanami_Player_HeaderTitle
		TextViewCompat.setTextAppearance(content.tvContentTitle, titleAppearance)
		TextViewCompat.setTextAppearance(content.tvContentTitleIncoming, titleAppearance)
		TextViewCompat.setTextAppearance(viewBinding.episodesPanel.tvEpisodesHeader, titleAppearance)
		val bold = Typeface.create("sans-serif-medium", Typeface.BOLD)
		listOf(
			content.tvSeriesLabel,
			content.tvMetaQuality,
			content.tvSubtitleLabel,
			content.tvRatingBadge,
			content.btnDescriptionToggle,
		).forEach { it.typeface = bold }
		content.tvEpisodeNumber.refreshTypeface()
	}

	// ───── Nami surfaces / sizing / wave ─────

	private fun pageBackgroundColor(): Int {
		val surface = getThemeColor(materialR.attr.colorSurface)
		val primary = getThemeColor(appcompatR.attr.colorPrimary)
		return blendColors(surface, primary, 0.12f)
	}

	private fun blendColors(base: Int, overlay: Int, fraction: Float): Int {
		val f = fraction.coerceIn(0f, 1f)
		return Color.rgb(
			(Color.red(base) * (1f - f) + Color.red(overlay) * f).roundToInt().coerceIn(0, 255),
			(Color.green(base) * (1f - f) + Color.green(overlay) * f).roundToInt().coerceIn(0, 255),
			(Color.blue(base) * (1f - f) + Color.blue(overlay) * f).roundToInt().coerceIn(0, 255),
		)
	}

	private fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
		(alpha * 255f).roundToInt().coerceIn(0, 255),
		Color.red(color),
		Color.green(color),
		Color.blue(color),
	)

	private fun applyNamiSurfaceTints() {
		val b = viewBinding
		val page = pageBackgroundColor()
		b.root.setBackgroundColor(page)
		b.videoContainer.setBackgroundColor(page)

		val islandBg = withAlpha(getThemeColor(materialR.attr.colorSurfaceContainer), 0.88f)
		b.bottomBar.chipScroll.setCardBackgroundColor(islandBg)
		b.playerContent.actionIsland.setCardBackgroundColor(islandBg)

		b.brightnessPill.background?.mutate()?.alpha = 236
		b.volumePill.background?.mutate()?.alpha = 236
		b.seekPreviewCard.background?.mutate()?.alpha = 242

		if (isLandscape) {
			val sheetBg = blendColors(
				getThemeColor(materialR.attr.colorSurface),
				getThemeColor(appcompatR.attr.colorPrimary),
				0.10f,
			)
			b.sideSheetCard.setCardBackgroundColor(sheetBg)
			b.sideSheetScrim.background = GradientDrawable(
				GradientDrawable.Orientation.LEFT_RIGHT,
				intArrayOf(withAlpha(page, 0.25f), withAlpha(page, 0.86f)),
			)
		}
	}

	/** Portrait fullscreen is narrower than landscape; tighten chip padding so all six fit. */
	private fun compactChipRow() {
		val row = viewBinding.bottomBar.chipScroll.getChildAt(0) as? ViewGroup ?: return
		val pad = dp(8)
		for (i in 0 until row.childCount) {
			val child = row.getChildAt(i)
			child.setPadding(pad, child.paddingTop, pad, child.paddingBottom)
		}
	}

	private fun setupWaveEdge() {
		val wave = viewBinding.waveEdge
		wave.fillColor = pageBackgroundColor()
		wave.positionProvider = { player?.currentPosition ?: 0L }
		wave.setReducedMotion(reducedMotion)
	}

	private fun isReducedMotionEnabled(): Boolean = runCatching {
		Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}.getOrDefault(false)

	/** Runs the wave only while playback is visibly advancing in the foreground. */
	private fun updateWaveState() {
		if (!hasViewBinding()) return
		updateAmbientState()
		val wave = viewBinding.waveEdge
		if (isFullscreen) {
			wave.setActive(false)
			return
		}
		val p = player
		val active = isForeground && !reducedMotion && !viewModel.isInPipMode.value &&
			p != null && p.isPlaying && p.playbackState != Player.STATE_BUFFERING
		wave.setActive(active)
		wave.refresh()
	}

	// ───── Ambient mode ─────

	private fun isNightTheme(): Boolean =
		(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
			Configuration.UI_MODE_NIGHT_YES

	/** Ambient only runs in dark theme, fullscreen, with the pref on. */
	private fun isAmbientEligible(): Boolean =
		isFullscreen && isNightTheme() && settings.isAmbientModeEnabled && !viewModel.isInPipMode.value

	private fun updateAmbientState() {
		if (!hasViewBinding()) return
		val ambient = viewBinding.ambientView
		if (!isAmbientEligible()) {
			mainHandler.removeCallbacks(ambientRunnable)
			ambient.visibility = View.GONE
			ambient.clearFrame()
			return
		}
		ambient.visibility = View.VISIBLE
		val p = player
		val sampling = isForeground && p != null && p.isPlaying &&
			p.playbackState == Player.STATE_READY
		mainHandler.removeCallbacks(ambientRunnable)
		if (sampling) {
			mainHandler.post(ambientRunnable)
		}
	}

	/** Copies the current video frame into the 32x18 sample buffer and hands it to the backdrop. */
	private fun sampleAmbientFrame() {
		if (!hasViewBinding()) return
		val p = player ?: return
		if (p.playbackState != Player.STATE_READY || !p.isPlaying) return
		val surface = viewBinding.playerView.videoSurfaceView as? TextureView ?: return
		val sample = ambientSample
		val captured = runCatching { surface.getBitmap(sample) != null }.getOrDefault(false)
		if (captured) viewBinding.ambientView.submitFrame(sample)
	}

	private fun applyGestureOverlaySizing() {
		val b = viewBinding
		val previewLp = b.seekPreviewCard.layoutParams as? FrameLayout.LayoutParams
		if (previewLp != null) {
			previewLp.bottomMargin = if (isFullscreen) dp(110) else dp(74)
			b.seekPreviewCard.layoutParams = previewLp
		}
		val thumbLp = b.previewThumbCard.layoutParams
		thumbLp.width = if (isLandscape) dp(150) else dp(104)
		thumbLp.height = if (isLandscape) dp(84) else dp(59)
		b.previewThumbCard.layoutParams = thumbLp
		b.tvPreviewTime.textSize = if (isLandscape) 22f else 18f
		b.tvPreviewDelta.textSize = if (isLandscape) 14f else 13f

		val holdLp = b.holdSpeedPill.layoutParams as? FrameLayout.LayoutParams
		if (holdLp != null) {
			holdLp.topMargin = if (isFullscreen) dp(70) else dp(44)
			b.holdSpeedPill.layoutParams = holdLp
		}

		if (!isLandscape) {
			val container = b.videoContainer
			val apply = {
				if (!isLandscape && container.height > 0) {
					val pillHeight = (container.height - dp(12)).coerceIn(dp(110), dp(260))
					applyVerticalPillHeight(b.brightnessPill, b.brightnessTrack, pillHeight)
					applyVerticalPillHeight(b.volumePill, b.volumeTrack, pillHeight)
				}
			}
			apply()
			container.doOnLayout { apply() }
		}
	}

	private fun applyVerticalPillHeight(pill: View, track: View, pillHeight: Int) {
		val lp = pill.layoutParams
		lp.height = pillHeight
		pill.layoutParams = lp
		val trackH = (pillHeight - dp(100)).coerceIn(dp(56), dp(150))
		val tlp = track.layoutParams
		tlp.height = trackH
		track.layoutParams = tlp
	}

	private fun applySideSheetSizing() {
		if (!isLandscape) return
		val b = viewBinding
		val dm = resources.displayMetrics
		val targetWidth = (dm.widthPixels * 0.42f).toInt().coerceIn(dp(280), dp(360))
		val lp = b.sideSheetCard.layoutParams
		lp.width = targetWidth
		lp.height = ViewGroup.LayoutParams.MATCH_PARENT
		b.sideSheetCard.layoutParams = lp
	}

	override fun onConfigurationChanged(newConfig: Configuration) {
		super.onConfigurationChanged(newConfig)
		if (viewModel.isInPipMode.value) return
		val newLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
		if (newLandscape == isLandscape) return
		dismissTransientSheets()
		controlsVisible = false
		bindUi()
		ensureHeaderTypography()
		if (!newLandscape && !isFullscreen && requestedOrientation != originalOrientation) {
			requestedOrientation = originalOrientation
		}
	}

	private fun dismissTransientSheets() {
		listOf(TAG_SPEED_SHEET, TAG_QUALITY_SHEET, TAG_SUBTITLE_SHEET, TAG_SERVER_SHEET).forEach { tag ->
			(supportFragmentManager.findFragmentByTag(tag) as? OptionSheet)?.dismissAllowingStateLoss()
		}
		(supportFragmentManager.findFragmentByTag(TAG_SUBTITLE_STYLE_SHEET) as? SubtitleStyleSheet)
			?.dismissAllowingStateLoss()
		(supportFragmentManager.findFragmentByTag(TAG_BOOKMARK_SHEET) as? BookmarkSheet)
			?.dismissAllowingStateLoss()
		bookmarkSheet = null
		closeSideSheet(immediate = true)
	}

	private fun applyVideoAspectRatio() {
		viewBinding.videoContainer.doOnLayout {
			if (isLandscape || isFullscreen) return@doOnLayout
			contentSheet?.refreshMetrics()
		}
	}

	// ───── Insets / system bars ─────

	private fun applyOrientationInsets() {
		val root = viewBinding.root
		if (!isFullscreen) {
			ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
				val bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
				)
				v.updatePadding(top = bars.top, left = bars.left, right = bars.right)
				insets
			}
			val sheet = viewBinding.contentSheet
			ViewCompat.setOnApplyWindowInsetsListener(sheet) { v, insets ->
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
		if (isFullscreen) {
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

		top.btnBack.setOnClickListener { handleBackPressed() }
		top.btnPip.visibility = if (isPipSupported) View.VISIBLE else View.GONE
		top.btnPip.setOnClickListener { enterPipMode() }
		top.switchAutoplay.isChecked = settings.isAutoplayNext
		top.switchAutoplay.setOnCheckedChangeListener { _, checked ->
			settings.isAutoplayNext = checked
			Toast.makeText(
				this,
				if (checked) R.string.autoplay_next_on else R.string.autoplay_next_off,
				Toast.LENGTH_SHORT,
			).show()
		}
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
		viewBinding.btnPlayerSkip.setOnClickListener { skipCurrentInterval() }

		bottom.seekBar.onSeekStart = {
			isSeeking = true
			mainHandler.removeCallbacks(hideControlsRunnable)
			seekStartMs = (player?.currentPosition ?: 0L).coerceAtLeast(0L)
			seekTargetMs = seekStartMs
			showSeekPreview()
		}
		bottom.seekBar.onSeekProgress = { fraction ->
			val duration = player?.duration ?: 0L
			if (duration > 0L && duration != C.TIME_UNSET) {
				val target = (fraction * duration).toLong()
				seekTargetMs = target
				updateSeekPreview(target)
			}
		}
		bottom.seekBar.onSeekEnd = { fraction ->
			isSeeking = false
			val duration = player?.duration ?: 0L
			hideSeekPreview()
			if (duration > 0L && duration != C.TIME_UNSET) {
				player?.seekTo((fraction * duration).toLong())
			}
			updateProgress()
			scheduleHideControls()
		}

		bottom.btnFullscreenIcon.setOnClickListener {
			if (isFullscreen) exitFullscreen() else enterFullscreen()
		}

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
		bottom.chipServer.setOnClickListener { showServerSheet() }
		bottom.chipQuality.setOnClickListener { showQualitySheet() }
		bottom.chipSubtitles.setOnClickListener { showSubtitleSheet() }
		bottom.chipResize.setOnClickListener {
			viewModel.cycleResizeMode()
			scheduleHideControls()
		}
		bottom.chipRotate.setOnClickListener { rotateScreen() }
		bottom.chipLock.setOnClickListener { lockControls() }

		content.btnContentEpisodes.root.setOnClickListener { onEpisodesPillClick() }
		content.btnActionDownload.setOnClickListener { onDownloadClicked() }
		content.btnActionSubtitles.setOnClickListener { showSubtitleSheet() }
		content.btnActionSpeed.setOnClickListener { showSpeedSheet() }
		content.btnActionQuality.setOnClickListener { showQualitySheet() }
		content.btnActionServer.setOnClickListener { showServerSheet() }
		content.btnDescriptionToggle.setOnClickListener { toggleDescription() }

		viewBinding.root.post { setupTouchTargets() }
	}

	private fun setupTouchTargets() {
		val min = dp(48)
		val top = viewBinding.topBar
		top.root.touchDelegate = TouchDelegateGroup(top.root).apply {
			addHitArea(top.btnBack, min)
			addHitArea(top.switchAutoplay, min)
			addHitArea(top.btnPip, min)
			addHitArea(top.btnDownload, min)
		}

		val bottom = viewBinding.bottomBar
		if (bottom.chipScroll.visibility == View.VISIBLE) {
			val chipRow = bottom.chipScroll.getChildAt(0) as? ViewGroup
			if (chipRow != null) {
				chipRow.touchDelegate = TouchDelegateGroup(chipRow).apply {
					addHitArea(bottom.chipSpeed, min)
					addHitArea(bottom.chipServer, min)
					addHitArea(bottom.chipQuality, min)
					addHitArea(bottom.chipSubtitles, min)
					addHitArea(bottom.chipResize, min)
					addHitArea(bottom.chipRotate, min)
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
		if (isFullscreen) {
			inlineEpisodesController = null
			return
		}
		inlineEpisodesController = EpisodesPanelController(
			context = this,
			binding = viewBinding.episodesPanel,
			settings = settings,
			isSheet = false,
			onEpisodeClick = { episode -> onEpisodeSelected(episode, fromSheet = false) },
			inlinePanel = true,
			onRequestExpand = { contentSheet?.settle(PlayerContentSheet.Level.EPISODES) },
		)
	}

	private fun setupSideSheet() {
		val b = viewBinding
		if (!isLandscape) {
			sideSheetController = null
			sideSheetOpen = false
			return
		}
		b.sideSheetContainer.visibility = View.GONE
		b.sideSheetScrim.setOnClickListener { closeSideSheet() }
		sideSheetController = EpisodesPanelController(
			context = this,
			binding = b.sideSheetPanel,
			settings = settings,
			isSheet = true,
			onEpisodeClick = { episode -> onEpisodeSelected(episode, fromSheet = true) },
			onClose = { closeSideSheet() },
		)
		val state = EpisodesPanelState(
			episodes = viewModel.episodes.value,
			currentIndex = viewModel.currentIndex.value,
			downloadedIds = viewModel.downloadedIds.value,
			episodeStates = viewModel.episodeStates.value,
		)
		sideSheetController?.submit(state)
		sideSheetController?.setCurrentProgress(currentEpisodeProgress())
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
		viewModel.isLoading.observe(this) { loading ->
			if (loading) {
				resetProgressUi()
			}
			updateBufferingState(loading || player?.playbackState == Player.STATE_BUFFERING)
		}
		viewModel.title.observe(this) {
			updateHeaderUi()
			updateMediaSessionState()
		}
		viewModel.seriesTitle.observe(this) {
			updateHeaderUi()
			updateMediaSessionState()
		}
		viewModel.seriesDescription.observe(this) { bindDescription() }
		viewModel.seriesRating.observe(this) { updateRatingBadge() }
		viewModel.episodes.observe(this) {
			submitEpisodes()
			updateMediaSessionState()
		}
		viewModel.currentIndex.observe(this) {
			submitEpisodes()
			updateSkipButtons()
			updateMediaSessionState()
			hideSkipIntervalButton()
		}
		viewModel.skipIntervals.observe(this) { updateSkipIntervalButton() }
		viewModel.downloadedIds.observe(this) { submitEpisodes() }
		viewModel.episodeStates.observe(this) { submitEpisodes() }
		viewModel.playbackSpeed.observe(this) { updateSpeedUi() }
		viewModel.resizeMode.observe(this) {
			applyResizeMode(it)
			updateResizeUi()
		}
		viewModel.availableQualities.observe(this) { updateQualityUi() }
		viewModel.selectedQualityIndex.observe(this) { updateQualityUi() }
		viewModel.availableServers.observe(this) { updateServerUi() }
		viewModel.selectedServerIndex.observe(this) { updateServerUi() }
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
		viewModel.onCaptchaRequired.observeEvent(this) { error ->
			showVideoError(getString(R.string.player_captcha_required), captchaError = error)
			solveCaptcha(error)
		}
	}

	// ───── In-video error overlay ─────

	private fun showVideoError(
		detail: String,
		captchaError: CloudFlareProtectedException? = null,
	) {
		lastVideoError = detail
		currentCaptchaError = captchaError
		videoErrorExpanded = false
		val err = viewBinding.videoError
		err.tvErrorDetail.text = detail
		err.tvErrorFull.text = detail
		err.tvErrorDetail.visibility = View.VISIBLE
		err.svErrorFull.visibility = View.GONE
		err.btnErrorMore.setText(R.string.player_error_more)
		err.btnErrorResolve.visibility = if (captchaError != null) View.VISIBLE else View.GONE
		err.btnErrorResolve.isEnabled = !captchaSolving
		err.btnErrorRetry.isEnabled = !captchaSolving
		err.videoErrorOverlay.visibility = View.VISIBLE
		viewBinding.bufferingIndicator.visibility = View.GONE
		hideAllGestureOverlays()
	}

	private fun toggleVideoErrorExpanded() {
		videoErrorExpanded = !videoErrorExpanded
		val err = viewBinding.videoError
		err.tvErrorDetail.visibility = if (videoErrorExpanded) View.GONE else View.VISIBLE
		err.svErrorFull.visibility = if (videoErrorExpanded) View.VISIBLE else View.GONE
		err.btnErrorMore.setText(if (videoErrorExpanded) R.string.player_error_less else R.string.player_error_more)
	}

	/** Opens the WebView captcha screen; on return the user reloads the video manually. */
	private fun solveCaptcha(error: CloudFlareProtectedException) {
		if (captchaSolving) return
		captchaSolving = true
		updateErrorActions()
		lifecycleScope.launch {
			val resolved = runCatching { exceptionResolver.resolve(error) }.getOrDefault(false)
			captchaSolving = false
			if (!hasViewBinding()) return@launch
			updateErrorActions()
			if (resolved) {
				showVideoError(getString(R.string.player_captcha_solved))
			} else if (currentCaptchaError === error) {
				showVideoError(getString(R.string.player_captcha_cancelled), captchaError = error)
			}
		}
	}

	private fun updateErrorActions() {
		val err = viewBinding.videoError
		err.btnErrorResolve.isEnabled = !captchaSolving
		err.btnErrorRetry.isEnabled = !captchaSolving
	}

	private fun retryVideo() {
		if (captchaSolving) return
		player?.stop()
		if (viewModel.retryCurrent()) {
			currentCaptchaError = null
			lastVideoError = null
			viewBinding.videoError.videoErrorOverlay.visibility = View.GONE
		}
	}

	private fun refreshAllState() {
		updateRatingBadge()
		updateHeaderUi()
		updateQualityUi()
		updateServerUi()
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
			created.volume = 1f
			player = created
			viewBinding.playerView.player = created
			setupPlayerListeners()
			ensureMediaSession(created)
		}
		lastVideoError = null
		currentCaptchaError = null
		isPortraitVideo = false
		releasePreviewPlayer()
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
		refreshWave()
		updateWaveState()
		if (viewModel.isLocked.value) updateLockUi() else showControls()
	}

	private fun refreshWave() {
		if (hasViewBinding() && !isFullscreen) viewBinding.waveEdge.refresh()
	}

	private fun setupPlayerListeners() {
		player?.addListener(object : Player.Listener {
			override fun onPlaybackStateChanged(playbackState: Int) {
				updateBufferingState(
					playbackState == Player.STATE_BUFFERING || viewModel.isLoading.value,
				)
				if (playbackState == Player.STATE_READY) refreshTracks()
				if (playbackState == Player.STATE_ENDED) {
					viewModel.onEpisodeEnded()
					if (settings.isAutoplayNext && viewModel.hasNext()) {
						viewModel.playNext()
					} else {
						updateProgress()
						if (viewModel.isLocked.value) {
							updateLockUi()
						} else {
							showControls()
						}
					}
				}
				updatePlayPauseState()
				updateWaveState()
			}

			override fun onIsPlayingChanged(isPlaying: Boolean) {
				updatePlayPauseState()
				updateWaveState()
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

			override fun onVideoSizeChanged(videoSize: VideoSize) {
				if (videoSize.width <= 0 || videoSize.height <= 0) return
				val rotated = videoSize.unappliedRotationDegrees == 90 ||
					videoSize.unappliedRotationDegrees == 270
				isPortraitVideo = if (rotated) {
					videoSize.width > videoSize.height
				} else {
					videoSize.height > videoSize.width
				}
			}

			override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
				if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
					viewModel.playNext()
				}
				updateMediaSessionState()
			}

			override fun onPositionDiscontinuity(
				oldPosition: Player.PositionInfo,
				newPosition: Player.PositionInfo,
				reason: Int,
			) {
				updateMediaSessionState()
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
				// A track with neither label nor language is a phantom track from the
				// stream; it has no name to show and must not become a "Phụ đề" entry.
				val label = format.label?.takeIf { it.isNotBlank() }
					?: format.language?.takeIf { it.isNotBlank() }
					?: continue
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
		updateWaveState()
	}

	private fun updatePlayPauseState(animate: Boolean = true) {
		val playing = player?.isPlaying == true
		val btn = viewBinding.btnPlayPause
		btn.setIconResource(if (playing) R.drawable.ic_p_pause else R.drawable.ic_p_play)
		btn.contentDescription = getString(if (playing) R.string.pause else R.string.resume)
		refreshPipParams()
		updateMediaSessionState()
		val target = if (playing) {
			minOf(btn.width, btn.height).takeIf { it > 0 }?.div(2) ?: 0
		} else {
			dp(if (isLandscape) 28 else 24)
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
		refreshPipParams()
		updateMediaSessionState()
	}

	private fun resetProgressUi() {
		val bottom = viewBinding.bottomBar
		bottom.tvPosition.text = PlayerFormat.formatTime(0L)
		bottom.tvDuration.text = "--:--"
		bottom.seekBar.progress = 0f
		bottom.seekBar.bufferedProgress = 0f
	}

	private fun updateProgress() {
		val p = player
		val bottom = viewBinding.bottomBar
		if (p == null) {
			resetProgressUi()
			return
		}
		val duration = p.duration
		val hasDuration = duration > 0L && duration != C.TIME_UNSET
		// A finished player can report position 0 on some streams; pin the finished
		// episode to its end so the bar and the clock never read 00:00.
		val ended = p.playbackState == Player.STATE_ENDED
		viewModel.onPlaybackProgress()
		if (!isSeeking) {
			if (hasDuration) {
				val pos = if (ended) duration else p.currentPosition.coerceIn(0L, duration)
				bottom.seekBar.progress = (pos.toFloat() / duration).coerceIn(0f, 1f)
				val buffered = if (ended) duration else p.bufferedPosition.coerceIn(0L, duration)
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
		sideSheetController?.setCurrentProgress(progress)
		updatePlayPauseState()
		updateSkipButtons()
		updateSkipIntervalButton()
	}

	private fun updateSkipIntervalButton() {
		val btn = viewBinding.btnPlayerSkip
		val p = player
		val duration = p?.duration ?: 0L
		if (p == null || !settings.isAniskipEnabled || viewModel.isLocked.value ||
			viewModel.isInPipMode.value || duration <= 0L || duration == C.TIME_UNSET
		) {
			hideSkipIntervalButton()
			return
		}
		viewModel.requestSkipTimes(duration / 1000L)
		val pos = p.currentPosition
		val interval = viewModel.skipIntervals.value.firstOrNull {
			it.contains(pos) && (it.type != SkipType.OUTRO || settings.isAniskipSkipOutro)
		}
		if (interval == null) {
			hideSkipIntervalButton()
			return
		}
		currentSkipInterval = interval
		btn.setText(if (interval.type == SkipType.INTRO) R.string.player_skip_intro else R.string.player_skip_outro)
		if (btn.visibility != View.VISIBLE) btn.visibility = View.VISIBLE
	}

	private fun hideSkipIntervalButton() {
		currentSkipInterval = null
		val btn = viewBinding.btnPlayerSkip
		if (btn.visibility != View.GONE) btn.visibility = View.GONE
	}

	private fun skipCurrentInterval() {
		val interval = currentSkipInterval ?: return
		player?.seekTo(interval.endMs)
		hideSkipIntervalButton()
	}

	private fun currentEpisodeProgress(): Int {
		val p = player ?: return 0
		val duration = p.duration
		if (duration <= 0L || duration == C.TIME_UNSET) return 0
		if (p.playbackState == Player.STATE_ENDED) return 100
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
			!viewModel.isLocked.value && !viewModel.isInPipMode.value &&
			gestureMode == GESTURE_NONE && !holdSpeedTriggered && !sideSheetOpen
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
			abortActiveGesture()
			controlsVisible = false
			mainHandler.removeCallbacks(hideControlsRunnable)
			viewBinding.controlsRoot.animate().cancel()
			viewBinding.controlsRoot.visibility = View.GONE
			viewBinding.contentSheet.visibility = View.GONE
			contentSheet?.setEnabled(false)
			viewBinding.btnUnlock.visibility = View.VISIBLE
			hideAllGestureOverlays()
			closeSideSheet()
			viewBinding.bufferingIndicator.visibility = View.GONE
		} else {
			viewBinding.btnUnlock.visibility = View.GONE
			if (!isFullscreen && !viewModel.isInPipMode.value) {
				viewBinding.contentSheet.visibility = View.VISIBLE
			}
			contentSheet?.setEnabled(!isFullscreen && !isLandscape && !viewModel.isInPipMode.value)
			updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
			if (holdSpeedTriggered) showHoldSpeedPill()
		}
		updateWaveState()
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
				refreshWave()
				updateProgress()
				return true
			}
		})
		viewBinding.playerView.setOnTouchListener { _, event -> handleVideoTouch(event) }
	}

	private fun handleVideoTouch(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> onGestureDown(event)
			MotionEvent.ACTION_MOVE -> onGestureMove(event)
			MotionEvent.ACTION_UP -> onGestureUp(event, cancelled = false)
			MotionEvent.ACTION_CANCEL -> onGestureUp(event, cancelled = true)
			MotionEvent.ACTION_POINTER_DOWN -> {
				// Extra fingers cancel holds/seeks so pinch-like touches stay inert.
				if (gestureMode == GESTURE_PENDING || gestureMode == GESTURE_HOLD) {
					cancelHoldCandidate()
					if (gestureMode == GESTURE_HOLD) finishHoldGesture()
					gestureMode = GESTURE_IGNORE
				}
			}
		}
		return true
	}

	private fun onGestureDown(event: MotionEvent) {
		mainHandler.removeCallbacks(hideControlsRunnable)
		if (viewModel.isLocked.value || viewModel.isInPipMode.value) {
			gestureMode = GESTURE_IGNORE
			return
		}
		gestureStartX = event.x
		gestureStartY = event.y
		gestureMode = GESTURE_PENDING
		gestureDownOnLower = event.y >= viewBinding.playerView.height * SEEK_GESTURE_REGION_FRACTION
		seekStartMs = (player?.currentPosition ?: 0L).coerceAtLeast(0L)
		seekTargetMs = seekStartMs
		holdSpeedCandidate = true
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		holdLockArmed = false
		gestureDetector.onTouchEvent(event)
		mainHandler.removeCallbacks(holdSpeedRunnable)
		mainHandler.postDelayed(holdSpeedRunnable, HOLD_SPEED_DELAY_MS)
	}

	private fun onGestureMove(event: MotionEvent) {
		val p = player
		val dx = event.x - gestureStartX
		val dy = event.y - gestureStartY
		val viewHeight = viewBinding.playerView.height.toFloat().coerceAtLeast(1f)
		val viewWidth = viewBinding.playerView.width.toFloat().coerceAtLeast(1f)
		when (gestureMode) {
			GESTURE_PENDING -> {
				if (maxOf(abs(dx), abs(dy)) <= dp(GESTURE_DIRECTION_LOCK_DP)) {
					gestureDetector.onTouchEvent(event)
					return
				}
				cancelHoldCandidate()
				cancelGestureDetectorTaps()
				mainHandler.removeCallbacks(hideControlsRunnable)
				if (abs(dy) >= abs(dx)) {
					val inCentre = gestureStartX >= viewWidth / 3f && gestureStartX <= viewWidth * 2f / 3f
					if (inCentre) {
						// Centre third: drag up in portrait = enter fullscreen, drag down in landscape = exit.
						gestureMode = GESTURE_FULLSCREEN
						updateFullscreenDrag(event)
					} else if (gestureStartX < viewWidth / 2f) {
						// Outer vertical: left = brightness, right = volume. Up = increase.
						gestureMode = GESTURE_BRIGHTNESS
						gestureStartBrightness = viewModel.brightness.value
						showBrightnessPill(gestureStartBrightness)
					} else {
						gestureMode = GESTURE_VOLUME
						gestureStartVolume = currentMediaVolumeFraction()
						showVolumePill(gestureStartVolume)
					}
					setControlsDimmed(true)
				} else if (gestureDownOnLower && p != null) {
					gestureMode = GESTURE_SEEK
					beginSeekGesture()
					setControlsDimmed(true)
				} else {
					gestureMode = GESTURE_IGNORE
				}
			}
			GESTURE_BRIGHTNESS -> {
				val delta = -dy / viewHeight
				val value = (gestureStartBrightness + delta * VERTICAL_SENSITIVITY).coerceIn(0f, 1f)
				viewModel.setBrightness(this, value)
				showBrightnessPill(value)
			}
			GESTURE_VOLUME -> {
				val delta = -dy / viewHeight
				val value = (gestureStartVolume + delta * VERTICAL_SENSITIVITY).coerceIn(0f, 1f)
				showVolumePill(setMediaVolumeFraction(value))
			}
			GESTURE_SEEK -> {
				updateSeekGesture(event.x, viewWidth)
			}
			GESTURE_FULLSCREEN -> {
				updateFullscreenDrag(event)
			}
			GESTURE_HOLD -> {
				val dragDy = event.y - gestureStartY
				val pillDown = dragDy.coerceIn(0f, dp(HOLD_PILL_MAX_SLIDE_DP).toFloat())
				viewBinding.holdSpeedPill.translationY = pillDown
				if (!holdSpeedDraggedLock) {
					val threshold = dp(HOLD_SPEED_LOCK_DRAG_DP)
					val dragFraction = (dragDy / threshold).coerceIn(0f, 1f)
					viewBinding.holdProgress.progress = (dragFraction * 100f).roundToInt()
					// Arm the toggle; it only commits when the finger is lifted.
					holdLockArmed = dragDy >= threshold
				}
			}
			else -> Unit
		}
	}

	private fun onGestureUp(event: MotionEvent, cancelled: Boolean) {
		when (gestureMode) {
			GESTURE_PENDING -> {
				cancelHoldCandidate()
				gestureDetector.onTouchEvent(event)
				gestureMode = GESTURE_NONE
				scheduleHideControls()
			}
			GESTURE_BRIGHTNESS, GESTURE_VOLUME -> {
				gestureMode = GESTURE_NONE
				mainHandler.removeCallbacks(hideVerticalPillRunnable)
				mainHandler.postDelayed(hideVerticalPillRunnable, 650L)
				setControlsDimmed(false)
				scheduleHideControls()
			}
			GESTURE_SEEK -> {
				finishSeekGesture(cancelled = cancelled)
				gestureMode = GESTURE_NONE
				setControlsDimmed(false)
				scheduleHideControls()
			}
			GESTURE_FULLSCREEN -> {
				finishFullscreenDrag(event, cancelled = cancelled)
				gestureMode = GESTURE_NONE
				setControlsDimmed(false)
				scheduleHideControls()
			}
			GESTURE_HOLD -> {
				if (cancelled) holdLockArmed = false
				finishHoldGesture()
				gestureMode = GESTURE_NONE
				scheduleHideControls()
			}
			else -> {
				gestureMode = GESTURE_NONE
			}
		}
	}

	private fun cancelHoldCandidate() {
		if (holdSpeedCandidate) {
			holdSpeedCandidate = false
			mainHandler.removeCallbacks(holdSpeedRunnable)
		}
	}

	private fun cancelGestureDetectorTaps() {
		val now = SystemClock.uptimeMillis()
		val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, gestureStartX, gestureStartY, 0)
		gestureDetector.onTouchEvent(cancel)
		cancel.recycle()
	}

	private fun abortActiveGesture() {
		mainHandler.removeCallbacks(holdSpeedRunnable)
		mainHandler.removeCallbacks(hideVerticalPillRunnable)
		mainHandler.removeCallbacks(hideSeekPreviewRunnable)
		if (hasViewBinding()) {
			viewBinding.bottomBar.seekBar.setSeekPreviewActive(false)
			viewBinding.gestureIndicator.visibility = View.GONE
			resetFullscreenDragTransform(animated = true)
			setControlsDimmed(false)
		}
		gestureMode = GESTURE_NONE
		holdSpeedCandidate = false
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		holdStartedLocked = false
		holdLockArmed = false
	}

	private fun setControlsDimmed(dim: Boolean) {
		if (!hasViewBinding()) return
		val root = viewBinding.controlsRoot
		if (root.visibility != View.VISIBLE) return
		root.animate().cancel()
		root.animate()
			.alpha(if (dim) CONTROLS_DIM_ALPHA else 1f)
			.setDuration(120L)
			.start()
	}

	// Vertical brightness / volume pills

	private fun showBrightnessPill(value: Float) {
		val b = viewBinding
		mainHandler.removeCallbacks(hideVerticalPillRunnable)
		b.volumePill.animate().cancel()
		b.volumePill.visibility = View.GONE
		showVerticalPill(b.brightnessPill)
		b.tvBrightnessPercent.text = (value * 100f).roundToInt().toString() + "%"
		b.tvBrightnessLabel.setText(R.string.player_gesture_brightness_label)
		b.ivBrightnessIcon.setImageResource(R.drawable.ic_p_brightness)
		setVerticalFill(b.brightnessFill, b.brightnessTrack, value)
	}

	private fun showVolumePill(value: Float) {
		val b = viewBinding
		mainHandler.removeCallbacks(hideVerticalPillRunnable)
		b.brightnessPill.animate().cancel()
		b.brightnessPill.visibility = View.GONE
		showVerticalPill(b.volumePill)
		b.tvVolumePercent.text = (value * 100f).roundToInt().toString() + "%"
		b.tvVolumeLabel.setText(R.string.player_gesture_volume_label)
		b.ivVolumeIcon.setImageResource(if (value <= 0.001f) R.drawable.ic_p_volume_off else R.drawable.ic_p_volume)
		setVerticalFill(b.volumeFill, b.volumeTrack, value)
	}

	private fun currentMediaVolumeFraction(): Float {
		val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
		if (max <= 0) return 0f
		val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
		} else {
			0
		}
		val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
		if (max <= min) return if (current > 0) 1f else 0f
		return ((current - min).toFloat() / (max - min)).coerceIn(0f, 1f)
	}

	private fun setMediaVolumeFraction(value: Float): Float {
		val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
		if (max <= 0) return 0f
		val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
		} else {
			0
		}
		if (max <= min) return if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) 1f else 0f
		val step = (min + value.coerceIn(0f, 1f) * (max - min)).roundToInt().coerceIn(min, max)
		runCatching {
			audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
		}
		val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
		return ((current - min).toFloat() / (max - min)).coerceIn(0f, 1f)
	}

	private fun showVerticalPill(pill: View) {
		if (pill.visibility != View.VISIBLE) {
			pill.visibility = View.VISIBLE
			pill.alpha = 0f
		}
		pill.animate().cancel()
		pill.animate().alpha(1f).setDuration(100L).start()
	}

	private fun setVerticalFill(fill: View, track: View, value: Float) {
		val trackHeight = track.height.takeIf { it > 0 } ?: dp(80)
		val lp = fill.layoutParams
		val targetHeight = (trackHeight * value.coerceIn(0f, 1f)).roundToInt()
		if (lp.height != targetHeight) {
			lp.height = targetHeight
			fill.layoutParams = lp
		}
	}

	private fun hideVerticalPills() {
		if (!hasViewBinding()) return
		val b = viewBinding
		listOf(b.brightnessPill, b.volumePill).forEach { pill ->
			if (pill.visibility != View.VISIBLE) return@forEach
			pill.animate().cancel()
			pill.animate().alpha(0f).setDuration(160L).withEndAction {
				if (pill.alpha == 0f) pill.visibility = View.GONE
			}.start()
		}
	}

	// Centre drag: enter/exit fullscreen

	private fun fullscreenDragThreshold(): Float =
		(viewBinding.playerView.height * FULLSCREEN_DRAG_THRESHOLD_FRACTION)
			.coerceAtLeast(touchSlop * 4f)

	private fun updateFullscreenDrag(event: MotionEvent) {
		val dy = event.y - gestureStartY
		val rawDistance = if (isFullscreen) dy else -dy
		val distance = (rawDistance - touchSlop).coerceAtLeast(0f)
		val indicator = viewBinding.gestureIndicator
		if (distance <= 0f) {
			applyFullscreenDragTransform(0f)
			indicator.visibility = View.GONE
			return
		}
		val threshold = fullscreenDragThreshold()
		val ratio = (distance / threshold).coerceIn(0f, 1f)
		val eased = ratio * ratio * (3f - 2f * ratio)
		applyFullscreenDragTransform(eased * FULLSCREEN_DRAG_MAX_PROGRESS)
		indicator.text = getString(
			if (isFullscreen) R.string.player_gesture_fullscreen_exit else R.string.player_gesture_fullscreen_enter,
		)
		indicator.visibility = View.VISIBLE
	}

	private fun finishFullscreenDrag(event: MotionEvent, cancelled: Boolean) {
		if (!hasViewBinding()) return
		val dy = event.y - gestureStartY
		val rawDistance = if (isFullscreen) dy else -dy
		val distance = (rawDistance - touchSlop).coerceAtLeast(0f)
		viewBinding.gestureIndicator.visibility = View.GONE
		if (!cancelled && distance >= fullscreenDragThreshold()) {
			resetFullscreenDragTransform(animated = false)
			if (isFullscreen) exitFullscreen() else enterFullscreen()
		} else {
			resetFullscreenDragTransform(animated = true)
		}
	}

	/**
	 * Both orientations anchor at the bottom-centre of the video: portrait zooms in around that
	 * anchor while dragging up, landscape shrinks around it while dragging down.
	 */
	private fun applyFullscreenDragTransform(progress: Float) {
		if (!hasViewBinding()) return
		val pv = viewBinding.playerView
		val w = pv.width.toFloat()
		val h = pv.height.toFloat()
		if (w <= 0f || h <= 0f) return
		pv.translationY = 0f
		pv.pivotX = w / 2f
		pv.pivotY = h
		val scale = if (isFullscreen) {
			(1f - FULLSCREEN_DRAG_SHRINK_FACTOR * progress).coerceAtLeast(0.78f)
		} else {
			1f + FULLSCREEN_DRAG_ZOOM_FACTOR * progress
		}
		pv.scaleX = scale
		pv.scaleY = scale
	}

	private fun resetFullscreenDragTransform(animated: Boolean) {
		if (!hasViewBinding()) return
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

	// Horizontal seek preview (lower region)

	private fun beginSeekGesture() {
		val b = viewBinding
		seekStartMs = (player?.currentPosition ?: 0L).coerceAtLeast(0L)
		seekTargetMs = seekStartMs
		val duration = validDuration()
		val startFraction = if (duration > 0L) (seekStartMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
		b.bottomBar.seekBar.setSeekPreviewActive(true)
		b.bottomBar.seekBar.progress = startFraction
		b.bottomBar.tvPosition.text = PlayerFormat.formatTime(seekStartMs)
		mainHandler.removeCallbacks(hideSeekPreviewRunnable)
		showSeekPreview()
	}

	private fun validDuration(): Long {
		val duration = player?.duration ?: 0L
		return if (duration > 0L && duration != C.TIME_UNSET) duration else 0L
	}

	private fun showSeekPreview() {
		val b = viewBinding
		val card = b.seekPreviewCard
		// Hold the current frame as a fallback until the preview player renders
		// the frame at the scrub target.
		val frame = captureCurrentFrame()
		if (frame != null) {
			b.ivPreviewThumb.setImageBitmap(frame)
		} else {
			b.ivPreviewThumb.setImageDrawable(null)
		}
		ensurePreviewPlayer()
		updateSeekPreview(seekTargetMs)
		if (card.visibility != View.VISIBLE) {
			card.visibility = View.VISIBLE
			card.alpha = 0f
		}
		card.animate().cancel()
		card.animate().alpha(1f).setDuration(120L).start()
	}

	private fun updateSeekGesture(x: Float, viewWidth: Float) {
		val duration = validDuration()
		if (duration <= 0L) return
		val dxFraction = (x - gestureStartX) / viewWidth
		val target = (seekStartMs + (dxFraction * duration).toLong()).coerceIn(0L, duration)
		seekTargetMs = target
		viewBinding.bottomBar.seekBar.progress = (target.toFloat() / duration).coerceIn(0f, 1f)
		updateSeekPreview(target)
	}

	private fun updateSeekPreview(targetMs: Long) {
		val b = viewBinding
		b.tvPreviewTime.text = PlayerFormat.formatTime(targetMs)
		b.tvPreviewDelta.text = formatSeekDelta(targetMs - seekStartMs)
		b.bottomBar.tvPosition.text = PlayerFormat.formatTime(targetMs)
		schedulePreviewSeek(targetMs)
	}

	/**
	 * Lazily builds the muted preview player and attaches it to the preview card.
	 * It decodes the frame at the scrub target, so the bubble shows real video.
	 */
	private fun ensurePreviewPlayer() {
		if (previewPlayer != null) return
		val mediaItem = viewModel.mediaItem.value ?: return
		val previewItem = mediaItem.buildUpon().setSubtitleConfigurations(emptyList()).build()
		val created = viewModel.createPreviewPlayer(this)
		created.addListener(object : Player.Listener {
			override fun onRenderedFirstFrame() {
				if (!hasViewBinding() || previewPlayer !== created) return
				viewBinding.ivPreviewThumb.visibility = View.GONE
			}
		})
		created.setMediaItem(previewItem, seekTargetMs.coerceAtLeast(0L))
		created.prepare()
		previewPlayer = created
		val b = viewBinding
		b.ivPreviewThumb.visibility = View.VISIBLE
		b.previewPlayerView.visibility = View.VISIBLE
		b.previewPlayerView.player = created
	}

	private fun releasePreviewPlayer() {
		val active = previewPlayer ?: return
		previewPlayer = null
		mainHandler.removeCallbacks(previewSeekRunnable)
		previewSeekPosted = false
		pendingPreviewSeekMs = -1L
		if (hasViewBinding()) {
			viewBinding.previewPlayerView.player = null
			viewBinding.previewPlayerView.visibility = View.GONE
			viewBinding.ivPreviewThumb.visibility = View.VISIBLE
		}
		runCatching { active.release() }
	}

	/** Caps preview seeks at one per [PREVIEW_SEEK_INTERVAL_MS] during a drag. */
	private fun schedulePreviewSeek(targetMs: Long) {
		pendingPreviewSeekMs = targetMs
		if (previewSeekPosted) return
		previewSeekPosted = true
		mainHandler.postDelayed(previewSeekRunnable, PREVIEW_SEEK_INTERVAL_MS)
	}

	private fun formatSeekDelta(deltaMs: Long): String {
		if (deltaMs == 0L) return "0:00"
		val sign = if (deltaMs > 0L) "+" else "−"
		val total = abs(deltaMs) / 1000L
		val h = total / 3600L
		val m = (total % 3600L) / 60L
		val s = total % 60L
		return if (h > 0L) {
			String.format(Locale.US, "%s%d:%02d:%02d", sign, h, m, s)
		} else {
			String.format(Locale.US, "%s%d:%02d", sign, m, s)
		}
	}

	private fun finishSeekGesture(cancelled: Boolean) {
		val b = viewBinding
		b.bottomBar.seekBar.setSeekPreviewActive(false)
		hideSeekPreview()
		val target = seekTargetMs
		if (!cancelled && abs(target - seekStartMs) >= SEEK_MIN_CHANGE_MS) {
			player?.seekTo(target)
			refreshWave()
		}
		updateProgress()
	}

	private fun hideSeekPreview() {
		if (!hasViewBinding()) return
		val card = viewBinding.seekPreviewCard
		if (card.visibility != View.VISIBLE) return
		card.animate().cancel()
		card.animate().alpha(0f).setDuration(140L).withEndAction {
			if (card.alpha == 0f) {
				card.visibility = View.GONE
				viewBinding.ivPreviewThumb.setImageDrawable(null)
			}
			releasePreviewPlayer()
		}.start()
	}

	// Hold for 2x / drag down to lock

	private fun activateHoldSpeed() {
		if (gestureMode != GESTURE_PENDING || !holdSpeedCandidate || holdSpeedTriggered) return
		if (player == null || viewModel.isLocked.value || viewModel.isInPipMode.value) return
		holdSpeedCandidate = false
		holdSpeedTriggered = true
		holdSpeedDraggedLock = false
		holdLockArmed = false
		holdStartedLocked = holdSpeedLocked
		if (holdStartedLocked) {
			speedBeforeHold = HOLD_SPEED
		} else {
			speedBeforeHold = viewModel.playbackSpeed.value
			viewModel.setPlaybackSpeed(HOLD_SPEED)
		}
		gestureMode = GESTURE_HOLD
		mainHandler.removeCallbacks(hideControlsRunnable)
		cancelGestureDetectorTaps()
		showHoldSpeedPill()
		viewBinding.playerView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
		setControlsDimmed(true)
		updateSpeedUi()
	}

	private fun showHoldSpeedPill() {
		val b = viewBinding
		val pill = b.holdSpeedPill
		pill.animate().cancel()
		pill.translationY = 0f
		pill.alpha = 1f
		pill.visibility = View.VISIBLE
		when {
			holdStartedLocked && holdSpeedDraggedLock && !holdSpeedLocked -> {
				// Just unlocked during this hold.
				b.tvHoldSpeed.text = PlayerFormat.formatSpeed(viewModel.playbackSpeed.value)
				b.tvHoldState.text = getString(R.string.player_hold_unlocked_done)
				b.tvHoldState.visibility = View.VISIBLE
				b.tvHoldHint.text = getString(R.string.player_hold_hint_lock, PlayerFormat.formatSpeed(speedBeforeHold))
				b.holdProgress.progress = 100
			}
			holdSpeedLocked -> {
				b.tvHoldSpeed.text = HOLD_SPEED_LABEL
				b.tvHoldState.text = getString(R.string.player_hold_locked_done)
				b.tvHoldState.visibility = View.VISIBLE
				b.tvHoldHint.text = getString(R.string.player_hold_hint_unlock)
				b.holdProgress.progress = if (holdStartedLocked) 0 else if (holdSpeedDraggedLock) 100 else 0
			}
			else -> {
				b.tvHoldSpeed.text = HOLD_SPEED_LABEL
				b.tvHoldState.visibility = View.GONE
				b.tvHoldHint.text = getString(R.string.player_hold_hint_lock, PlayerFormat.formatSpeed(speedBeforeHold))
				b.holdProgress.progress = 0
			}
		}
	}

	private fun toggleHoldLock() {
		if (holdSpeedDraggedLock) return
		holdSpeedDraggedLock = true
		val b = viewBinding
		if (holdSpeedLocked) {
			val restore = holdSpeedRestore
			holdSpeedLocked = false
			speedBeforeHold = restore
			viewModel.setPlaybackSpeed(restore)
			b.tvHoldSpeed.text = PlayerFormat.formatSpeed(restore)
			b.tvHoldState.text = getString(R.string.player_hold_unlocked_done)
			b.tvHoldState.visibility = View.VISIBLE
			b.tvHoldHint.text = getString(R.string.player_hold_hint_lock, PlayerFormat.formatSpeed(restore))
		} else {
			holdSpeedLocked = true
			holdSpeedRestore = speedBeforeHold
			b.tvHoldState.text = getString(R.string.player_hold_locked_done)
			b.tvHoldState.visibility = View.VISIBLE
			b.tvHoldHint.text = getString(R.string.player_hold_hint_unlock)
		}
		b.holdProgress.progress = 100
		viewBinding.playerView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
		updateSpeedUi()
	}

	private fun finishHoldGesture() {
		val commitToggle = holdSpeedTriggered && holdLockArmed
		holdLockArmed = false
		if (commitToggle) {
			// Dragged past the lock threshold and released: commit the lock/unlock now.
			toggleHoldLock()
		}
		if (holdSpeedTriggered && !holdSpeedLocked) {
			// Release restores the pre-hold speed (also covers a just-unlocked hold).
			viewModel.setPlaybackSpeed(speedBeforeHold)
		}
		holdSpeedCandidate = false
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		holdStartedLocked = false
		hideHoldPill()
		setControlsDimmed(false)
		updateSpeedUi()
	}

	private fun hideHoldPill() {
		if (!hasViewBinding()) return
		val pill = viewBinding.holdSpeedPill
		if (pill.visibility != View.VISIBLE) return
		pill.animate().cancel()
		pill.animate().alpha(0f).setDuration(120L).withEndAction {
			if (pill.alpha == 0f) {
				pill.visibility = View.GONE
				pill.translationY = 0f
			}
		}.start()
	}

	private fun hideHoldPillImmediate() {
		if (!hasViewBinding()) return
		val pill = viewBinding.holdSpeedPill
		pill.animate().cancel()
		pill.visibility = View.GONE
		pill.alpha = 0f
		pill.translationY = 0f
	}

	private fun hideAllGestureOverlays() {
		if (!hasViewBinding()) return
		mainHandler.removeCallbacks(hideVerticalPillRunnable)
		mainHandler.removeCallbacks(hideSeekPreviewRunnable)
		val b = viewBinding
		b.bottomBar.seekBar.setSeekPreviewActive(false)
		b.brightnessPill.animate().cancel()
		b.brightnessPill.visibility = View.GONE
		b.volumePill.animate().cancel()
		b.volumePill.visibility = View.GONE
		hideHoldPillImmediate()
		b.seekPreviewCard.animate().cancel()
		b.seekPreviewCard.visibility = View.GONE
		b.seekPreviewCard.alpha = 0f
		b.ivPreviewThumb.setImageDrawable(null)
		b.tvSeekBack.visibility = View.GONE
		b.tvSeekForward.visibility = View.GONE
		b.gestureIndicator.visibility = View.GONE
		resetFullscreenDragTransform(animated = true)
		mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
		setControlsDimmed(false)
	}

	/** Cancels an in-flight hold before an episode change, restoring speed unless locked. */
	private fun cancelHoldForEpisodeSwitch() {
		mainHandler.removeCallbacks(holdSpeedRunnable)
		if (holdSpeedTriggered && !holdSpeedLocked) {
			viewModel.setPlaybackSpeed(speedBeforeHold)
		}
		holdSpeedCandidate = false
		holdSpeedTriggered = false
		holdSpeedDraggedLock = false
		holdStartedLocked = false
		holdLockArmed = false
		if (gestureMode == GESTURE_HOLD) gestureMode = GESTURE_IGNORE
		hideHoldPillImmediate()
		setControlsDimmed(false)
	}

	private fun showSeekFeedback(forward: Boolean) {
		mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
		viewBinding.tvSeekBack.visibility = if (forward) View.GONE else View.VISIBLE
		viewBinding.tvSeekForward.visibility = if (forward) View.VISIBLE else View.GONE
		mainHandler.postDelayed(hideSeekFeedbackRunnable, 700L)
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
			// A manual speed choice always cancels the hold-lock.
			cancelHoldForEpisodeSwitch()
			holdSpeedLocked = false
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

	private fun showServerSheet() {
		val servers = viewModel.availableServers.value
		if (servers.size <= 1) {
			Toast.makeText(this, R.string.server_unavailable, Toast.LENGTH_SHORT).show()
			return
		}
		showOptionSheet(
			tag = TAG_SERVER_SHEET,
			title = getString(R.string.server),
			options = servers.map { it.name },
			selectedIndex = viewModel.selectedServerIndex.value,
		) { index ->
			viewModel.selectServer(index)
			scheduleHideControls()
		}
	}

	private fun showSubtitleSheet() {
		if (supportFragmentManager.findFragmentByTag(TAG_SUBTITLE_SHEET) != null) return
		val tracks = viewModel.subtitleTracks.value
		val sheet = OptionSheet()
		if (tracks.isEmpty()) {
			sheet
				.configure(
					title = getString(R.string.subtitles),
					options = emptyList(),
					selectedIndex = -1,
				) { }
				.configureEmptyMessage(getString(R.string.player_subtitle_unsupported))
		} else {
			val labels = buildList {
				add(getString(R.string.subtitle_off))
				tracks.forEach { add(it.label) }
			}
			val selected = viewModel.selectedSubtitleIndex.value + 1
			sheet.configure(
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
		}
		sheet
			.configureHeaderAction(getString(R.string.player_subtitle_customize)) {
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

	private fun updateRatingBadge() {
		val rating = viewModel.seriesRating.value
		val badge = viewBinding.playerContent.tvRatingBadge
		if (rating > 0f) {
			badge.text = getString(R.string.player_rating_badge, String.format(Locale.US, "%.1f", rating * 10f))
			badge.visibility = View.VISIBLE
		} else {
			badge.visibility = View.GONE
		}
	}

	private fun updateHeaderUi() {
		val list = viewModel.episodes.value
		val index = viewModel.currentIndex.value
		val current = list.getOrNull(index)
		val total = list.size
		val rawNumber = current?.let { it.numberLabel() ?: (index + 1).toString() } ?: "0"
		val pillText = if (total > 0) getString(R.string.player_episodes_pill, rawNumber, total.toString()) else ""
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

		val numberText = PlayerFormat.padEpisodeNumber(rawNumber)
		val previousIndex = lastHeaderIndex
		val previousNumber = lastHeaderNumber
		val currentNumber = rawNumber.toFloatOrNull() ?: (index + 1).toFloat()
		val indexChanged = previousIndex != Int.MIN_VALUE && index != previousIndex
		val numberChanged = previousNumber != null && currentNumber != previousNumber
		val movingUp = when {
			numberChanged -> currentNumber > previousNumber!!
			indexChanged -> index > previousIndex
			else -> true
		}
		val animate = indexChanged && !reducedMotion
		val titleChanged = lastHeaderTitle != title
		if (animate) {
			top.tvTitle.text = title
			if (titleChanged) {
				pushTitle(title, movingUp)
			}
			content.tvEpisodeNumber.setNumber(numberText, animate = true, movingUp = movingUp)
		} else {
			if (titleChanged || previousIndex == Int.MIN_VALUE) {
				setTitleImmediate(title)
			}
			if (content.tvEpisodeNumber.number != numberText) {
				content.tvEpisodeNumber.setNumber(numberText, animate = false, movingUp = true)
			}
		}
		lastHeaderIndex = index
		lastHeaderNumber = currentNumber
		lastHeaderTitle = title

		val series = viewModel.seriesTitle.value.trim()
		content.tvSeriesLabel.text = series
		content.tvSeriesLabel.visibility = if (series.isEmpty()) View.GONE else View.VISIBLE

		updateQualityUi()
		updateSubtitleUi()
	}

	private fun pushTitle(text: String, movingUp: Boolean) {
		val content = viewBinding.playerContent
		val container = content.titleSwapContainer
		val current = content.tvContentTitle
		val incoming = content.tvContentTitleIncoming
		val token = ++titleAnimationToken
		if (titleAnimationRunning) {
			// Snap any in-flight push to its destination before starting another.
			current.animate().cancel()
			incoming.animate().cancel()
			current.text = incoming.text
			current.translationY = 0f
		}
		titleAnimationRunning = true
		current.animate().cancel()
		incoming.animate().cancel()
		current.translationY = 0f
		incoming.text = text
		incoming.visibility = View.VISIBLE
		val width = current.width.takeIf { it > 0 } ?: container.width.coerceAtLeast(1)
		incoming.measure(
			View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
			View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
		)
		val distance = maxOf(current.height, incoming.measuredHeight, dp(28))
			.toFloat()
		val startY = if (movingUp) distance else -distance
		val exitY = if (movingUp) -distance else distance
		incoming.translationY = startY
		val interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
		val duration = 360L
		current.animate()
			.translationY(exitY)
			.setDuration(duration)
			.setInterpolator(interpolator)
			.start()
		incoming.animate()
			.translationY(0f)
			.setDuration(duration)
			.setInterpolator(interpolator)
			.withEndAction {
				if (token != titleAnimationToken) return@withEndAction
				current.text = text
				current.translationY = 0f
				incoming.visibility = View.INVISIBLE
				incoming.translationY = 0f
				titleAnimationRunning = false
			}
			.start()
	}

	private fun setTitleImmediate(text: String) {
		titleAnimationToken++
		titleAnimationRunning = false
		val content = viewBinding.playerContent
		content.tvContentTitle.animate().cancel()
		content.tvContentTitleIncoming.animate().cancel()
		content.tvContentTitle.text = text
		content.tvContentTitle.translationY = 0f
		content.tvContentTitleIncoming.translationY = 0f
		content.tvContentTitleIncoming.visibility = View.INVISIBLE
		viewBinding.topBar.tvTitle.text = text
	}

	private fun episodeLabel(episode: PlayerEpisode, index: Int): String {
		val number = episode.numberLabel() ?: (index + 1).toString()
		return PlayerFormat.displayEpisodeTitle(this, number, episode.title)
	}

	private fun updateQualityUi() {
		val selected = selectedQuality()
		val isFixed = selected != null && viewModel.selectedQualityIndex.value >= 0
		val badge = if (isFixed) {
			selected?.label.orEmpty()
		} else {
			val height = currentVideoHeight()
			if (height > 0) height.toString() + "p" else getString(R.string.auto)
		}
		val islandText = if (isFixed) selected?.label.orEmpty() else getString(R.string.auto)
		viewBinding.topBar.tvQualityBadge.text = badge
		viewBinding.playerContent.tvMetaQuality.text = badge
		val bottom = viewBinding.bottomBar
		bottom.chipQuality.text = islandText
		bottom.chipQuality.isSelected = isFixed
		viewBinding.playerContent.btnActionQuality.text = islandText
		viewBinding.playerContent.btnActionQuality.isSelected = isFixed
	}

	private fun updateServerUi() {
		val servers = viewModel.availableServers.value
		val show = servers.size > 1
		val selected = servers.getOrNull(viewModel.selectedServerIndex.value)
		val label = selected?.name ?: getString(R.string.server)
		val bottom = viewBinding.bottomBar
		val content = viewBinding.playerContent
		val visibility = if (show) View.VISIBLE else View.GONE
		val changed = bottom.chipServer.visibility != visibility
		bottom.chipServer.text = label
		content.btnActionServer.text = label
		bottom.chipServer.visibility = visibility
		content.btnActionServer.visibility = visibility
		if (changed) viewBinding.root.post { setupTouchTargets() }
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

	private fun selectedSubtitle(): SubtitleTrack? =
		viewModel.subtitleTracks.value.getOrNull(viewModel.selectedSubtitleIndex.value)

	private fun subtitleLanguageShort(track: SubtitleTrack): String {
		val code = track.language?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_').orEmpty()
		val mapped = when (code) {
			"vi" -> R.string.player_subtitle_lang_vi
			"en" -> R.string.player_subtitle_lang_en
			"ja" -> R.string.player_subtitle_lang_ja
			"zh" -> R.string.player_subtitle_lang_zh
			"ko" -> R.string.player_subtitle_lang_ko
			else -> 0
		}
		if (mapped != 0) return getString(mapped)
		val label = track.label.lowercase(Locale.ROOT)
		val fromLabel = when {
			label.contains("việt") || label.contains("viet") -> R.string.player_subtitle_lang_vi
			label.contains("english") || label.contains("tiếng anh") || label == "en" -> R.string.player_subtitle_lang_en
			label.contains("japan") || label.contains("nhật") || label == "ja" -> R.string.player_subtitle_lang_ja
			label.contains("chinese") || label.contains("trung") || label == "zh" -> R.string.player_subtitle_lang_zh
			label.contains("korean") || label.contains("hàn") || label == "ko" -> R.string.player_subtitle_lang_ko
			else -> 0
		}
		return if (fromLabel != 0) getString(fromLabel) else track.label
	}

	private fun updateSubtitleUi() {
		val hasTracks = viewModel.subtitleTracks.value.isNotEmpty()
		val track = selectedSubtitle()
		val off = viewModel.selectedSubtitleIndex.value < 0 || track == null
		val chip = if (off) {
			getString(R.string.player_subtitle_off_chip)
		} else {
			getString(R.string.player_subtitle_chip, subtitleLanguageShort(track!!))
		}
		val bottom = viewBinding.bottomBar
		val content = viewBinding.playerContent
		// No subtitle track from the source: hide the chip and the meta badges
		// instead of showing a dead "no subtitles" control. The action button
		// stays so the sheet can explain that the source has no subtitles.
		val visibility = if (hasTracks) View.VISIBLE else View.GONE
		val changed = bottom.chipSubtitles.visibility != visibility
		bottom.chipSubtitles.visibility = visibility
		bottom.chipSubtitles.text = chip
		bottom.chipSubtitles.isSelected = !off
		content.btnActionSubtitles.text = chip
		content.btnActionSubtitles.isSelected = !off
		viewBinding.topBar.tvSubtitleLabel.text = chip
		viewBinding.topBar.tvSubtitleLabel.visibility = visibility
		content.tvSubtitleLabel.text = chip
		content.tvSubtitleLabel.visibility = visibility
		if (changed) viewBinding.root.post { setupTouchTargets() }
	}

	private fun updateSpeedUi() {
		val speed = viewModel.playbackSpeed.value
		val locked = holdSpeedLocked
		val active = locked || abs(speed - 1.0f) > 0.001f
		val label = if (locked) {
			getString(R.string.player_speed_locked_pattern, PlayerFormat.formatSpeed(speed))
		} else {
			PlayerFormat.formatSpeed(speed)
		}
		val bottom = viewBinding.bottomBar
		bottom.chipSpeed.text = label
		bottom.chipSpeed.isSelected = active
		val action = viewBinding.playerContent.btnActionSpeed
		action.text = label
		action.isSelected = active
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
				cd = getString(R.string.downloading) + " " + pct.toString() + "%"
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
		content.btnActionDownload.text = getString(label)
		content.btnActionDownload.isSelected = selected
		content.btnActionDownload.alpha = alpha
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
		val raw = viewModel.seriesDescription.value.trim()
		val spanned = if (raw.isEmpty()) {
			null
		} else {
			android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_LEGACY)
		}
		// Hide the whole card when the HTML collapses to plain whitespace ("<br>", "&nbsp;"...).
		if (spanned?.toString()?.trim().isNullOrEmpty()) {
			content.cardDescription.visibility = View.GONE
			content.tvDescription.text = ""
			return
		}
		descriptionExpanded = false
		content.cardDescription.visibility =
			if (contentSheet?.currentLevel == PlayerContentSheet.Level.EPISODES) View.GONE else View.VISIBLE
		content.tvDescription.text = spanned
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
		if (content.cardDescription.visibility != View.VISIBLE) return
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
			episodeStates = viewModel.episodeStates.value,
		)
		inlineEpisodesController?.submit(state)
		sideSheetController?.let { controller ->
			controller.submit(state)
			controller.setCurrentProgress(currentEpisodeProgress())
		}
		updateHeaderUi()
	}

	private fun onEpisodesPillClick() {
		if (isLandscape) {
			openSideSheet()
		} else if (!isFullscreen) {
			scrollToInlineEpisodes()
		}
	}

	private fun scrollToInlineEpisodes() {
		if (isFullscreen) return
		contentSheet?.settle(PlayerContentSheet.Level.EPISODES)
		inlineEpisodesController?.scrollToCurrent()
	}

	private fun openSideSheet() {
		if (!isLandscape) return
		if (sideSheetOpen) return
		val b = viewBinding
		sideSheetOpen = true
		mainHandler.removeCallbacks(hideControlsRunnable)
		sideSheetController?.setCurrentProgress(currentEpisodeProgress())
		sideSheetController?.scrollToCurrent()
		val card = b.sideSheetCard
		b.sideSheetContainer.visibility = View.VISIBLE
		b.sideSheetScrim.animate().cancel()
		b.sideSheetScrim.alpha = 0f
		b.sideSheetScrim.animate().alpha(1f).setDuration(220L).start()
		card.animate().cancel()
		card.translationX = dp(340).toFloat()
		card.animate()
			.translationX(0f)
			.setDuration(240L)
			.setInterpolator(DecelerateInterpolator())
			.start()
	}

	private fun closeSideSheet(immediate: Boolean = false) {
		if (!hasViewBinding()) return
		if (!sideSheetOpen) {
			if (immediate && isLandscape) viewBinding.sideSheetContainer.visibility = View.GONE
			return
		}
		sideSheetOpen = false
		val b = viewBinding
		val card = b.sideSheetCard
		card.animate().cancel()
		b.sideSheetScrim.animate().cancel()
		if (immediate) {
			b.sideSheetContainer.visibility = View.GONE
			card.translationX = 0f
			return
		}
		card.animate().translationX(dp(340).toFloat()).setDuration(200L).withEndAction {
			if (!sideSheetOpen) b.sideSheetContainer.visibility = View.GONE
		}.start()
		b.sideSheetScrim.animate().alpha(0f).setDuration(180L).start()
	}

	private fun onEpisodeSelected(episode: PlayerEpisode, fromSheet: Boolean) {
		val list = viewModel.episodes.value
		val index = list.indexOfFirst { it.key == episode.key }
		if (index < 0) return
		val watchState = viewModel.episodeStates.value[episode.episodeId]
		val wasWatched = watchState != null && (watchState.watched || watchState.progress > 0f)
		if (index != viewModel.currentIndex.value && wasWatched) {
			MaterialAlertDialogBuilder(this)
				.setMessage(R.string.player_rewatch_message)
				.setNegativeButton(R.string.player_rewatch_restart) { _, _ ->
					selectEpisode(episode, index, restart = true)
				}
				.setPositiveButton(R.string.player_rewatch_resume) { _, _ ->
					selectEpisode(episode, index, restart = false)
				}
				.show()
			return
		}
		selectEpisode(episode, index, restart = false)
	}

	private fun selectEpisode(episode: PlayerEpisode, index: Int, restart: Boolean) {
		// Locked 2x persists across episodes; an interrupted hold restores its baseline speed.
		cancelHoldForEpisodeSwitch()
		viewModel.playIndex(index, restart)
		updateSpeedUi()
		val label = episodeLabel(episode, index)
		Toast.makeText(
			this,
			getString(R.string.player_now_playing_pattern, label),
			Toast.LENGTH_SHORT,
		).show()
	}

	// ───── Fullscreen / orientation ─────

	private fun enterFullscreen() {
		if (isFullscreen) return
		isFullscreen = true
		val targetOrientation = if (isPortraitVideo) {
			if (isAutoRotateEnabled()) {
				ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
			} else {
				ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
			}
		} else {
			ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
		}
		val orientationChanges = when (targetOrientation) {
			ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> isLandscape
			ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> !isLandscape
			else -> false
		}
		requestedOrientation = targetOrientation
		if (!orientationChanges) {
			dismissTransientSheets()
			controlsVisible = false
			bindUi()
			showControls()
		}
	}

	private fun isAutoRotateEnabled(): Boolean = runCatching {
		Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
	}.getOrDefault(false)

	private fun exitFullscreen() {
		if (!isFullscreen) return
		isFullscreen = false
		if (isLandscape) {
			requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
			showControls()
		} else {
			dismissTransientSheets()
			controlsVisible = false
			bindUi()
			showControls()
			requestedOrientation = originalOrientation
		}
	}

	/** Toggles portrait/landscape while keeping the player in fullscreen mode. */
	private fun rotateScreen() {
		if (!isFullscreen) {
			enterFullscreen()
			return
		}
		requestedOrientation = if (isLandscape) {
			ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
		} else {
			ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
		}
	}

	override fun finish() {
		requestedOrientation = originalOrientation
		super.finish()
	}

	// ───── System media controls (MediaSession) ─────

	private fun createPlaybackNotificationChannel() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
		val manager = getSystemService(NotificationManager::class.java) ?: return
		if (manager.getNotificationChannel(MEDIA_CHANNEL_ID) != null) return
		val channel = NotificationChannel(
			MEDIA_CHANNEL_ID,
			getString(R.string.player_notification_channel),
			NotificationManager.IMPORTANCE_LOW,
		).apply {
			description = getString(R.string.player_notification_channel)
			setShowBadge(false)
			lockscreenVisibility = Notification.VISIBILITY_PUBLIC
		}
		manager.createNotificationChannel(channel)
	}

	private fun mediaContentPendingIntent(): PendingIntent {
		val intent = Intent(this, PlayerActivity::class.java).apply {
			addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
		}
		return PendingIntent.getActivity(
			this,
			REQ_MEDIA_CONTENT,
			intent,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
		)
	}

	private fun ensureMediaSession(p: Player) {
		if (mediaSession != null) return
		createPlaybackNotificationChannel()
		val session = MediaSession(this, MEDIA_SESSION_TAG)
		session.setFlags(
			MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
				MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
		)
		session.setSessionActivity(mediaContentPendingIntent())
		session.setCallback(object : MediaSession.Callback() {
			override fun onPlay() {
				player?.play()
				updateMediaSessionState()
			}

			override fun onPause() {
				player?.pause()
				updateMediaSessionState()
			}

			override fun onSkipToNext() {
				if (viewModel.playNext()) updateMediaSessionState()
			}

			override fun onSkipToPrevious() {
				if (viewModel.playPrevious()) updateMediaSessionState()
			}

			override fun onSeekTo(pos: Long) {
				player?.seekTo(pos)
				updateMediaSessionState()
			}

			override fun onCustomAction(action: String, extras: Bundle?) {
				if (action == ACTION_MEDIA_AUDIO_ONLY) setAudioOnly(!audioOnly)
			}
		})
		session.isActive = true
		mediaSession = session
		updateMediaSessionState()
	}

	private fun updateMediaSessionState() {
		val session = mediaSession ?: return
		val p = player ?: return
		val playing = p.isPlaying
		val hasNext = viewModel.hasNext()
		val hasPrevious = viewModel.hasPrevious()
		val state = when {
			p.playbackState == Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
			p.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
			playing -> PlaybackState.STATE_PLAYING
			else -> PlaybackState.STATE_PAUSED
		}
		var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
			PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO
		if (hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
		if (hasPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
		val audioTitle = getString(if (audioOnly) R.string.player_audio_only_off else R.string.player_audio_only)
		val playbackState = PlaybackState.Builder()
			.setActions(actions)
			.setState(
				state,
				p.currentPosition.coerceAtLeast(0L),
				if (playing) p.playbackParameters.speed else 0f,
			)
			.addCustomAction(
				PlaybackState.CustomAction.Builder(
					ACTION_MEDIA_AUDIO_ONLY,
					audioTitle,
					R.drawable.ic_p_audio_only,
				).build(),
			)
			.build()
		session.setPlaybackState(playbackState)

		val episodeTitle = viewModel.title.value.ifBlank { getString(R.string.app_name) }
		val seriesTitle = viewModel.seriesTitle.value.ifBlank { episodeTitle }
		val metadata = MediaMetadata.Builder()
			.putString(MediaMetadata.METADATA_KEY_TITLE, episodeTitle)
			.putString(MediaMetadata.METADATA_KEY_ARTIST, seriesTitle)
			.putLong(MediaMetadata.METADATA_KEY_DURATION, p.duration.takeIf { it > 0L } ?: 0L)
			.apply { mediaArtwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
			.build()
		session.setMetadata(metadata)
		updatePlaybackNotification(session, playing, hasPrevious, hasNext, episodeTitle, seriesTitle)
		loadMediaSessionArtwork()
	}

	@Suppress("DEPRECATION")
	private fun updatePlaybackNotification(
		session: MediaSession,
		playing: Boolean,
		hasPrevious: Boolean,
		hasNext: Boolean,
		title: String,
		artist: String,
	) {
		val signature = "$playing|$hasPrevious|$hasNext|$audioOnly|$title|$artist|${mediaArtwork != null}"
		if (signature == lastNotificationSignature) return
		lastNotificationSignature = signature
		val actions = ArrayList<Notification.Action>(4)
		if (hasPrevious) {
			val prevTitle = getString(R.string.player_previous)
			actions += Notification.Action.Builder(
				R.drawable.ic_p_prev,
				prevTitle,
				pipPendingIntent(REQ_MEDIA_PREVIOUS, PIP_ACTION_PREVIOUS),
			).build()
		}
		val playPauseIndex = actions.size
		val playPauseTitle = getString(if (playing) R.string.pause else R.string.resume)
		actions += Notification.Action.Builder(
			if (playing) R.drawable.ic_p_pause else R.drawable.ic_p_play,
			playPauseTitle,
			pipPendingIntent(REQ_MEDIA_PLAY_PAUSE, PIP_ACTION_PLAY_PAUSE),
		).build()
		val audioOnlyIndex = actions.size
		val audioTitle = getString(if (audioOnly) R.string.player_audio_only_off else R.string.player_audio_only)
		actions += Notification.Action.Builder(
			R.drawable.ic_p_audio_only,
			audioTitle,
			pipPendingIntent(REQ_MEDIA_AUDIO_ONLY, PIP_ACTION_AUDIO_ONLY),
		).build()
		var nextIndex = -1
		if (hasNext) {
			nextIndex = actions.size
			actions += Notification.Action.Builder(
				R.drawable.ic_p_next,
				getString(R.string.player_next),
				pipPendingIntent(REQ_MEDIA_NEXT, PIP_ACTION_NEXT),
			).build()
		}
		val compactActions = ArrayList<Int>(3)
		compactActions += playPauseIndex
		if (nextIndex >= 0) compactActions += nextIndex
		compactActions += audioOnlyIndex
		val style = Notification.MediaStyle()
			.setMediaSession(session.sessionToken)
			.setShowActionsInCompactView(*compactActions.take(3).toIntArray())
		val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			Notification.Builder(this, MEDIA_CHANNEL_ID)
		} else {
			Notification.Builder(this)
		}
		builder
			.setSmallIcon(R.drawable.ic_p_play)
			.setContentTitle(title)
			.setContentText(artist)
			.setStyle(style)
			.setContentIntent(mediaContentPendingIntent())
			.setVisibility(Notification.VISIBILITY_PUBLIC)
			.setCategory(Notification.CATEGORY_TRANSPORT)
			.setOnlyAlertOnce(true)
			.setShowWhen(false)
			.setOngoing(playing)
		mediaArtwork?.let { builder.setLargeIcon(it) }
		for (action in actions) builder.addAction(action)
		runCatching {
			getSystemService(NotificationManager::class.java)?.notify(PLAYBACK_NOTIFICATION_ID, builder.build())
		}
	}

	private fun loadMediaSessionArtwork() {
		val url = viewModel.episodes.value.getOrNull(viewModel.currentIndex.value)?.artworkUrl
			?.takeIf { it.isNotBlank() } ?: return
		if (url == mediaArtworkUrl) return
		mediaArtworkUrl = url
		mediaArtwork = null
		mediaArtworkJob?.cancel()
		mediaArtworkJob = lifecycleScope.launch {
			val bitmap = runCatching {
				withContext(Dispatchers.IO) {
					coil.execute(
						ImageRequest.Builder(this@PlayerActivity)
							.data(url)
							.size(320)
							.build(),
					)
				}.toBitmapOrNull()
			}.getOrNull()
			if (bitmap != null && mediaArtworkUrl == url && !isDestroyed) {
				mediaArtwork = bitmap
				updateMediaSessionState()
			}
		}
	}

	// ───── PiP ─────

	private fun claimActivePlayer() {
		val previous = activeInstance?.get()
		activeInstance = WeakReference(this)
		if (previous != null && previous !== this) {
			previous.closeAsReplaced()
		}
	}

	private fun registerPipReceiver() {
		if (pipReceiverRegistered) return
		ContextCompat.registerReceiver(
			this,
			pipActionReceiver,
			IntentFilter(ACTION_PIP_CONTROL),
			ContextCompat.RECEIVER_NOT_EXPORTED,
		)
		pipReceiverRegistered = true
	}

	private fun closeAsReplaced() {
		if (isFinishing || isDestroyed || isChangingConfigurations) return
		closePlayerAndExit()
	}

	private fun closePlayerAndExit() {
		if (isFinishing || isDestroyed) return
		backgroundAudioOnly = false
		player?.pause()
		viewModel.onPlaybackProgress(force = true)
		finish()
	}

	private fun isScreenInteractive(): Boolean {
		val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
		return powerManager == null || powerManager.isInteractive
	}

	private fun pipPendingIntent(requestCode: Int, action: Int): PendingIntent {
		val intent = Intent(ACTION_PIP_CONTROL)
			.setPackage(packageName)
			.putExtra(EXTRA_PIP_ACTION, action)
		return PendingIntent.getBroadcast(
			this,
			requestCode,
			intent,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
		)
	}

	private fun buildPipParams(): PictureInPictureParams {
		val builder = PictureInPictureParams.Builder()
			.setAspectRatio(Rational(16, 9))
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			builder.setActions(buildPipActions())
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			val closeTitle = getString(R.string.player_close_cd)
			builder.setCloseAction(
				RemoteAction(
					Icon.createWithResource(this, R.drawable.ic_p_close),
					closeTitle,
					closeTitle,
					pipPendingIntent(REQ_PIP_CLOSE, PIP_ACTION_CLOSE),
				),
			)
		}
		return builder.build()
	}

	private fun buildPipActions(): List<RemoteAction> {
		val actions = ArrayList<RemoteAction>(3)
		val playing = player?.isPlaying == true
		val playPauseTitle = getString(if (playing) R.string.pause else R.string.resume)
		actions += RemoteAction(
			Icon.createWithResource(this, if (playing) R.drawable.ic_p_pause else R.drawable.ic_p_play),
			playPauseTitle,
			playPauseTitle,
			pipPendingIntent(REQ_PIP_PLAY_PAUSE, PIP_ACTION_PLAY_PAUSE),
		)
		val audioTitle = getString(if (audioOnly) R.string.player_audio_only_off else R.string.player_audio_only)
		actions += RemoteAction(
			Icon.createWithResource(this, R.drawable.ic_p_audio_only),
			audioTitle,
			audioTitle,
			pipPendingIntent(REQ_PIP_AUDIO_ONLY, PIP_ACTION_AUDIO_ONLY),
		)
		if (viewModel.hasNext()) {
			val nextTitle = getString(R.string.player_next)
			actions += RemoteAction(
				Icon.createWithResource(this, R.drawable.ic_p_next),
				nextTitle,
				nextTitle,
				pipPendingIntent(REQ_PIP_NEXT, PIP_ACTION_NEXT),
			)
		}
		return actions
	}

	private fun refreshPipParams(force: Boolean = false) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported) return
		if (!isInPictureInPictureMode) {
			lastPipPlaying = null
			lastPipHasNext = null
			lastPipAudioOnly = null
			return
		}
		val playing = player?.isPlaying == true
		val hasNext = viewModel.hasNext()
		if (!force && playing == lastPipPlaying && hasNext == lastPipHasNext && audioOnly == lastPipAudioOnly) return
		lastPipPlaying = playing
		lastPipHasNext = hasNext
		lastPipAudioOnly = audioOnly
		runCatching { setPictureInPictureParams(buildPipParams()) }
	}

	private fun setAudioOnly(enabled: Boolean) {
		if (audioOnly == enabled) return
		audioOnly = enabled
		player?.let { p ->
			p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
				.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
				.build()
		}
		updatePipOverlay()
		refreshPipParams(force = true)
		updateMediaSessionState()
	}

	private fun updatePipOverlay() {
		if (!hasViewBinding()) return
		val show = audioOnly && (isInPictureInPictureMode || viewModel.isInPipMode.value)
		viewBinding.pipAudioOnlyOverlay?.visibility = if (show) View.VISIBLE else View.GONE
	}

	private fun enterBackgroundAudioOnly() {
		backgroundAudioOnly = true
		viewModel.savePlayerState(player?.currentPosition ?: 0L, true)
		setAudioOnly(true)
		player?.play()
		updatePipOverlay()
		runCatching { moveTaskToBack(true) }
	}

	private fun enterPipMode() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported) return
		if (isFinishing || isDestroyed || viewModel.isInPipMode.value) return
		player?.let { viewModel.savePlayerState(it.currentPosition, it.playWhenReady) }
		enterPictureInPictureMode(buildPipParams())
	}

	override fun onUserLeaveHint() {
		super.onUserLeaveHint()
		if (isPipSupported && player?.isPlaying == true && !viewModel.isInPipMode.value && !isInPictureInPictureMode) {
			enterPipMode()
		}
	}

	override fun onPictureInPictureModeChanged(
		isInPictureInPictureMode: Boolean,
		newConfig: Configuration,
	) {
		super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
		viewModel.onPipModeChanged(isInPictureInPictureMode)
		if (isInPictureInPictureMode) recentlyInPip = true
		if (isFinishing) {
			updatePipOverlay()
			return
		}
		if (isInPictureInPictureMode) {
			mainHandler.removeCallbacks(hideControlsRunnable)
			controlsVisible = false
			abortActiveGesture()
			hideVerticalPills()
			hideSeekPreview()
			hideHoldPillImmediate()
			closeSideSheet(immediate = true)
			viewBinding.controlsRoot.visibility = View.GONE
			viewBinding.btnUnlock.visibility = View.GONE
			viewBinding.contentSheet.visibility = View.GONE
			viewBinding.bufferingIndicator.visibility = View.GONE
		} else {
			if (!backgroundAudioOnly) {
				if (audioOnly) setAudioOnly(false)
				updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
				updateLockUi()
				if (!viewModel.isLocked.value) showControls()
				player?.let { p ->
					if (viewModel.restorePosition > 0L) p.seekTo(viewModel.restorePosition)
					p.playWhenReady = viewModel.restorePlayWhenReady
				}
			}
		}
		updatePipOverlay()
		refreshPipParams(force = true)
		applyPipVideoLayout(isInPictureInPictureMode)
		if (!isInPictureInPictureMode) refreshWave()
		updateWaveState()
		if (!isInPictureInPictureMode) ensureHeaderTypography()
	}

	/**
	 * The portrait layout gives [videoContainer] a fixed 16:9 height for the full screen width.
	 * The PiP window is much smaller, so without re-measuring the video would stay at the old
	 * height and get letterboxed/cropped inside the small window. Fill the window in PiP and
	 * restore the portrait aspect box when leaving it.
	 */
	private fun applyPipVideoLayout(inPip: Boolean) {
		if (!hasViewBinding()) return
		val b = viewBinding
		val lp = b.videoContainer.layoutParams
		val targetHeight = if (inPip || isFullscreen) {
			ViewGroup.LayoutParams.MATCH_PARENT
		} else {
			ViewGroup.LayoutParams.WRAP_CONTENT
		}
		if (lp.height != targetHeight) {
			lp.height = targetHeight
			b.videoContainer.layoutParams = lp
		}
		if (!isFullscreen) {
			b.waveEdge.visibility = if (inPip) View.GONE else View.VISIBLE
			if (!inPip) applyVideoAspectRatio()
		}
		b.videoContainer.requestLayout()
	}

	// ───── Lifecycle ─────

	override fun onStart() {
		super.onStart()
		isForeground = true
		reducedMotion = isReducedMotionEnabled()
		if (hasViewBinding()) viewBinding.waveEdge.setReducedMotion(reducedMotion)
		player?.playbackParameters = PlaybackParameters(viewModel.playbackSpeed.value)
		player?.volume = 1f
		if (resumeOnStart && !viewModel.isInPipMode.value) {
			player?.play()
		}
		resumeOnStart = false
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.post(progressRunnable)
		updateWaveState()
	}

	override fun onResume() {
		super.onResume()
		if (!isInPictureInPictureMode) {
			recentlyInPip = false
			if (backgroundAudioOnly) {
				backgroundAudioOnly = false
				if (audioOnly) setAudioOnly(false)
				updatePipOverlay()
				updateLockUi()
				updateBufferingState(player?.playbackState == Player.STATE_BUFFERING)
				if (!viewModel.isLocked.value) showControls()
				updateWaveState()
				updateMediaSessionState()
			}
		}
	}

	override fun onStop() {
		super.onStop()
		isForeground = false
		updateWaveState()
		mainHandler.removeCallbacks(hideControlsRunnable)
		if (backgroundAudioOnly) {
			viewModel.onPlaybackProgress(force = true)
			updateMediaSessionState()
			return
		}
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.removeCallbacks(ambientRunnable)
		val leavingPip = viewModel.isInPipMode.value || isInPictureInPictureMode || recentlyInPip
		if (leavingPip) {
			player?.pause()
			viewModel.onPlaybackProgress(force = true)
			if (!isFinishing && !isChangingConfigurations && isScreenInteractive()) {
				finish()
			}
		} else {
			viewModel.onPlaybackProgress(force = true)
			resumeOnStart = player?.isPlaying == true
			player?.pause()
		}
	}

	override fun onDestroy() {
		if (pipReceiverRegistered) {
			runCatching { unregisterReceiver(pipActionReceiver) }
			pipReceiverRegistered = false
		}
		val wasActivePlayer = activeInstance?.get() === this
		if (wasActivePlayer) activeInstance = null
		mediaArtworkJob?.cancel()
		mediaArtworkJob = null
		mediaSession?.let { session ->
			runCatching { session.isActive = false }
			runCatching { session.release() }
		}
		mediaSession = null
		lastNotificationSignature = null
		if (wasActivePlayer) {
			runCatching {
				getSystemService(NotificationManager::class.java)?.cancel(PLAYBACK_NOTIFICATION_ID)
			}
		}
		super.onDestroy()
		mainHandler.removeCallbacks(progressRunnable)
		mainHandler.removeCallbacks(ambientRunnable)
		mainHandler.removeCallbacks(hideControlsRunnable)
		mainHandler.removeCallbacks(previewSeekRunnable)
		mainHandler.removeCallbacks(hideVerticalPillRunnable)
		mainHandler.removeCallbacks(hideSeekPreviewRunnable)
		mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
		mainHandler.removeCallbacks(holdSpeedRunnable)
		if (hasViewBinding()) {
			viewBinding.waveEdge.setActive(false)
			viewBinding.sideSheetCard.animate().cancel()
			viewBinding.sideSheetScrim.animate().cancel()
		}
		cornerAnimator?.cancel()
		viewModel.onPlaybackProgress(force = true)
		releasePreviewPlayer()
		player?.release()
		player = null
		viewModel.releasePlayer()
		bookmarkSheet = null
		inlineEpisodesController = null
		sideSheetController = null
	}

	private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

	companion object {
		private var activeInstance: WeakReference<PlayerActivity>? = null
		private const val ACTION_PIP_CONTROL = "org.draken.usanami.action.PIP_CONTROL"
		private const val EXTRA_PIP_ACTION = "pip_action"
		private const val PIP_ACTION_PLAY_PAUSE = 1
		private const val PIP_ACTION_AUDIO_ONLY = 2
		private const val PIP_ACTION_NEXT = 3
		private const val PIP_ACTION_CLOSE = 4
		private const val PIP_ACTION_PREVIOUS = 5
		private const val REQ_PIP_PLAY_PAUSE = 101
		private const val REQ_PIP_AUDIO_ONLY = 102
		private const val REQ_PIP_NEXT = 103
		private const val REQ_PIP_CLOSE = 104
		private const val REQ_MEDIA_PLAY_PAUSE = 201
		private const val REQ_MEDIA_AUDIO_ONLY = 202
		private const val REQ_MEDIA_NEXT = 203
		private const val REQ_MEDIA_CONTENT = 204
		private const val REQ_MEDIA_PREVIOUS = 205
		private const val MEDIA_SESSION_TAG = "UsanamiPlayer"
		private const val ACTION_MEDIA_AUDIO_ONLY = "org.draken.usanami.action.MEDIA_AUDIO_ONLY"
		private const val MEDIA_CHANNEL_ID = "usanami_playback"
		private const val PLAYBACK_NOTIFICATION_ID = 4757
		private const val PROGRESS_INTERVAL_MS = 500L
		private const val PREVIEW_SEEK_INTERVAL_MS = 120L
		private const val AMBIENT_SAMPLE_INTERVAL_MS = 200L
		private const val CONTROLS_HIDE_DELAY_MS = 3000L
		private const val SEEK_STEP_MS = 10_000L

		// Gesture state machine
		private const val GESTURE_NONE = 0
		private const val GESTURE_PENDING = 1
		private const val GESTURE_BRIGHTNESS = 2
		private const val GESTURE_VOLUME = 3
		private const val GESTURE_SEEK = 4
		private const val GESTURE_HOLD = 5
		private const val GESTURE_IGNORE = 6
		private const val GESTURE_FULLSCREEN = 7
		private const val GESTURE_DIRECTION_LOCK_DP = 14
		private const val FULLSCREEN_DRAG_THRESHOLD_FRACTION = 0.20f
		private const val FULLSCREEN_DRAG_MAX_PROGRESS = 1f
		private const val FULLSCREEN_DRAG_ZOOM_FACTOR = 0.30f
		private const val FULLSCREEN_DRAG_SHRINK_FACTOR = 0.16f
		private const val VERTICAL_SENSITIVITY = 1.15f
		private const val SEEK_GESTURE_REGION_FRACTION = 0.60f
		private const val SEEK_MIN_CHANGE_MS = 400L
		private const val CONTROLS_DIM_ALPHA = 0.35f

		// Hold for 2x / drag down to lock
		private const val HOLD_SPEED_DELAY_MS = 400L
		private const val HOLD_SPEED = 2.0f
		private const val HOLD_SPEED_LABEL = "2x"
		private const val HOLD_SPEED_LOCK_DRAG_DP = 56
		private const val HOLD_PILL_MAX_SLIDE_DP = 84
		private const val TAG_SPEED_SHEET = "speed_sheet"
		private const val TAG_QUALITY_SHEET = "quality_sheet"
		private const val TAG_SUBTITLE_SHEET = "subtitle_sheet"
		private const val TAG_SERVER_SHEET = "server_sheet"
		private const val TAG_SUBTITLE_STYLE_SHEET = "subtitle_style_sheet"
		private const val TAG_BOOKMARK_SHEET = "bookmark_sheet"
	}
}
