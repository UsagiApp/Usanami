package org.draken.usanami.core.model

import tsuki.model.MediaSource

fun mangaSourceFromStoredKey(key: String?): MediaSource = MediaSource(key)
