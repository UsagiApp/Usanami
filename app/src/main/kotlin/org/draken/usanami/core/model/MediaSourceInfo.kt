package org.draken.usanami.core.model

import tsuki.model.MediaSource

data class MediaSourceInfo(
	val mangaSource: MediaSource,
	val isEnabled: Boolean,
	val isPinned: Boolean,
) : MediaSource by mangaSource
