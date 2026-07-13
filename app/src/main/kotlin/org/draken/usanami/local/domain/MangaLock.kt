package org.draken.usanami.local.domain

import org.draken.usanami.core.util.MultiMutex
import tsuki.model.Manga
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MangaLock @Inject constructor() : MultiMutex<Manga>()
