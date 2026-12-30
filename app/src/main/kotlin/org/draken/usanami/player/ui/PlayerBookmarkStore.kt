package org.draken.usanami.player.ui

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Shared storage for in-player video bookmarks. Bookmarks are kept per media and
 * per episode under [PREFS_NAME] as JSON arrays; captured frames live in
 * `filesDir/player_bookmarks`.
 *
 * Used by both the player (add/delete) and the details screen (list across episodes).
 */
object PlayerBookmarkStore {

	const val PREFS_NAME = "player_bookmarks"
	const val DIR_NAME = "player_bookmarks"

	fun prefs(context: Context): SharedPreferences =
		context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

	/** Storage key for one episode of a media, e.g. `123_456` (mediaId_episodeId). */
	fun storageKey(mediaId: Long, episodePart: String): String {
		val mediaPart = mediaId.takeIf { it > 0L }?.toString() ?: "local"
		return "${mediaPart}_$episodePart"
	}

	fun parse(raw: String?): List<PlayerBookmark> {
		if (raw.isNullOrBlank()) return emptyList()
		return runCatching {
			val array = JSONArray(raw)
			buildList {
				for (i in 0 until array.length()) {
					val obj = array.optJSONObject(i) ?: continue
					val id = obj.optLong("id")
					if (id <= 0L) continue
					add(
						PlayerBookmark(
							id = id,
							title = obj.optString("title"),
							positionMs = obj.optLong("positionMs").coerceAtLeast(0L),
							imagePath = obj.optString("imagePath").takeIf { it.isNotBlank() },
							createdAt = obj.optLong("createdAt"),
						),
					)
				}
			}.sortedBy { it.positionMs }
		}.getOrNull() ?: emptyList()
	}

	fun serialize(bookmarks: List<PlayerBookmark>): String {
		val array = JSONArray()
		bookmarks.forEach { bookmark ->
			array.put(
				JSONObject()
					.put("id", bookmark.id)
					.put("title", bookmark.title)
					.put("positionMs", bookmark.positionMs)
					.put("imagePath", bookmark.imagePath ?: "")
					.put("createdAt", bookmark.createdAt),
			)
		}
		return array.toString()
	}

	fun load(prefs: SharedPreferences, key: String): List<PlayerBookmark> =
		parse(prefs.getString(key, null))

	fun save(prefs: SharedPreferences, key: String, bookmarks: List<PlayerBookmark>) {
		prefs.edit().putString(key, serialize(bookmarks)).apply()
	}

	/**
	 * Returns all bookmarks of [mediaId] keyed by the episode part of the storage key
	 * (episode id, `key_N` or `default`).
	 */
	fun loadAll(context: Context, mediaId: Long): Map<String, List<PlayerBookmark>> {
		val mediaPart = mediaId.takeIf { it > 0L }?.toString() ?: "local"
		val prefix = "${mediaPart}_"
		val result = LinkedHashMap<String, List<PlayerBookmark>>()
		val all = prefs(context).all
		for ((key, value) in all) {
			if (!key.startsWith(prefix) || key == prefix) continue
			val raw = value as? String ?: continue
			val list = parse(raw)
			if (list.isNotEmpty()) {
				result[key.removePrefix(prefix)] = list
			}
		}
		return result
	}

	/** Deletes a single bookmark from an episode bucket, including its captured frame. */
	fun delete(context: Context, mediaId: Long, episodePart: String, bookmarkId: Long) {
		val prefs = prefs(context)
		val key = storageKey(mediaId, episodePart)
		val current = load(prefs, key)
		val target = current.firstOrNull { it.id == bookmarkId } ?: return
		target.imagePath?.let { path -> runCatching { File(path).delete() } }
		save(prefs, key, current.filterNot { it.id == bookmarkId })
	}
}
