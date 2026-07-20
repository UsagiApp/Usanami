package org.draken.usanami.core.ui.model

import tsuki.model.ContentRating

data class MediaOverride(
	val coverUrl: String?,
	val title: String?,
	val contentRating: ContentRating?,
)
