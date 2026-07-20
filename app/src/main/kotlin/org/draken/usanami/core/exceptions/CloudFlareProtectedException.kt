package org.draken.usanami.core.exceptions

import okhttp3.Headers
import org.draken.usanami.core.model.UnknownMediaSource
import tsuki.model.MediaSource
import tsuki.network.CloudFlareHelper

class CloudFlareProtectedException(
	override val url: String,
	source: MediaSource?,
	@Transient val headers: Headers,
) : CloudFlareException("Protected by CloudFlare", CloudFlareHelper.PROTECTION_CAPTCHA) {

	override val source: MediaSource = source ?: UnknownMediaSource
}
