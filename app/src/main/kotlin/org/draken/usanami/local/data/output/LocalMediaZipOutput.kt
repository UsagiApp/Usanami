package org.draken.usanami.local.data.output

import androidx.annotation.WorkerThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.internal.closeQuietly
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.util.MimeTypes
import org.draken.usanami.core.util.ext.MimeType
import org.draken.usanami.core.util.ext.deleteAwait
import org.draken.usanami.core.util.ext.readText
import org.draken.usanami.core.zip.ZipOutput
import org.draken.usanami.local.data.MediaIndex
import tsuki.model.Media
import tsuki.model.Episode
import java.io.File
import java.util.zip.ZipFile

class LocalMediaZipOutput(
	rootFile: File,
	manga: Media,
) : LocalMediaOutput(rootFile) {

	private val output = ZipOutput(File(rootFile.path + ".tmp"))
	private val index = MediaIndex(null)
	private val mutex = Mutex()

	init {
		if (!manga.isLocal) {
			index.setMediaInfo(manga)
		}
	}

	override suspend fun mergeWithExisting() = mutex.withLock {
		if (rootFile.exists()) {
			runInterruptible(Dispatchers.IO) {
				mergeWith(rootFile)
			}
		}
	}

	override suspend fun addCover(file: File, type: MimeType?) = mutex.withLock {
		val name = buildString {
			append(FILENAME_PATTERN.format(0, 0, 0))
			MimeTypes.getExtension(type)?.let { ext ->
				append('.')
				append(ext)
			}
		}
		runInterruptible(Dispatchers.IO) {
			output.put(name, file)
		}
		index.setCoverEntry(name)
	}

	override suspend fun addPage(chapter: IndexedValue<Episode>, file: File, pageNumber: Int, type: MimeType?) =
		mutex.withLock {
			val name = buildString {
				append(FILENAME_PATTERN.format(chapter.value.branch.hashCode(), chapter.index + 1, pageNumber))
				MimeTypes.getExtension(type)?.let { ext ->
					append('.')
					append(ext)
				}
			}
			runInterruptible(Dispatchers.IO) {
				output.put(name, file)
			}
			index.addEpisode(chapter, null)
		}

	override suspend fun flushEpisode(chapter: Episode): Boolean = false

	override suspend fun finish() = mutex.withLock {
		runInterruptible(Dispatchers.IO) {
			output.use { output ->
				output.put(ENTRY_NAME_INDEX, index.toString())
				output.finish()
			}
		}
		rootFile.deleteAwait()
		output.file.renameTo(rootFile)
		Unit
	}

	override suspend fun cleanup() = mutex.withLock {
		output.file.deleteAwait()
		Unit
	}

	override fun close() {
		output.close()
	}

	@WorkerThread
	private fun mergeWith(other: File) {
		var otherIndex: MediaIndex? = null
		ZipFile(other).use { zip ->
			for (entry in zip.entries()) {
				if (entry.name == ENTRY_NAME_INDEX) {
					otherIndex = MediaIndex(
						zip.getInputStream(entry).use {
							it.reader().readText()
						},
					)
				} else {
					output.copyEntryFrom(zip, entry)
				}
			}
		}
		otherIndex?.getMediaInfo()?.episodes?.withIndex()?.let { episodes ->
			for (chapter in episodes) {
				index.addEpisode(chapter, null)
			}
		}
	}

	companion object {

		private const val FILENAME_PATTERN = "%08d_%04d%04d"

		suspend fun filterEpisodes(file: File, manga: Media, idsToRemove: Set<Long>) =
			runInterruptible(Dispatchers.IO) {
				val subject = LocalMediaZipOutput(file, manga)
				try {
					ZipFile(subject.rootFile).use { zip ->
						val index = MediaIndex(zip.readText(zip.getEntry(ENTRY_NAME_INDEX)))
						idsToRemove.forEach { id -> index.removeEpisode(id) }
						val patterns = requireNotNull(index.getMediaInfo()?.episodes).map {
							index.getEpisodeNamesPattern(it)
						}
						val coverEntryName = index.getCoverEntry()
						for (entry in zip.entries()) {
							when {
								entry.name == ENTRY_NAME_INDEX -> {
									subject.output.put(ENTRY_NAME_INDEX, index.toString())
								}

								entry.isDirectory -> {
									subject.output.addDirectory(entry.name)
								}

								entry.name == coverEntryName -> {
									subject.output.copyEntryFrom(zip, entry)
								}

								else -> {
									val name = entry.name.substringBefore('.')
									if (patterns.any { it.matches(name) }) {
										subject.output.copyEntryFrom(zip, entry)
									}
								}
							}
						}
						subject.output.finish()
						subject.output.close()
						subject.rootFile.delete()
						subject.output.file.renameTo(subject.rootFile)
					}
				} catch (e: Throwable) {
					subject.closeQuietly()
					try {
						subject.output.file.delete()
					} catch (e2: Throwable) {
						e.addSuppressed(e2)
					}
					throw e
				}
			}
	}
}
