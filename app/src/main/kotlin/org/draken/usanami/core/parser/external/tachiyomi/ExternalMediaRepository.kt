package org.draken.usanami.core.parser.external.tachiyomi

import android.content.Context
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.tsukimix.core.parser.external.model.toEpisode
import org.draken.tsukimix.core.parser.external.model.toMedia
import org.draken.tsukimix.core.parser.external.model.toMediaPage
import org.draken.tsukimix.core.parser.external.model.toSAnime
import org.draken.tsukimix.core.parser.external.model.toSEpisode
import org.draken.usanami.R
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.parser.CachingMediaRepository
import org.draken.usanami.core.util.MultiMutex
import tsuki.model.Episode
import tsuki.model.Media
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.SortOrder
import tsuki.util.runCatchingCancellable
import tsuki.util.suspendlazy.suspendLazy
import java.io.IOException
import java.util.EnumSet
import org.draken.tsukimix.core.parser.external.ExtensionSourceSettings as externalSettings
import org.draken.tsukimix.core.parser.external.model.Anime as ExtensionAnimeSource

class ExternalMediaRepository(
	context: Context,
	override val source: ExtensionAnimeSource,
	cache: MemoryContentCache,
	private val runtime: ExtRuntime? = null,
) : CachingMediaRepository(cache) {
	private val appContext = context.applicationContext
	var external = source.catalogueSource
	private val filterList =
		suspendLazy(Dispatchers.Default) {
			withContext(Dispatchers.IO) {
				runCatching { external.getFilterList() }.getOrDefault(AnimeFilterList(emptyList()))
			}
		}

	private var lastOffset = -1
	private var currentPage = 1
	private val paginationLock = Any()

	@Volatile private var hasMorePages = true

	init {
		refreshDomainOverride()
	}

	override val sortOrders: Set<SortOrder>
		get() =
			if (source.supportsLatest) {
				EnumSet.of(SortOrder.POPULARITY, SortOrder.NEWEST, SortOrder.RELEVANCE)
			} else {
				EnumSet.of(SortOrder.POPULARITY, SortOrder.RELEVANCE)
			}

	override var defaultSortOrder = SortOrder.POPULARITY
		set(_) = Unit

	override val filterCapabilities =
		MediaListFilterCapabilities(
			isSearchSupported = true,
			isMultipleTagsSupported = true,
			isSearchWithFiltersSupported = true,
		)

	override suspend fun getList(
		offset: Int,
		order: SortOrder?,
		filter: MediaListFilter?,
	): List<Media> =
		withContext(Dispatchers.Default) {
			val page =
				synchronized(paginationLock) {
					if (offset == 0) {
						currentPage = 1
						lastOffset = 0
						hasMorePages = true
					} else if (offset > lastOffset) {
						if (!hasMorePages) return@withContext emptyList()
						currentPage++
						lastOffset = offset
					}
					currentPage
				}
			val q = filter?.query
			val animesPage =
				try {
					when {
						!q.isNullOrBlank() -> {
							val f = runCatching { external.getFilterList() }.getOrDefault(AnimeFilterList(emptyList()))
							external.getSearchAnime(page, q, f)
						}

						(order ?: defaultSortOrder).isLatest() && source.supportsLatest -> {
							external.getLatestUpdates(page)
						}

						else -> {
							external.getPopularAnime(page)
						}
					}
				} catch (e: CancellationException) {
					throw e
				} catch (e: Throwable) {
					throw mapException(e)
				}
			hasMorePages = animesPage.hasNextPage
			val http = external as? AnimeHttpSource
			animesPage.animes.map { it.toMedia(source, fallbackUrl = http?.getAnimeUrl(it).orEmpty()) }
		}

	override suspend fun getDetailsImpl(manga: Media): Media =
		withContext(Dispatchers.Default) {
			val original = manga.toSAnime()
			val (detailsSAnime, episodes) =
				updateMutex.withLock(pageCacheKey(source, original.url)) {
					try {
						val details = external.getAnimeDetails(original)
						val list = external.getEpisodeList(details)
						details to list
					} catch (e: CancellationException) {
						throw e
					} catch (e: Throwable) {
						throw mapException(e)
					}
				}
			val details = detailsSAnime.toMedia(source, fallbackUrl = manga.url, fallbackTitle = manga.title)
			val primary = episodes.asReversed().mapIndexed { i, c -> c.toEpisode(source, details.title, i) }
			val siblings = runtime?.getSiblingSources(source)?.filter { it.sourceId != source.sourceId }.orEmpty()
			val all =
				if (siblings.isEmpty()) {
					primary
				} else {
					primary +
						siblings
							.map { sib ->
								async {
									runCatchingCancellable {
										updateMutex
											.withLock(pageCacheKey(sib, original.url)) {
												sib.catalogueSource.getEpisodeList(original)
											}.asReversed()
											.mapIndexed { i, c -> c.toEpisode(sib, details.title, i) }
									}.getOrDefault(emptyList())
								}
							}.awaitAll()
							.flatten()
				}
			details.copy(episodes = all, source = source)
		}

	override suspend fun getPagesImpl(chapter: Episode): List<MediaPage> =
		withContext(Dispatchers.Default) {
			val src = (chapter.source as? ExtensionAnimeSource)?.catalogueSource ?: external
			val target = chapter.source as? ExtensionAnimeSource ?: source
			val hosters =
				try {
					src.getHosterList(chapter.toSEpisode())
				} catch (e: CancellationException) {
					throw e
				} catch (e: Throwable) {
					throw mapException(e)
				}
			val pages = ArrayList<MediaPage>()
			for (hoster in hosters) {
				val videos =
					try {
						val inline = hoster.videoList
						if (!inline.isNullOrEmpty()) inline else src.getVideoList(hoster)
					} catch (e: CancellationException) {
						throw e
					} catch (e: Throwable) {
						throw mapException(e)
					}
				for (video in videos) {
					val url = video.videoUrl.takeIf { it.isNotBlank() } ?: continue
					video.headers?.let { h ->
						val map = LinkedHashMap<String, String>()
						for (name in h.names()) {
							h[name]?.let { map[name] = it }
						}
						if (map.isNotEmpty()) ExternalVideoHeaders.put(url, map)
					}
					pages += video.toMediaPage(target, url, pages.size)
				}
			}
			pages
		}

	override suspend fun getPageUrl(page: MediaPage): String = page.url

	override suspend fun getFilterOptions() = MediaListFilterOptions()

	override suspend fun getExternalFilters(): Any = filterList.get()

	fun getBrowserUrl() = externalSettings.browserUrl(appContext, source)

	fun getSettingsPreferences() = externalSettings.preferences(appContext, source)

	fun refreshDomainOverride() = externalSettings.refreshDomainOverride(appContext, source)

	fun isSlowdownEnabled() = externalSettings.isSlowdownEnabled(appContext, source)

	fun invalidateSource() {
		invalidateCache()
		runtime?.refresh(source)?.let { external = it.catalogueSource }
	}

	override suspend fun getRelatedMediaImpl(seed: Media): List<Media> = emptyList()

	private fun mapException(error: Throwable): IOException {
		val http = external as? AnimeHttpSource
		if (http != null && error.hasMsg("cloudflare bypass failed")) {
			val url = externalSettings.browserUrl(appContext, source) ?: http.baseUrl
			return CloudFlareProtectedException(url = url, source = source, headers = http.headers)
		}
		if (error is IOException) return error
		val cause = error.localizedMessage ?: error.message
		val msg =
			if (!cause.isNullOrBlank()) {
				appContext.getString(R.string.plugin_incompatible_with_cause, cause)
			} else {
				appContext.getString(R.string.plugin_incompatible)
			}
		return IOException(msg, error)
	}

	private fun SortOrder.isLatest() = this == SortOrder.NEWEST || this == SortOrder.UPDATED

	private fun Throwable.hasMsg(value: String): Boolean {
		var cur: Throwable? = this
		while (cur != null) {
			if (cur.message?.contains(value, true) == true) return true
			cur = cur.cause
		}
		return false
	}

	private companion object {
		val updateMutex = MultiMutex<String>()

		fun pageCacheKey(
			source: ExtensionAnimeSource,
			url: String,
		) = "${source.name}:$url"
	}
}
