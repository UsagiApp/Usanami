package org.draken.usanami.tracker.data

import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.db.entity.toMediaTags
import org.draken.usanami.tracker.domain.model.TrackingLogItem
import java.time.Instant

fun TrackLogWithMedia.toTrackingLogItem(): TrackingLogItem {
	val chaptersList = trackLog.episodes.split('\n').filterNot { x -> x.isEmpty() }
	return TrackingLogItem(
		id = trackLog.id,
		episodes = chaptersList,
		manga = manga.toMedia(tags.toMediaTags(), null),
		createdAt = Instant.ofEpochMilli(trackLog.createdAt),
		isNew = trackLog.isUnread,
	)
}
