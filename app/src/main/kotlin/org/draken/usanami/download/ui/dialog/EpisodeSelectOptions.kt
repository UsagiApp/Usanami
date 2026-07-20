package org.draken.usanami.download.ui.dialog

data class EpisodeSelectOptions(
	val wholeMedia: EpisodesSelectMacro.WholeMedia,
	val wholeBranch: EpisodesSelectMacro.WholeBranch?,
	val firstEpisodes: EpisodesSelectMacro.FirstEpisodes?,
	val unreadEpisodes: EpisodesSelectMacro.UnreadEpisodes?,
)
