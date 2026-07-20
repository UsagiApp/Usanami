package org.draken.usanami.suggestions.domain

import androidx.annotation.FloatRange
import tsuki.model.Media

data class MediaSuggestion(
	val manga: Media,
	@FloatRange(from = 0.0, to = 1.0)
	val relevance: Float,
)