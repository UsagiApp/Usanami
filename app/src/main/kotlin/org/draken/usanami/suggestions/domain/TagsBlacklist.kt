package org.draken.usanami.suggestions.domain

import tsuki.model.Media
import tsuki.model.MediaTag
import tsuki.util.almostEquals

class TagsBlacklist(
	private val tags: Set<String>,
	private val threshold: Float,
) {

	fun isNotEmpty() = tags.isNotEmpty()

	operator fun contains(manga: Media): Boolean {
		if (tags.isEmpty()) {
			return false
		}
		for (mangaTag in manga.tags) {
			for (tagTitle in tags) {
				if (mangaTag.title.almostEquals(tagTitle, threshold)) {
					return true
				}
			}
		}
		return false
	}

	operator fun contains(tag: MediaTag): Boolean = tags.any {
		it.almostEquals(tag.title, threshold)
	}
}
