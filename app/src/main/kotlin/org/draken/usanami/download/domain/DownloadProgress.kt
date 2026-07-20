package org.draken.usanami.download.domain

data class DownloadProgress(
	val totalEpisodes: Int,
	val currentEpisode: Int,
	val totalPages: Int,
	val currentPage: Int,
)
