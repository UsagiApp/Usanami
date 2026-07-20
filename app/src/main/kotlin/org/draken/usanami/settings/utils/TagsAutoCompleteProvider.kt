package org.draken.usanami.settings.utils

import javax.inject.Inject
import org.draken.usanami.core.db.MediaDatabase

class TagsAutoCompleteProvider @Inject constructor(
	private val db: MediaDatabase,
) : MultiAutoCompleteTextViewPreference.AutoCompleteProvider {

	override suspend fun getSuggestions(query: String): List<String> {
		if (query.isEmpty()) {
			return emptyList()
		}
		val tags = db.getTagsDao().findTags(query = "$query%", limit = 6)
		val set = HashSet<String>()
		val result = ArrayList<String>(tags.size)
		for (tag in tags) {
			if (set.add(tag.title)) {
				result.add(tag.title)
			}
		}
		return result
	}
}
