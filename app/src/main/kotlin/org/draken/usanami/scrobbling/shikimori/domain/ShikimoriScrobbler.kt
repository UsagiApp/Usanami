package org.draken.usanami.scrobbling.shikimori.domain

import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingStatus
import org.draken.usanami.scrobbling.shikimori.data.ShikimoriRepository
import javax.inject.Inject
import javax.inject.Singleton

private const val RATING_MAX = 10f

@Singleton
class ShikimoriScrobbler @Inject constructor(
	private val repository: ShikimoriRepository,
	db: MediaDatabase,
	mediaRepositoryFactory: MediaRepository.Factory,
) : Scrobbler(db, ScrobblerService.SHIKIMORI, repository, mediaRepositoryFactory) {

	init {
		statuses[ScrobblingStatus.PLANNED] = "planned"
		statuses[ScrobblingStatus.READING] = "watching"
		statuses[ScrobblingStatus.RE_READING] = "rewatching"
		statuses[ScrobblingStatus.COMPLETED] = "completed"
		statuses[ScrobblingStatus.ON_HOLD] = "on_hold"
		statuses[ScrobblingStatus.DROPPED] = "dropped"
	}

	override suspend fun updateScrobblingInfo(
		mediaId: Long,
		rating: Float,
		status: ScrobblingStatus?,
		comment: String?,
	) {
		val entity = db.getScrobblingDao().find(scrobblerService.id, mediaId)
		requireNotNull(entity) { "Scrobbling info for manga $mediaId not found" }
		repository.updateRate(
			rateId = entity.id,
			mediaId = entity.mediaId,
			rating = rating * RATING_MAX,
			status = statuses[status],
			comment = comment,
		)
	}
}
