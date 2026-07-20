package org.draken.usanami.list.ui.model

import org.draken.usanami.core.ui.model.MediaOverride
import tsuki.model.Media

data class MediaCompactListModel(
	override val manga: Media,
	override val override: MediaOverride?,
	val subtitle: String,
	override val counter: Int,
) : MediaListModel()
