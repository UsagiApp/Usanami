package org.draken.usanami.local.domain

import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.local.data.LocalMediaRepository
import tsuki.model.Media
import tsuki.util.runCatchingCancellable
import java.io.IOException
import javax.inject.Inject

class DeleteLocalMediaUseCase @Inject constructor(
	private val localMediaRepository: LocalMediaRepository,
	private val historyRepository: HistoryRepository,
) {

	suspend operator fun invoke(manga: Media) {
		val victim = if (manga.isLocal) manga else localMediaRepository.findSavedMedia(manga)?.manga
		checkNotNull(victim) { "Cannot find saved manga for ${manga.title}" }
		val original = if (manga.isLocal) localMediaRepository.getRemoteMedia(manga) else manga
		localMediaRepository.delete(victim) || throw IOException("Unable to delete file")
		runCatchingCancellable {
			historyRepository.deleteOrSwap(victim, original)
		}.onFailure {
			it.printStackTraceDebug()
		}
	}

	suspend operator fun invoke(ids: Set<Long>) {
		val list = localMediaRepository.getList(0, null, null)
		var removed = 0
		for (manga in list) {
			if (manga.id in ids) {
				invoke(manga)
				removed++
			}
		}
		check(removed == ids.size) {
			"Removed $removed files but ${ids.size} requested"
		}
	}
}
