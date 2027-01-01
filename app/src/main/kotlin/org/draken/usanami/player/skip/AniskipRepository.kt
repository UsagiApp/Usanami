package org.draken.usanami.player.skip

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.network.BaseHttpClient
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService
import org.json.JSONObject
import tsuki.util.await
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AniskipRepository @Inject constructor(
	private val db: MediaDatabase,
	@BaseHttpClient private val okHttp: OkHttpClient,
	private val api: AniskipApi,
) {

	// mediaId -> MAL id, 0 when resolution failed (kept so we do not re-query every tick)
	private val malIdCache = ConcurrentHashMap<Long, Long>()
	// "$malId:$episode:$lengthSec" -> intervals, empty list is a valid cached answer
	private val skipCache = ConcurrentHashMap<String, List<SkipInterval>>()

	suspend fun getSkipTimes(
		mediaId: Long,
		seriesTitle: String,
		episode: Int,
		episodeLengthSec: Long,
	): List<SkipInterval> {
		if (mediaId == 0L || episode <= 0 || episodeLengthSec <= 0L) return emptyList()
		val malId = resolveMalId(mediaId, seriesTitle) ?: return emptyList()
		val key = "$malId:$episode:$episodeLengthSec"
		skipCache[key]?.let { return it }
		val result = try {
			api.fetchSkipTimes(malId, episode, episodeLengthSec)
		} catch (e: Exception) {
			Log.d(TAG, "skip-times failed for MAL $malId ep $episode: ${e.message}")
			emptyList()
		}
		if (skipCache.size > MAX_CACHE_ENTRIES) skipCache.clear()
		skipCache[key] = result
		return result
	}

	private suspend fun resolveMalId(mediaId: Long, seriesTitle: String): Long? {
		malIdCache[mediaId]?.let { return it.takeIf { id -> id > 0L } }
		val resolved = fromScrobbling(mediaId) ?: fromAniList(mediaId, seriesTitle) ?: 0L
		if (malIdCache.size > MAX_CACHE_ENTRIES) malIdCache.clear()
		malIdCache[mediaId] = resolved
		return resolved.takeIf { it > 0L }
	}

	private suspend fun fromScrobbling(mediaId: Long): Long? {
		val dao = db.getScrobblingDao()
		dao.find(ScrobblerService.MAL.id, mediaId)?.targetId?.takeIf { it > 0L }?.let { return it }
		// Shikimori keys anime by MAL id.
		return dao.find(ScrobblerService.SHIKIMORI.id, mediaId)?.targetId?.takeIf { it > 0L }
	}

	private suspend fun fromAniList(mediaId: Long, seriesTitle: String): Long? {
		val anilistId = db.getScrobblingDao()
			.find(ScrobblerService.ANILIST.id, mediaId)?.targetId
			?.takeIf { it > 0L }
		val title = seriesTitle.trim()
		if (anilistId == null && title.isEmpty()) return null
		return try {
			val selector = if (anilistId != null) {
				"Media(id: $anilistId, type: ANIME) { idMal }"
			} else {
				"Media(search: ${JSONObject.quote(title)}, type: ANIME) { idMal }"
			}
			val body = JSONObject().put("query", "query { $selector }")
			val request = Request.Builder()
				.post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
				.url(ANILIST_ENDPOINT)
				.build()
			okHttp.newCall(request).await().use { response ->
				if (!response.isSuccessful) return@use null
				val text = response.body?.string().orEmpty()
				JSONObject(text).optJSONObject("data")?.optJSONObject("Media")
					?.optLong("idMal")
					?.takeIf { it > 0L }
			}
		} catch (e: Exception) {
			Log.d(TAG, "AniList idMal lookup failed for '$title': ${e.message}")
			null
		}
	}

	companion object {
		private const val TAG = "AniskipRepository"
		private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
		private const val MAX_CACHE_ENTRIES = 512
		private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
	}
}
