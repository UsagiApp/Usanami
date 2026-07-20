package org.draken.usanami.details.ui.model

import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_BOOKMARKED
import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_CURRENT
import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_DOWNLOADED
import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_GRID
import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_NEW
import org.draken.usanami.details.ui.model.EpisodeListItem.Companion.FLAG_UNREAD
import tsuki.model.Episode
import kotlin.experimental.or

fun Episode.toListItem(
	isCurrent: Boolean,
	isUnread: Boolean,
	isNew: Boolean,
	isDownloaded: Boolean,
	isBookmarked: Boolean,
	isGrid: Boolean,
): EpisodeListItem {
	var flags: Byte = 0
	if (isCurrent) flags = flags or FLAG_CURRENT
	if (isUnread) flags = flags or FLAG_UNREAD
	if (isNew) flags = flags or FLAG_NEW
	if (isBookmarked) flags = flags or FLAG_BOOKMARKED
	if (isDownloaded) flags = flags or FLAG_DOWNLOADED
	if (isGrid) flags = flags or FLAG_GRID
	return EpisodeListItem(
		chapter = this,
		flags = flags,
	)
}
