package org.draken.usanami.explore.ui.model

import org.draken.usanami.core.model.MediaSourceInfo
import org.draken.usanami.list.ui.model.ListModel
import tsuki.util.longHashCode

data class MediaSourceItem(
	val source: MediaSourceInfo,
	val isGrid: Boolean,
) : ListModel {

	val id: Long = source.name.longHashCode()

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is MediaSourceItem && other.source == source
	}
}
