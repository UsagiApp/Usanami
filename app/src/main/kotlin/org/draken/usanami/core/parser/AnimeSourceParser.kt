package org.draken.usanami.core.parser

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import tsuki.InternalParsersApi
import tsuki.MediaLoaderContext
import tsuki.MediaParser
import tsuki.config.ConfigKey
import tsuki.config.MediaSourceConfig
import tsuki.model.*

/**
 * Adapter that bridges Aniyomi-style [AnimeSource] extensions to the Tsuki [MediaParser] interface.
 *
 * This allows existing Aniyomi extensions to work with Usanami's plugin system by mapping
 * between the two different API paradigms:
 * - AnimeSource: getEpisodeList(anime) → getHosterList(episode) → getVideoList(hoster)
 * - MediaParser: getDetails(media) → getVideoSources(episode) → getVideoUrl(source)
 *
 * @param delegate The underlying Aniyomi AnimeSource extension
 * @param loaderContext The media loader context for HTTP, cookies, etc.
 * @param configKeyDomain The domain configuration for this source
 * @param isNsfw Whether this source contains NSFW content
 */
class AnimeSourceParser(
	private val delegate: AnimeSource,
	private val loaderContext: MediaLoaderContext,
	private val configKeyDomain: ConfigKey.Domain,
	private val isNsfw: Boolean = false,
) : MediaParser {

	private val catalogueSource = delegate as? AnimeCatalogueSource

	override val source: MediaSource = AnimeSourceMediaSource(delegate)

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.UPDATED, SortOrder.NEWEST)

	@OptIn(InternalParsersApi::class)
	override val filterCapabilities: MediaListFilterCapabilities = MediaListFilterCapabilities(
		isSearchSupported = catalogueSource != null,
		isSearchWithFiltersSupported = catalogueSource != null,
	)

	@OptIn(InternalParsersApi::class)
	override val config: MediaSourceConfig = object : MediaSourceConfig {
		override val isEnabled: Boolean get() = true
	}

	override val configKeyDomain: ConfigKey.Domain = configKeyDomain

	override val domain: String get() = configKeyDomain.defaultValue

	@OptIn(InternalParsersApi::class)
	@Deprecated("Too complex. Use getList with filter instead")
	override suspend fun getList(query: MediaSearchQuery): List<Media> {
		val page = catalogueSource?.getPopularAnime(1)?.animes ?: delegate.getPopular(1)
		return page.map { it.toMedia() }
	}

	@OptIn(InternalParsersApi::class)
	override suspend fun getList(offset: Int, order: SortOrder, filter: MediaListFilter): List<Media> {
		val page = if (filter.query != null && catalogueSource != null) {
			catalogueSource.getSearchAnime(1, filter.query!!, eu.kanade.tachiyomi.animesource.model.AnimeFilterList()).animes
		} else {
			catalogueSource?.getPopularAnime(1)?.animes ?: delegate.getPopular(1)
		}
		return page.map { it.toMedia() }
	}

	override suspend fun getDetails(media: Media): Media {
		val sAnime = SAnime.create().apply {
			url = media.url
			title = media.title
			thumbnail_url = media.coverUrl
		}
		val details = delegate.getAnimeDetails(sAnime)
		val episodes = delegate.getEpisodeList(details)
		return media.copy(
			title = details.title,
			description = details.description,
			coverUrl = details.thumbnail_url,
			chapters = episodes.map { it.toEpisode(media.source) },
		)
	}

	override suspend fun getVideoSources(episode: Episode): List<VideoSource> {
		val sEpisode = SEpisode.create().apply {
			url = episode.url
			name = episode.title ?: ""
			episode_number = episode.number
			date_upload = episode.uploadDate
		}

		// Try new hoster-based flow first
		return try {
			val hosters = delegate.getHosterList(sEpisode)
			hosters.flatMap { hoster ->
				val videos = delegate.getVideoList(hoster)
				videos.map { video ->
					VideoSource(
						id = video.videoUrl.hashCode().toLong(),
						url = video.videoUrl,
						quality = video.resolution?.let { "${it}p" } ?: video.videoTitle.ifBlank { "Default" },
						format = "mp4",
						thumbnail = null,
						source = source,
					)
				}
			}
		} catch (_: Throwable) {
			// Fallback to legacy video list
			val videos = delegate.getVideoList(sEpisode)
			videos.map { video ->
				VideoSource(
					id = video.videoUrl.hashCode().toLong(),
					url = video.videoUrl,
					quality = video.resolution?.let { "${it}p" } ?: video.videoTitle.ifBlank { "Default" },
					format = "mp4",
					thumbnail = null,
					source = source,
				)
			}
		}
	}

	override suspend fun getVideoUrl(source: VideoSource): String = source.url

	@OptIn(InternalParsersApi::class)
	override suspend fun getFilterOptions(): MediaListFilterOptions = MediaListFilterOptions(
		availableLocales = setOf(delegate.lang).map { java.util.Locale(it) }.toSet(),
	)

	override suspend fun getFavicons(): Favicons = emptyList()

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		keys.add(configKeyDomain)
	}

	override suspend fun getRelatedMedia(seed: Media): List<Media> = emptyList()

	override fun getRequestHeaders(): Headers = Headers.headersOf(
		"User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
	)

	// --- Conversion helpers ---

	private fun SAnime.toMedia(): Media {
		val status = when (status) {
			SAnime.ONGOING -> MediaState.ONGOING
			SAnime.COMPLETED -> MediaState.FINISHED
			SAnime.ON_HIATUS -> MediaState.PAUSED
			SAnime.CANCELLED -> MediaState.ABANDONED
			SAnime.UPCOMING -> MediaState.UPCOMING
			else -> null
		}
		val tags = genre?.split(",", ", ")?.filter { it.isNotBlank() }?.map { tag ->
			MediaTag(title = tag.trim(), key = tag.trim().lowercase(), source = this@AnimeSourceParser.source)
		}?.toSet() ?: emptySet()

		val publicUrl = if (url.startsWith("http")) url else "${configKeyDomain.defaultValue}/$url"

		return Media(
			id = title.hashCode().toLong(),
			title = title,
			altTitles = emptySet(),
			url = url,
			publicUrl = publicUrl,
			rating = Media.RATING_UNKNOWN,
			contentRating = if (isNsfw) ContentRating.ADULT else null,
			coverUrl = thumbnail_url,
			tags = tags,
			state = status,
			authors = setOfNotNull(author),
			largeCoverUrl = background_url,
			description = description,
			source = this@AnimeSourceParser.source,
		)
	}

	private fun SEpisode.toEpisode(mediaSource: MediaSource): Episode {
		val episodeNumber = if (episode_number > 0f) episode_number else {
			Regex("(\\d+(?:\\.\\d+)?)").find(name)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
		}
		val publicUrl = if (url.startsWith("http")) url else "${configKeyDomain.defaultValue}/$url"

		return Episode(
			id = url.hashCode().toLong(),
			title = name.ifBlank { null },
			number = episodeNumber,
			season = 0,
			url = url,
			fansub = scanlator,
			uploadDate = date_upload,
			dub = null,
			source = mediaSource,
		)
	}

	/**
	 * Wrapper that implements MediaSource for an AnimeSource
	 */
	private class AnimeSourceMediaSource(private val delegate: AnimeSource) : MediaSource {
		override val id: Long get() = delegate.id
		override val name: String get() = delegate.name
	}

	/**
	 * Companion object for AnimeSourceParser
	 */
	companion object {
		/**
		 * Check if a classloader contains an Aniyomi-style AnimeSource
		 */
		fun isAnimeSourceClassloader(classLoader: ClassLoader): Boolean {
			return try {
				classLoader.loadClass("eu.kanade.tachiyomi.animesource.AnimeSource")
				true
			} catch (_: ClassNotFoundException) {
				false
			}
		}
	}
}

// Type alias for compatibility
private typealias MediaSearchQuery = tsuki.model.search.MediaSearchQuery
