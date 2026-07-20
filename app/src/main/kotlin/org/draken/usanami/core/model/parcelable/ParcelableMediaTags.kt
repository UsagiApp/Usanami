package org.draken.usanami.core.model.parcelable

import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.TypeParceler
import org.draken.usanami.core.model.MediaSource
import tsuki.model.MediaTag

object MediaTagParceler : Parceler<MediaTag> {
	override fun create(parcel: Parcel) = MediaTag(
		title = requireNotNull(parcel.readString()),
		key = requireNotNull(parcel.readString()),
		source = MediaSource(parcel.readString()),
	)

	override fun MediaTag.write(parcel: Parcel, flags: Int) {
		parcel.writeString(title)
		parcel.writeString(key)
		parcel.writeString(source.name)
	}
}

@Parcelize
@TypeParceler<MediaTag, MediaTagParceler>
data class ParcelableMediaTags(val tags: Set<MediaTag>) : Parcelable
