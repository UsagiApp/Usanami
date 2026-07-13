package org.draken.usanami.history.domain.model

import org.draken.usanami.core.model.MangaHistory
import tsuki.model.Manga

data class MangaWithHistory(
	val manga: Manga,
	val history: MangaHistory
)
