package org.draken.usanami.tracker.ui.feed.model

import org.draken.usanami.list.ui.ListModelDiffCallback
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaListModel

data class UpdatedMediaHeader(
	val list: List<MediaListModel>,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is UpdatedMediaHeader
	}

	override fun getChangePayload(previousState: ListModel): Any {
		return ListModelDiffCallback.PAYLOAD_NESTED_LIST_CHANGED
	}
}
