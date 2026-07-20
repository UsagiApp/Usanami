package org.draken.usanami.list.domain

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.IntDef
import androidx.collection.MutableScatterSet
import androidx.collection.ScatterSet
import dagger.Reusable
import dagger.hilt.android.qualifiers.ApplicationContext
import org.draken.usanami.R
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.ListMode
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.core.ui.widgets.ChipsView
import org.draken.usanami.favourites.domain.FavouritesRepository
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.list.ui.model.MediaCompactListModel
import org.draken.usanami.list.ui.model.MediaDetailedListModel
import org.draken.usanami.list.ui.model.MediaGridModel
import org.draken.usanami.list.ui.model.MediaListModel
import org.draken.usanami.local.data.index.LocalMediaIndex
import tsuki.model.Media
import tsuki.model.MediaTag
import org.draken.usanami.tracker.domain.TrackingRepository
import org.draken.usanami.tracker.domain.model.TrackingLogItem
import org.draken.usanami.tracker.ui.feed.model.FeedItem
import javax.inject.Inject

@Reusable
class MediaListMapper @Inject constructor(
	@ApplicationContext context: Context,
	private val settings: AppSettings,
	private val trackingRepository: TrackingRepository,
	private val historyRepository: HistoryRepository,
	private val favouritesRepository: FavouritesRepository,
	private val localMediaIndex: LocalMediaIndex,
	private val dataRepository: MediaDataRepository,
) {

	private val dict by lazy { readTagsDict(context) }

	suspend fun toListModelList(
		manga: Collection<Media>,
		mode: ListMode,
		@Flags flags: Int = DEFAULTS,
	): List<MediaListModel> = ArrayList<MediaListModel>(manga.size).apply {
		toListModelList(
			destination = this,
			manga = manga,
			mode = mode,
			flags = flags,
		)
	}

	suspend fun toListModelList(
		destination: MutableCollection<in MediaListModel>,
		manga: Collection<Media>,
		mode: ListMode,
		@Flags flags: Int = DEFAULTS,
	) {
		val options = getOptions(flags)
		val overrides = dataRepository.getOverrides()
		manga.mapTo(destination) {
			toListModelImpl(it, mode, options, overrides[it.id])
		}
	}

	suspend fun toListModel(
		manga: Media,
		mode: ListMode,
		@Flags flags: Int = DEFAULTS,
	): MediaListModel = toListModelImpl(
		manga = manga,
		mode = mode,
		options = getOptions(flags),
		override = dataRepository.getOverride(manga.id),
	)

	suspend fun toFeedItem(logItem: TrackingLogItem) = FeedItem(
		id = logItem.id,
		override = dataRepository.getOverride(logItem.manga.id),
		count = logItem.episodes.size,
		manga = logItem.manga,
		isNew = logItem.isNew,
	)

	fun mapTags(tags: Collection<MediaTag>) = tags.map {
		ChipsView.ChipModel(
			tint = getTagTint(it),
			title = it.title,
			data = it,
		)
	}

	private suspend fun toCompactListModel(
		manga: Media,
		@Options options: Int,
		override: MediaOverride?,
	) = MediaCompactListModel(
		manga = manga,
		override = override,
		subtitle = manga.tags.joinToString(", ") { it.title },
		counter = getCounter(manga.id, options),
	)

	private suspend fun toDetailedListModel(
		manga: Media,
		@Options options: Int,
		override: MediaOverride?,
	) = MediaDetailedListModel(
		subtitle = manga.altTitles.firstOrNull(),
		manga = manga,
		override = override,
		counter = getCounter(manga.id, options),
		progress = getProgress(manga.id, options),
		isFavorite = isFavorite(manga.id, options),
		isSaved = isSaved(manga.id, options),
		tags = mapTags(manga.tags),
	)

	private suspend fun toGridModel(
		manga: Media,
		@Options options: Int,
		override: MediaOverride?,
		isTitleHidden: Boolean
	) = MediaGridModel(
		manga = manga,
		override = override,
		counter = getCounter(manga.id, options),
		progress = getProgress(manga.id, options),
		isFavorite = isFavorite(manga.id, options),
		isSaved = isSaved(manga.id, options),
		isTitleHidden = isTitleHidden,
	)

	private suspend fun toListModelImpl(
		manga: Media,
		mode: ListMode,
		@Options options: Int,
		override: MediaOverride?,
	): MediaListModel = when (mode) {
		ListMode.LIST -> toCompactListModel(manga, options, override)
		ListMode.DETAILED_LIST -> toDetailedListModel(manga, options, override)
		ListMode.GRID -> toGridModel(manga, options, override, false)
		ListMode.COVER_ONLY -> toGridModel(manga, options, override, true)
	}

	private suspend fun getCounter(mediaId: Long, @Options options: Int): Int {
		return if (settings.isTrackerEnabled) {
			trackingRepository.getNewEpisodesCount(mediaId)
		} else {
			0
		}
	}

	private suspend fun getProgress(mediaId: Long, @Options options: Int): ReadingProgress? {
		return if (options.isBadgeEnabled(PROGRESS)) {
			historyRepository.getProgress(mediaId, settings.progressIndicatorMode)
		} else {
			null
		}
	}

	private suspend fun isFavorite(mediaId: Long, @Options options: Int): Boolean {
		return options.isBadgeEnabled(FAVORITE) && favouritesRepository.isFavorite(mediaId)
	}

	private suspend fun isSaved(mediaId: Long, @Options options: Int): Boolean {
		return options.isBadgeEnabled(SAVED) && mediaId in localMediaIndex
	}

	@ColorRes
	private fun getTagTint(tag: MediaTag): Int {
		return if (settings.isTagsWarningsEnabled && tag.title.lowercase() in dict) {
			R.color.warning
		} else {
			0
		}
	}

	private fun readTagsDict(context: Context): ScatterSet<String> =
		context.resources.openRawResource(R.raw.tags_warnlist).use {
			val set = MutableScatterSet<String>()
			it.bufferedReader().forEachLine { x ->
				val line = x.trim()
				if (line.isNotEmpty()) {
					set.add(line)
				}
			}
			set.trim()
			set
		}

	private fun Int.isBadgeEnabled(@Options badge: Int) = this and badge == badge

	@Options
	@SuppressLint("WrongConstant")
	private fun getOptions(@Flags flags: Int): Int {
		var options = settings.getMediaListBadges() or PROGRESS
		options = options and flags.inv()
		return options
	}

	@IntDef(DEFAULTS, NO_SAVED, NO_PROGRESS, NO_FAVORITE, flag = true)
	@Retention(AnnotationRetention.SOURCE)
	annotation class Flags

	@IntDef(NONE, SAVED, FAVORITE, PROGRESS)
	@Retention(AnnotationRetention.SOURCE)
	private annotation class Options

	companion object {

		private const val NONE = 0
		private const val SAVED = 1
		private const val PROGRESS = 2
		private const val FAVORITE = 4

		const val DEFAULTS = NONE
		const val NO_SAVED = SAVED
		const val NO_PROGRESS = PROGRESS
		const val NO_FAVORITE = FAVORITE
	}
}
