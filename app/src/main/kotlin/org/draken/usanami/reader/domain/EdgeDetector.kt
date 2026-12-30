package org.draken.usanami.reader.domain

import kotlin.math.abs

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
class EdgeDetector {

	companion object {
		fun isColorTheSame(color1: Int, color2: Int, tolerance: Int): Boolean {
			val dr = abs(((color1 shr 16) and 0xFF) - ((color2 shr 16) and 0xFF))
			val dg = abs(((color1 shr 8) and 0xFF) - ((color2 shr 8) and 0xFF))
			val db = abs((color1 and 0xFF) - (color2 and 0xFF))
			return dr <= tolerance && dg <= tolerance && db <= tolerance
		}
	}
}
