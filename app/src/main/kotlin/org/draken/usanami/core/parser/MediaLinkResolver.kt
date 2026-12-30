package org.draken.usanami.core.parser

import android.net.Uri
import coil3.request.CachePolicy
import dagger.Reusable
import org.draken.usanami.core.model.MediaSource
import org.draken.usanami.core.model.UnknownMediaSource
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.util.ext.isHttpUrl
import tsuki.MediaLoaderContext
import tsuki.exception.NotFoundException
import tsuki.model.Media
import tsuki.model.MediaTag
import tsuki.model.MediaListFilter
import tsuki.model.MediaSource
import tsuki.util.almostEquals
import tsuki.util.ifNullOrEmpty
import tsuki.util.levenshteinDistance
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

@Reusable
class MediaLinkResolver @Inject constructor(
	private val repositoryFactory: MediaRepository.Factory,
	private val dataRepository: MediaDataRepository,
	private val context: MediaLoaderContext,
) {

	suspend fun resolve(uri: Uri): Media {
		return if (uri.scheme == "kotatsu" || uri.scheme == "usagi" || uri.host == "kotatsu.app" || uri.host == "yumemi.moe") {
			resolveAppLink(uri)
		} else {
			resolveExternalLink(uri.toString())
		} ?: throw NotFoundException("Cannot resolve link", uri.toString())
	}

	private suspend fun resolveAppLink(uri: Uri): Media? {
		require(uri.pathSegments.singleOrNull() == "manga") { "Invalid url" }
		uri.getQueryParameter("id")?.let { mediaId ->
			// short url
			return dataRepository.findMediaById(mediaId.toLong(), withEpisodes = false)
		}
		val sourceName = requireNotNull(uri.getQueryParameter("source")) { "Source is not specified" }
		val source = MediaSource(sourceName)
		require(source != UnknownMediaSource) { "Media source $sourceName is not supported" }
		val repo = repositoryFactory.create(source)
		return repo.findExact(
			url = uri.getQueryParameter("url"),
			title = uri.getQueryParameter("name"),
		)
	}

	private suspend fun resolveExternalLink(uri: String): Media? {
		dataRepository.findMediaByPublicUrl(uri)?.let {
			return it
		}
		return context.newLinkResolver(uri).getMedia()
	}

	@Suppress("DEPRECATION")
	private suspend fun MediaRepository.findExact(url: String?, title: String?): Media? {
		if (!title.isNullOrEmpty()) {
			val list = getList(0, null, MediaListFilter(query = title))
			if (url != null) {
				list.find { it.url == url }?.let {
					return it
				}
			}
			list.minByOrNull { it.title.levenshteinDistance(title) }
				?.takeIf { it.title.almostEquals(title, 0.2f) }
				?.let { return it }
		}
		val seed = getDetailsNoCache(
			getSeedMedia(source, url ?: return null, title),
		)
		return runCatchingCancellable {
			val seedTitle = seed.title.ifEmpty {
				seed.altTitle
			}.ifNullOrEmpty {
				seed.author
			} ?: return@runCatchingCancellable null
			val seedList = getList(0, null, MediaListFilter(query = seedTitle))
			seedList.first { x -> x.url == url }
		}.getOrThrow()
	}

	private suspend fun MediaRepository.getDetailsNoCache(manga: Media): Media = if (this is CachingMediaRepository) {
		getDetails(manga, CachePolicy.READ_ONLY)
	} else {
		getDetails(manga)
	}

	@Suppress("DEPRECATION")
	private fun getSeedMedia(source: MediaSource, url: String, title: String?) = Media(
		id = run {
			var h = 1125899906842597L
			source.name.forEach { c ->
				h = 31 * h + c.code
			}
			url.forEach { c ->
				h = 31 * h + c.code
			}
			h
		},
		title = title.orEmpty(),
		altTitle = null,
		url = url,
		publicUrl = "",
		rating = 0.0f,
		isNsfw = source.isNsfw(),
		coverUrl = "",
		tags = emptySet<MediaTag>(),
		state = null,
		author = null,
		largeCoverUrl = null,
		description = null,
		chapters = null,
		source = source,
	)

	companion object {

		fun isValidLink(str: String): Boolean {
			return str.isHttpUrl() || str.startsWith("kotatsu://", ignoreCase = true) || str.startsWith("usagi://", ignoreCase = true)
		}
	}
}
