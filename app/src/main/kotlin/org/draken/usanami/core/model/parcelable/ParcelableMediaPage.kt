package org.draken.usanami.core.model.parcelable

import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.TypeParceler
import org.draken.usanami.core.model.MediaSource
import tsuki.model.MediaPage

object MediaPageParceler : Parceler<MediaPage> {
	override fun create(parcel: Parcel) = MediaPage(
		id = parcel.readLong(),
		url = requireNotNull(parcel.readString()),
		preview = parcel.readString(),
		source = MediaSource(parcel.readString()),
	)

	override fun MediaPage.write(parcel: Parcel, flags: Int) {
		parcel.writeLong(id)
		parcel.writeString(url)
		parcel.writeString(preview)
		parcel.writeString(source.name)
	}
}

@Parcelize
@TypeParceler<MediaPage, MediaPageParceler>
class ParcelableMediaPage(val page: MediaPage) : Parcelable
