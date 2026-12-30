package org.draken.usanami.player.ui

import java.util.Locale

object PlayerFormat {

	fun formatTime(ms: Long): String {
		val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
		val hours = totalSeconds / 3600L
		val minutes = (totalSeconds % 3600L) / 60L
		val seconds = totalSeconds % 60L
		return if (hours > 0L) {
			String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
		} else {
			String.format(Locale.US, "%02d:%02d", minutes, seconds)
		}
	}

	fun formatSpeed(speed: Float): String {
		val text = when {
			speed % 1f == 0f -> String.format(Locale.US, "%.1f", speed)
			(speed * 100f) % 1f == 0f -> String.format(Locale.US, "%.2f", speed).trimEnd('0')
			else -> String.format(Locale.US, "%.2f", speed).trimEnd('0')
		}
		return "${text.trimEnd('.')}x"
	}
}
