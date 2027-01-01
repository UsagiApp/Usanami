package org.draken.usanami.player.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.parser.external.tachiyomi.ExternalVideoHeaders
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.download.video.VideoCacheManager
import org.draken.usanami.download.video.VideoDownloadTask
import org.draken.usanami.download.video.VideoDownloadWorker
import org.draken.usanami.history.data.HistoryRepository
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.draken.usanami.player.skip.AniskipRepository
import org.draken.usanami.player.skip.SkipInterval
import org.draken.usanami.player.du.DuPlaybackManager
import org.draken.usanami.player.du.DuPlaybackSession
import org.draken.usanami.player.du.DuUrls
import org.draken.usanami.player.playlist.PlaylistItem
import tsuki.model.Episode
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.SubtitleTrack as TsukiSubtitleTrack
import tsuki.model.VideoServer
import tsuki.util.formatSimple
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val cacheManager: VideoCacheManager,
	private val videoScheduler: VideoDownloadWorker.Scheduler,
	private val repositoryFactory: MediaRepository.Factory,
	private val historyRepository: HistoryRepository,
	@ApplicationContext private val appContext: Context,
	private val duPlaybackManager: DuPlaybackManager,
	private val aniskipRepository: AniskipRepository,
) : ViewModel() {

	val onError = MutableEventFlow<String>()
	val onCaptchaRequired = MutableEventFlow<CloudFlareProtectedException>()

	private val _mediaItem = MutableStateFlow<MediaItem?>(null)
	val mediaItem: StateFlow<MediaItem?> = _mediaItem

	private val _title = MutableStateFlow("")
	val title: StateFlow<String> = _title

	private val _isLoading = MutableStateFlow(false)
	val isLoading: StateFlow<Boolean> = _isLoading

	// -- Series information (portrait content)
	private val _seriesTitle = MutableStateFlow("")
	val seriesTitle: StateFlow<String> = _seriesTitle

	private val _seriesDescription = MutableStateFlow("")
	val seriesDescription: StateFlow<String> = _seriesDescription

	// Normalized 0..1 series rating; 0 means unknown and hides the badge.
	private val _seriesRating = MutableStateFlow(0f)
	val seriesRating: StateFlow<Float> = _seriesRating.asStateFlow()

	// -- Playback speed
	private val _playbackSpeed = MutableStateFlow(1.0f)
	val playbackSpeed: StateFlow<Float> = _playbackSpeed

	// -- Resize mode
	private val _resizeMode = MutableStateFlow(RESIZE_FIT)
	val resizeMode: StateFlow<Int> = _resizeMode

	// -- Lock
	private val _isLocked = MutableStateFlow(false)
	val isLocked: StateFlow<Boolean> = _isLocked

	// -- Brightness
	private val _brightness = MutableStateFlow(0.5f)
	val brightness: StateFlow<Float> = _brightness

	// -- PiP
	private val _isInPipMode = MutableStateFlow(false)
	val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

	// -- AniSkip intervals for the current episode
	private val _skipIntervals = MutableStateFlow<List<SkipInterval>>(emptyList())
	val skipIntervals: StateFlow<List<SkipInterval>> = _skipIntervals.asStateFlow()
	private var skipRequestKey: String? = null
	private var skipJob: Job? = null

	// -- Episodes
	private val _episodes = MutableStateFlow<List<PlayerEpisode>>(emptyList())
	val episodes: StateFlow<List<PlayerEpisode>> = _episodes.asStateFlow()

	private val _currentIndex = MutableStateFlow(-1)
	val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

	private val _downloadedIds = MutableStateFlow<Set<Long>>(emptySet())
	val downloadedIds: StateFlow<Set<Long>> = _downloadedIds.asStateFlow()

	// Per-episode watch progress/watched markers for the player episode list.
	private val _episodeStates = MutableStateFlow<Map<Long, EpisodeWatchState>>(emptyMap())
	val episodeStates: StateFlow<Map<Long, EpisodeWatchState>> = _episodeStates.asStateFlow()

	// -- Quality
	private val _availableQualities = MutableStateFlow<List<QualityOption>>(emptyList())
	val availableQualities: StateFlow<List<QualityOption>> = _availableQualities.asStateFlow()

	private val _selectedQualityIndex = MutableStateFlow(-1)
	val selectedQualityIndex: StateFlow<Int> = _selectedQualityIndex.asStateFlow()

	// -- Video servers (parser mirrors)
	private val _availableServers = MutableStateFlow<List<VideoServer>>(emptyList())
	val availableServers: StateFlow<List<VideoServer>> = _availableServers.asStateFlow()

	private val _selectedServerIndex = MutableStateFlow(-1)
	val selectedServerIndex: StateFlow<Int> = _selectedServerIndex.asStateFlow()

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

	// -- Episode tracking (for downloads)
	private var _currentEpisodeId: Long = 0L
	private var _currentVideoUrl: String = ""
	private var _currentMediaId: Long = 0L
	private var _source: MediaSource? = null
	private var historyMedia: Media? = null
	private var lastHistorySaveAt: Long = 0L
	private var playJob: Job? = null
	private var playRequestId = 0L
	private var duSession: DuPlaybackSession? = null

	private fun closeDuSession() {
		duSession?.close()
		duSession = null
	}

	/** Drops the previous episode's media so the old frame/audio stops right away. */
	private fun stopCurrentMedia() {
		playerRef?.stop()
		playerRef?.clearMediaItems()
		_mediaItem.value = null
		resetSkipTimes()
	}

	// ───── AniSkip ─────

	val currentMediaId: Long get() = _currentMediaId

	/** Fetches skip intervals once the episode duration is known; keyed by episode + length. */
	fun requestSkipTimes(episodeLengthSec: Long) {
		if (episodeLengthSec <= 0L) return
		val episode = _episodes.value.getOrNull(_currentIndex.value) ?: return
		val key = "${episode.episodeId}:$episodeLengthSec"
		if (key == skipRequestKey) return
		skipRequestKey = key
		skipJob?.cancel()
		val mediaId = _currentMediaId
		val title = _seriesTitle.value
		val number = episode.number.toInt()
		skipJob = viewModelScope.launch {
			val result = aniskipRepository.getSkipTimes(mediaId, title, number, episodeLengthSec)
			if (skipRequestKey == key) {
				_skipIntervals.value = result
			}
		}
	}

	private fun resetSkipTimes() {
		skipJob?.cancel()
		skipJob = null
		skipRequestKey = null
		_skipIntervals.value = emptyList()
	}

	// -- Resume position persistence (per episode, in milliseconds)
	private var pendingSeekMs: Long = 0L
	private val positionPrefs: SharedPreferences by lazy {
		appContext.getSharedPreferences(POSITION_PREFS_NAME, Context.MODE_PRIVATE)
	}

	private val episodeStatePrefs: SharedPreferences by lazy {
		appContext.getSharedPreferences(EPISODE_STATE_PREFS_NAME, Context.MODE_PRIVATE)
	}

	// -- Subtitle style persistence
	private val stylePrefs: SharedPreferences by lazy {
		appContext.getSharedPreferences(STYLE_PREFS_NAME, Context.MODE_PRIVATE)
	}

	// -- Video server persistence (per source)
	private val serverPrefs: SharedPreferences by lazy {
		appContext.getSharedPreferences(SERVER_PREFS_NAME, Context.MODE_PRIVATE)
	}

	// -- Player bookmarks (per episode, JSON metadata + captured frame files)
	private val bookmarkPrefs: SharedPreferences by lazy {
		appContext.getSharedPreferences(BOOKMARK_PREFS_NAME, Context.MODE_PRIVATE)
	}
	private var subtitleUserSelected: Boolean = false
	@Volatile
	private var languageAliasCache: Map<String, String>? = null

	// -- Download state
	sealed class DownloadState {
		data object Idle : DownloadState()
		data object Downloading : DownloadState()
		data class Progress(val bytes: Long, val total: Long) : DownloadState()
		data object Complete : DownloadState()
		data class Error(val message: String) : DownloadState()
	}

	private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
	val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

	// Declared before the init block: the initial playlist load starts subtitle
	// sniffing on IO threads while the constructor is still running.
	private val subtitleHttpClient by lazy {
		OkHttpClient.Builder()
			.connectTimeout(SNIFF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
			.readTimeout(SNIFF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
			.callTimeout(SNIFF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
			.build()
	}

	// Detected MIME types keyed by subtitle URL, so switching episodes back and forth
	// does not repeat the content sniff.
	private val subtitleMimeLock = Any()
	private val subtitleMimeCache = HashMap<String, String>()

	// One-shot seek target when the player is opened from a video bookmark in details.
	private var bookmarkSeekMs: Long = 0L

	init {
		bookmarkSeekMs = savedStateHandle["seek_to_ms"] ?: 0L
		_subtitleStyle.value = loadSubtitleStyle()
		_downloadedIds.value = cacheManager.getDownloadedEpisodeIds()
		val videoUrl: String? = savedStateHandle["video_url"]
		val videoTitle: String? = savedStateHandle["video_title"]
		val episodeId: Long = savedStateHandle["episode_id"] ?: 0L
		val mediaId: Long = savedStateHandle["media_id"] ?: savedStateHandle["id"] ?: 0L
		_title.value = videoTitle ?: ""
		_currentEpisodeId = episodeId
		_currentMediaId = mediaId

		if (videoUrl != null) {
			_currentVideoUrl = videoUrl
			val uri = if (episodeId != 0L) cacheManager.getDownloadUri(episodeId, videoUrl) else null
			_episodes.value = listOf(
				PlayerEpisode(
					key = 1L,
					episodeId = episodeId,
					title = videoTitle.orEmpty(),
					number = 1f,
					branch = null,
					durationMs = 0L,
					directUrl = videoUrl,
				),
			)
			_currentIndex.value = 0
			_seriesRating.value = 0f
			loadEpisodeStates()
			_mediaItem.value = buildMediaItem(uri ?: Uri.parse(videoUrl), videoTitle.orEmpty(), "legacy")
			if (uri != null) {
				_downloadState.value = DownloadState.Complete
			} else {
				checkIfDownloading(episodeId)
			}
		} else {
			val media = savedStateHandle.get<ParcelableMedia>(AppRouter.KEY_MANGA)?.manga
			if (media != null) {
				_title.value = videoTitle ?: media.title
				_seriesTitle.value = media.title
				_seriesDescription.value = media.description.orEmpty()
				_seriesRating.value = normalizeRating(media.rating)
				_source = media.source
				_currentMediaId = media.id
				resolveEpisodeVideo(media, episodeId, savedStateHandle["branch"])
			}
		}
		observeDownloads()
	}

	private fun buildMediaItem(
		uri: Uri,
		title: String,
		key: String,
		subtitleConfigs: List<MediaItem.SubtitleConfiguration> = emptyList(),
	): MediaItem {
		val builder = MediaItem.Builder()
			.setUri(uri)
			.setMediaId(key)
			.setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
		if (subtitleConfigs.isNotEmpty()) {
			builder.setSubtitleConfigurations(subtitleConfigs)
		}
		return builder.build()
	}

	/**
	 * Builds ExoPlayer subtitle configurations for the track list. Subtitle URLs are
	 * often extensionless and served with a generic or wrong Content-Type, so the
	 * MIME type is detected from the first bytes of the response (falling back to
	 * the URL extension) before ExoPlayer picks a parser.
	 */
	private suspend fun resolveSubtitleConfigurations(
		subtitles: List<TsukiSubtitleTrack>,
	): List<MediaItem.SubtitleConfiguration> = coroutineScope {
		subtitles.mapNotNull { track ->
			val trackUrl = track.url.trim()
			if (trackUrl.isEmpty()) return@mapNotNull null
			async(Dispatchers.IO) {
				val cachedMime = synchronized(subtitleMimeLock) { subtitleMimeCache[trackUrl] }
				val mimeType = cachedMime
					?: sniffSubtitleMimeType(trackUrl)?.also { mime ->
						synchronized(subtitleMimeLock) { subtitleMimeCache[trackUrl] = mime }
					}
					?: subtitleMimeTypeFromUrl(trackUrl)
				track.toSubtitleConfiguration(trackUrl, mimeType)
			}
		}.awaitAll()
	}

	private fun TsukiSubtitleTrack.toSubtitleConfiguration(
		trackUrl: String,
		mimeType: String,
	): MediaItem.SubtitleConfiguration {
		val trackLang = lang.trim().takeIf { it.isNotEmpty() }
		val trackLabel = label?.trim()?.takeIf { it.isNotEmpty() } ?: trackLang
		return MediaItem.SubtitleConfiguration.Builder(Uri.parse(trackUrl))
			.setMimeType(mimeType)
			.setLanguage(trackLang)
			.setLabel(trackLabel)
			.setSelectionFlags(if (default) C.SELECTION_FLAG_DEFAULT else 0)
			.build()
	}

	/**
	 * Reads the first bytes of a subtitle file and identifies its format by content.
	 * Returns null when the response cannot be read or the format is unknown.
	 */
	private fun sniffSubtitleMimeType(url: String): String? = runCatching {
		val headers = _currentVideoUrl.takeIf { it.isNotBlank() }?.let { ExternalVideoHeaders.get(it) }
		val request = Request.Builder()
			.url(url)
			.header("Range", "bytes=0-${SNIFF_BYTES - 1}")
			.header("Accept-Encoding", "identity")
			.apply {
				headers?.forEach { (name, value) ->
					if (!name.equals("Range", ignoreCase = true) &&
						!name.equals("Accept-Encoding", ignoreCase = true)
					) {
						header(name, value)
					}
				}
			}
			.build()
		subtitleHttpClient.newCall(request).execute().use { response ->
			if (!response.isSuccessful) return@use null
			val body = response.body
			val length = body.contentLength().let { if (it > 0L) minOf(it, SNIFF_BYTES.toLong()) else SNIFF_BYTES.toLong() }
			if (length <= 0L) return@use null
			val buffer = Buffer()
			body.source().read(buffer, length)
			detectSubtitleMimeType(buffer.readByteArray())
		}
	}.getOrNull()

	private fun detectSubtitleMimeType(bytes: ByteArray): String? {
		if (bytes.isEmpty()) return null
		val text = when {
			bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
				String(bytes, Charsets.UTF_16LE)
			bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
				String(bytes, Charsets.UTF_16BE)
			else -> String(bytes, Charsets.UTF_8)
		}.removePrefix("\uFEFF").trimStart()
		if (text.isEmpty()) return null
		val head = text.take(1024)
		return when {
			head.startsWith("WEBVTT", ignoreCase = true) -> MimeTypes.TEXT_VTT
			head.contains("[Script Info]", ignoreCase = true) ||
				head.contains("[V4+ Styles]", ignoreCase = true) ||
				head.contains("[V4 Styles]", ignoreCase = true) ||
				head.startsWith("Dialogue:", ignoreCase = true) -> MimeTypes.TEXT_SSA
			head.startsWith("<?xml", ignoreCase = true) ||
				head.startsWith("<tt", ignoreCase = true) ||
				Regex("<tt[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(head.take(256)) ->
				MimeTypes.APPLICATION_TTML
			head.contains("-->") -> MimeTypes.APPLICATION_SUBRIP
			else -> null
		}
	}

	private fun subtitleMimeTypeFromUrl(url: String): String {
		val path = runCatching { Uri.parse(url).path }.getOrNull().orEmpty().lowercase()
		return when (path.substringAfterLast('.', "")) {
			"vtt" -> MimeTypes.TEXT_VTT
			"srt" -> MimeTypes.APPLICATION_SUBRIP
			"ass", "ssa" -> MimeTypes.TEXT_SSA
			"ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
			else -> MimeTypes.TEXT_VTT
		}
	}

	private fun resolveEpisodeVideo(media: Media, episodeId: Long, branch: String?) {
		viewModelScope.launch {
			_isLoading.value = true
			try {
				val repo = repositoryFactory.create(media.source)
				val detailed = repo.getDetails(media)
				val allEpisodes = detailed.episodes.orEmpty()
				val episodes = allEpisodes.filter { it.branch == branch }.ifEmpty { allEpisodes }
				if (episodes.isEmpty()) {
					onError.call(ERROR_NO_EPISODE)
					return@launch
				}
				_seriesTitle.value = detailed.title.ifBlank { media.title }
				_seriesDescription.value = detailed.description.orEmpty().ifBlank { media.description.orEmpty() }
				_seriesRating.value = normalizeRating(detailed.rating).takeIf { it > 0f }
					?: normalizeRating(media.rating)
				historyMedia = detailed.takeIf { !it.episodes.isNullOrEmpty() }
				val seriesArtwork = detailed.largeCoverUrl?.takeIf { it.isNotBlank() }
					?: detailed.coverUrl?.takeIf { it.isNotBlank() }
					?: media.largeCoverUrl?.takeIf { it.isNotBlank() }
					?: media.coverUrl?.takeIf { it.isNotBlank() }
				_episodes.value = episodes.mapIndexed { index, ep ->
					ep.toPlayerEpisode(fallbackNumber = index + 1, artworkUrl = seriesArtwork)
				}
				loadEpisodeStates()
				val startIndex = _episodes.value.indexOfFirst { it.episodeId == episodeId }
					.takeIf { it >= 0 } ?: 0
				playIndex(startIndex)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Throwable) {
				onError.call(e.message?.takeIf { it.isNotBlank() } ?: ERROR_NO_VIDEO)
			} finally {
				if (playJob?.isActive != true) _isLoading.value = false
			}
		}
	}

	private fun normalizeRating(raw: Float): Float = when {
		raw > 1f && raw <= 10f -> raw / 10f
		raw > 10f -> 0f
		raw > 0f -> raw
		else -> 0f
	}.coerceIn(0f, 1f)

	private fun Episode.toPlayerEpisode(fallbackNumber: Int, artworkUrl: String?): PlayerEpisode = PlayerEpisode(
		key = id,
		episodeId = id,
		title = title.orEmpty(),
		number = if (number > 0f) number else fallbackNumber.toFloat(),
		branch = branch,
		durationMs = (duration ?: 0).toLong() * 1000L,
		directUrl = null,
		tsukiEpisode = this,
		artworkUrl = artworkUrl,
	)

	fun createPlayer(context: Context): Player {
		val headers = _currentVideoUrl
			.takeIf { it.isNotBlank() && !DuUrls.isDuEmbedUrl(it) }
			?.let { ExternalVideoHeaders.get(it) }
		val cacheFactory = cacheManager.createCacheDataSourceFactory(headers)
		val mediaSourceFactory = DefaultMediaSourceFactory(cacheFactory)
		val player = ExoPlayer.Builder(context)
			.setMediaSourceFactory(mediaSourceFactory)
			.build()
			.apply {
				repeatMode = Player.REPEAT_MODE_OFF
				playWhenReady = true
			}
		playerRef = player
		return player
	}

	/** Muted, paused player that only decodes frames for the seek preview bubble. */
	fun createPreviewPlayer(context: Context): Player {
		val headers = _currentVideoUrl
			.takeIf { it.isNotBlank() && !DuUrls.isDuEmbedUrl(it) }
			?.let { ExternalVideoHeaders.get(it) }
		val cacheFactory = cacheManager.createCacheDataSourceFactory(headers)
		val mediaSourceFactory = DefaultMediaSourceFactory(cacheFactory)
		return ExoPlayer.Builder(context)
			.setMediaSourceFactory(mediaSourceFactory)
			.build()
			.apply {
				repeatMode = Player.REPEAT_MODE_OFF
				playWhenReady = false
				volume = 0f
			}
	}

	/**
	 * Download the currently playing episode for offline playback.
	 * Returns false when the episode has no downloadable source.
	 */
	fun downloadCurrentEpisode(): Boolean {
		val url = _currentVideoUrl
		val episodeId = _currentEpisodeId
		if (url.isBlank() || episodeId == 0L) return false
		if (DuUrls.isDuEmbedUrl(url)) return false
		if (_downloadState.value is DownloadState.Downloading || _downloadState.value is DownloadState.Progress) {
			return true
		}
		if (cacheManager.isDownloaded(episodeId, url)) {
			_downloadState.value = DownloadState.Complete
			refreshDownloadedIds()
			return true
		}
		_downloadState.value = DownloadState.Downloading
		viewModelScope.launch {
			val task = VideoDownloadTask(
				mediaId = _currentMediaId,
				episodeId = episodeId,
				episodeTitle = _title.value,
				videoUrl = url,
				sourceId = 0L,
			)
			videoScheduler.schedule(task)
		}
		return true
	}

	/**
	 * Delete the downloaded episode from local storage.
	 */
	fun deleteDownloadedEpisode() {
		val episodeId = _currentEpisodeId
		val url = _currentVideoUrl
		if (episodeId != 0L && url.isNotBlank()) {
			cacheManager.deleteDownload(episodeId, url)
		}
		_downloadState.value = DownloadState.Idle
		refreshDownloadedIds()
	}

	private fun refreshDownloadedIds() {
		_downloadedIds.value = cacheManager.getDownloadedEpisodeIds()
	}

	/**
	 * Track download work for the current episode and refresh downloaded ids.
	 */
	private fun observeDownloads() {
		viewModelScope.launch {
			videoScheduler.observeWorks().collect { works ->
				refreshDownloadedIds()
				val episodeId = _currentEpisodeId
				if (episodeId == 0L) return@collect
				var active = false
				var matched = false
				for (info in works) {
					val task = videoScheduler.getTask(info.id) ?: continue
					if (task.episodeId != episodeId) continue
					matched = true
					if (!info.state.isFinished) {
						active = true
						if (_downloadState.value !is DownloadState.Complete) {
							val bytes = info.progress.getLong("bytes_dl", 0L)
							val total = info.progress.getLong("bytes_total", 0L)
							_downloadState.value = if (total > 0L) {
								DownloadState.Progress(bytes, total)
							} else {
								DownloadState.Downloading
							}
						}
					}
				}
				if (active) return@collect
				val state = _downloadState.value
				if (state is DownloadState.Downloading || state is DownloadState.Progress) {
					val url = _currentVideoUrl
					val done = url.isNotBlank() && cacheManager.isDownloaded(episodeId, url)
					_downloadState.value = when {
						done -> DownloadState.Complete
						matched -> DownloadState.Idle
						else -> state
					}
				}
			}
		}
	}

	/**
	 * Check if the current episode is already in the download queue.
	 */
	private fun checkIfDownloading(episodeId: Long) {
		if (episodeId == 0L) return
		viewModelScope.launch {
			if (videoScheduler.isDownloading(episodeId)) {
				_downloadState.value = DownloadState.Downloading
			}
		}
	}

	/**
	 * Set episode metadata for download tracking.
	 */
	fun setEpisodeInfo(episodeId: Long, mediaId: Long, videoUrl: String) {
		_currentEpisodeId = episodeId
		_currentMediaId = mediaId
		_currentVideoUrl = videoUrl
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
			else -> RESIZE_FIT
		}
		_resizeMode.value = next
		return next
	}

	fun setResizeMode(mode: Int) {
		_resizeMode.value = mode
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
			.build()
	}

	// ───── Episodes ─────

	fun setPlaylist(items: List<PlaylistItem>, startIndex: Int = 0) {
		_episodes.value = items.mapIndexed { i, item ->
			PlayerEpisode(
				key = -(i + 1).toLong(),
				episodeId = item.episodeNumber.toLong().takeIf { it > 0L } ?: 0L,
				title = item.title,
				number = (i + 1).toFloat(),
				branch = null,
				durationMs = item.duration,
				directUrl = item.url,
				tsukiEpisode = null,
				artworkUrl = item.artworkUrl,
			)
		}
		loadEpisodeStates()
		if (_episodes.value.isNotEmpty()) {
			playIndex(startIndex.coerceIn(0, _episodes.value.lastIndex))
		}
	}

	fun playIndex(index: Int, restart: Boolean = false) {
		val list = _episodes.value
		if (index !in list.indices) return
		val item = list[index]
		// Remember where the previous episode was left before switching away.
		persistPosition()
		saveCurrentEpisodeState()
		stopCurrentMedia()
		val requestId = ++playRequestId
		playJob?.cancel()
		_isLoading.value = false
		_currentIndex.value = index
		_title.value = item.title
		_currentEpisodeId = item.episodeId
		_currentVideoUrl = ""
		_downloadState.value = DownloadState.Idle
		closeDuSession()
		_availableServers.value = emptyList()
		_selectedServerIndex.value = -1
		_subtitleTracks.value = emptyList()
		_selectedSubtitleIndex.value = -1
		subtitleUserSelected = false
		if (restart) {
			clearEpisodeState(item.episodeId)
			pendingSeekMs = 0L
			bookmarkSeekMs = 0L
		} else {
			pendingSeekMs = bookmarkSeekMs.takeIf { it > 0L } ?: savedPositionFor(item.episodeId)
			bookmarkSeekMs = 0L
		}
		lastHistorySaveAt = 0L
		writeHistory(0f)

		val direct = item.directUrl
		if (direct != null) {
			_currentVideoUrl = direct
			if (DuUrls.isDuEmbedUrl(direct)) {
				val source = _source
				if (source == null) {
					onError.call(ERROR_NO_VIDEO)
					return
				}
				setEpisodeInfo(item.episodeId, _currentMediaId, direct)
				_isLoading.value = true
				launchDuPlayback(index, item, direct, source, emptyList())
				return
			}
			val uri = if (item.episodeId != 0L) cacheManager.getDownloadUri(item.episodeId, direct) else null
			_mediaItem.value = buildMediaItem(uri ?: Uri.parse(direct), item.title, item.key.toString())
			if (uri != null) {
				_downloadState.value = DownloadState.Complete
			} else {
				checkIfDownloading(item.episodeId)
			}
			return
		}

		val episode = item.tsukiEpisode ?: return
		val source = _source ?: return
		_isLoading.value = true
		playJob = viewModelScope.launch {
			try {
				val repo = repositoryFactory.create(source)
				val servers = try {
					repo.getVideoServers(episode)
				} catch (e: CancellationException) {
					throw e
				} catch (e: CloudFlareProtectedException) {
					throw e
				} catch (_: Throwable) {
					emptyList()
				}
				if (_currentIndex.value != index) return@launch
				val serverId: String? = if (servers.isEmpty()) {
					_availableServers.value = emptyList()
					_selectedServerIndex.value = -1
					null
				} else {
					val savedId = serverPrefs.getString(serverPrefKey(source), null)
					val selected = servers.indexOfFirst { it.id == savedId }
						.takeIf { it >= 0 }
						?: servers.indexOfFirst { it.default }.takeIf { it >= 0 }
						?: 0
					_availableServers.value = servers
					_selectedServerIndex.value = selected
					servers[selected].id
				}
				val pages = if (serverId != null) {
					repo.getPages(episode, serverId)
				} else {
					repo.getPages(episode)
				}
				val page = pages.firstOrNull { it.preview.isNullOrBlank() } ?: pages.firstOrNull()
				if (page == null) {
					onError.call(ERROR_NO_VIDEO)
					return@launch
				}
				val url = repo.getPageUrl(page)
				if (_currentIndex.value != index) return@launch
				_currentVideoUrl = url
				setEpisodeInfo(episode.id, _currentMediaId, url)
				val subtitles = try {
					repo.getSubtitles(page)
				} catch (e: CancellationException) {
					throw e
				} catch (_: Throwable) {
					page.subtitles
				}
				val subtitleConfigs = resolveSubtitleConfigurations(subtitles)
				if (_currentIndex.value != index) return@launch
				if (DuUrls.isDuEmbedUrl(url)) {
					val session = duPlaybackManager.open(url, source)
					if (_currentIndex.value != index || !isActive) {
						session.close()
						return@launch
					}
					closeDuSession()
					duSession = session
					_mediaItem.value = buildMediaItem(
						Uri.parse(session.playlistUrl),
						item.title,
						item.key.toString(),
						subtitleConfigs,
					)
					if (episode.id != 0L) checkIfDownloading(episode.id)
					return@launch
				}
				val uri = if (episode.id != 0L) cacheManager.getDownloadUri(episode.id, url) else null
				_mediaItem.value = buildMediaItem(
					uri ?: Uri.parse(url),
					item.title,
					item.key.toString(),
					subtitleConfigs,
				)
				if (uri != null) {
					_downloadState.value = DownloadState.Complete
				} else {
					checkIfDownloading(episode.id)
				}
			} catch (e: CancellationException) {
				throw e
			} catch (e: CloudFlareProtectedException) {
				Log.w("PlayerVM", "captcha required for ${item.title} url=${e.url} source=${e.source}", e)
				onCaptchaRequired.call(e)
			} catch (e: Throwable) {
				Log.w("PlayerVM", "playIndex failed for ${item.title}", e)
				onError.call(formatErrorDetail(e, ERROR_NO_VIDEO))
			} finally {
				if (requestId == playRequestId) _isLoading.value = false
			}
		}
	}

	private fun launchDuPlayback(
		index: Int,
		item: PlayerEpisode,
		embedUrl: String,
		source: MediaSource,
		subtitleConfigs: List<MediaItem.SubtitleConfiguration>,
	) {
		val requestId = ++playRequestId
		playJob = viewModelScope.launch {
			_isLoading.value = true
			try {
				val session = duPlaybackManager.open(embedUrl, source)
				if (_currentIndex.value != index || !isActive) {
					session.close()
					return@launch
				}
				closeDuSession()
				duSession = session
				_mediaItem.value = buildMediaItem(
					Uri.parse(session.playlistUrl),
					item.title,
					item.key.toString(),
					subtitleConfigs,
				)
				if (item.episodeId != 0L) checkIfDownloading(item.episodeId)
			} catch (e: CancellationException) {
				throw e
			} catch (e: CloudFlareProtectedException) {
				Log.w("PlayerVM", "captcha required for ${item.title} url=${e.url} source=${e.source}", e)
				onCaptchaRequired.call(e)
			} catch (e: Throwable) {
				Log.w("PlayerVM", "DU playback failed for ${item.title}", e)
				onError.call(formatErrorDetail(e, ERROR_NO_VIDEO))
			} finally {
				if (requestId == playRequestId) _isLoading.value = false
			}
		}
	}

	/** Reloads the current episode after a failure or captcha, keeping the saved server. */
	fun retryCurrent(): Boolean {
		val index = _currentIndex.value
		if (index !in _episodes.value.indices) return false
		playIndex(index)
		return true
	}

	/**
	 * Persist watch progress for the current episode. Called periodically by the UI
	 * and forcefully when playback stops. Throttled unless [force] is true.
	 */
	fun onPlaybackProgress(force: Boolean = false) {
		if (_isLoading.value && !force) return
		val now = SystemClock.elapsedRealtime()
		if (!force && now - lastHistorySaveAt < HISTORY_SAVE_INTERVAL_MS) return
		lastHistorySaveAt = now
		val p = playerRef
		val duration = p?.duration ?: 0L
		val fraction = if (p != null && duration > 0L && duration != C.TIME_UNSET) {
			(effectivePosition(p).toFloat() / duration).coerceIn(0f, 1f)
		} else {
			0f
		}
		writeHistory(fraction)
		persistPosition()
		if (force) saveCurrentEpisodeState()
	}

	private fun episodeStateKey(episodeId: Long): String = "${_currentMediaId}_$episodeId"

	private fun loadEpisodeStates() {
		val map = HashMap<Long, EpisodeWatchState>()
		val prefs = episodeStatePrefs
		for (episode in _episodes.value) {
			val id = episode.episodeId
			if (id == 0L) continue
			val key = episodeStateKey(id)
			val watched = prefs.getBoolean("watched_$key", false)
			val progress = prefs.getFloat("progress_$key", 0f).coerceIn(0f, 1f)
			if (watched || progress > 0f) {
				map[id] = EpisodeWatchState(if (watched) 1f else progress, watched)
			}
		}
		_episodeStates.value = map
	}

	private fun recordEpisodeState(episodeId: Long, progress: Float, watched: Boolean) {
		if (episodeId == 0L) return
		val key = episodeStateKey(episodeId)
		val existing = _episodeStates.value[episodeId]
		val finalWatched = watched || existing?.watched == true
		val clamped = progress.coerceIn(0f, 1f)
		if (!finalWatched && clamped <= 0f) return
		val state = EpisodeWatchState(if (finalWatched) 1f else clamped, finalWatched)
		val editor = episodeStatePrefs.edit()
		if (finalWatched) {
			editor.putBoolean("watched_$key", true).putFloat("progress_$key", 1f)
		} else {
			editor.putFloat("progress_$key", clamped)
		}
		editor.apply()
		if (existing != state) {
			_episodeStates.value = _episodeStates.value.toMutableMap().apply { put(episodeId, state) }
		}
	}

	private fun clearEpisodeState(episodeId: Long) {
		if (episodeId == 0L) return
		val key = episodeStateKey(episodeId)
		episodeStatePrefs.edit()
			.remove("watched_$key")
			.remove("progress_$key")
			.apply()
		positionPrefs.edit().remove(positionKey(episodeId)).apply()
		if (_episodeStates.value.containsKey(episodeId)) {
			_episodeStates.value = _episodeStates.value.toMutableMap().apply { remove(episodeId) }
		}
	}

	/**
	 * Playback position to report for [p]. A finished player reports the end of the
	 * media even when the underlying stream hands back 0.
	 */
	private fun effectivePosition(p: Player): Long {
		val duration = p.duration
		if (p.playbackState == Player.STATE_ENDED && duration > 0L && duration != C.TIME_UNSET) {
			return duration
		}
		return p.currentPosition.coerceAtLeast(0L)
	}

	private fun saveCurrentEpisodeState() {
		val episodeId = _currentEpisodeId
		if (episodeId == 0L) return
		val p = playerRef ?: return
		val duration = p.duration
		if (duration <= 0L || duration == C.TIME_UNSET) return
		val position = effectivePosition(p)
		val fraction = (position.toFloat() / duration).coerceIn(0f, 1f)
		recordEpisodeState(episodeId, fraction, position >= duration - POSITION_END_MARGIN_MS)
	}

	/**
	 * Save the current playback position (ms) for the active episode, unless it is
	 * at the very start or effectively at the end.
	 */
	private fun persistPosition() {
		val p = playerRef ?: return
		val episodeId = _currentEpisodeId
		if (episodeId == 0L) return
		val position = effectivePosition(p)
		if (position <= 0L) return
		val duration = p.duration
		if (duration > 0L && duration != C.TIME_UNSET) {
			if (position >= duration - POSITION_END_MARGIN_MS) {
				positionPrefs.edit().remove(positionKey(episodeId)).apply()
				return
			}
		}
		positionPrefs.edit().putLong(positionKey(episodeId), position).apply()
	}

	private fun positionKey(episodeId: Long): String = "${_currentMediaId}_$episodeId"

	private fun savedPositionFor(episodeId: Long): Long {
		if (episodeId == 0L) return 0L
		return positionPrefs.getLong(positionKey(episodeId), 0L).coerceAtLeast(0L)
	}

	/**
	 * Returns the saved position (ms) for the episode that is about to be prepared,
	 * and clears it so it is only applied once.
	 */
	fun consumePendingSeek(): Long {
		val value = pendingSeekMs
		pendingSeekMs = 0L
		return value
	}

	/**
	 * Called when the current episode reaches the end: drop the resume position
	 * and record full progress for the episode in history.
	 */
	fun onEpisodeEnded() {
		if (_currentEpisodeId != 0L) {
			positionPrefs.edit().remove(positionKey(_currentEpisodeId)).apply()
		}
		recordEpisodeState(_currentEpisodeId, 1f, true)
		pendingSeekMs = 0L
		lastHistorySaveAt = 0L
		writeHistory(1f)
	}

	private fun writeHistory(episodeFraction: Float) {
		val media = historyMedia ?: return
		if (media.episodes.isNullOrEmpty()) return
		val list = _episodes.value
		val index = _currentIndex.value
		if (index !in list.indices) return
		val episodeId = list[index].episodeId
		if (episodeId == 0L) return
		val count = list.size.coerceAtLeast(1)
		val percent = ((index + episodeFraction.coerceIn(0f, 1f)) / count).coerceIn(0f, 1f)
		viewModelScope.launch(Dispatchers.IO) {
			try {
				historyRepository.addOrUpdate(
					manga = media,
					episodeId = episodeId,
					page = 0,
					scroll = 0f,
					percent = percent,
					force = true,
				)
			} catch (e: CancellationException) {
				throw e
			} catch (_: Throwable) {
			}
		}
	}

	fun hasNext(): Boolean = (_currentIndex.value + 1) in _episodes.value.indices
	fun hasPrevious(): Boolean = _currentIndex.value - 1 >= 0

	fun playNext(): Boolean {
		if (!hasNext()) return false
		playIndex(_currentIndex.value + 1)
		return true
	}

	fun playPrevious(): Boolean {
		if (!hasPrevious()) return false
		playIndex(_currentIndex.value - 1)
		return true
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

	fun resetQualitySelection() {
		_selectedQualityIndex.value = -1
	}

	// ───── Video servers ─────

	fun selectServer(index: Int) {
		val servers = _availableServers.value
		if (index !in servers.indices || index == _selectedServerIndex.value) return
		_source?.let { source ->
			serverPrefs.edit().putString(serverPrefKey(source), servers[index].id).apply()
		}
		playIndex(_currentIndex.value)
	}

	private fun serverPrefKey(source: MediaSource): String = source.name

	// ───── Subtitles ─────

	fun setSubtitleTracks(tracks: List<SubtitleTrack>) {
		_subtitleTracks.value = tracks
	}

	/** True when the user explicitly tapped a subtitle option (including "Off"). */
	fun wasSubtitleChosenByUser(): Boolean = subtitleUserSelected && _selectedSubtitleIndex.value < 0

	fun selectSubtitleTrack(index: Int, byUser: Boolean = false) {
		_selectedSubtitleIndex.value = index
		if (byUser) subtitleUserSelected = true
	}

	/**
	 * Picks the first subtitle track matching one of the app's language tags.
	 * Track languages may be BCP-47 tags or native display names (e.g. "Русский"),
	 * so both forms are resolved to a language code before comparing.
	 * Returns the selected index, or -1 when nothing matches.
	 */
	fun selectSubtitleForLanguage(languageTags: List<String>): Int {
		val tracks = _subtitleTracks.value
		if (tracks.isEmpty() || languageTags.isEmpty()) return -1
		val aliases = languageAliases()
		for (raw in languageTags) {
			val code = Locale.forLanguageTag(raw.trim()).language.lowercase(Locale.ROOT)
			if (code.isEmpty() || code == "und") continue
			val index = tracks.indexOfFirst { track ->
				val tag = track.language?.trim()?.lowercase(Locale.ROOT).orEmpty()
				tag == code || tag.startsWith("$code-") || tag.startsWith("${code}_") ||
					languageCodeFor(track.language, aliases) == code ||
					languageCodeFor(track.label, aliases) == code
			}
			if (index >= 0) {
				_selectedSubtitleIndex.value = index
				return index
			}
		}
		_selectedSubtitleIndex.value = -1
		return -1
	}

	private fun languageCodeFor(text: String?, aliases: Map<String, String>): String? {
		if (text.isNullOrBlank()) return null
		val key = normalizeLanguageKey(text)
		if (key.isEmpty()) return null
		aliases[key]?.let { return it }
		// Try the text as a BCP-47 tag (e.g. "en-US", "pt-BR").
		val tag = runCatching { Locale.forLanguageTag(text.trim()).language }.getOrNull()
		if (!tag.isNullOrBlank() && tag != "und") return tag.lowercase(Locale.ROOT)
		return null
	}

	/** Normalizes display names: drops parenthetical regions, diacritics and separators. */
	private fun normalizeLanguageKey(text: String): String {
		val noParens = text.replace(Regex("\\([^)]*\\)"), " ")
		val decomposed = Normalizer.normalize(noParens, Normalizer.Form.NFD)
		return decomposed
			.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
			.lowercase(Locale.ROOT)
			.replace(Regex("[^a-z0-9\\p{L}]+"), " ")
			.trim()
	}

	private fun languageAliases(): Map<String, String> {
		languageAliasCache?.let { return it }
		val map = HashMap<String, String>(256)
		// Explicit endonyms / English names for languages commonly offered by anime extensions.
		val explicit = mapOf(
			"vietnamese" to "vi", "tieng viet" to "vi", "viet" to "vi",
			"english" to "en",
			"russian" to "ru", "русский" to "ru",
			"spanish" to "es", "espanol" to "es", "español" to "es",
			"portuguese" to "pt", "portugues" to "pt", "português" to "pt",
			"polish" to "pl", "polski" to "pl",
			"italian" to "it", "italiano" to "it",
			"french" to "fr", "francais" to "fr",
			"german" to "de", "deutsch" to "de",
			"arabic" to "ar", "العربية" to "ar",
			"japanese" to "ja", "日本語" to "ja",
			"korean" to "ko", "한국어" to "ko",
			"chinese" to "zh", "中文" to "zh", "简体中文" to "zh", "繁體中文" to "zh",
			"thai" to "th", "ไทย" to "th",
			"indonesian" to "id", "bahasa indonesia" to "id",
			"malay" to "ms", "bahasa melayu" to "ms",
			"hindi" to "hi", "हिन्दी" to "hi",
			"turkish" to "tr", "türkçe" to "tr",
			"ukrainian" to "uk", "українська" to "uk",
			"dutch" to "nl", "nederlands" to "nl",
			"swedish" to "sv", "svenska" to "sv",
			"czech" to "cs", "čeština" to "cs",
			"hungarian" to "hu", "magyar" to "hu",
			"romanian" to "ro", "română" to "ro",
			"greek" to "el", "ελληνικά" to "el",
			"hebrew" to "he", "עברית" to "he",
			"persian" to "fa", "farsi" to "fa", "فارسی" to "fa",
			"bengali" to "bn", "বাংলা" to "bn",
			"filipino" to "fil", "tagalog" to "fil",
		)
		map.putAll(explicit)
		// Fall back to platform display names (English + endonym) for every ISO language.
		for (code in Locale.getISOLanguages()) {
			val locale = Locale(code)
			val englishKey = normalizeLanguageKey(locale.getDisplayLanguage(Locale.ENGLISH))
			val nativeKey = normalizeLanguageKey(locale.getDisplayLanguage(locale))
			if (englishKey.isNotEmpty() && englishKey !in map) map[englishKey] = code
			if (nativeKey.isNotEmpty() && nativeKey !in map) map[nativeKey] = code
		}
		languageAliasCache = map
		return map
	}

	fun updateSubtitleStyle(style: SubtitleStyle) {
		val normalized = style.copy(
			fontSizeFraction = style.fontSizeFraction.coerceIn(0.5f, 2.0f),
			backgroundOpacity = style.backgroundOpacity.coerceIn(0f, 1f),
			bottomPaddingFraction = style.bottomPaddingFraction.coerceIn(0f, 0.5f),
		)
		_subtitleStyle.value = normalized
		stylePrefs.edit()
			.putFloat(KEY_STYLE_FONT_SIZE, normalized.fontSizeFraction)
			.putInt(KEY_STYLE_TEXT_COLOR, normalized.textColor)
			.putInt(KEY_STYLE_BG_COLOR, normalized.backgroundColor)
			.putFloat(KEY_STYLE_BG_OPACITY, normalized.backgroundOpacity)
			.putString(KEY_STYLE_EDGE_STYLE, normalized.edgeStyle)
			.putInt(KEY_STYLE_EDGE_COLOR, normalized.edgeColor)
			.putBoolean(KEY_STYLE_BOLD, normalized.bold)
			.putBoolean(KEY_STYLE_ITALIC, normalized.italic)
			.putString(KEY_STYLE_FONT_FAMILY, normalized.fontFamily)
			.putFloat(KEY_STYLE_BOTTOM_PADDING, normalized.bottomPaddingFraction)
			.putBoolean(KEY_STYLE_ENABLED, normalized.isEnabled)
			.apply()
	}

	private fun loadSubtitleStyle(): SubtitleStyle {
		val defaults = SubtitleStyle()
		return SubtitleStyle(
			fontSizeFraction = stylePrefs.getFloat(KEY_STYLE_FONT_SIZE, defaults.fontSizeFraction)
				.coerceIn(0.5f, 2.0f),
			textColor = stylePrefs.getInt(KEY_STYLE_TEXT_COLOR, defaults.textColor),
			backgroundColor = stylePrefs.getInt(KEY_STYLE_BG_COLOR, defaults.backgroundColor),
			backgroundOpacity = stylePrefs.getFloat(KEY_STYLE_BG_OPACITY, defaults.backgroundOpacity)
				.coerceIn(0f, 1f),
			edgeStyle = stylePrefs.getString(KEY_STYLE_EDGE_STYLE, defaults.edgeStyle)
				?.takeIf { it in SubtitleStyle.EDGE_STYLES } ?: defaults.edgeStyle,
			edgeColor = stylePrefs.getInt(KEY_STYLE_EDGE_COLOR, defaults.edgeColor),
			bold = stylePrefs.getBoolean(KEY_STYLE_BOLD, defaults.bold),
			italic = stylePrefs.getBoolean(KEY_STYLE_ITALIC, defaults.italic),
			fontFamily = stylePrefs.getString(KEY_STYLE_FONT_FAMILY, defaults.fontFamily)
				?.takeIf { it in SubtitleStyle.FONT_FAMILIES } ?: defaults.fontFamily,
			bottomPaddingFraction = stylePrefs.getFloat(KEY_STYLE_BOTTOM_PADDING, defaults.bottomPaddingFraction)
				.coerceIn(0f, 0.5f),
			isEnabled = stylePrefs.getBoolean(KEY_STYLE_ENABLED, defaults.isEnabled),
		)
	}

	fun resetSubtitleStyle() {
		updateSubtitleStyle(SubtitleStyle())
	}

	// ───── Player bookmarks ─────

	/** Directory holding captured bookmark frames (JPEG files). */
	val bookmarkDirectory: File
		get() = File(appContext.filesDir, BOOKMARK_DIR_NAME).apply { mkdirs() }

	private fun bookmarkStorageKey(): String {
		val list = _episodes.value
		val item = list.getOrNull(_currentIndex.value)
		val episodePart = when {
			_currentEpisodeId != 0L -> _currentEpisodeId.toString()
			item != null && item.episodeId != 0L -> item.episodeId.toString()
			item != null -> "key_${item.key}"
			else -> "default"
		}
		val mediaPart = _currentMediaId.takeIf { it != 0L }?.toString() ?: "local"
		return "${mediaPart}_$episodePart"
	}

	fun loadBookmarks(): List<PlayerBookmark> =
		PlayerBookmarkStore.load(bookmarkPrefs, bookmarkStorageKey())

	private fun writeBookmarks(bookmarks: List<PlayerBookmark>) {
		PlayerBookmarkStore.save(bookmarkPrefs, bookmarkStorageKey(), bookmarks)
	}

	fun addBookmark(title: String, positionMs: Long, imagePath: String?): PlayerBookmark {
		val now = System.currentTimeMillis()
		val bookmark = PlayerBookmark(
			id = now,
			title = title.trim().ifEmpty { appContext.getString(org.draken.usanami.R.string.player_bookmark_default_title) },
			positionMs = positionMs.coerceAtLeast(0L),
			imagePath = imagePath,
			createdAt = now,
		)
		writeBookmarks(loadBookmarks() + bookmark)
		return bookmark
	}

	fun deleteBookmark(id: Long) {
		val bookmarks = loadBookmarks()
		bookmarks.firstOrNull { it.id == id }?.imagePath?.let { path ->
			runCatching { File(path).delete() }
		}
		writeBookmarks(bookmarks.filterNot { it.id == id })
	}

	// ───── Player lifecycle ─────

	fun releasePlayer() {
		playerRef = null
		closeDuSession()
	}

	override fun onCleared() {
		super.onCleared()
		persistPosition()
		saveCurrentEpisodeState()
		playerRef = null
		playJob?.cancel()
		closeDuSession()
	}

	companion object {
		private const val ERROR_NO_EPISODE = "Không tìm thấy tập phim"
		private const val ERROR_NO_VIDEO = "Không tìm thấy nguồn video"
		private const val HISTORY_SAVE_INTERVAL_MS = 5_000L
		private const val POSITION_PREFS_NAME = "player_positions"
		private const val EPISODE_STATE_PREFS_NAME = "player_episode_states"
		private const val SERVER_PREFS_NAME = "player_servers"
		private const val POSITION_END_MARGIN_MS = 2_000L
		private const val STYLE_PREFS_NAME = "player_subtitle_style"
		private const val BOOKMARK_PREFS_NAME = "player_bookmarks"
		private const val BOOKMARK_DIR_NAME = "player_bookmarks"
		private const val KEY_STYLE_FONT_SIZE = "font_size"
		private const val KEY_STYLE_TEXT_COLOR = "text_color"
		private const val KEY_STYLE_BG_COLOR = "bg_color"
		private const val KEY_STYLE_BG_OPACITY = "bg_opacity"
		private const val KEY_STYLE_EDGE_STYLE = "edge_style"
		private const val KEY_STYLE_EDGE_COLOR = "edge_color"
		private const val KEY_STYLE_BOLD = "bold"
		private const val KEY_STYLE_ITALIC = "italic"
		private const val KEY_STYLE_FONT_FAMILY = "font_family"
		private const val KEY_STYLE_BOTTOM_PADDING = "bottom_padding"
		private const val KEY_STYLE_ENABLED = "enabled"
		private const val SNIFF_BYTES = 512
		private const val SNIFF_TIMEOUT_MS = 4_000L

		const val EXTRA_VIDEO_URL = "video_url"
		const val EXTRA_VIDEO_TITLE = "video_title"
		const val EXTRA_PLAYLIST = "playlist"
		const val EXTRA_START_INDEX = "start_index"

		const val RESIZE_FIT = 0
		const val RESIZE_FILL = 1
		const val RESIZE_ZOOM = 2
	}
}

data class PlayerEpisode(
	val key: Long,
	val episodeId: Long,
	val title: String,
	val number: Float,
	val branch: String?,
	val durationMs: Long,
	val directUrl: String?,
	val tsukiEpisode: Episode? = null,
	val artworkUrl: String? = null,
) {
	fun numberLabel(): String? = number.takeIf { it > 0f }?.formatSimple()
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
	val groupIndex: Int = -1,
	val trackIndex: Int = 0,
	val isDefault: Boolean = false,
)

data class SubtitleStyle(
	val fontSizeFraction: Float = 1.0f,
	val textColor: Int = android.graphics.Color.WHITE,
	val backgroundColor: Int = android.graphics.Color.BLACK,
	val backgroundOpacity: Float = 0.6f,
	val edgeStyle: String = EDGE_OUTLINE,
	val edgeColor: Int = android.graphics.Color.BLACK,
	val bold: Boolean = false,
	val italic: Boolean = false,
	val fontFamily: String = FONT_DEFAULT,
	val bottomPaddingFraction: Float = 0.08f,
	val isEnabled: Boolean = true,
) {
	val backgroundColorArgb: Int
		get() = android.graphics.Color.argb(
			(backgroundOpacity.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255),
			android.graphics.Color.red(backgroundColor),
			android.graphics.Color.green(backgroundColor),
			android.graphics.Color.blue(backgroundColor),
		)

	companion object {
		const val EDGE_NONE = "none"
		const val EDGE_OUTLINE = "outline"
		const val EDGE_SHADOW = "shadow"
		const val EDGE_RAISED = "raised"
		const val EDGE_DEPRESSED = "depressed"
		val EDGE_STYLES = setOf(EDGE_NONE, EDGE_OUTLINE, EDGE_SHADOW, EDGE_RAISED, EDGE_DEPRESSED)

		const val FONT_DEFAULT = "default"
		const val FONT_SERIF = "serif"
		const val FONT_MONOSPACE = "monospace"
		const val FONT_CONDENSED = "sans-serif-condensed"
		const val FONT_MEDIUM = "sans-serif-medium"
		val FONT_FAMILIES = setOf(FONT_DEFAULT, FONT_SERIF, FONT_MONOSPACE, FONT_CONDENSED, FONT_MEDIUM)
	}
}

data class PlayerBookmark(
	val id: Long,
	val title: String,
	val positionMs: Long,
	val imagePath: String?,
	val createdAt: Long,
)

/**
 * Human-readable error summary: exception message, class name, a short stack trace
 * and up to two causes. Shown in full inside the player's error overlay.
 */
internal fun formatErrorDetail(error: Throwable, fallback: String): String = buildString {
	append(error.message?.takeIf { it.isNotBlank() } ?: fallback)
	append("\n").append(error.javaClass.name)
	error.stackTrace.take(8).forEach { append("\n  at ").append(it) }
	var cause = error.cause
	var depth = 0
	while (cause != null && cause !== error && depth < 2) {
		append("\nCaused by: ").append(cause.javaClass.name)
		cause.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
		cause.stackTrace.take(4).forEach { append("\n  at ").append(it) }
		cause = cause.cause
		depth++
	}
}
