package org.draken.usanami.core.cache

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import org.draken.usanami.core.util.ext.isLowRamDevice
import tsuki.model.Media
import tsuki.model.MediaPage
import tsuki.model.MediaSource
import org.draken.usanami.core.model.MediaSourceRegistry
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoryContentCache @Inject constructor(application: Application) : ComponentCallbacks2 {

	private val isLowRam = application.isLowRamDevice()
	private var cacheVersion = -1

	private val detailsCache = ExpiringLruCache<SafeDeferred<Media>>(if (isLowRam) 1 else 4, 5, TimeUnit.MINUTES)
	private val pagesCache =
		ExpiringLruCache<SafeDeferred<List<MediaPage>>>(if (isLowRam) 1 else 4, 10, TimeUnit.MINUTES)
	private val relatedMediaCache =
		ExpiringLruCache<SafeDeferred<List<Media>>>(if (isLowRam) 1 else 3, 10, TimeUnit.MINUTES)

	init {
		application.registerComponentCallbacks(this)
	}

	private fun checkCacheVersion() {
		val currentVersion = MediaSourceRegistry.version
		if (cacheVersion != currentVersion) {
			detailsCache.clear()
			pagesCache.clear()
			relatedMediaCache.clear()
			cacheVersion = currentVersion
		}
	}

	suspend fun getDetails(source: MediaSource, url: String): Media? {
		checkCacheVersion()
		return detailsCache[Key(source, url)]?.awaitOrNull()
	}

	fun putDetails(source: MediaSource, url: String, details: SafeDeferred<Media>) {
		detailsCache[Key(source, url)] = details
	}

	suspend fun getPages(source: MediaSource, url: String): List<MediaPage>? {
		checkCacheVersion()
		return pagesCache[Key(source, url)]?.awaitOrNull()
	}

	fun putPages(source: MediaSource, url: String, pages: SafeDeferred<List<MediaPage>>) {
		pagesCache[Key(source, url)] = pages
	}

	suspend fun getRelatedMedia(source: MediaSource, url: String): List<Media>? {
		checkCacheVersion()
		return relatedMediaCache[Key(source, url)]?.awaitOrNull()
	}

	fun putRelatedMedia(source: MediaSource, url: String, related: SafeDeferred<List<Media>>) {
		relatedMediaCache[Key(source, url)] = related
	}

	fun clear(source: MediaSource) {
		clearCache(detailsCache, source)
		clearCache(pagesCache, source)
		clearCache(relatedMediaCache, source)
	}

	override fun onConfigurationChanged(newConfig: Configuration) = Unit

	override fun onLowMemory() = Unit

	override fun onTrimMemory(level: Int) {
		trimCache(detailsCache, level)
		trimCache(pagesCache, level)
		trimCache(relatedMediaCache, level)
	}

	private fun trimCache(cache: ExpiringLruCache<*>, level: Int) {
		when (level) {
			ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
			ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
			ComponentCallbacks2.TRIM_MEMORY_MODERATE -> cache.clear()

			ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
			ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
			ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> cache.trimToSize(1)

			else -> cache.trimToSize(cache.maxSize / 2)
		}
	}

	private fun clearCache(cache: ExpiringLruCache<*>, source: MediaSource) {
		cache.removeAll(source)
	}

	data class Key(
		val source: MediaSource,
		val url: String,
	)
}
