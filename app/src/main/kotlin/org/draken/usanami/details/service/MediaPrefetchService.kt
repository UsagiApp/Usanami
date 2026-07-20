package org.draken.usanami.details.service

import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.model.parcelable.ParcelableEpisode
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.ui.CoroutineIntentService
import org.draken.usanami.core.util.ext.getParcelableExtraCompat
import org.draken.usanami.core.util.ext.isPowerSaveMode
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.history.data.HistoryRepository
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaSource
import tsuki.util.findById
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

@AndroidEntryPoint
class MediaPrefetchService : CoroutineIntentService() {

	@Inject
	lateinit var mediaRepositoryFactory: MediaRepository.Factory

	@Inject
	lateinit var cache: MemoryContentCache

	@Inject
	lateinit var historyRepository: HistoryRepository

	override suspend fun IntentJobContext.processIntent(intent: Intent) {
		when (intent.action) {
			ACTION_PREFETCH_DETAILS -> prefetchDetails(
				manga = intent.getParcelableExtraCompat<ParcelableMedia>(EXTRA_MANGA)?.manga
					?: return,
			)

			ACTION_PREFETCH_PAGES -> prefetchPages(
				chapter = intent.getParcelableExtraCompat<ParcelableEpisode>(EXTRA_CHAPTER)?.chapter
					?: return,
			)

			ACTION_PREFETCH_LAST -> prefetchLast()
		}
	}

	override fun IntentJobContext.onError(error: Throwable) = Unit

	private suspend fun prefetchDetails(manga: Media) {
		val source = mediaRepositoryFactory.create(manga.source)
		runCatchingCancellable { source.getDetails(manga) }
	}

	private suspend fun prefetchPages(chapter: Episode) {
		val source = mediaRepositoryFactory.create(chapter.source)
		runCatchingCancellable { source.getPages(chapter) }
	}

	private suspend fun prefetchLast() {
		val last = historyRepository.getLastOrNull() ?: return
		if (last.isLocal) return
		val repo = mediaRepositoryFactory.create(last.source)
		val details = runCatchingCancellable { repo.getDetails(last) }.getOrNull() ?: return
		val episodes = details.episodes
		if (episodes.isNullOrEmpty()) {
			return
		}
		val history = historyRepository.getOne(last)
		val chapter = if (history == null) {
			episodes.firstOrNull()
		} else {
			episodes.findById(history.episodeId) ?: episodes.firstOrNull()
		} ?: return
		runCatchingCancellable { repo.getPages(chapter) }
	}

	companion object {

		private const val EXTRA_MANGA = "manga"
		private const val EXTRA_CHAPTER = "manga"
		private const val ACTION_PREFETCH_DETAILS = "details"
		private const val ACTION_PREFETCH_PAGES = "pages"
		private const val ACTION_PREFETCH_LAST = "last"

		fun prefetchDetails(context: Context, manga: Media) {
			if (!isPrefetchAvailable(context, manga.source)) return
			val intent = Intent(context, MediaPrefetchService::class.java)
			intent.action = ACTION_PREFETCH_DETAILS
			intent.putExtra(EXTRA_MANGA, ParcelableMedia(manga))
			tryStart(context, intent)
		}

		fun prefetchPages(context: Context, chapter: Episode) {
			if (!isPrefetchAvailable(context, chapter.source)) return
			val intent = Intent(context, MediaPrefetchService::class.java)
			intent.action = ACTION_PREFETCH_PAGES
			intent.putExtra(EXTRA_CHAPTER, ParcelableEpisode(chapter))
			tryStart(context, intent)
		}

		fun prefetchLast(context: Context) {
			if (!isPrefetchAvailable(context, null)) return
			val intent = Intent(context, MediaPrefetchService::class.java)
			intent.action = ACTION_PREFETCH_LAST
			tryStart(context, intent)
		}

		private fun isPrefetchAvailable(context: Context, source: MediaSource?): Boolean {
			if (source == LocalMediaSource || context.isPowerSaveMode()) {
				return false
			}
			val entryPoint = EntryPointAccessors.fromApplication(
				context,
				PrefetchCompanionEntryPoint::class.java,
			)
			return entryPoint.settings.isContentPrefetchEnabled
		}

		private fun tryStart(context: Context, intent: Intent) {
			try {
				context.startService(intent)
			} catch (e: IllegalStateException) {
				// probably app is in background
				e.printStackTraceDebug()
			}
		}
	}
}
