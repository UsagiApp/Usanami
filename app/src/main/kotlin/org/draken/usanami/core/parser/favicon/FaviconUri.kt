package org.draken.usanami.core.parser.favicon

import android.net.Uri
import tsuki.model.MediaSource

const val URI_SCHEME_FAVICON = "favicon"

fun MediaSource.faviconUri(): Uri = Uri.fromParts(URI_SCHEME_FAVICON, name, null)