package org.draken.usanami.reader.ui

import android.net.Uri
import tsuki.model.Media
import tsuki.model.MediaPage
import java.io.File
import javax.inject.Inject

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality,
 * so saving pages is a no-op until a video-frame equivalent exists.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
class PageSaveHelper private constructor() {

	class Factory @Inject constructor() {
		fun create(owner: Any): PageSaveHelper = PageSaveHelper()
	}

	data class Task(
		val manga: Media,
		val episodeId: Long,
		val pageNumber: Int,
		val page: MediaPage,
	)

	suspend fun save(tasks: Collection<Task>): Collection<Uri> = emptyList()

	suspend fun saveToTempFile(task: Task): File {
		throw UnsupportedOperationException("Reader feature removed")
	}
}
