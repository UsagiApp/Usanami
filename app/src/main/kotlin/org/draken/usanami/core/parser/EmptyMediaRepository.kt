package org.draken.usanami.core.parser

import org.draken.usanami.core.exceptions.UnsupportedSourceException
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.MediaSource
import tsuki.model.SortOrder
import java.util.EnumSet

open class EmptyMediaRepository(override val source: MediaSource) : MediaRepository {

	override val sortOrders: Set<SortOrder>
		get() = EnumSet.allOf(SortOrder::class.java)

	override var defaultSortOrder: SortOrder
		get() = SortOrder.NEWEST
		set(value) = Unit

	override val filterCapabilities: MediaListFilterCapabilities
		get() = MediaListFilterCapabilities()

	override suspend fun getList(offset: Int, order: SortOrder?, filter: MediaListFilter?): List<Media> = stub(null)

	override suspend fun getDetails(manga: Media): Media = stub(manga)

	override suspend fun getPages(chapter: Episode): List<MediaPage> = stub(null)

	override suspend fun getPageUrl(page: MediaPage): String = stub(null)

	override suspend fun getFilterOptions(): MediaListFilterOptions = stub(null)

	override suspend fun getRelated(seed: Media): List<Media> = stub(seed)

	private fun stub(manga: Media?): Nothing {
		throw UnsupportedSourceException("This manga source is not supported", manga)
	}
}
