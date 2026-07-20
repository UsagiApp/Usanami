package org.draken.usanami.history.data

import org.draken.usanami.core.model.MediaHistory
import java.time.Instant

fun HistoryEntity.toMediaHistory() = MediaHistory(
	createdAt = Instant.ofEpochMilli(createdAt),
	updatedAt = Instant.ofEpochMilli(updatedAt),
	episodeId = episodeId,
	page = page,
	scroll = scroll.toInt(),
	percent = percent,
	episodesCount = episodesCount,
)
