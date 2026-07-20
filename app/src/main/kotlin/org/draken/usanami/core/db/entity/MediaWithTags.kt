package org.draken.usanami.core.db.entity

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

data class MediaWithTags(
	@Embedded val manga: MediaEntity,
	@Relation(
		parentColumn = "manga_id",
		entityColumn = "tag_id",
		associateBy = Junction(MediaTagsEntity::class)
	)
	val tags: List<TagEntity>,
)
