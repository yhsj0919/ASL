package dev.asl.codec

import android.media.MediaCodecList
import android.media.MediaFormat

internal object HostVideoCodecs {
    data class Component(val name: String, val encoder: Boolean, val mime: String)

    val components: List<Component> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isHardwareAccelerated && !it.isAlias }
            .flatMap { codec ->
                codec.supportedTypes.filter { it.startsWith("video/") }.map { mime ->
                    Component(codec.name, codec.isEncoder, mime)
                }
            }
    }

    fun supportsAvcDecode() = components.any { !it.encoder && it.mime == MediaFormat.MIMETYPE_VIDEO_AVC }
}
