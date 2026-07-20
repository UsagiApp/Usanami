package org.draken.usanami.local.data

import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toCollection
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.util.AlphanumComparator
import org.draken.usanami.core.util.ext.deleteAwait
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.takeIfWriteable
import org.draken.usanami.core.util.ext.withChildren
import org.draken.usanami.local.data.index.LocalMediaIndex
import org.draken.usanami.local.data.input.LocalMediaParser
import org.draken.usanami.local.data.output.LocalMediaOutput
import org.draken.usanami.local.data.output.LocalMediaUtil
import org.draken.usanami.local.domain.MediaLock
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.ContentRating
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.MediaTag
import tsuki.model.SortOrder
import tsuki.util.levenshteinDistance
import tsuki.util.mapToSet
import tsuki.util.runCatchingCancellable
import java.io.File
import java.util.EnumSet
import javax.inject.Inject
import javax.inject.Singleton

private const val MAX_PARALLELISM = 4
private const val FILENAME_SKIP = ".notamanga"

@Singleton
class LocalMediaRepository @Inject constructor(
	private val storageManager: LocalStorageManager,
	private val localMediaIndex: LocalMediaIndex,
	@LocalStorageChanges private val localStorageChanges: MutableSharedFlow<LocalMedia?>,
	private val settings: AppSettings,
	private val lock: MediaLock,
) : MediaRepository {

	override val source = LocalMediaSource

	override val filterCapabilities: MediaListFilterCapabilities
		get() = MediaListFilterCapabilities(
			isMultipleTagsSupported = true,
			isTagsExclusionSupported = true,
			isSearchSupported = true,
			isSearchWithFiltersSupported = true,
		)

	override val sortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.ALPHABETICAL,
		SortOrder.RATING,
		SortOrder.NEWEST,
		SortOrder.RELEVANCE,
	)

	override var defaultSortOrder: SortOrder
		get() = settings.localListOrder
		set(value) {
			settings.localListOrder = value
		}

	override suspend fun getFilterOptions() = MediaListFilterOptions(
		availableTags = localMediaIndex.getAvailableTags(
			skipNsfw = settings.isNsfwContentDisabled,
		).mapToSet { MediaTag(title = it, key = it, source = source) },
		availableContentRating = if (!settings.isNsfwContentDisabled) {
			EnumSet.of(ContentRating.SAFE, ContentRating.ADULT)
		} else {
			emptySet()
		},
	)

	override suspend fun getList(offset: Int, order: SortOrder?, filter: MediaListFilter?): List<Media> {
		if (offset > 0) {
			return emptyList()
		}
		val list = getRawList()
		if (settings.isNsfwContentDisabled) {
			list.removeAll { it.manga.isNsfw() }
		}
		if (filter != null) {
			val query = filter.query
			if (!query.isNullOrEmpty()) {
				list.retainAll { x -> x.isMatchesQuery(query) }
			}
			if (filter.tags.isNotEmpty()) {
				list.retainAll { x -> x.containsTags(filter.tags.mapToSet { it.title }) }
			}
			if (filter.tagsExclude.isNotEmpty()) {
				list.removeAll { x -> x.containsAnyTag(filter.tagsExclude.mapToSet { it.title }) }
			}
			filter.contentRating.singleOrNull()?.let { contentRating ->
				val isNsfw = contentRating == ContentRating.ADULT
				list.retainAll { it.manga.isNsfw() == isNsfw }
			}
			if (!query.isNullOrEmpty() && order == SortOrder.RELEVANCE) {
				list.sortBy { it.manga.title.levenshteinDistance(query) }
			}
		}
		when (order) {
			SortOrder.ALPHABETICAL -> list.sortWith(compareBy(AlphanumComparator()) { x -> x.manga.title })
			SortOrder.RATING -> list.sortByDescending { it.manga.rating }
			SortOrder.NEWEST,
			SortOrder.UPDATED -> list.sortWith(compareBy({ -it.createdAt }, { it.manga.id }))

			else -> Unit
		}
		return list.unwrap()
	}

	override suspend fun getDetails(manga: Media): Media = when {
		!manga.isLocal -> requireNotNull(findSavedMedia(manga, withDetails = true)?.manga) {
			"Media is not local or saved"
		}

		else -> LocalMediaParser(manga.url.toUri()).getMedia(withDetails = true).manga
	}

	override suspend fun getPages(chapter: Episode): List<MediaPage> {
		return LocalMediaParser(chapter.url.toUri()).getPages(chapter)
	}

	suspend fun delete(manga: Media): Boolean {
		val file = manga.url.toUri().toFile()
		val result = file.deleteAwait()
		if (result) {
			localMediaIndex.delete(manga.id)
			localStorageChanges.emit(null)
		}
		return result
	}

	suspend fun deleteEpisodes(manga: Media, ids: Set<Long>) = lock.withLock(manga) {
		val subject = if (manga.isLocal) manga else checkNotNull(findSavedMedia(manga, withDetails = false)) {
			"Media is not stored on local storage"
		}.manga
		LocalMediaUtil(subject).deleteEpisodes(ids)
		val updated = getDetails(subject)
		localStorageChanges.emit(LocalMedia(updated))
	}

	suspend fun getRemoteMedia(localMedia: Media): Media? {
		return runCatchingCancellable {
			LocalMediaParser(localMedia.url.toUri()).getMediaInfo()?.takeUnless { it.isLocal }
		}.onFailure {
			it.printStackTraceDebug()
		}.getOrNull()
	}

	suspend fun findSavedMedia(remoteMedia: Media, withDetails: Boolean = true): LocalMedia? = runCatchingCancellable {
		// very fast path
		localMediaIndex.get(remoteMedia.id, withDetails)?.let { cached ->
			return@runCatchingCancellable cached
		}
		// fast path
		LocalMediaParser.find(storageManager.getReadableDirs(), remoteMedia)?.let {
			return it.getMedia(withDetails)
		}
		// slow path
		val files = getAllFiles()
		return channelFlow {
			for (file in files) {
				launch {
					val mangaInput = LocalMediaParser.getOrNull(file)
					runCatchingCancellable {
						val mangaInfo = mangaInput?.getMediaInfo()
						if (mangaInfo != null && mangaInfo.id == remoteMedia.id) {
							send(mangaInput)
						}
					}.onFailure {
						it.printStackTraceDebug()
					}
				}
			}
		}.firstOrNull()?.getMedia(withDetails)
	}.onSuccess { x: LocalMedia? ->
		if (x != null) {
			localMediaIndex.put(x)
		}
	}.onFailure {
		it.printStackTraceDebug()
	}.getOrNull()

	override suspend fun getPageUrl(page: MediaPage) = page.url

	override suspend fun getRelated(seed: Media): List<Media> = emptyList()

	suspend fun getOutputDir(manga: Media, fallback: File?): File? {
		val defaultDir = fallback?.takeIfWriteable() ?: storageManager.getDefaultWriteableDir()
		if (defaultDir != null && LocalMediaOutput.get(defaultDir, manga) != null) {
			return defaultDir
		}
		return storageManager.getWriteableDirs()
			.firstOrNull {
				LocalMediaOutput.get(it, manga) != null
			} ?: defaultDir
	}

	suspend fun cleanup(): Boolean {
		if (lock.isNotEmpty()) {
			return false
		}
		val dirs = storageManager.getWriteableDirs()
		runInterruptible(Dispatchers.IO) {
			val filter = TempFileFilter()
			dirs.forEach { dir ->
				dir.withChildren { children ->
					children.forEach { child ->
						if (filter.accept(child)) {
							child.deleteRecursively()
						}
					}
				}
			}
		}
		return true
	}

	fun getRawListAsFlow(): Flow<LocalMedia> = channelFlow {
		val files = getAllFiles()
		val dispatcher = Dispatchers.IO.limitedParallelism(MAX_PARALLELISM)
		for (file in files) {
			launch(dispatcher) {
				runCatchingCancellable {
					LocalMediaParser.getOrNull(file)?.getMedia(withDetails = false)
				}.onFailure { e ->
					e.printStackTraceDebug()
				}.onSuccess { m ->
					if (m != null) send(m)
				}
			}
		}
	}

	private suspend fun getRawList(): ArrayList<LocalMedia> = getRawListAsFlow().toCollection(ArrayList())

	private suspend fun getAllFiles() = storageManager.getReadableDirs()
		.asSequence()
		.flatMap { dir ->
			dir.withChildren { children -> children.filterNot { it.isHidden || it.shouldSkip() }.toList() }
		}

	private fun Collection<LocalMedia>.unwrap(): List<Media> = map { it.manga }

	private fun File.shouldSkip(): Boolean = isDirectory && File(this, FILENAME_SKIP).exists()
}
