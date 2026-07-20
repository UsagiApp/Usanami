package org.draken.usanami.core.parser.external

import android.content.ContentResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.parser.CachingMediaRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.SortOrder
import tsuki.util.suspendlazy.suspendLazy
import java.util.EnumSet

class ExternalMediaRepository(
	contentResolver: ContentResolver,
	override val source: ExternalMediaSource,
	cache: MemoryContentCache,
) : CachingMediaRepository(cache) {

	private val contentSource = ExternalPluginContentSource(contentResolver, source)

	private val capabilities by lazy {
		runCatching {
			contentSource.getCapabilities()
		}.onFailure {
			it.printStackTraceDebug()
		}.getOrNull()
	}

	private val filterOptions = suspendLazy(initializer = contentSource::getListFilterOptions)

	override val sortOrders: Set<SortOrder>
		get() = capabilities?.availableSortOrders ?: EnumSet.of(SortOrder.POPULARITY)

	override val filterCapabilities: MediaListFilterCapabilities
		get() = capabilities?.listFilterCapabilities ?: MediaListFilterCapabilities()

	override var defaultSortOrder: SortOrder
		get() = capabilities?.availableSortOrders?.firstOrNull() ?: SortOrder.ALPHABETICAL
		set(value) = Unit

	override suspend fun getFilterOptions(): MediaListFilterOptions = filterOptions.get()

	override suspend fun getList(offset: Int, order: SortOrder?, filter: MediaListFilter?): List<Media> =
		runInterruptible(Dispatchers.IO) {
			contentSource.getList(offset, order ?: defaultSortOrder, filter ?: MediaListFilter.EMPTY)
		}

	override suspend fun getDetailsImpl(manga: Media): Media = runInterruptible(Dispatchers.IO) {
		contentSource.getDetails(manga)
	}

	override suspend fun getPagesImpl(chapter: Episode): List<MediaPage> = runInterruptible(Dispatchers.IO) {
		contentSource.getPages(chapter)
	}

	override suspend fun getPageUrl(page: MediaPage): String = runInterruptible(Dispatchers.IO) {
		contentSource.getPageUrl(page.url)
	}

	override suspend fun getRelatedMediaImpl(seed: Media): List<Media> = emptyList() // TODO
}
