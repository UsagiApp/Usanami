package org.draken.usanami.core.model.parcelable

import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import org.draken.usanami.core.model.MediaSource
import org.draken.usanami.core.util.ext.readParcelableCompat
import org.draken.usanami.core.util.ext.readSerializableCompat
import org.draken.usanami.core.util.ext.readStringSet
import org.draken.usanami.core.util.ext.writeStringSet
import tsuki.model.Media

@Parcelize
data class ParcelableMedia(
	val manga: Media,
	private val withDescription: Boolean = true,
) : Parcelable {

	companion object : Parceler<ParcelableMedia> {

		override fun ParcelableMedia.write(parcel: Parcel, flags: Int) = with(manga) {
			parcel.writeLong(id)
			parcel.writeString(title)
			parcel.writeStringSet(altTitles)
			parcel.writeString(url)
			parcel.writeString(publicUrl)
			parcel.writeFloat(rating)
			parcel.writeSerializable(contentRating)
			parcel.writeString(coverUrl)
			parcel.writeString(largeCoverUrl)
			parcel.writeString(description.takeIf { withDescription })
			parcel.writeParcelable(ParcelableMediaTags(tags), flags)
			parcel.writeSerializable(state)
			parcel.writeStringSet(authors)
			parcel.writeString(source.name)
		}

		override fun create(parcel: Parcel) = ParcelableMedia(
			Media(
				id = parcel.readLong(),
				title = requireNotNull(parcel.readString()),
				altTitles = parcel.readStringSet(),
				url = requireNotNull(parcel.readString()),
				publicUrl = requireNotNull(parcel.readString()),
				rating = parcel.readFloat(),
				contentRating = parcel.readSerializableCompat(),
				coverUrl = parcel.readString(),
				largeCoverUrl = parcel.readString(),
				description = parcel.readString(),
				tags = requireNotNull(parcel.readParcelableCompat<ParcelableMediaTags>()).tags,
				state = parcel.readSerializableCompat(),
				authors = parcel.readStringSet(),
				episodes = null,
				source = MediaSource(parcel.readString()),
			),
			withDescription = true,
		)
	}
}
