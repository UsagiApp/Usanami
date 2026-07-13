package org.draken.usanami.scrobbling.common.domain

import okio.IOException
import org.draken.usanami.scrobbling.common.domain.model.ScrobblerService

class ScrobblerAuthRequiredException(
	val scrobbler: ScrobblerService,
) : IOException()
