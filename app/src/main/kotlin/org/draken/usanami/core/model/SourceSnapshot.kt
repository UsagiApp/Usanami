package org.draken.usanami.core.model

import tsuki.model.MediaSource

data class SourceSnapshot(
	val sources: List<MediaSource>,
	val version: Int,
	val byName: Map<String, MediaSource>,
	val byShortName: Map<String, MediaSource>,
) {
	companion object {
		val EMPTY = SourceSnapshot(
			sources = emptyList(),
			version = 0,
			byName = emptyMap(),
			byShortName = emptyMap(),
		)
	}
}
