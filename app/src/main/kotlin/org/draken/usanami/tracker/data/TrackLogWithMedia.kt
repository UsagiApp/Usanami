package org.draken.usanami.tracker.data

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation
import org.draken.usanami.core.db.entity.MediaEntity
import org.draken.usanami.core.db.entity.MediaTagsEntity
import org.draken.usanami.core.db.entity.TagEntity

class TrackLogWithMedia(
	@Embedded val trackLog: TrackLogEntity,
	@Relation(
		parentColumn = "manga_id",
		entityColumn = "manga_id"
	)
	val manga: MediaEntity,
	@Relation(
		parentColumn = "manga_id",
		entityColumn = "tag_id",
		associateBy = Junction(MediaTagsEntity::class)
	)
	val tags: List<TagEntity>,
)