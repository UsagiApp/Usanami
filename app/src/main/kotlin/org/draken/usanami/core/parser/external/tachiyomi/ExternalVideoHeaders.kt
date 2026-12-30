package org.draken.usanami.core.parser.external.tachiyomi

import java.util.concurrent.ConcurrentHashMap

/**
 * Stores per-URL HTTP headers (Referer, Origin, User-Agent, ...) reported by external
 * extensions on their [eu.kanade.tachiyomi.animesource.model.Video] objects, so the player
 * can attach them when streaming from CDNs that require them.
 */
object ExternalVideoHeaders {
	private val headersByUrl = ConcurrentHashMap<String, Map<String, String>>()

	fun put(url: String, headers: Map<String, String>) {
		if (url.isNotBlank() && headers.isNotEmpty()) {
			headersByUrl[url] = headers
		}
	}

	fun get(url: String): Map<String, String>? = headersByUrl[url]
}
