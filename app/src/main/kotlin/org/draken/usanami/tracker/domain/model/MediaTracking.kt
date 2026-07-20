package org.draken.usanami.tracker.domain.model

import tsuki.model.Media
import java.time.Instant

data class MediaTracking(
	val manga: Media,
	val lastEpisodeId: Long,
	val lastCheck: Instant?,
	val lastEpisodeDate: Instant?,
	val newEpisodes: Int,
) {

	fun isEmpty(): Boolean {
		return lastEpisodeId == 0L
	}
}
