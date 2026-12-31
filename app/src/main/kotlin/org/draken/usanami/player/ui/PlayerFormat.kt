package org.draken.usanami.player.ui

import android.content.Context
import org.draken.usanami.R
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

	/** Zero-pads pure integer labels so the display number reads `01`..`09`. */
	fun padEpisodeNumber(label: String): String {
		val trimmed = label.trim()
		if (trimmed.isEmpty() || !trimmed.all { it.isDigit() }) return trimmed
		return if (trimmed.length == 1) "0$trimmed" else trimmed
	}

	/** Removes a redundant leading "Episode 1:" / "Tập 1 -" style prefix from an episode title. */
	fun cleanEpisodeTitle(title: String, numberLabel: String): String {
		val trimmed = title.trim()
		if (trimmed.isEmpty()) return ""
		val numbers = buildList {
			add(numberLabel)
			add(numberLabel.trimStart('0').ifEmpty { "0" })
			numberLabel.trim().toFloatOrNull()?.let { value ->
				if (value % 1f == 0f) add(value.toInt().toString())
			}
		}.filter { it.isNotEmpty() }.distinct().joinToString("|") { Regex.escape(it) }
		if (numbers.isEmpty()) return trimmed
		val prefix = Regex(
			"^\\s*(?:episode|tập|tap|ep\\.?|e)\\s*[.#]?\\s*(?:$numbers)(?:\\s*[:.\\-–—·|]\\s*|\\s+)\\s*",
			RegexOption.IGNORE_CASE,
		)
		val cleaned = prefix.replaceFirst(trimmed, "").trim()
		return cleaned.ifEmpty { trimmed }
	}

	/** "Episode 1: デジャブ" with deduplicated prefix, or just "Episode 1" when untitled. */
	fun displayEpisodeTitle(context: Context, numberLabel: String, title: String): String {
		val clean = cleanEpisodeTitle(title, numberLabel)
		return if (clean.isNotEmpty()) {
			context.getString(R.string.player_episode_title_pattern, numberLabel, clean)
		} else {
			context.getString(R.string.player_episode_label, numberLabel)
		}
	}
}
