package org.draken.usanami.reader.domain

import okhttp3.Request
import tsuki.model.MediaSource

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
object PageLoader {

	fun createPageRequest(url: String, source: MediaSource): Request =
		Request.Builder().url(url).build()
}
