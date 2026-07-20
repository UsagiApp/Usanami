package org.draken.usanami.filter.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonIgnoreUnknownKeys
import org.draken.usanami.core.model.MediaSourceSerializer
import tsuki.model.MediaListFilter
import tsuki.model.MediaSource

@Serializable
@JsonIgnoreUnknownKeys
data class PersistableFilter(
    @SerialName("name")
    val name: String,
    @Serializable(with = MediaSourceSerializer::class)
    @SerialName("source")
    val source: MediaSource,
    @Serializable(with = MediaListFilterSerializer::class)
    @SerialName("filter")
    val filter: MediaListFilter,
) {

    val id: Int
        get() = name.hashCode()

    companion object {

        const val MAX_TITLE_LENGTH = 18
    }
}
