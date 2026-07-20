package org.draken.usanami.tracker.ui.feed.model

import org.draken.usanami.core.model.withOverride
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.list.ui.ListModelDiffCallback
import org.draken.usanami.list.ui.model.ListModel
import tsuki.model.Media
import tsuki.util.ifNullOrEmpty

data class FeedItem(
	val id: Long,
	private val override: MediaOverride?,
	val manga: Media,
	val count: Int,
	val isNew: Boolean,
) : ListModel {

	val imageUrl: String?
		get() = override?.coverUrl.ifNullOrEmpty { manga.coverUrl }

	val title: String
		get() = override?.title.ifNullOrEmpty { manga.title }

	fun toMediaWithOverride() = manga.withOverride(override)

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is FeedItem && other.id == id
	}

	override fun getChangePayload(previousState: ListModel): Any? = when {
		previousState !is FeedItem -> null
		isNew != previousState.isNew -> ListModelDiffCallback.PAYLOAD_ANYTHING_CHANGED
		else -> super.getChangePayload(previousState)
	}
}
