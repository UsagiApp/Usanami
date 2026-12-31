package org.draken.usanami.core.parser

import android.util.Log
import androidx.collection.MutableLongSet
import coil3.request.CachePolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import org.draken.usanami.BuildConfig
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.cache.SafeDeferred
import org.draken.usanami.core.util.MultiMutex
import org.draken.usanami.core.util.ext.processLifecycleScope
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaPage
import tsuki.util.runCatchingCancellable

abstract class CachingMediaRepository(
	private val cache: MemoryContentCache,
) : MediaRepository {

	private val detailsMutex = MultiMutex<Long>()
	private val relatedMediaMutex = MultiMutex<Long>()
	private val pagesMutex = MultiMutex<Long>()

	final override suspend fun getDetails(manga: Media): Media = getDetails(manga, CachePolicy.ENABLED)

	final override suspend fun getPages(chapter: Episode): List<MediaPage> = getPages(chapter, null)

	final override suspend fun getPages(chapter: Episode, serverId: String?): List<MediaPage> {
		val cacheKey = if (serverId == null) chapter.url else "server:$serverId\n${chapter.url}"
		val mutexKey = if (serverId == null) chapter.id else cacheKey.hashCode().toLong()
		return pagesMutex.withLock(mutexKey) {
			cache.getPages(source, cacheKey)?.let { return it }
			val pages = asyncSafe {
				getPagesImpl(chapter, serverId).distinctById()
			}
			cache.putPages(source, cacheKey, pages)
			pages
		}.await()
	}

	final override suspend fun getRelated(seed: Media): List<Media> = relatedMediaMutex.withLock(seed.id) {
		cache.getRelatedMedia(source, seed.url)?.let { return it }
		val related = asyncSafe {
			getRelatedMediaImpl(seed).filterNot { it.id == seed.id }
		}
		cache.putRelatedMedia(source, seed.url, related)
		related
	}.await()

	suspend fun getDetails(manga: Media, cachePolicy: CachePolicy): Media = detailsMutex.withLock(manga.id) {
		if (cachePolicy.readEnabled) {
			cache.getDetails(source, manga.url)?.let { return it }
		}
		val details = asyncSafe {
			getDetailsImpl(manga)
		}
		if (cachePolicy.writeEnabled) {
			cache.putDetails(source, manga.url, details)
		}
		details
	}.await()

	suspend fun peekDetails(manga: Media): Media? {
		return cache.getDetails(source, manga.url)
	}

	fun invalidateCache() {
		cache.clear(source)
	}

	protected abstract suspend fun getDetailsImpl(manga: Media): Media

	protected abstract suspend fun getRelatedMediaImpl(seed: Media): List<Media>

	protected abstract suspend fun getPagesImpl(chapter: Episode): List<MediaPage>

	protected open suspend fun getPagesImpl(chapter: Episode, serverId: String?): List<MediaPage> =
		getPagesImpl(chapter)

	private suspend fun <T> asyncSafe(block: suspend CoroutineScope.() -> T): SafeDeferred<T> {
		var dispatcher = currentCoroutineContext()[CoroutineDispatcher.Key]
		if (dispatcher == null || dispatcher is MainCoroutineDispatcher) {
			dispatcher = Dispatchers.Default
		}
		return SafeDeferred(
			processLifecycleScope.async(dispatcher) {
				runCatchingCancellable { block() }
			},
		)
	}

	private fun List<MediaPage>.distinctById(): List<MediaPage> {
		if (isEmpty()) {
			return emptyList()
		}
		val result = ArrayList<MediaPage>(size)
		val set = MutableLongSet(size)
		for (page in this) {
			if (set.add(page.id)) {
				result.add(page)
			} else if (BuildConfig.DEBUG) {
				Log.w(null, "Duplicate page: $page")
			}
		}
		return result
	}
}
