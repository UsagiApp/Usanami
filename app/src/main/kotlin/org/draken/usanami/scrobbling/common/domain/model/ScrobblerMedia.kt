package org.draken.usanami.scrobbling.common.domain.model

import org.draken.usanami.list.ui.model.ListModel

data class ScrobblerMedia(
	val id: Long,
	val name: String,
	val altName: String?,
	val cover: String?,
	val url: String,
	val isBestMatch: Boolean,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is ScrobblerMedia && other.id == id
	}

	override fun toString(): String {
		return "ScrobblerMedia #$id \"$name\" $url"
	}
}
