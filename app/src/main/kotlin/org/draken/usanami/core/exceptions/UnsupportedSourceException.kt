package org.draken.usanami.core.exceptions

import tsuki.model.Media

class UnsupportedSourceException(
	message: String?,
	val manga: Media?,
) : IllegalArgumentException(message)
