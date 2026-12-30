package org.draken.usanami.bookmarks.ui

import android.content.Context
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.R
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.bookmarks.domain.BookmarksRepository
import org.draken.usanami.bookmarks.ui.adapter.VideoBookmarkListItem
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.model.unwrap
import org.draken.usanami.core.db.entity.toMedia
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.list.ui.model.EmptyState
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingState
import org.draken.usanami.list.ui.model.toErrorState
import org.draken.usanami.details.ui.pager.bookmarks.VideoBookmarkRow
import org.draken.usanami.player.ui.PlayerBookmark
import org.draken.usanami.player.ui.PlayerBookmarkStore
import org.draken.tsukimix.core.parser.external.model.Anime
import tsuki.model.Media
import org.draken.usanami.reader.ui.PageSaveHelper
import javax.inject.Inject

/** All in-player (video) bookmarks of one media, for the global bookmarks screen. */
data class VideoBookmarkGroup(
	val media: Media,
	val rows: List<VideoBookmarkRow>,
)

@HiltViewModel
class AllBookmarksViewModel @Inject constructor(
	private val repository: BookmarksRepository,
	private val db: MediaDatabase,
	@ApplicationContext private val context: Context,
) : BaseViewModel() {

	val onActionDone = MutableEventFlow<ReversibleAction>()

	/** Null until the first read of in-player bookmarks has completed. */
	private val videoGroups = MutableStateFlow<List<VideoBookmarkGroup>?>(null)

	val content: StateFlow<List<ListModel>> = combine(
		repository.observeBookmarks(),
		videoGroups,
	) { pageBookmarks, groups ->
		if (groups == null) listOf(LoadingState) else mapList(pageBookmarks, groups)
	}
		.catch { e -> emit(listOf(e.toErrorState(canRetry = false))) }
		.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, listOf(LoadingState))

	init {
		reloadVideoBookmarks()
	}

	/** Re-reads in-player bookmarks (they may have changed in the player). */
	fun reloadVideoBookmarks() {
		launchJob(Dispatchers.IO) {
			videoGroups.value = loadVideoGroups()
		}
	}

	fun deleteVideoBookmark(item: VideoBookmarkListItem) {
		launchJob(Dispatchers.IO) {
			PlayerBookmarkStore.delete(
				context,
				item.media.id,
				item.row.episodePart,
				item.row.bookmark.id,
			)
			videoGroups.value = loadVideoGroups()
		}
	}

	private suspend fun loadVideoGroups(): List<VideoBookmarkGroup> {
		val stored = PlayerBookmarkStore.prefs(context).all
		val mediaIds = LinkedHashSet<Long>()
		for ((key, value) in stored) {
			if (value !is String) continue
			val mediaId = key.substringBefore('_').toLongOrNull() ?: continue
			if (mediaId > 0L) mediaIds += mediaId
		}
		val groups = ArrayList<VideoBookmarkGroup>()
		for (mediaId in mediaIds.sorted()) {
			val withTags = runCatching { db.getMediaDao().find(mediaId) }.getOrNull() ?: continue
			val episodes = runCatching { db.getEpisodesDao().findAll(mediaId) }
				.getOrDefault(emptyList())
			val media = withTags.toMedia(episodes)
			if (media.source.unwrap() !is Anime) continue
			val bucket = PlayerBookmarkStore.loadAll(context, mediaId)
			val rows = buildVideoRows(media, bucket)
			if (rows.isNotEmpty()) groups += VideoBookmarkGroup(media, rows)
		}
		return groups
	}

	private fun buildVideoRows(
		media: Media,
		stored: Map<String, List<PlayerBookmark>>,
	): List<VideoBookmarkRow> {
		val rows = ArrayList<VideoBookmarkRow>()
		val usedParts = HashSet<String>()
		for (episode in media.episodes.orEmpty()) {
			val part = episode.id.toString()
			val list = stored[part] ?: continue
			usedParts += part
			val label = episode.title?.takeIf { it.isNotBlank() }
				?: episode.numberString()?.let {
					context.getString(R.string.player_bookmark_episode_number, it)
				}
				?: part
			for (bookmark in list) {
				rows += VideoBookmarkRow(part, episode.id, label, bookmark)
			}
		}
		for (part in stored.keys.filterNot { it in usedParts }.sorted()) {
			val list = stored[part] ?: continue
			val label = when {
				part == "default" -> media.title
				part.startsWith("key_") -> context.getString(
					R.string.player_bookmark_episode_index,
					part.removePrefix("key_"),
				)
				else -> part
			}
			for (bookmark in list) {
				rows += VideoBookmarkRow(part, part.toLongOrNull() ?: 0L, label, bookmark)
			}
		}
		return rows
	}

	fun removeBookmarks(ids: Set<Long>) {
		launchJob(Dispatchers.Default) {
			val handle = repository.removeBookmarks(ids)
			onActionDone.call(ReversibleAction(R.string.bookmarks_removed, handle))
		}
	}

	fun savePages(pageSaveHelper: PageSaveHelper, ids: Set<Long>) {
		launchLoadingJob(Dispatchers.Default) {
			val tasks = content.value.mapNotNull {
				if (it !is Bookmark || it.pageId !in ids) return@mapNotNull null
				PageSaveHelper.Task(
					manga = it.manga,
					episodeId = it.episodeId,
					pageNumber = it.page + 1,
					page = it.toMediaPage(),
				)
			}
			val dest = pageSaveHelper.save(tasks)
			val msg = if (dest.size == 1) R.string.page_saved else R.string.pages_saved
			onActionDone.call(ReversibleAction(msg, null))
		}
	}

	private fun mapList(
		data: Map<Media, List<Bookmark>>,
		videoGroups: List<VideoBookmarkGroup>,
	): List<ListModel> {
		val result = ArrayList<ListModel>(
			data.values.sumOf { it.size + 1 } + videoGroups.sumOf { it.rows.size + 1 },
		)
		for ((manga, bookmarks) in data) {
			result.add(ListHeader(manga.title, R.string.more, manga))
			result.addAll(bookmarks)
		}
		for (group in videoGroups) {
			result.add(ListHeader(group.media.title, R.string.more, group.media))
			for (row in group.rows) {
				result.add(VideoBookmarkListItem(group.media, row))
			}
		}
		if (result.isEmpty()) {
			result.add(
				EmptyState(
					icon = R.drawable.ic_empty_favourites,
					textPrimary = R.string.no_bookmarks_yet,
					textSecondary = R.string.no_bookmarks_summary,
					actionStringRes = 0,
				),
			)
		}
		return result
	}
}
