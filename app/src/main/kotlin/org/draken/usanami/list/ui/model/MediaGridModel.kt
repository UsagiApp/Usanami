package org.draken.usanami.list.ui.model

import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.list.domain.ReadingProgress
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_ANYTHING_CHANGED
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_PROGRESS_CHANGED
import tsuki.model.Media

data class MediaGridModel(
	override val manga: Media,
	override val override: MediaOverride?,
	override val counter: Int,
	val progress: ReadingProgress?,
	val isFavorite: Boolean,
	val isSaved: Boolean,
	val isTitleHidden: Boolean = false,
) : MediaListModel() {

	override fun getChangePayload(previousState: ListModel): Any? = when {
		previousState !is MediaGridModel || previousState.manga != manga -> null

		previousState.progress != progress -> PAYLOAD_PROGRESS_CHANGED
		previousState.isFavorite != isFavorite ||
			previousState.isSaved != isSaved ||
			previousState.isTitleHidden != isTitleHidden -> PAYLOAD_ANYTHING_CHANGED

		else -> super.getChangePayload(previousState)
	}
}
