package org.draken.usanami.favourites.domain.model

import org.draken.usanami.core.model.MediaSource

data class Cover(
	val url: String?,
	val source: String,
) {
	val mangaSource by lazy { MediaSource(source) }
}
