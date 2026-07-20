package org.draken.usanami.bookmarks.data

import org.draken.usanami.bookmarks.domain.Bookmark
import tsuki.model.Media
import java.time.Instant

fun BookmarkEntity.toBookmark(manga: Media) = Bookmark(
	manga = manga,
	pageId = pageId,
	episodeId = episodeId,
	page = page,
	scroll = scroll,
	imageUrl = imageUrl,
	createdAt = Instant.ofEpochMilli(createdAt),
	percent = percent,
)

fun Bookmark.toEntity() = BookmarkEntity(
	mediaId = manga.id,
	pageId = pageId,
	episodeId = episodeId,
	page = page,
	scroll = scroll,
	imageUrl = imageUrl,
	createdAt = createdAt.toEpochMilli(),
	percent = percent,
)

fun Collection<BookmarkEntity>.toBookmarks(manga: Media) = map {
	it.toBookmark(manga)
}

@JvmName("bookmarksIds")
fun Collection<Bookmark>.ids() = map { it.pageId }
