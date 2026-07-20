package org.draken.usanami.player.playlist

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class PlaylistItem(
    val title: String,
    val url: String,
    val episodeNumber: Float,
    val duration: Long = 0L,
    val artworkUrl: String? = null,
    val sourceId: Long = 0L,
) : Parcelable
