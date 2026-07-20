package org.draken.usanami.core.parser

import android.content.Context
import androidx.annotation.AnyThread
import androidx.collection.ArrayMap
import dagger.hilt.android.qualifiers.ApplicationContext
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.MediaSourceInfo
import org.draken.usanami.core.model.TestMediaSource
import org.draken.usanami.core.model.UnknownMediaSource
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
import org.draken.usanami.core.model.MediaSourceRegistry
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

interface MediaRepository {

	val source: MediaSource

	val sortOrders: Set<SortOrder>

	var defaultSortOrder: SortOrder

	val filterCapabilities: MediaListFilterCapabilities

	suspend fun getList(offset: Int, order: SortOrder?, filter: MediaListFilter?): List<Media>

	suspend fun getDetails(manga: Media): Media

	suspend fun getPages(chapter: Episode): List<MediaPage>

	suspend fun getPageUrl(page: MediaPage): String

	suspend fun getFilterOptions(): MediaListFilterOptions

	suspend fun getRelated(seed: Media): List<Media>

	suspend fun find(manga: Media): Media? {
		val list = getList(0, SortOrder.RELEVANCE, MediaListFilter(query = manga.title))
		return list.find { x -> x.id == manga.id }
	}

	@Singleton
	class Factory @Inject constructor(
		@ApplicationContext private val context: Context,
		private val localMediaRepository: LocalMediaRepository,
		private val loaderContext: MediaLoaderContext,
		private val contentCache: MemoryContentCache,
		private val mirrorSwitcher: MirrorSwitcher,
	) {

		private val cache = ArrayMap<MediaSource, WeakReference<MediaRepository>>()
		private var cacheVersion = -1

		@AnyThread
		fun create(source: MediaSource): MediaRepository {
			val currentVersion = MediaSourceRegistry.version
			if (cacheVersion != currentVersion) {
				synchronized(cache) {
					if (cacheVersion != currentVersion) {
						cache.clear()
						cacheVersion = currentVersion
					}
				}
			}

			when (source) {
				is MediaSourceInfo -> return create(source.mangaSource)
				LocalMediaSource -> return localMediaRepository
				UnknownMediaSource -> return EmptyMediaRepository(source)
			}
			cache[source]?.get()?.let { return it }
			return synchronized(cache) {
				cache[source]?.get()?.let { return it }
				val repository = createRepository(source)
				if (repository != null) {
					cache[source] = WeakReference(repository)
					repository
				} else {
					EmptyMediaRepository(source)
				}
			}
		}

		private fun createRepository(source: MediaSource): MediaRepository? = when (source) {
			TestMediaSource -> TestMediaRepository(
				loaderContext = loaderContext,
				cache = contentCache,
			)

			is ExternalMediaSource -> if (source.isAvailable(context)) {
				ExternalMediaRepository(
					contentResolver = context.contentResolver,
					source = source,
					cache = contentCache,
				)
			} else {
				EmptyMediaRepository(source)
			}

			else -> try {
				MediaParserRepository(
					compoundSource = source,
					parser = loaderContext.newParserInstance(source),
					cache = contentCache,
					mirrorSwitcher = mirrorSwitcher,
				)
			} catch (_: Exception) {
				EmptyMediaRepository(source)
			}
		}
	}
}
