package org.draken.usanami.bookmarks.domain

import org.draken.usanami.core.util.MimeTypes
import org.draken.usanami.core.util.ext.isImage
import org.draken.usanami.list.ui.model.ListModel
import tsuki.model.Media
import tsuki.model.MediaPage
import java.time.Instant

data class Bookmark(
	val manga: Media,
	val pageId: Long,
	val episodeId: Long,
	val page: Int,
	val scroll: Int,
	val imageUrl: String,
	val createdAt: Instant,
	val percent: Float,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is Bookmark &&
			manga.id == other.manga.id &&
			episodeId == other.episodeId &&
			page == other.page
	}

	fun toMediaPage() = MediaPage(
		id = pageId,
		url = imageUrl,
		preview = imageUrl.takeIf {
			MimeTypes.getMimeTypeFromUrl(it)?.isImage == true
		},
		source = manga.source,
	)
}
