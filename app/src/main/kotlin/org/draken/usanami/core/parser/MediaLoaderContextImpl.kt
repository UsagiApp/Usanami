package org.draken.usanami.core.parser

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import androidx.annotation.Keep
import androidx.core.os.LocaleListCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.draken.usanami.core.exceptions.InteractiveActionRequiredException
import org.draken.usanami.core.image.BitmapDecoderCompat
import org.draken.usanami.core.network.MediaHttpClient
import org.draken.usanami.core.network.cookies.MutableCookieJar
import org.draken.usanami.core.network.webview.WebViewExecutor
import org.draken.usanami.core.prefs.SourceSettings
import org.draken.usanami.core.util.ext.toList
import org.draken.usanami.core.util.ext.toMimeType
import org.draken.usanami.core.util.ext.use
import tsuki.MediaLoaderContext
import tsuki.MediaParser
import tsuki.bitmap.Bitmap
import tsuki.config.MediaSourceConfig
import tsuki.model.MediaSource
import tsuki.network.UserAgents
import tsuki.util.map
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Keep
@Singleton
class MediaLoaderContextImpl @Inject constructor(
	@MediaHttpClient override val httpClient: OkHttpClient,
	override val cookieJar: MutableCookieJar,
	@ApplicationContext private val androidContext: Context,
	private val webViewExecutor: WebViewExecutor,
	private val mangaDynamicRepository: MediaDynamicRepository,
) : MediaLoaderContext() {

	private val jsTimeout = TimeUnit.SECONDS.toMillis(4)

	@Deprecated("Provide a base url")
	@SuppressLint("SetJavaScriptEnabled")
	override suspend fun evaluateJs(script: String): String? = evaluateJs("", script)

	override suspend fun evaluateJs(baseUrl: String, script: String): String? = withTimeout(jsTimeout) {
		webViewExecutor.evaluateJs(baseUrl, script)
	}

	override fun getDefaultUserAgent(): String = webViewExecutor.defaultUserAgent ?: UserAgents.FIREFOX_MOBILE

	override fun getParserSources(): List<MediaSource> = org.draken.usanami.core.model.MediaSourceRegistry.sources

	override fun newParserInstance(source: MediaSource): MediaParser =
		mangaDynamicRepository.create(source, this)

	override fun getConfig(source: MediaSource): MediaSourceConfig {
		return SourceSettings(androidContext, source)
	}

	override fun encodeBase64(data: ByteArray): String {
		return Base64.encodeToString(data, Base64.NO_WRAP)
	}

	override fun decodeBase64(data: String): ByteArray {
		return Base64.decode(data, Base64.DEFAULT)
	}

	override fun getPreferredLocales(): List<Locale> {
		return LocaleListCompat.getAdjustedDefault().toList()
	}

	override fun requestBrowserAction(
		parser: MediaParser,
		url: String,
	): Nothing = throw InteractiveActionRequiredException(parserSourceName(parser), url)

	override fun redrawImageResponse(response: Response, redraw: (image: Bitmap) -> Bitmap): Response {
		return response.map { body ->
			BitmapDecoderCompat.decode(body.byteStream(), body.contentType()?.toMimeType(), isMutable = true)
				.use { bitmap ->
					(redraw(BitmapWrapper.create(bitmap)) as BitmapWrapper).use { result ->
						Buffer().also {
							result.compressTo(it.outputStream())
						}.asResponseBody("image/jpeg".toMediaType())
					}
				}
		}
	}

	override fun createBitmap(width: Int, height: Int): Bitmap = BitmapWrapper.create(width, height)

	private fun parserSourceName(parser: MediaParser): String {
		val s = runCatching { parser.javaClass.getMethod("getSource").invoke(parser) }.getOrNull() ?: return "Unknown"
		if (s is String) return s
		if (s is MediaSource) return s.name
		return listOf("getName", "name").firstNotNullOfOrNull { m ->
			runCatching { s.javaClass.getMethod(m).invoke(s) as? String }.getOrNull()?.takeIf { it.isNotBlank() }
		} ?: s.toString()
	}
}
