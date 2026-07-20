package org.draken.usanami.core.exceptions

import okio.IOException
import tsuki.model.MediaSource

abstract class CloudFlareException(
	message: String,
	val state: Int,
) : IOException(message) {

	abstract val url: String

	abstract val source: MediaSource
}
