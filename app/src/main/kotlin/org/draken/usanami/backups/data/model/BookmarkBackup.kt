package org.draken.usanami.backups.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.draken.usanami.bookmarks.data.BookmarkEntity
import org.draken.usanami.core.db.entity.MediaWithTags
import tsuki.util.mapToSet

@Serializable
class BookmarkBackup(
	@SerialName("manga") val manga: MediaBackup,
	@SerialName("tags") val tags: Set<TagBackup>,
	@SerialName("bookmarks") val bookmarks: List<Bookmark>,
) {

	@Serializable
	class Bookmark(
		@SerialName("manga_id") val mediaId: Long,
		@SerialName("page_id") val pageId: Long,
		@SerialName("chapter_id") val episodeId: Long,
		@SerialName("page") val page: Int,
		@SerialName("scroll") val scroll: Int,
		@SerialName("image_url") val imageUrl: String,
		@SerialName("created_at") val createdAt: Long,
		@SerialName("percent") val percent: Float,
	) {

		fun toEntity() = BookmarkEntity(
			mediaId = mediaId,
			pageId = pageId,
			episodeId = episodeId,
			page = page,
			scroll = scroll,
			imageUrl = imageUrl,
			createdAt = createdAt,
			percent = percent,
		)
	}

	constructor(manga: MediaWithTags, entities: List<BookmarkEntity>) : this(
		manga = MediaBackup(manga.copy(tags = emptyList())),
		tags = manga.tags.mapToSet { TagBackup(it) },
		bookmarks = entities.map {
			Bookmark(
				mediaId = it.mediaId,
				pageId = it.pageId,
				episodeId = it.episodeId,
				page = it.page,
				scroll = it.scroll,
				imageUrl = it.imageUrl,
				createdAt = it.createdAt,
				percent = it.percent,
			)
		},
	)
}
