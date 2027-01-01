package org.draken.usanami.player.skip

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.draken.usanami.core.network.BaseHttpClient
import org.json.JSONObject
import tsuki.util.await
import javax.inject.Inject
import javax.inject.Singleton

enum class SkipType {
	INTRO,
	OUTRO,
}

data class SkipInterval(
	val startMs: Long,
	val endMs: Long,
	val type: SkipType,
) {
	fun contains(positionMs: Long): Boolean = positionMs in startMs until endMs
}

@Singleton
class AniskipApi @Inject constructor(
	@BaseHttpClient private val okHttp: OkHttpClient,
) {

	/**
	 * Skip intervals for [episode] of [malId]. Empty when AniSkip has no entry for the
	 * episode (HTTP 404 with `found: false`) or the response is unusable.
	 */
	suspend fun fetchSkipTimes(
		malId: Long,
		episode: Int,
		episodeLengthSec: Long,
	): List<SkipInterval> {
		val url = "$BASE_URL/v2/skip-times/$malId/$episode".toHttpUrl().newBuilder()
			.addQueryParameter("types[]", "op")
			.addQueryParameter("types[]", "ed")
			.addQueryParameter("episodeLength", episodeLengthSec.toString())
			.build()
		val request = Request.Builder().url(url).get().build()
		return okHttp.newCall(request).await().use { response ->
			if (!response.isSuccessful) return@use emptyList()
			val body = response.body?.string().orEmpty()
			if (body.isBlank()) return@use emptyList()
			parseSkipTimes(JSONObject(body))
		}
	}

	companion object {
		private const val BASE_URL = "https://api.aniskip.com"
	}
}

internal fun parseSkipTimes(json: JSONObject): List<SkipInterval> {
	if (!json.optBoolean("found", false)) return emptyList()
	val results = json.optJSONArray("results") ?: return emptyList()
	val intervals = ArrayList<SkipInterval>(results.length())
	for (i in 0 until results.length()) {
		val item = results.optJSONObject(i) ?: continue
		val interval = item.optJSONObject("interval") ?: continue
		val type = mapSkipType(item.optString("skipType")) ?: continue
		val startSec = interval.optDouble("startTime", Double.NaN)
		val endSec = interval.optDouble("endTime", Double.NaN)
		if (startSec.isNaN() || endSec.isNaN()) continue
		val startMs = (startSec * 1000.0).toLong()
		val endMs = (endSec * 1000.0).toLong()
		if (startMs < 0L || endMs <= startMs) continue
		intervals += SkipInterval(startMs, endMs, type)
	}
	return intervals.sortedBy { it.startMs }
}

private fun mapSkipType(raw: String): SkipType? = when (raw.lowercase()) {
	"op", "mixed-op", "recap" -> SkipType.INTRO
	"ed", "mixed-ed" -> SkipType.OUTRO
	else -> null
}
