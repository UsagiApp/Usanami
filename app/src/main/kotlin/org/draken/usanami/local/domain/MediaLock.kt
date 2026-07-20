package org.draken.usanami.local.domain

import org.draken.usanami.core.util.MultiMutex
import tsuki.model.Media
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaLock @Inject constructor() : MultiMutex<Media>()
