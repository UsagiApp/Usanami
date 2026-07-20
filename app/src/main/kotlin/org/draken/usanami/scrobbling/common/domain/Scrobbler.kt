package org.draken.usanami.scrobbling.common.domain

import androidx.annotation.FloatRange
import androidx.collection.LongSparseArray
import androidx.collection.getOrElse
import androidx.core.text.parseAsHtml
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.util.ext.findKeyByValue
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.sanitize
import tsuki.model.Media
import tsuki.util.findById
import tsuki.util.runCatchingCancellable
import org.draken.usanami.scrobbling.common.data.ScrobblerRepository
import org.draken.usanami.scrobbling.common.data.ScrobblingEntity
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerMedia
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerMediaInfo
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerUser
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingInfo
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingStatus
import java.util.EnumMap

abstract class Scrobbler(
	protected val db: MediaDatabase,
	val scrobblerService: ScrobblerService,
	private val repository: ScrobblerRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
) {

	private val infoCache = LongSparseArray<ScrobblerMediaInfo>()
	protected val statuses = EnumMap<ScrobblingStatus, String>(ScrobblingStatus::class.java)

	val user: Flow<ScrobblerUser> = flow {
		repository.cachedUser?.let {
			emit(it)
		}
		runCatchingCancellable {
			repository.loadUser()
		}.onSuccess {
			emit(it)
		}.onFailure {
			it.printStackTraceDebug()
		}
	}

	val isEnabled: Boolean
		get() = repository.isAuthorized

	suspend fun authorize(authCode: String): ScrobblerUser {
		repository.authorize(authCode)
		return repository.loadUser()
	}

	fun logout() {
		repository.logout()
	}

	suspend fun findMedia(query: String, offset: Int): List<ScrobblerMedia> {
		return repository.findMedia(query, offset)
	}

	suspend fun linkMedia(mediaId: Long, targetId: Long) {
		repository.createRate(mediaId, targetId)
	}

	suspend fun scrobble(manga: Media, episodeId: Long) {
		var episodes = manga.episodes
		if (episodes.isNullOrEmpty()) {
			episodes = mediaRepositoryFactory.create(manga.source).getDetails(manga).episodes
		}
		requireNotNull(episodes)
		val chapter = checkNotNull(episodes.findById(episodeId)) {
			"Episode $episodeId not found in this media"
		}
		val number = if (chapter.number > 0f) {
			chapter.number.toInt()
		} else {
			episodes = episodes.filter { x -> x.branch == chapter.branch }
			episodes.indexOf(chapter) + 1
		}
		val entity = db.getScrobblingDao().find(scrobblerService.id, manga.id) ?: return
		repository.updateRate(entity.id, entity.mediaId, number)
	}

	suspend fun getScrobblingInfoOrNull(mediaId: Long): ScrobblingInfo? {
		val entity = db.getScrobblingDao().find(scrobblerService.id, mediaId) ?: return null
		return entity.toScrobblingInfo()
	}

	abstract suspend fun updateScrobblingInfo(
		mediaId: Long,
		@FloatRange(from = 0.0, to = 1.0) rating: Float,
		status: ScrobblingStatus?,
		comment: String?,
	)

	fun observeScrobblingInfo(mediaId: Long): Flow<ScrobblingInfo?> {
		return db.getScrobblingDao().observe(scrobblerService.id, mediaId)
			.map { it?.toScrobblingInfo() }
	}

	fun observeAllScrobblingInfo(): Flow<List<ScrobblingInfo>> {
		return db.getScrobblingDao().observe(scrobblerService.id)
			.map { entities ->
				coroutineScope {
					entities.map {
						async {
							it.toScrobblingInfo()
						}
					}.awaitAll()
				}.filterNotNull()
			}
	}

	suspend fun unregisterScrobbling(mediaId: Long) {
		repository.unregister(mediaId)
	}

	protected suspend fun getMediaInfo(id: Long): ScrobblerMediaInfo {
		return repository.getMediaInfo(id)
	}

	private suspend fun ScrobblingEntity.toScrobblingInfo(): ScrobblingInfo? {
		val mangaInfo = infoCache.getOrElse(targetId) {
			runCatchingCancellable {
				getMediaInfo(targetId)
			}.onFailure {
				it.printStackTraceDebug()
			}.onSuccess {
				infoCache.put(targetId, it)
			}.getOrNull() ?: return null
		}
		return ScrobblingInfo(
			scrobbler = scrobblerService,
			mediaId = mediaId,
			targetId = targetId,
			status = statuses.findKeyByValue(status),
			chapter = chapter,
			comment = comment,
			rating = rating,
			title = mangaInfo.name,
			coverUrl = mangaInfo.cover,
			description = mangaInfo.descriptionHtml.parseAsHtml().sanitize(),
			externalUrl = mangaInfo.url,
		)
	}
}

suspend fun Scrobbler.tryScrobble(manga: Media, episodeId: Long): Boolean {
	return runCatchingCancellable {
		scrobble(manga, episodeId)
	}.onFailure {
		it.printStackTraceDebug()
	}.isSuccess
}
