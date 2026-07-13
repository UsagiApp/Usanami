package org.draken.usanami.favourites.domain.model

import org.draken.usanami.core.model.MangaSource

data class Cover(
	val url: String?,
	val source: String,
) {
	val mangaSource by lazy { MangaSource(source) }
}
