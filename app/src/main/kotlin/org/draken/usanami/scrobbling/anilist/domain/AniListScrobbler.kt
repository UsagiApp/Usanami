package org.draken.usanami.scrobbling.anilist.domain

import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.scrobbling.anilist.data.AniListRepository
import org.draken.usanami.scrobbling.common.domain.Scrobbler
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingStatus
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AniListScrobbler @Inject constructor(
	private val repository: AniListRepository,
	db: MediaDatabase,
	mediaRepositoryFactory: MediaRepository.Factory,
) : Scrobbler(db, ScrobblerService.ANILIST, repository, mediaRepositoryFactory) {

	init {
		statuses[ScrobblingStatus.PLANNED] = "PLANNING"
		statuses[ScrobblingStatus.READING] = "CURRENT"
		statuses[ScrobblingStatus.RE_READING] = "REPEATING"
		statuses[ScrobblingStatus.COMPLETED] = "COMPLETED"
		statuses[ScrobblingStatus.ON_HOLD] = "PAUSED"
		statuses[ScrobblingStatus.DROPPED] = "DROPPED"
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
			rating = rating,
			status = statuses[status],
			comment = comment,
		)
	}
}
