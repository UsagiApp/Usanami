package org.draken.usanami.core.model.parcelable

import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import org.draken.usanami.core.model.MediaSource
import tsuki.model.Episode

@Parcelize
data class ParcelableEpisode(
	val chapter: Episode,
) : Parcelable {

	companion object : Parceler<ParcelableEpisode> {

		override fun create(parcel: Parcel) = ParcelableEpisode(
			Episode(
				id = parcel.readLong(),
				title = parcel.readString(),
				number = parcel.readFloat(),
				volume = parcel.readInt(),
				url = parcel.readString().orEmpty(),
				scanlator = parcel.readString(),
				uploadDate = parcel.readLong(),
				branch = parcel.readString(),
				source = MediaSource(parcel.readString()),
			),
		)

		override fun ParcelableEpisode.write(parcel: Parcel, flags: Int) = with(chapter) {
			parcel.writeLong(id)
			parcel.writeString(title)
			parcel.writeFloat(number)
			parcel.writeInt(volume)
			parcel.writeString(url)
			parcel.writeString(scanlator)
			parcel.writeLong(uploadDate)
			parcel.writeString(branch)
			parcel.writeString(source.name)
		}
	}
}
