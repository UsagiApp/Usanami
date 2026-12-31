package org.draken.usanami.core.network.webview

import android.content.Context
import android.net.Uri
import android.util.AndroidRuntimeException
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Headers
import org.draken.usanami.core.exceptions.CloudFlareException
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.network.CommonHeaders
import org.draken.usanami.core.network.cookies.MutableCookieJar
import org.draken.usanami.core.network.proxy.ProxyProvider
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.parser.MediaParserRepository
import org.draken.usanami.core.util.ext.configureForParser
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.player.du.DuPageData
import org.json.JSONObject
import org.json.JSONTokener
import tsuki.model.MediaSource
import tsuki.util.runCatchingCancellable
import java.io.ByteArrayInputStream
import java.io.IOException
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

@Singleton
class WebViewExecutor @Inject constructor(
	@ApplicationContext private val context: Context,
	private val proxyProvider: ProxyProvider,
	private val cookieJar: MutableCookieJar,
	private val mangaRepositoryFactoryProvider: Provider<MediaRepository.Factory>,
) {

	private var webViewCached: WeakReference<WebView>? = null
	private val mutex = Mutex()

	val defaultUserAgent: String? by lazy {
		try {
			WebSettings.getDefaultUserAgent(context)
		} catch (e: AndroidRuntimeException) {
			e.printStackTraceDebug()
			// Probably WebView is not available
			null
		}
	}

	suspend fun evaluateJs(baseUrl: String?, script: String): String? = mutex.withLock {
		withContext(Dispatchers.Main.immediate) {
			val webView = obtainWebView()
			try {
				if (!baseUrl.isNullOrEmpty()) {
					suspendCoroutine { cont ->
						webView.webViewClient = ContinuationResumeWebViewClient(cont)
						webView.loadDataWithBaseURL(baseUrl, " ", "text/html", null, null)
					}
				}
				suspendCoroutine { cont ->
					webView.evaluateJavascript(script) { result ->
						cont.resume(result?.takeUnless { it == "null" })
					}
				}
			} finally {
				webView.reset()
			}
		}
	}

	suspend fun tryResolveCaptcha(exception: CloudFlareException, timeout: Long): Boolean = mutex.withLock {
		runCatchingCancellable {
			withContext(Dispatchers.Main.immediate) {
				val webView = obtainWebView()
				try {
					exception.source.getUserAgent()?.let {
						webView.settings.userAgentString = it
					}
					withTimeout(timeout) {
						suspendCancellableCoroutine { cont ->
							webView.webViewClient = CaptchaContinuationClient(
								cookieJar = cookieJar,
								targetUrl = exception.url,
								continuation = cont,
							)
							webView.loadUrl(exception.url)
						}
					}
				} finally {
					webView.reset()
				}
			}
		}.onFailure { e ->
			exception.addSuppressed(e)
			e.printStackTraceDebug()
		}.isSuccess
	}

	/**
	 * Loads a stream.googleapiscdn.com (DU) embed page in the hidden WebView and
	 * reads the short-lived globals planted by its inline script. Every non-main
	 * request is blocked so only the page document and its inline script run.
	 * Missing globals indicate a Cloudflare challenge; throws
	 * [CloudFlareProtectedException] so the user can solve it in the browser.
	 */
	internal suspend fun loadDuPage(url: String, source: MediaSource): DuPageData = mutex.withLock {
		withContext(Dispatchers.Main.immediate) {
			val webView = obtainWebView()
			try {
				val userAgent = webView.settings.userAgentString ?: defaultUserAgent.orEmpty()
				val mainHost = Uri.parse(url).host
				withTimeout(DU_PAGE_TIMEOUT_MS) {
					suspendCancellableCoroutine { cont ->
						webView.webViewClient = object : WebViewClient() {
							override fun shouldInterceptRequest(
								view: WebView?,
								request: WebResourceRequest?,
							): WebResourceResponse? {
								if (request == null || request.isForMainFrame) return null
								val reqUri = request.url
								// The inline script reads jwplayer.defaults before
								// setting _avsSk/_avsKw, so allow only the same-origin
								// jwplayer bundle and block everything else.
								if (reqUri.host == mainHost && reqUri.encodedPath.orEmpty().startsWith("/static/jwplayer/")) {
									return null
								}
								return WebResourceResponse(
									"text/plain",
									"utf-8",
									204,
									"No Content",
									emptyMap(),
									ByteArrayInputStream(ByteArray(0)),
								)
							}

							override fun onPageFinished(view: WebView?, loadedUrl: String?) {
								if (!cont.isActive) return
								if (loadedUrl.isNullOrBlank() || !loadedUrl.startsWith("http")) return
								view?.evaluateJavascript(DU_EXTRACT_JS) { raw ->
									if (!cont.isActive) return@evaluateJavascript
									val data = parseDuPageData(raw, userAgent)
									if (data != null) {
										cont.resume(data)
									} else {
										android.util.Log.w("DuPage", "extract missing globals")
										cont.resumeWithException(
											cloudFlareProtected(url, source, userAgent),
										)
									}
								}
							}

							override fun onReceivedError(
								view: WebView?,
								request: WebResourceRequest?,
								error: android.webkit.WebResourceError?,
							) {
								if (request?.isForMainFrame == true && cont.isActive) {
									cont.resumeWithException(
										IOException(
											"DU embed load failed: ${error?.description ?: "unknown"}",
										),
									)
								}
							}
						}
						webView.loadUrl(url)
					}
				}
			} finally {
				webView.reset()
			}
		}
	}

	private fun parseDuPageData(raw: String?, fallbackUserAgent: String): DuPageData? {
		if (raw.isNullOrBlank() || raw == "null") return null
		return runCatching {
			val parsed = JSONTokener(raw).nextValue()
			val json = when (parsed) {
				is JSONObject -> parsed
				is String -> JSONObject(parsed)
				else -> null
			} ?: return@runCatching null
			val pv = json.optString("pv")
			val token = json.optString("sk")
			val kw = json.optString("kw")
			if (pv.isBlank() || token.isBlank() || kw.isBlank()) return@runCatching null
			val userAgent = json.optString("ua").ifBlank { fallbackUserAgent }
			DuPageData(pv = pv, token = token, kw = kw, userAgent = userAgent)
		}.getOrNull()
	}

	private fun cloudFlareProtected(
		url: String,
		source: MediaSource,
		userAgent: String,
	): CloudFlareProtectedException {
		val headers = Headers.Builder()
			.add("User-Agent", userAgent)
			.add("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
			.add("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7")
			.build()
		return CloudFlareProtectedException(url, source, headers)
	}

	private suspend fun obtainWebView(): WebView {
		webViewCached?.get()?.let {
			return it
		}
		return withContext(Dispatchers.Main.immediate) {
			webViewCached?.get()?.let {
				return@withContext it
			}
			WebView(context).also {
				it.configureForParser(null)
				webViewCached = WeakReference(it)
				proxyProvider.applyWebViewConfig()
				it.onResume()
				it.resumeTimers()
			}
		}
	}

	private fun MediaSource.getUserAgent(): String? {
		val repository = mangaRepositoryFactoryProvider.get().create(this) as? MediaParserRepository
		return repository?.getRequestHeaders()?.get(CommonHeaders.USER_AGENT)
	}

	@MainThread
	private fun WebView.reset() {
		stopLoading()
		webViewClient = WebViewClient()
		settings.userAgentString = defaultUserAgent
		loadDataWithBaseURL(null, " ", "text/html", null, null)
		clearHistory()
	}

	private companion object {
		const val DU_PAGE_TIMEOUT_MS = 30_000L
		const val DU_EXTRACT_JS = """
			(function(){
				return JSON.stringify({
					pv: window._avsPv,
					sk: window._avsSk,
					kw: window._avsKw,
					ua: navigator.userAgent,
					href: location.href
				});
			})()
		"""
	}
}
