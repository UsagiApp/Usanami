package org.draken.usanami.player.du

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.draken.usanami.core.network.BaseHttpClient
import org.draken.usanami.core.network.webview.WebViewExecutor
import tsuki.model.MediaSource
import android.util.Log
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

internal data class DuPageData(
	val pv: String,
	val token: String,
	val kw: String,
	val userAgent: String,
)

internal object DuUrls {
	private const val DU_EMBED_HOST = "stream.googleapiscdn.com"
	private val DU_EMBED_PATH_REGEX = Regex("^/player/[0-9a-fA-F]{64}/?$")

	fun isDuEmbedUrl(rawUrl: String): Boolean {
		val url = rawUrl.toHttpUrlOrNull() ?: return false
		return url.host.equals(DU_EMBED_HOST, ignoreCase = true) &&
			DU_EMBED_PATH_REGEX.matches(url.encodedPath)
	}

	fun originOf(embedUrl: String): String {
		val url = embedUrl.toHttpUrlOrNull()
			?: throw IOException("Invalid DU embed URL")
		val defaultPort = if (url.scheme == "https") 443 else 80
		return if (url.port == defaultPort) {
			"${url.scheme}://${url.host}"
		} else {
			"${url.scheme}://${url.host}:${url.port}"
		}
	}

	fun embedVideoId(embedUrl: String): String {
		val url = embedUrl.toHttpUrlOrNull()
			?: throw IOException("Invalid DU embed URL")
		return url.encodedPath
			.removePrefix("/player/")
			.trimEnd('/')
			.ifEmpty { throw IOException("Invalid DU embed URL") }
	}
}

internal object DuHttp {
	private const val ACCEPT_LANGUAGE = "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7"

	fun secChUa(userAgent: String): String {
		val version = Regex("Chrome/(\\d+)").find(userAgent)?.groupValues?.getOrNull(1) ?: "130"
		return "\"Chromium\";v=\"$version\", \"Not.A/Brand\";v=\"24\", \"Android WebView\";v=\"$version\""
	}

	private fun commonHeaders(userAgent: String): Headers.Builder = Headers.Builder()
		.add("User-Agent", userAgent)
		.add("Accept", "*/*")
		.add("Accept-Language", ACCEPT_LANGUAGE)
		.add("sec-ch-ua", secChUa(userAgent))
		.add("sec-ch-ua-mobile", "?1")
		.add("sec-ch-ua-platform", "\"Android\"")

	fun apiRequest(url: String, embedUrl: String, userAgent: String): Request.Builder = Request.Builder()
		.url(url)
		.headers(
			commonHeaders(userAgent)
				.add("Referer", embedUrl)
				.add("Sec-Fetch-Dest", "empty")
				.add("Sec-Fetch-Mode", "cors")
				.add("Sec-Fetch-Site", "same-origin")
				.add("Upgrade-Insecure-Requests", "1")
				.build(),
		)

	fun crossOriginRequest(
		url: String,
		origin: String,
		userAgent: String,
		range: String? = null,
	): Request.Builder {
		val headers = commonHeaders(userAgent)
			.add("Origin", origin)
			.add("Referer", "$origin/")
			.add("Sec-Fetch-Dest", "empty")
			.add("Sec-Fetch-Mode", "cors")
			.add("Sec-Fetch-Site", "cross-site")
		if (range != null) headers.add("Range", range)
		return Request.Builder().url(url).headers(headers.build())
	}

	fun keyIdFromUri(keyUri: String): String {
		val match = SEG_ID_REGEX.find(keyUri)
			?: throw IOException("Invalid DU segment key URI")
		return match.groupValues[1]
	}

	private val SEG_ID_REGEX = Regex("/seg-key/([A-Za-z0-9_-]{32,44})(?:[?#]|$)")
}

class DuPlaybackSession internal constructor(
	val playlistUrl: String,
	private val onClose: () -> Unit,
) : Closeable {
	private val closed = AtomicBoolean(false)

	override fun close() {
		if (closed.compareAndSet(false, true)) {
			onClose()
		}
	}
}

@Singleton
class DuPlaybackManager @Inject constructor(
	@BaseHttpClient private val client: OkHttpClient,
	private val webViewExecutor: WebViewExecutor,
) {

	suspend fun open(embedUrl: String, source: MediaSource): DuPlaybackSession {
		val origin = DuUrls.originOf(embedUrl)
		val page = webViewExecutor.loadDuPage(embedUrl, source)
		Log.i("DuPlayback", "page globals loaded pv=${page.pv.length} token=${page.token.length} kw=${page.kw.length} ua=${page.userAgent}")
		var created: DuPlaybackSession? = null
		try {
			return withContext(Dispatchers.IO) {
				val playlistUrl = buildPlaylistUrl(embedUrl, origin, page)
			val request = DuHttp.apiRequest(playlistUrl, embedUrl, page.userAgent)
				.tag(MediaSource::class.java, source)
				.build()
			var rawPlaylist = ""
			var envelopeHeader = ""
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					val body = runCatching { response.body.string().take(300) }.getOrDefault("")
					throw IOException("DU playlist HTTP ${response.code}: $body")
				}
				envelopeHeader = response.header("x-envelope")
					?: throw IOException("DU playlist missing x-envelope header")
				rawPlaylist = response.body.string()
			}
			Log.i("DuPlayback", "playlist HTTP ok raw=${rawPlaylist.length}")
			val envelope = DuPlaylistCrypto.parseEnvelope(envelopeHeader)
			val finalPlaylist = DuPlaylistCrypto.decryptPlaylist(rawPlaylist, envelope, origin)
			Log.i("DuPlayback", "playlist decrypted=${finalPlaylist.length}")
			val key64 = DuPlaylistCrypto.key64FromToken(page.token)
			val proxy = DuHlsProxyServer(
				client = client,
				origin = origin,
				embedUrl = embedUrl,
				page = page,
				key64 = key64,
				finalPlaylist = finalPlaylist,
				source = source,
			)
				try {
					val localUrl = proxy.start()
					Log.i("DuPlayback", "proxy started ${localUrl.substringBeforeLast('/')}")
					DuPlaybackSession(localUrl) { proxy.close() }.also { created = it }
				} catch (e: Exception) {
					proxy.close()
					throw e
				}
			}
		} catch (e: Throwable) {
			created?.close()
			throw e
		}
	}

	private fun buildPlaylistUrl(embedUrl: String, origin: String, page: DuPageData): String {
		val videoId = DuUrls.embedVideoId(embedUrl)
		val host = embedUrl.toHttpUrlOrNull()?.host ?: "stream.googleapiscdn.com"
		val fc = DuPlaylistCrypto.Base64Url.encode(host.toByteArray(Charsets.UTF_8))
		return "$origin/playlist/$videoId/playlist.m3u8?token=${page.token}&fc=$fc&pv=${page.pv}"
	}
}
