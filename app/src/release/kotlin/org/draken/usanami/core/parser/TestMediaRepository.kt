package org.draken.usanami.core.parser

import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.model.TestMediaSource
import tsuki.MediaLoaderContext
import tsuki.model.Episode
import tsuki.model.Media
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.SortOrder
import java.util.EnumSet

/*
 This class is for parser development and testing purposes
 You can open it in the app via Settings -> Debug
 */
class TestMediaRepository(
	@Suppress("unused") private val loaderContext: MediaLoaderContext,
	cache: MemoryContentCache
) : CachingMediaRepository(cache) {

	override val source = TestMediaSource

	override val sortOrders: Set<SortOrder> = EnumSet.allOf(SortOrder::class.java)

	override var defaultSortOrder: SortOrder
		get() = sortOrders.first()
		set(value) = Unit

	override val filterCapabilities = MediaListFilterCapabilities()

	override suspend fun getFilterOptions() = MediaListFilterOptions()

	override suspend fun getList(
		offset: Int,
		order: SortOrder?,
		filter: MediaListFilter?
	): List<Media> = TODO("Get media list by filter")

	override suspend fun getDetailsImpl(
		manga: Media
	): Media = TODO("Fetch media details")

	override suspend fun getPagesImpl(
		chapter: Episode
	): List<MediaPage> = TODO("Get pages for specific episode")

	override suspend fun getPageUrl(
		page: MediaPage
	): String = TODO("Return direct url of page image or page.url if it is already a direct url")

	override suspend fun getRelatedMediaImpl(
		seed: Media
	): List<Media> = TODO("Get list of related media. This method is optional and parser library has a default implementation")
}
