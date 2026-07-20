package org.draken.usanami.history.domain.model

import org.draken.usanami.core.model.MediaHistory
import tsuki.model.Media

data class MediaWithHistory(
	val manga: Media,
	val history: MediaHistory
)
