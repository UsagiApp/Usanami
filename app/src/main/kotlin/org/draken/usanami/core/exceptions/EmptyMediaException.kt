package org.draken.usanami.core.exceptions

import org.draken.usanami.details.ui.pager.EmptyMediaReason
import tsuki.model.Media

class EmptyMediaException(
    val reason: EmptyMediaReason?,
    val manga: Media,
    cause: Throwable?
) : IllegalStateException(cause)
