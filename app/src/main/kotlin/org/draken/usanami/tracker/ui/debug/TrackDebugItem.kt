package org.draken.usanami.tracker.ui.debug

import org.draken.usanami.list.ui.model.ListModel
import tsuki.model.Media
import java.time.Instant

data class TrackDebugItem(
	val manga: Media,
	val lastEpisodeId: Long,
	val newEpisodes: Int,
	val lastCheckTime: Instant?,
	val lastEpisodeDate: Instant?,
	val lastResult: Int,
	val lastError: String?,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is TrackDebugItem && other.manga.id == manga.id
	}
}
