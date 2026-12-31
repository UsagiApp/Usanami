package org.draken.usanami.core.parser

import android.content.Context
import androidx.annotation.AnyThread
import androidx.collection.ArrayMap
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.MediaSourceInfo
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.model.TestMediaSource
import org.draken.usanami.core.model.UnknownMediaSource
import org.draken.usanami.core.model.UnresolvedMediaSource
import org.draken.usanami.core.model.resolve
import org.draken.usanami.core.network.CommonHeaders
import org.draken.usanami.core.parser.external.ExternalMediaRepository
import org.draken.usanami.core.parser.external.ExternalMediaSource
import org.draken.usanami.local.data.LocalMediaRepository
import tsuki.MediaLoaderContext
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.MediaSource
import tsuki.model.SortOrder
import tsuki.model.SubtitleTrack
import tsuki.model.VideoServer
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import org.draken.tsukimix.core.parser.external.model.Anime as ExternalSource
import org.draken.usanami.core.network.imageproxy.ImageProxyInterceptor as Interceptor
import org.draken.usanami.core.parser.external.tachiyomi.ExternalMediaRepository as ExternalRepository

interface MediaRepository {
	val source: MediaSource

	val sortOrders: Set<SortOrder>

	var defaultSortOrder: SortOrder

	val filterCapabilities: MediaListFilterCapabilities

	suspend fun getList(
		offset: Int,
		order: SortOrder?,
		filter: MediaListFilter?,
	): List<Media>

	suspend fun getDetails(manga: Media): Media

	suspend fun getPages(chapter: Episode): List<MediaPage>

	/**
	 * Parse pages for [chapter] using the parser server [serverId], or the
	 * parser default when [serverId] is null.
	 */
	suspend fun getPages(chapter: Episode, serverId: String?): List<MediaPage> = getPages(chapter)

	/**
	 * Video servers offered by the parser for the specified episode.
	 * Parsers without server selection return an empty list.
	 */
	suspend fun getVideoServers(episode: Episode): List<VideoServer> = emptyList()

	suspend fun getPageUrl(page: MediaPage): String

	/**
	 * Subtitle tracks offered for a page. Defaults to the tracks attached to
	 * [MediaPage.subtitles]; repositories may override to resolve them lazily.
	 */
	suspend fun getSubtitles(page: MediaPage): List<SubtitleTrack> = page.subtitles

	suspend fun getPageRequest(page: MediaPage): Request = createPageRequest(getPageUrl(page), page.source)

	suspend fun getPageResponse(
		page: MediaPage,
		okHttp: OkHttpClient,
		interceptor: Interceptor,
	): Response = interceptor.interceptPageRequest(getPageRequest(page), okHttp)

	suspend fun getFilterOptions(): MediaListFilterOptions

	suspend fun getExternalFilters(): Any? = null

	suspend fun getRelated(seed: Media): List<Media>

	suspend fun find(manga: Media): Media? {
		val list = getList(0, SortOrder.RELEVANCE, MediaListFilter(query = manga.title))
		return list.find { x -> x.id == manga.id }
	}

	@Singleton
	class Factory
		@Inject
		constructor(
			@ApplicationContext private val context: Context,
			private val localMediaRepository: LocalMediaRepository,
			private val loaderContext: Provider<MediaLoaderContext>,
			private val contentCache: MemoryContentCache,
			private val mirrorSwitcher: Provider<MirrorSwitcher>,
			private val mediaRepository: MediaDynamicRepository,
			private val extRuntime: Provider<ExtRuntime>,
		) {
			private val cache = ArrayMap<MediaSource, WeakReference<MediaRepository>>()
			private var cacheVersion = -1

			@AnyThread
			fun create(source: MediaSource): MediaRepository {
				var target = source.resolve()
				if (target is UnresolvedMediaSource || MediaSourceRegistry.sources.isEmpty()) {
					resolve(target)
					target = source.resolve()
				}

				val currentVersion = MediaSourceRegistry.version
				if (cacheVersion != currentVersion) {
					synchronized(cache) {
						if (cacheVersion != currentVersion) {
							cache.clear()
							cacheVersion = currentVersion
						}
					}
				}

				when (target) {
					is MediaSourceInfo -> return create(target.mangaSource)
					LocalMediaSource -> return localMediaRepository
					UnknownMediaSource -> return EmptyMediaRepository(target)
				}
				cache[target]?.get()?.let { return it }
				return synchronized(cache) {
					cache[target]?.get()?.let { return it }
					val repository = createRepository(target)
					if (repository != null && repository !is EmptyMediaRepository) {
						cache[target] = WeakReference(repository)
						repository
					} else {
						EmptyMediaRepository(target)
					}
				}
			}

			private fun createRepository(source: MediaSource): MediaRepository? =
				when (source) {
					TestMediaSource -> {
						TestMediaRepository(
							loaderContext = loaderContext.get(),
							cache = contentCache,
						)
					}

					is ExternalMediaSource -> {
						if (source.isAvailable(context)) {
							ExternalMediaRepository(
								contentResolver = context.contentResolver,
								source = source,
								cache = contentCache,
							)
						} else {
							EmptyMediaRepository(source)
						}
					}

					is ExternalSource -> {
						try {
							ExternalRepository(
								context = context,
								source = source,
								cache = contentCache,
								runtime = extRuntime.get(),
							)
						} catch (_: Throwable) {
							EmptyMediaRepository(source)
						}
					}

					else -> {
						try {
							MediaParserRepository(
								compoundSource = source,
								parser = loaderContext.get().newParserInstance(source),
								cache = contentCache,
								mirrorSwitcher = mirrorSwitcher.get(),
							)
						} catch (_: Throwable) {
							EmptyMediaRepository(source)
						}
					}
				}

			private fun resolve(target: MediaSource? = null) =
				synchronized(this) {
					if (MediaSourceRegistry.sources.isEmpty()) {
						runCatching { mediaRepository.load(mediaRepository.getDir()) }
					}
					if (target is UnresolvedMediaSource && target.name.startsWith("EXTERNAL")) {
						runCatching { kotlinx.coroutines.runBlocking { extRuntime.get().ensureReady() } }
					}
				}
		}

	companion object {
		fun createPageRequest(
			pageUrl: String,
			mediaSource: MediaSource,
		) = Request
			.Builder()
			.url(pageUrl)
			.get()
			.header(CommonHeaders.ACCEPT, "image/webp,image/png;q=0.9,image/jpeg,*/*;q=0.8")
			.cacheControl(CommonHeaders.CACHE_CONTROL_NO_STORE)
			.tag(MediaSource::class.java, mediaSource)
			.build()
	}
}
