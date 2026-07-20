package org.draken.usanami.tracker.data

import androidx.room.Embedded
import androidx.room.Relation
import org.draken.usanami.core.db.entity.MediaEntity

class TrackWithMedia(
	@Embedded val track: TrackEntity,
	@Relation(
		parentColumn = "manga_id",
		entityColumn = "manga_id",
	)
	val manga: MediaEntity,
)
