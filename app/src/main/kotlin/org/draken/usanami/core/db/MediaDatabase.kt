package org.draken.usanami.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.InvalidationTracker
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.draken.usanami.bookmarks.data.BookmarkEntity
import org.draken.usanami.bookmarks.data.BookmarksDao
import org.draken.usanami.core.db.dao.EpisodesDao
import org.draken.usanami.core.db.dao.MediaDao
import org.draken.usanami.core.db.dao.MediaSourcesDao
import org.draken.usanami.core.db.dao.PreferencesDao
import org.draken.usanami.core.db.dao.TagsDao
import org.draken.usanami.core.db.dao.TrackLogsDao
import org.draken.usanami.core.db.entity.EpisodeEntity
import org.draken.usanami.core.db.entity.MediaEntity
import org.draken.usanami.core.db.entity.MediaPrefsEntity
import org.draken.usanami.core.db.entity.MediaSourceEntity
import org.draken.usanami.core.db.entity.MediaTagsEntity
import org.draken.usanami.core.db.entity.TagEntity
import org.draken.usanami.core.db.migrations.Migration10To11
import org.draken.usanami.core.db.migrations.Migration11To12
import org.draken.usanami.core.db.migrations.Migration12To13
import org.draken.usanami.core.db.migrations.Migration13To14
import org.draken.usanami.core.db.migrations.Migration14To15
import org.draken.usanami.core.db.migrations.Migration15To16
import org.draken.usanami.core.db.migrations.Migration16To17
import org.draken.usanami.core.db.migrations.Migration17To18
import org.draken.usanami.core.db.migrations.Migration18To19
import org.draken.usanami.core.db.migrations.Migration19To20
import org.draken.usanami.core.db.migrations.Migration1To2
import org.draken.usanami.core.db.migrations.Migration20To21
import org.draken.usanami.core.db.migrations.Migration21To22
import org.draken.usanami.core.db.migrations.Migration22To23
import org.draken.usanami.core.db.migrations.Migration23To24
import org.draken.usanami.core.db.migrations.Migration24To23
import org.draken.usanami.core.db.migrations.Migration24To25
import org.draken.usanami.core.db.migrations.Migration25To26
import org.draken.usanami.core.db.migrations.Migration26To27
import org.draken.usanami.core.db.migrations.Migration2To3
import org.draken.usanami.core.db.migrations.Migration3To4
import org.draken.usanami.core.db.migrations.Migration4To5
import org.draken.usanami.core.db.migrations.Migration5To6
import org.draken.usanami.core.db.migrations.Migration6To7
import org.draken.usanami.core.db.migrations.Migration7To8
import org.draken.usanami.core.db.migrations.Migration8To9
import org.draken.usanami.core.db.migrations.Migration9To10
import org.draken.usanami.core.util.ext.processLifecycleScope
import org.draken.usanami.favourites.data.FavouriteCategoriesDao
import org.draken.usanami.favourites.data.FavouriteCategoryEntity
import org.draken.usanami.favourites.data.FavouriteEntity
import org.draken.usanami.favourites.data.FavouritesDao
import org.draken.usanami.history.data.HistoryDao
import org.draken.usanami.history.data.HistoryEntity
import org.draken.usanami.local.data.index.LocalMediaIndexDao
import org.draken.usanami.local.data.index.LocalMediaIndexEntity
import org.draken.usanami.scrobbling.common.data.ScrobblingDao
import org.draken.usanami.scrobbling.common.data.ScrobblingEntity
import org.draken.usanami.stats.data.StatsDao
import org.draken.usanami.stats.data.StatsEntity
import org.draken.usanami.suggestions.data.SuggestionDao
import org.draken.usanami.suggestions.data.SuggestionEntity
import org.draken.usanami.tracker.data.TrackEntity
import org.draken.usanami.tracker.data.TrackLogEntity
import org.draken.usanami.tracker.data.TracksDao

const val DATABASE_VERSION = 27

@Database(
	entities = [
		MediaEntity::class, TagEntity::class, HistoryEntity::class, MediaTagsEntity::class, EpisodeEntity::class,
		FavouriteCategoryEntity::class, FavouriteEntity::class, MediaPrefsEntity::class, TrackEntity::class,
		TrackLogEntity::class, SuggestionEntity::class, BookmarkEntity::class, ScrobblingEntity::class,
		MediaSourceEntity::class, StatsEntity::class, LocalMediaIndexEntity::class,
	],
	version = DATABASE_VERSION,
)
abstract class MediaDatabase : RoomDatabase() {

	abstract fun getHistoryDao(): HistoryDao

	abstract fun getTagsDao(): TagsDao

	abstract fun getMediaDao(): MediaDao

	abstract fun getFavouritesDao(): FavouritesDao

	abstract fun getPreferencesDao(): PreferencesDao

	abstract fun getFavouriteCategoriesDao(): FavouriteCategoriesDao

	abstract fun getTracksDao(): TracksDao

	abstract fun getTrackLogsDao(): TrackLogsDao

	abstract fun getSuggestionDao(): SuggestionDao

	abstract fun getBookmarksDao(): BookmarksDao

	abstract fun getScrobblingDao(): ScrobblingDao

	abstract fun getSourcesDao(): MediaSourcesDao

	abstract fun getStatsDao(): StatsDao

	abstract fun getLocalMediaIndexDao(): LocalMediaIndexDao

	abstract fun getEpisodesDao(): EpisodesDao
}

fun getDatabaseMigrations(context: Context): Array<Migration> = arrayOf(
	Migration1To2(),
	Migration2To3(),
	Migration3To4(),
	Migration4To5(),
	Migration5To6(),
	Migration6To7(),
	Migration7To8(),
	Migration8To9(),
	Migration9To10(),
	Migration10To11(),
	Migration11To12(),
	Migration12To13(),
	Migration13To14(),
	Migration14To15(),
	Migration15To16(),
	Migration16To17(context),
	Migration17To18(),
	Migration18To19(),
	Migration19To20(),
	Migration20To21(),
	Migration21To22(),
	Migration22To23(),
	Migration23To24(),
	Migration24To23(),
	Migration24To25(),
	Migration25To26(),
	Migration26To27(),
)

fun MediaDatabase(context: Context): MediaDatabase = Room
	.databaseBuilder(context, MediaDatabase::class.java, "usagi-db")
	.addMigrations(*getDatabaseMigrations(context))
	.addCallback(DatabasePrePopulateCallback(context.resources))
	.build()

fun InvalidationTracker.removeObserverAsync(observer: InvalidationTracker.Observer) {
	val scope = processLifecycleScope
	if (scope.isActive) {
		processLifecycleScope.launch(Dispatchers.Default, CoroutineStart.ATOMIC) {
			removeObserver(observer)
		}
	}
}
