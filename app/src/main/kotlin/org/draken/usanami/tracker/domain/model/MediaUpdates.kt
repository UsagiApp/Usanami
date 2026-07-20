package org.draken.usanami.tracker.domain.model

import tsuki.exception.TooManyRequestExceptions
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.util.ifZero

sealed interface MediaUpdates {

	val manga: Media

	data class Success(
		override val manga: Media,
		val branch: String?,
		val newEpisodes: List<Episode>,
		val isValid: Boolean,
	) : MediaUpdates {

		fun isNotEmpty() = newEpisodes.isNotEmpty()

		fun lastEpisodeDate(): Long {
			val lastEpisode = newEpisodes.lastOrNull()
			return lastEpisode?.uploadDate?.ifZero { System.currentTimeMillis() }
				?: (manga.episodes?.lastOrNull()?.uploadDate ?: 0L)
		}

		fun lastEpisodeId(): Long {
			return manga.getEpisodes(branch).maxByOrNull { it.number }?.id
				?: manga.episodes?.maxByOrNull { it.number }?.id
				?: 0L
		}
	}

	data class Failure(
		override val manga: Media,
		val error: Throwable?,
	) : MediaUpdates {

		fun shouldRetry() = error is TooManyRequestExceptions
	}
}
