package org.draken.usanami.scrobbling.common.data

import org.draken.usanami.scrobbling.common.domain.model.ScrobblerMedia
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerMediaInfo
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerUser

interface ScrobblerRepository {

	val oauthUrl: String

	val isAuthorized: Boolean

	val cachedUser: ScrobblerUser?

	suspend fun authorize(code: String?)

	suspend fun loadUser(): ScrobblerUser

	fun logout()

	suspend fun unregister(mediaId: Long)

	suspend fun findMedia(query: String, offset: Int): List<ScrobblerMedia>

	suspend fun getMediaInfo(id: Long): ScrobblerMediaInfo

	suspend fun createRate(mediaId: Long, scrobblerMediaId: Long)

	suspend fun updateRate(rateId: Int, mediaId: Long, chapter: Int)

	suspend fun updateRate(rateId: Int, mediaId: Long, rating: Float, status: String?, comment: String?)
}
