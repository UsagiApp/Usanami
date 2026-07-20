package org.draken.usanami.tracker.domain.model

import tsuki.model.Media
import java.time.Instant

data class TrackingLogItem(
	val id: Long,
	val manga: Media,
	val episodes: List<String>,
	val createdAt: Instant,
	val isNew: Boolean,
)
