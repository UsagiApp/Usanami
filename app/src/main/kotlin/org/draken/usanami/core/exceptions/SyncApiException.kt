package org.draken.usanami.core.exceptions

class SyncApiException(
	message: String,
	val code: Int,
) : RuntimeException(message)
