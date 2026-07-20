package org.draken.usanami.local.data.index

import android.content.Context
import androidx.core.content.edit
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.data.input.LocalMediaParser
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.util.runCatchingCancellable
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class LocalMediaIndex @Inject constructor(
	private val mediaDataRepository: MediaDataRepository,
	private val db: MediaDatabase,
	@ApplicationContext context: Context,
	private val localMediaRepositoryProvider: Provider<LocalMediaRepository>,
) : FlowCollector<LocalMedia?> {

	private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
	private val mutex = Mutex()

	private var currentVersion: Int
		get() = prefs.getInt(KEY_VERSION, 0)
		set(value) = prefs.edit { putInt(KEY_VERSION, value) }

	override suspend fun emit(value: LocalMedia?) {
		if (value != null) {
			put(value)
		}
	}

	suspend fun update() = mutex.withLock {
		db.withTransaction {
			val dao = db.getLocalMediaIndexDao()
			dao.clear()
			localMediaRepositoryProvider.get()
				.getRawListAsFlow()
				.collect { upsert(it) }
		}
		currentVersion = VERSION
	}

	suspend fun updateIfRequired() {
		if (isUpdateRequired()) {
			update()
		}
	}

	suspend fun get(mediaId: Long, withDetails: Boolean): LocalMedia? {
		updateIfRequired()
		var path = db.getLocalMediaIndexDao().findPath(mediaId)
		if (path == null && mutex.isLocked) { // wait for updating complete
			path = mutex.withLock { db.getLocalMediaIndexDao().findPath(mediaId) }
		}
		if (path == null) {
			return null
		}
		return runCatchingCancellable {
			LocalMediaParser(File(path)).getMedia(withDetails)
		}.onFailure {
			it.printStackTraceDebug()
		}.getOrNull()
	}

	suspend operator fun contains(mediaId: Long): Boolean {
		return db.getLocalMediaIndexDao().findPath(mediaId) != null
	}

	suspend fun put(manga: LocalMedia) = mutex.withLock {
		db.withTransaction {
			upsert(manga)
		}
	}

	suspend fun delete(mediaId: Long) {
		db.getLocalMediaIndexDao().delete(mediaId)
	}

	suspend fun getAvailableTags(skipNsfw: Boolean): List<String> {
		val dao = db.getLocalMediaIndexDao()
		return if (skipNsfw) {
			dao.findTags(isNsfw = false)
		} else {
			dao.findTags()
		}
	}

	private suspend fun upsert(manga: LocalMedia) {
		mediaDataRepository.storeMedia(manga.manga, replaceExisting = true)
		db.getLocalMediaIndexDao().upsert(manga.toEntity())
	}

	private fun LocalMedia.toEntity() = LocalMediaIndexEntity(
		mediaId = manga.id,
		path = file.path,
	)

	private fun isUpdateRequired() = currentVersion < VERSION

	companion object {

		private const val PREF_NAME = "_local_index"
		private const val KEY_VERSION = "ver"
		private const val VERSION = 1
	}
}
