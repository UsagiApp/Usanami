package org.draken.usanami.reader.domain

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
data class ReaderColorFilter(
	val brightness: Float = 0f,
	val contrast: Float = 0f,
	val isInverted: Boolean = false,
	val isGrayscale: Boolean = false,
	val isBookBackground: Boolean = false,
) {
	val isEmpty: Boolean
		get() = this == EMPTY

	companion object {
		val EMPTY = ReaderColorFilter()
	}
}
