package org.draken.usanami.details.ui.pager

import androidx.annotation.StringRes
import org.draken.usanami.R

enum class EmptyMediaReason(
	@StringRes val msgResId: Int,
) {

	NO_CHAPTERS(R.string.no_episodes_in_media),
	LOADING_ERROR(R.string.episodes_load_failed),
	RESTRICTED(R.string.media_restricted_description),
}
