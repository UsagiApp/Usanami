package org.draken.usanami.details.ui

import android.content.Context
import org.draken.usanami.R
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.details.ui.model.EpisodeListItem
import org.draken.usanami.details.ui.model.toListItem
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import tsuki.util.mapToSet

fun MediaDetails.mapEpisodes(
	currentEpisodeId: Long,
	newCount: Int,
	branch: String?,
	bookmarks: List<Bookmark>,
	isGrid: Boolean,
	isDownloadedOnly: Boolean,
): List<EpisodeListItem> {
	val remoteEpisodes = episodes[branch].orEmpty()
	val localEpisodes = local?.manga?.getEpisodes(branch).orEmpty()
	if (remoteEpisodes.isEmpty() && localEpisodes.isEmpty()) {
		return emptyList()
	}
	val bookmarked = bookmarks.mapToSet { it.episodeId }
	val newFrom = if (newCount == 0 || remoteEpisodes.isEmpty()) Int.MAX_VALUE else remoteEpisodes.size - newCount
	val ids = buildSet(maxOf(remoteEpisodes.size, localEpisodes.size)) {
		remoteEpisodes.mapTo(this) { it.id }
		localEpisodes.mapTo(this) { it.id }
	}
	val result = ArrayList<EpisodeListItem>(ids.size)
	val localMap = if (localEpisodes.isNotEmpty()) {
		localEpisodes.associateByTo(LinkedHashMap(localEpisodes.size)) { it.id }
	} else {
		null
	}
	var isUnread = currentEpisodeId !in ids
	if (!isDownloadedOnly || local?.manga?.episodes == null) {
		for (chapter in remoteEpisodes) {
			val local = localMap?.remove(chapter.id)
			if (chapter.id == currentEpisodeId) {
				isUnread = true
			}
			result += (local ?: chapter).toListItem(
				isCurrent = chapter.id == currentEpisodeId,
				isUnread = isUnread,
				isNew = isUnread && result.size >= newFrom,
				isDownloaded = local != null,
				isBookmarked = chapter.id in bookmarked,
				isGrid = isGrid,
			)
		}
	}
	if (!localMap.isNullOrEmpty()) {
		for (chapter in localMap.values) {
			if (chapter.id == currentEpisodeId) {
				isUnread = true
			}
			result += chapter.toListItem(
				isCurrent = chapter.id == currentEpisodeId,
				isUnread = isUnread,
				isNew = false,
				isDownloaded = !isLocal,
				isBookmarked = chapter.id in bookmarked,
				isGrid = isGrid,
			)
		}
	}
	return result
}

fun List<EpisodeListItem>.withVolumeHeaders(context: Context): MutableList<ListModel> {
	var prevVolume = 0
	val result = ArrayList<ListModel>((size * 1.4).toInt())
	for (item in this) {
		val chapter = item.chapter
		if (chapter.volume != prevVolume) {
			val text = if (chapter.volume == 0) {
				context.getString(R.string.volume_unknown)
			} else {
				context.getString(R.string.volume_, chapter.volume)
			}
			result.add(ListHeader(text))
			prevVolume = chapter.volume
		}
		result.add(item)
	}
	return result
}
