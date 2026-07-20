package org.draken.usanami.details.ui.pager.pages

import coil3.key.Keyer
import coil3.request.Options
import tsuki.model.MediaPage

class MediaPageKeyer : Keyer<MediaPage> {

	override fun key(data: MediaPage, options: Options) = data.url
}
