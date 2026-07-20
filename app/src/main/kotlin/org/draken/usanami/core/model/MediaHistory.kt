package org.draken.usanami.core.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import java.time.Instant

@Parcelize
data class MediaHistory(
	val createdAt: Instant,
	val updatedAt: Instant,
	val episodeId: Long,
	val page: Int,
	val scroll: Int,
	val percent: Float,
	val episodesCount: Int,
) : Parcelable
