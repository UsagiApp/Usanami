package org.draken.usanami.core.parser

import kotlinx.coroutines.Dispatchers
import okhttp3.Interceptor
import okhttp3.Response
import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.exceptions.InteractiveActionRequiredException
import org.draken.usanami.core.exceptions.ProxyConfigException
import org.draken.usanami.core.prefs.SourceSettings
import tsuki.MediaParser
import tsuki.MediaParserAuthProvider
import tsuki.config.ConfigKey
import tsuki.exception.AuthRequiredException
import tsuki.model.Favicons
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaListFilter
import tsuki.model.MediaListFilterCapabilities
import tsuki.model.MediaListFilterOptions
import tsuki.model.MediaPage
import tsuki.model.MediaSource
import tsuki.model.SortOrder
import tsuki.model.SubtitleTrack
import tsuki.model.VideoServer
import tsuki.util.runCatchingCancellable
import tsuki.util.suspendlazy.suspendLazy

class MediaParserRepository(
	private val compoundSource: MediaSource,
	private val parser: MediaParser,
	private val mirrorSwitcher: MirrorSwitcher,
	cache: MemoryContentCache,
) : CachingMediaRepository(cache), Interceptor {

	private val filterOptionsLazy = suspendLazy(Dispatchers.Default) {
		withMirrors {
			parser.getFilterOptions()
		}
	}

	override val source: MediaSource
		get() = compoundSource

	override val sortOrders: Set<SortOrder>
		get() = parser.availableSortOrders

	override val filterCapabilities: MediaListFilterCapabilities
		get() = parser.filterCapabilities

	override var defaultSortOrder: SortOrder
		get() = getConfig().defaultSortOrder ?: sortOrders.first()
		set(value) {
			getConfig().defaultSortOrder = value
		}

	var domain: String
		get() = parser.domain
		set(value) {
			getConfig()[parser.configKeyDomain] = value
		}

	val domains: Array<out String>
		get() = parser.configKeyDomain.presetValues

	override fun intercept(chain: Interceptor.Chain): Response = parser.intercept(chain)

	override suspend fun getList(offset: Int, order: SortOrder?, filter: MediaListFilter?): List<Media> {
		return withMirrors {
			parser.getList(offset, order ?: defaultSortOrder, filter ?: MediaListFilter.EMPTY)
		}.map { it.copy(source = compoundSource) }
	}

	override suspend fun getVideoServers(episode: Episode): List<VideoServer> =
		parser.getVideoServers(episode)

	override suspend fun getPagesImpl(
		chapter: Episode
	): List<MediaPage> = withMirrors {
		parser.getPages(chapter)
	}

	override suspend fun getPagesImpl(chapter: Episode, serverId: String?): List<MediaPage> =
		if (serverId == null) {
			getPagesImpl(chapter)
		} else {
			withMirrors {
				parser.getPages(chapter, serverId)
			}
		}

	override suspend fun getPageUrl(page: MediaPage): String = withMirrors {
		parser.getPageUrl(page).also { result ->
			check(result.isNotEmpty()) { "Page url is empty" }
		}
	}

	override suspend fun getSubtitles(page: MediaPage): List<SubtitleTrack> = withMirrors {
		parser.getSubtitles(page)
	}

	override suspend fun getFilterOptions(): MediaListFilterOptions = filterOptionsLazy.get()

	suspend fun getFavicons(): Favicons = withMirrors {
		parser.getFavicons()
	}

	override suspend fun getRelatedMediaImpl(seed: Media): List<Media> =
		parser.getRelatedMedia(seed).map { it.copy(source = compoundSource) }

	override suspend fun getDetailsImpl(manga: Media): Media = withMirrors {
		parser.getDetails(manga).let { details ->
			details.copy(
				source = compoundSource,
				episodes = details.episodes?.map { it.copy(source = compoundSource) }
			)
		}
	}

	fun getAuthProvider(): MediaParserAuthProvider? = parser.authorizationProvider

	fun getRequestHeaders() = parser.getRequestHeaders()

	fun getConfigKeys(): List<ConfigKey<*>> = ArrayList<ConfigKey<*>>().also {
		parser.onCreateConfig(it)
	}

	fun isSlowdownEnabled(): Boolean {
		return getConfig().isSlowdownEnabled
	}

	fun getConfig() = parser.config as SourceSettings

	private suspend fun <T : Any> withMirrors(block: suspend () -> T): T {
		if (!mirrorSwitcher.isEnabled) {
			return block()
		}
		val initialResult = runCatchingCancellable { block() }
		if (initialResult.isValidResult()) {
			return initialResult.getOrThrow()
		}
		val newResult = mirrorSwitcher.trySwitchMirror(this, block)
		return newResult ?: initialResult.getOrThrow()
	}

	private fun Result<Any>.isValidResult() = fold(
		onSuccess = {
			when (it) {
				is Collection<*> -> it.isNotEmpty()
				else -> true
			}
		},
		onFailure = {
			when (it.cause) {
				is CloudFlareProtectedException,
				is AuthRequiredException,
				is InteractiveActionRequiredException,
				is ProxyConfigException -> true

				else -> false
			}
		},
	)
}
