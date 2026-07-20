package org.draken.usanami.core.exceptions

import org.draken.usanami.core.model.UnknownMediaSource
import tsuki.model.MediaSource
import tsuki.network.CloudFlareHelper

class CloudFlareBlockedException(
	override val url: String,
	source: MediaSource?,
) : CloudFlareException("Blocked by CloudFlare", CloudFlareHelper.PROTECTION_BLOCKED) {

	override val source: MediaSource = source ?: UnknownMediaSource
}
