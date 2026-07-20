package org.draken.usanami.core.model.parcelable

import android.os.Parcel
import kotlinx.parcelize.Parceler
import org.draken.usanami.core.model.MediaSource
import tsuki.model.MediaSource

class MediaSourceParceler : Parceler<MediaSource> {

	override fun create(parcel: Parcel): MediaSource = MediaSource(parcel.readString())

	override fun MediaSource.write(parcel: Parcel, flags: Int) {
		parcel.writeString(name)
	}
}
