package org.draken.usanami.details.ui.model

import org.draken.usanami.core.model.MediaHistory
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.details.data.ReadingTime

data class HistoryInfo(
	val totalEpisodes: Int,
	val currentEpisode: Int,
	val history: MediaHistory?,
	val isIncognitoMode: Boolean,
	val isEpisodeMissing: Boolean,
	val canDownload: Boolean,
	val estimatedTime: ReadingTime?,
) {
	/** Read and download need at least one episode; 0 keeps both buttons disabled. */
	val isValid: Boolean
		get() = totalEpisodes > 0

	val canContinue
		get() = currentEpisode >= 0

	val percent: Float
		get() = if (history != null && (canContinue || isEpisodeMissing)) {
			history.percent
		} else {
			0f
		}
}

fun HistoryInfo(
	manga: MediaDetails?,
	branch: String?,
	history: MediaHistory?,
	isIncognitoMode: Boolean,
	estimatedTime: ReadingTime?,
): HistoryInfo {
	val episodes = if (manga?.episodes?.isEmpty() == true) {
		emptyList()
	} else {
		manga?.episodes?.get(branch)
	}
	val currentEpisode = if (history != null && !episodes.isNullOrEmpty()) {
		episodes.indexOfFirst { it.id == history.episodeId }
	} else {
		-2
	}
	return HistoryInfo(
		totalEpisodes = episodes?.size ?: -1,
		currentEpisode = currentEpisode,
		history = history,
		isIncognitoMode = isIncognitoMode,
		isEpisodeMissing = history != null && manga?.isLoaded == true && manga.allEpisodes.none { it.id == history.episodeId },
		canDownload = manga?.isLocal == false,
		estimatedTime = estimatedTime,
	)
}
