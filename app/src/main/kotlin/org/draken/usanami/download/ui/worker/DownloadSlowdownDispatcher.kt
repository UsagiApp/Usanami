package org.draken.usanami.download.ui.worker

import android.os.SystemClock
import androidx.collection.MutableObjectLongMap
import kotlinx.coroutines.delay
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.parser.MediaParserRepository
import tsuki.model.MediaSource
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadSlowdownDispatcher @Inject constructor(
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {
	private val timeMap = MutableObjectLongMap<MediaSource>()
	private val defaultDelay = 1_600L

	suspend fun delay(source: MediaSource) {
		val repo = mediaRepositoryFactory.create(source) as? MediaParserRepository ?: return
		if (!repo.isSlowdownEnabled()) {
			return
		}
		val lastRequest = synchronized(timeMap) {
			val res = timeMap.getOrDefault(source, 0L)
			timeMap[source] = SystemClock.elapsedRealtime()
			res
		}
		if (lastRequest != 0L) {
			delay(lastRequest + defaultDelay - SystemClock.elapsedRealtime())
		}
	}
}
