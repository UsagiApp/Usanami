package org.draken.usanami.list.ui.model

import android.content.Context
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.model.withOverride
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.list.ui.ListModelDiffCallback.Companion.PAYLOAD_ANYTHING_CHANGED
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.util.ifNullOrEmpty

sealed class MediaListModel : ListModel {

	abstract val override: MediaOverride?
	abstract val manga: Media
	abstract val counter: Int

	val id: Long
		get() = manga.id

	val title: String
		get() = override?.title.ifNullOrEmpty { manga.title }

	val coverUrl: String?
		get() = override?.coverUrl.ifNullOrEmpty { manga.coverUrl }

	val source: MediaSource
		get() = manga.source

	fun toMediaWithOverride() = manga.withOverride(override)

	open fun getSummary(context: Context): CharSequence = buildSpannedString {
		bold {
			append(manga.title)
		}
		appendLine()
		if (manga.tags.isNotEmpty()) {
			manga.tags.joinTo(this) { it.title }
			appendLine()
		}
		append(manga.source.getTitle(context))
	}

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is MediaListModel && other.javaClass == javaClass && id == other.id
	}

	override fun getChangePayload(previousState: ListModel): Any? = when {
		previousState !is MediaListModel || previousState.manga != manga -> null
		previousState.counter != counter -> PAYLOAD_ANYTHING_CHANGED
		else -> null
	}
}
