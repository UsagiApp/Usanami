package org.draken.usanami.filter.ui.tags

import tsuki.model.MediaTag
import java.text.Collator
import java.util.Locale

class TagTitleComparator(lc: String?) : Comparator<MediaTag> {

	private val collator = lc?.let { Collator.getInstance(Locale(it)) }

	override fun compare(o1: MediaTag, o2: MediaTag): Int {
		val t1 = o1.title.lowercase()
		val t2 = o2.title.lowercase()
		return collator?.compare(t1, t2) ?: compareValues(t1, t2)
	}
}
