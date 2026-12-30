package org.draken.usanami.reader.data

import tsuki.model.Media

/**
 * Returns a copy of this media with episodes filtered by [branch].
 * A null branch keeps all episodes.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
fun Media.filterEpisodes(branch: String?): Media =
	if (branch == null) this else copy(episodes = episodes?.filter { it.branch == branch })
