package org.draken.usanami.details.ui.pager.bookmarks

import android.content.Context
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usanami.R
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.bookmarks.domain.BookmarksRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsStateFlow
import org.draken.usanami.core.model.unwrap
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.core.util.ext.requireValue
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.list.ui.model.EmptyState
import org.draken.usanami.list.ui.model.ListHeader
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingState
import org.draken.usanami.player.ui.PlayerBookmark
import org.draken.usanami.player.ui.PlayerBookmarkStore
import org.draken.tsukimix.core.parser.external.model.Anime
import tsuki.model.Media
import org.draken.usanami.reader.ui.PageSaveHelper
import javax.inject.Inject

/** A video bookmark of one episode, shown in the details "bookmarks" tab. */
data class VideoBookmarkRow(
	val episodePart: String,
	val episodeId: Long,
	val episodeTitle: String,
	val bookmark: PlayerBookmark,
)

@HiltViewModel
class BookmarksViewModel @Inject constructor(
	private val bookmarksRepository: BookmarksRepository,
	settings: AppSettings,
	@ApplicationContext private val context: Context,
) : BaseViewModel(), FlowCollector<MediaDetails?> {

	private val manga = MutableStateFlow<Media?>(null)
	val onActionDone = MutableEventFlow<ReversibleAction>()

	/** True when the media comes from an anime (video) source, e.g. Aniyomi extensions. */
	val isVideoMedia: StateFlow<Boolean> = manga
		.map { media -> media != null && media.source.unwrap() is Anime }
		.stateIn(viewModelScope, SharingStarted.Eagerly, false)

	private val _videoBookmarks = MutableStateFlow<List<VideoBookmarkRow>>(emptyList())

	/** Player (video) bookmarks of the current media across all episodes. */
	val videoBookmarks: StateFlow<List<VideoBookmarkRow>> = _videoBookmarks.asStateFlow()

	val gridScale = settings.observeAsStateFlow(
		scope = viewModelScope + Dispatchers.Default,
		key = AppSettings.KEY_GRID_SIZE_PAGES,
		valueProducer = { gridSizePages / 100f },
	)

	val content: StateFlow<List<ListModel>> = manga.filterNotNull().flatMapLatest { m ->
		bookmarksRepository.observeBookmarks(m)
			.map { mapList(m, it) }
	}.withErrorHandling()
		.filterNotNull()
		.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Lazily, listOf(LoadingState))

	override suspend fun emit(value: MediaDetails?) {
		manga.value = value?.toMedia()
		reloadVideoBookmarks()
	}

	/** Re-reads in-player bookmarks (the player may have added or removed some). */
	fun reloadVideoBookmarks() {
		val media = manga.value ?: return
		_videoBookmarks.value = if (media.source.unwrap() is Anime) {
			buildVideoBookmarks(media)
		} else {
			emptyList()
		}
	}

	fun deleteVideoBookmark(row: VideoBookmarkRow) {
		val media = manga.value ?: return
		PlayerBookmarkStore.delete(context, media.id, row.episodePart, row.bookmark.id)
		reloadVideoBookmarks()
	}

	private fun buildVideoBookmarks(media: Media): List<VideoBookmarkRow> {
		val stored = PlayerBookmarkStore.loadAll(context, media.id)
		if (stored.isEmpty()) return emptyList()
		val rows = ArrayList<VideoBookmarkRow>()
		val usedParts = HashSet<String>()
		for (episode in media.episodes.orEmpty()) {
			val part = episode.id.toString()
			val list = stored[part] ?: continue
			usedParts += part
			val label = episode.title?.takeIf { it.isNotBlank() }
				?: episode.numberString()?.let { context.getString(R.string.player_bookmark_episode_number, it) }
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
			val handle = bookmarksRepository.removeBookmarks(ids)
			onActionDone.call(ReversibleAction(R.string.bookmarks_removed, handle))
		}
	}

	fun savePages(pageSaveHelper: PageSaveHelper, ids: Set<Long>) {
		launchLoadingJob(Dispatchers.Default) {
			val m = manga.requireValue()
			val tasks = content.value.mapNotNull {
				if (it !is Bookmark || it.pageId !in ids) return@mapNotNull null
				PageSaveHelper.Task(
					manga = m,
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

	private fun mapList(manga: Media, bookmarks: List<Bookmark>): List<ListModel>? {
		val episodes = manga.episodes ?: return null
		val bookmarksMap = bookmarks.groupBy { it.episodeId }
		val result = ArrayList<ListModel>(bookmarks.size + bookmarksMap.size)
		for (chapter in episodes) {
			val b = bookmarksMap[chapter.id]
			if (b.isNullOrEmpty()) {
				continue
			}
			result += ListHeader(chapter)
			result.addAll(b)
		}
		if (result.isEmpty()) {
			result.add(
				EmptyState(
					icon = 0,
					textPrimary = R.string.no_bookmarks_yet,
					textSecondary = R.string.no_bookmarks_summary,
					actionStringRes = 0,
				),
			)
		}
		return result
	}
}
