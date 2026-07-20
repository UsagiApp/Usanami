package org.draken.usanami.download.ui.dialog

import androidx.collection.ArraySet
import androidx.collection.LongLongMap
import tsuki.model.Episode
import tsuki.util.mapNotNullToSet

interface EpisodesSelectMacro {

	fun getEpisodesIds(mediaId: Long, episodes: List<Episode>): Set<Long>?

	class WholeMedia(
		val episodesCount: Int,
	) : EpisodesSelectMacro {

		override fun getEpisodesIds(mediaId: Long, episodes: List<Episode>): Set<Long>? = null
	}

	class WholeBranch(
		val branches: Map<String?, Int>,
		val selectedBranch: String?,
	) : EpisodesSelectMacro {

		val episodesCount: Int = branches[selectedBranch] ?: 0

		override fun getEpisodesIds(
			mediaId: Long,
			episodes: List<Episode>
		): Set<Long> = episodes.mapNotNullToSet { c ->
			if (c.branch == selectedBranch) {
				c.id
			} else {
				null
			}
		}

		fun copy(branch: String?) = WholeBranch(branches, branch)
	}

	class FirstEpisodes(
		val episodesCount: Int,
		val maxAvailableCount: Int,
		val branch: String?,
	) : EpisodesSelectMacro {

		override fun getEpisodesIds(mediaId: Long, episodes: List<Episode>): Set<Long> {
			val result = ArraySet<Long>(minOf(episodesCount, episodes.size))
			for (c in episodes) {
				if (c.branch == branch) {
					result.add(c.id)
					if (result.size >= episodesCount) {
						break
					}
				}
			}
			return result
		}

		fun copy(count: Int) = FirstEpisodes(count, maxAvailableCount, branch)
	}

	class UnreadEpisodes(
		val episodesCount: Int,
		val maxAvailableCount: Int,
		private val currentEpisodesIds: LongLongMap,
	) : EpisodesSelectMacro {

		override fun getEpisodesIds(mediaId: Long, episodes: List<Episode>): Set<Long>? {
			if (episodes.isEmpty()) {
				return null
			}
			val currentEpisodeId = currentEpisodesIds.getOrDefault(mediaId, episodes.first().id)
			var branch: String? = null
			var isAdding = false
			val result = ArraySet<Long>(minOf(episodesCount, episodes.size))
			for (c in episodes) {
				if (!isAdding) {
					if (c.id == currentEpisodeId) {
						branch = c.branch
						isAdding = true
					}
				}
				if (isAdding) {
					if (c.branch == branch) {
						result.add(c.id)
						if (result.size >= episodesCount) {
							break
						}
					}
				}
			}
			return result
		}

		fun copy(count: Int) = UnreadEpisodes(count, maxAvailableCount, currentEpisodesIds)
	}
}
