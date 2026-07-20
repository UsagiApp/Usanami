package org.draken.usanami.stats.domain

import org.draken.usanami.details.data.ReadingTime
import org.draken.usanami.list.ui.model.ListModel
import tsuki.model.Media
import java.util.concurrent.TimeUnit

data class StatsRecord(
	val manga: Media?,
	val duration: Long,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is StatsRecord && other.manga == manga
	}

	val time: ReadingTime

	init {
		val minutes = TimeUnit.MILLISECONDS.toMinutes(duration).toInt()
		time = ReadingTime(
			minutes = minutes % 60,
			hours = minutes / 60,
			isContinue = false,
		)
	}
}
