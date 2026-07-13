package org.draken.usanami.core.exceptions

import org.draken.usanami.details.ui.pager.EmptyMangaReason
import tsuki.model.Manga

class EmptyMangaException(
    val reason: EmptyMangaReason?,
    val manga: Manga,
    cause: Throwable?
) : IllegalStateException(cause)
