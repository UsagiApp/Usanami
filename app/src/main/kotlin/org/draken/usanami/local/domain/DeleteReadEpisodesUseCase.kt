package org.draken.usanami.local.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.draken.usanami.core.model.ids
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.history.data.HistoryRepository
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.util.findById
import tsuki.util.recoverCatchingCancellable
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class DeleteReadEpisodesUseCase @Inject constructor(
	private val localMediaRepository: LocalMediaRepository,
	private val historyRepository: HistoryRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {

	suspend operator fun invoke(manga: Media): Int {
		val localMedia = if (manga.isLocal) {
			LocalMedia(manga)
		} else {
			checkNotNull(localMediaRepository.findSavedMedia(manga)) { "Cannot find local manga" }
		}
		val task = getDeletionTask(localMedia) ?: return 0
		localMediaRepository.deleteEpisodes(task.manga.manga, task.chaptersIds)
		return task.chaptersIds.size
	}

	suspend operator fun invoke(): Int {
		val list = localMediaRepository.getList(0, null, null)
		if (list.isEmpty()) {
			return 0
		}
		return channelFlow {
			for (manga in list) {
				launch(Dispatchers.Default) {
					val task = runCatchingCancellable {
						getDeletionTask(LocalMedia(manga))
					}.onFailure {
						it.printStackTraceDebug()
					}.getOrNull()
					if (task != null) {
						send(task)
					}
				}
			}
		}.buffer().map {
			runCatchingCancellable {
				localMediaRepository.deleteEpisodes(it.manga.manga, it.chaptersIds)
				it.chaptersIds.size
			}.onFailure {
				it.printStackTraceDebug()
			}.getOrDefault(0)
		}.fold(0) { acc, x -> acc + x }
	}

	private suspend fun getDeletionTask(manga: LocalMedia): DeletionTask? {
		val history = historyRepository.getOne(manga.manga) ?: return null
		val episodes = getAllEpisodes(manga)
		if (episodes.isEmpty()) {
			return null
		}
		val branch = (episodes.findById(history.episodeId) ?: return null).branch
		val filteredEpisodes = episodes.filter { x -> x.branch == branch }.takeWhile { it.id != history.episodeId }
		return if (filteredEpisodes.isEmpty()) {
			null
		} else {
			DeletionTask(
				manga = manga,
				chaptersIds = filteredEpisodes.ids(),
			)
		}
	}

	private suspend fun getAllEpisodes(manga: LocalMedia): List<Episode> = runCatchingCancellable {
		val remoteMedia = checkNotNull(localMediaRepository.getRemoteMedia(manga.manga))
		checkNotNull(mediaRepositoryFactory.create(remoteMedia.source).getDetails(remoteMedia).episodes)
	}.recoverCatchingCancellable {
		checkNotNull(
			manga.manga.episodes.let {
				if (it.isNullOrEmpty()) {
					localMediaRepository.getDetails(manga.manga).episodes
				} else {
					it
				}
			},
		)
	}.getOrDefault(manga.manga.episodes.orEmpty())

	private class DeletionTask(
		val manga: LocalMedia,
		val chaptersIds: Set<Long>,
	)
}
