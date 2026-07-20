package org.draken.usanami.list.ui.model

import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.core.ui.widgets.ChipsView
import org.draken.usanami.list.domain.ReadingProgress
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_ANYTHING_CHANGED
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_PROGRESS_CHANGED
import tsuki.model.Media

data class MediaDetailedListModel(
	override val manga: Media,
	override val override: MediaOverride?,
	val subtitle: String?,
	override val counter: Int,
	val progress: ReadingProgress?,
	val isFavorite: Boolean,
	val isSaved: Boolean,
	val tags: List<ChipsView.ChipModel>,
) : MediaListModel() {

	override fun getChangePayload(previousState: ListModel): Any? = when {
		previousState !is MediaDetailedListModel || previousState.manga != manga -> null

		previousState.progress != progress -> PAYLOAD_PROGRESS_CHANGED
		previousState.isFavorite != isFavorite ||
			previousState.isSaved != isSaved -> PAYLOAD_ANYTHING_CHANGED

		else -> super.getChangePayload(previousState)
	}
}
