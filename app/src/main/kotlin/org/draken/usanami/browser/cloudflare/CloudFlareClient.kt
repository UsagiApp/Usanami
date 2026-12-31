package org.draken.usanami.browser.cloudflare

import android.graphics.Bitmap
import android.webkit.WebView
import org.draken.usanami.browser.BrowserClient
import org.draken.usanami.core.network.cookies.MutableCookieJar
import org.draken.usanami.core.network.webview.adblock.AdBlock
import tsuki.network.CloudFlareHelper

private const val LOOP_COUNTER = 5

private val CHALLENGE_CHECK_JS = """
(() => {
  const title = (document.title || '').toLowerCase();
  const text = ((document.body && document.body.innerText) || '').toLowerCase();
  const marker = document.querySelector('#challenge-form, #challenge-running, #challenge-stage, #cf-wrapper, #turnstile-wrapper, .cf-turnstile, iframe[src*="challenges.cloudflare.com"]');
  const challenge = !!marker ||
    title.includes('just a moment') ||
    title.includes('attention required') ||
    text.includes('verify you are human') ||
    text.includes('checking your browser') ||
    text.includes('needs to review the security of your connection');
  return !challenge;
})()
""".trimIndent()

class CloudFlareClient(
	private val cookieJar: MutableCookieJar,
	private val callback: CloudFlareCallback,
	adBlock: AdBlock,
	private val targetUrl: String,
) : BrowserClient(callback, adBlock) {

	private val oldClearance = getClearance()
	private var counter = 0
	private var passed = false

	override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
		super.onPageStarted(view, url, favicon)
		checkClearance()
	}

	override fun onPageCommitVisible(view: WebView, url: String) {
		super.onPageCommitVisible(view, url)
		callback.onPageLoaded()
	}

	override fun onPageFinished(webView: WebView, url: String) {
		super.onPageFinished(webView, url)
		callback.onPageLoaded()
		checkPageReady(webView, url)
	}

	fun reset() {
		counter = 0
	}

	private fun checkClearance() {
		if (passed) return
		val clearance = getClearance()
		if (clearance != null && clearance != oldClearance) {
			markPassed()
		} else {
			counter++
			if (counter >= LOOP_COUNTER) {
				reset()
				callback.onLoopDetected()
			}
		}
	}

	/**
	 * Some sites let the WebView pass Cloudflare immediately (for example because it
	 * sends browser client hints) without issuing a new cf_clearance cookie. Once the
	 * loaded document is no longer a challenge page, treat it as solved so the user
	 * returns to the player and reloads manually.
	 */
	private fun checkPageReady(webView: WebView, url: String) {
		if (passed || (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))) {
			return
		}
		webView.evaluateJavascript(CHALLENGE_CHECK_JS) { result ->
			if (!passed && result == "true") {
				markPassed()
			}
		}
	}

	private fun markPassed() {
		if (passed) return
		passed = true
		callback.onCheckPassed()
	}

	private fun getClearance() = CloudFlareHelper.getClearanceCookie(cookieJar, targetUrl)
}
