package org.draken.usanami.scrobbling.kitsu.domain

import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingStatus
import org.draken.usanami.scrobbling.kitsu.data.KitsuRepository
import javax.inject.Inject

class KitsuScrobbler @Inject constructor(
	private val repository: KitsuRepository,
	db: MediaDatabase,
	mediaRepositoryFactory: MediaRepository.Factory,
) : Scrobbler(db, ScrobblerService.KITSU, repository, mediaRepositoryFactory) {

	init {
		statuses[ScrobblingStatus.PLANNED] = "planned"
		statuses[ScrobblingStatus.READING] = "current"
		statuses[ScrobblingStatus.COMPLETED] = "completed"
		statuses[ScrobblingStatus.ON_HOLD] = "on_hold"
		statuses[ScrobblingStatus.DROPPED] = "dropped"
	}

	override suspend fun updateScrobblingInfo(
		mediaId: Long,
		rating: Float,
		status: ScrobblingStatus?,
		comment: String?
	) {
		val entity = db.getScrobblingDao().find(scrobblerService.id, mediaId)
		requireNotNull(entity) { "Scrobbling info for manga $mediaId not found" }
		repository.updateRate(
			rateId = entity.id,
			mediaId = entity.mediaId,
			rating = rating,
			status = statuses[status],
			comment = comment,
		)
	}

}
