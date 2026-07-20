package org.draken.usanami.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.serialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import tsuki.model.MediaSource

object MediaSourceSerializer : KSerializer<MediaSource> {

    override val descriptor: SerialDescriptor = serialDescriptor<String>()

    override fun serialize(
        encoder: Encoder,
        value: MediaSource
    ) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): MediaSource = MediaSource(decoder.decodeString())
}
