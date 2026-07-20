package org.draken.usanami.details.data

import org.draken.usanami.core.model.getLocale
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.model.withOverride
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaState
import tsuki.util.ifNullOrEmpty
import tsuki.util.nullIfEmpty
import org.draken.usanami.reader.data.filterEpisodes
import java.util.Locale

data class MediaDetails(
    private val manga: Media,
    private val localMedia: LocalMedia?,
    private val override: MediaOverride?,
    val description: CharSequence?,
    val isLoaded: Boolean,
) {

    constructor(manga: Media) : this(
        manga = manga,
        localMedia = null,
        override = null,
        description = null,
        isLoaded = false,
    )

    val id: Long
        get() = manga.id

    val allEpisodes: List<Episode> by lazy { mergeEpisodes() }

    val episodes: Map<String?, List<Episode>> by lazy {
        allEpisodes.groupBy { it.branch }
    }

    val isLocal
        get() = manga.isLocal

    val local: LocalMedia?
        get() = localMedia ?: if (manga.isLocal) LocalMedia(manga) else null

    val backdropUrl: String?
        get() = manga.largeCoverUrl
            .ifNullOrEmpty { override?.coverUrl }
            .ifNullOrEmpty { manga.coverUrl }
            .ifNullOrEmpty { localMedia?.manga?.coverUrl }
            ?.nullIfEmpty()

    val isRestricted: Boolean
        get() = manga.state == MediaState.RESTRICTED

    private val mergedMedia by lazy {
        if (localMedia == null) {
            // fast path
            manga.withOverride(override)
        } else {
            manga.copy(
                title = override?.title.ifNullOrEmpty { manga.title },
                coverUrl = override?.coverUrl.ifNullOrEmpty { manga.coverUrl },
                largeCoverUrl = override?.coverUrl.ifNullOrEmpty { manga.largeCoverUrl },
                contentRating = override?.contentRating ?: manga.contentRating,
                episodes = allEpisodes,
            )
        }
    }

    fun toMedia() = mergedMedia

	fun coverUrl(preferLarge: Boolean = false): String? =
		override?.coverUrl
			.ifNullOrEmpty { if (preferLarge) manga.largeCoverUrl else null }
			.ifNullOrEmpty { manga.coverUrl }
			.ifNullOrEmpty { localMedia?.manga?.coverUrl }
			?.nullIfEmpty()

    fun getLocale(): Locale? {
        findAppropriateLocale(episodes.keys.singleOrNull())?.let {
            return it
        }
        return manga.source.getLocale()
    }

    fun filterEpisodes(branch: String?) = copy(
        manga = manga.filterEpisodes(branch),
        localMedia = localMedia?.run {
            copy(manga = manga.filterEpisodes(branch))
        },
    )

    private fun mergeEpisodes(): List<Episode> {
        val episodes = manga.episodes
        val localEpisodes = local?.manga?.episodes.orEmpty()
        if (episodes.isNullOrEmpty()) {
            return localEpisodes
        }
        val localMap = if (localEpisodes.isNotEmpty()) {
            localEpisodes.associateByTo(LinkedHashMap(localEpisodes.size)) { it.id }
        } else {
            null
        }
        val result = ArrayList<Episode>(episodes.size)
        for (chapter in episodes) {
            val local = localMap?.remove(chapter.id)
            result += local ?: chapter
        }
        if (!localMap.isNullOrEmpty()) {
            result.addAll(localMap.values)
        }
        return result
    }

    private fun findAppropriateLocale(name: String?): Locale? {
        if (name.isNullOrEmpty()) {
            return null
        }
        return Locale.getAvailableLocales().find { lc ->
            name.contains(lc.getDisplayName(lc), ignoreCase = true) ||
                name.contains(lc.getDisplayName(Locale.ENGLISH), ignoreCase = true) ||
                name.contains(lc.getDisplayLanguage(lc), ignoreCase = true) ||
                name.contains(lc.getDisplayLanguage(Locale.ENGLISH), ignoreCase = true)
        }
    }
}
