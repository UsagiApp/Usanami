package org.draken.usanami.core.model

import android.content.res.Resources
import android.net.Uri
import android.text.SpannableStringBuilder
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.collection.MutableObjectIntMap
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import androidx.core.text.buildSpannedString
import androidx.core.text.strikeThrough
import org.draken.usanami.R
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.core.util.ext.iterator
import org.draken.usanami.details.ui.model.EpisodeListItem
import tsuki.model.ContentRating
import tsuki.model.Demographic
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaState
import tsuki.util.findById
import tsuki.util.ifNullOrEmpty
import tsuki.util.mapToSet
import com.google.android.material.R as materialR

@JvmName("mangaIds")
fun Collection<Media>.ids() = mapToSet { it.id }

fun Collection<Media>.distinctById() = distinctBy { it.id }

@JvmName("chaptersIds")
fun Collection<Episode>.ids() = mapToSet { it.id }

fun Collection<EpisodeListItem>.countEpisodesByBranch(): Int {
	if (size <= 1) {
		return size
	}
	val acc = MutableObjectIntMap<String?>()
	for (item in this) {
		val branch = item.chapter.branch
		acc[branch] = acc.getOrDefault(branch, 0) + 1
	}
	var max = 0
	acc.forEachValue { x -> if (x > max) max = x }
	return max
}

@get:StringRes
val MediaState.titleResId: Int
	get() = when (this) {
		MediaState.ONGOING -> R.string.state_ongoing
		MediaState.FINISHED -> R.string.state_finished
		MediaState.ABANDONED -> R.string.state_abandoned
		MediaState.PAUSED -> R.string.state_paused
		MediaState.UPCOMING -> R.string.state_upcoming
		MediaState.RESTRICTED -> R.string.unavailable
	}

@get:DrawableRes
val MediaState.iconResId: Int
	get() = when (this) {
		MediaState.ONGOING -> R.drawable.ic_play
		MediaState.FINISHED -> R.drawable.ic_state_finished
		MediaState.ABANDONED -> R.drawable.ic_state_abandoned
		MediaState.PAUSED -> R.drawable.ic_action_pause
		MediaState.UPCOMING -> materialR.drawable.ic_clock_black_24dp
		MediaState.RESTRICTED -> R.drawable.ic_disable
	}

@get:StringRes
val ContentRating.titleResId: Int
	get() = when (this) {
		ContentRating.SAFE -> R.string.rating_safe
		ContentRating.SUGGESTIVE -> R.string.rating_suggestive
		ContentRating.ADULT -> R.string.rating_adult
	}

@get:StringRes
val Demographic.titleResId: Int
	get() = when (this) {
		Demographic.SHOUNEN -> R.string.demographic_shounen
		Demographic.SHOUJO -> R.string.demographic_shoujo
		Demographic.SEINEN -> R.string.demographic_seinen
		Demographic.JOSEI -> R.string.demographic_josei
		Demographic.KODOMO -> R.string.demographic_kodomo
		Demographic.NONE -> R.string.none
	}

fun Media.getPreferredBranch(history: MediaHistory?): String? {
	val ch = episodes
	if (ch.isNullOrEmpty()) {
		return null
	}
	if (history != null) {
		val currentEpisode = ch.findById(history.episodeId)
		if (currentEpisode != null) {
			return currentEpisode.branch
		}
	}
	val groups = ch.groupBy { it.branch }
	if (groups.size == 1) {
		return groups.keys.first()
	}
	for (locale in LocaleListCompat.getAdjustedDefault()) {
		val displayLanguage = locale.getDisplayLanguage(locale)
		val displayName = locale.getDisplayName(locale)
		val candidates = HashMap<String?, List<Episode>>(3)
		for (branch in groups.keys) {
			if (branch != null && (
					branch.contains(displayLanguage, ignoreCase = true) ||
						branch.contains(displayName, ignoreCase = true)
					)
			) {
				candidates[branch] = groups[branch] ?: continue
			}
		}
		if (candidates.isNotEmpty()) {
			return candidates.maxBy { it.value.size }.key
		}
	}
	return groups.maxByOrNull { it.value.size }?.key
}

val Media.isLocal: Boolean
	get() = source == LocalMediaSource

val Media.isBroken: Boolean
	get() = source == UnknownMediaSource

val Media.appUrl: Uri
	get() = "https://yumemi.moe/manga".toUri()
		.buildUpon()
		.appendQueryParameter("source", source.name)
		.appendQueryParameter("name", title)
		.appendQueryParameter("url", url)
		.build()

fun Media.episodesCount(): Int {
	if (episodes.isNullOrEmpty()) {
		return 0
	}
	val counters = MutableObjectIntMap<String?>()
	var max = 0
	episodes?.forEach { x ->
		val c = counters.getOrDefault(x.branch, 0) + 1
		counters[x.branch] = c
		if (max < c) {
			max = c
		}
	}
	return max
}

fun Media.isNsfw(): Boolean = contentRating == ContentRating.ADULT || source.isNsfw()

fun MediaListFilter.getSummary() = buildSpannedString {
	if (!query.isNullOrEmpty()) {
		append(query)
		if (tags.isNotEmpty() || tagsExclude.isNotEmpty()) {
			append(' ')
			append('(')
			appendTagsSummary(this@getSummary)
			append(')')
		}
	} else {
		appendTagsSummary(this@getSummary)
	}
}

private fun SpannableStringBuilder.appendTagsSummary(filter: MediaListFilter) {
	var isFirst = true
	val separator = ", "
	for (tag in filter.tags) {
		if (isFirst) {
			isFirst = false
		} else {
			append(separator)
		}
		append(tag.title)
	}
	for (tag in filter.tagsExclude) {
		if (isFirst) {
			isFirst = false
		} else {
			append(separator)
		}
		strikeThrough {
			append(tag.title)
		}
	}
}

fun Episode.getLocalizedTitle(resources: Resources, index: Int = -1): String {
	title?.let {
		if (it.isNotBlank()) {
			return it
		}
	}
	val num = numberString()
	val vol = volumeString()
	return when {
		num != null && vol != null -> resources.getString(R.string.episode_volume_number, vol, num)
		num != null -> resources.getString(R.string.episode_number, num)
		index > 0 -> resources.getString(
			R.string.chapters_time_pattern,
			resources.getString(R.string.unnamed_chapter),
			index.toString(),
		)

		else -> resources.getString(R.string.unnamed_chapter)
	}
}

fun Media.withOverride(override: MediaOverride?) = if (override != null) {
	copy(
		title = override.title.ifNullOrEmpty { title },
		coverUrl = override.coverUrl.ifNullOrEmpty { coverUrl },
		largeCoverUrl = override.coverUrl.ifNullOrEmpty { largeCoverUrl },
		contentRating = override.contentRating ?: contentRating,
	)
} else {
	this
}
