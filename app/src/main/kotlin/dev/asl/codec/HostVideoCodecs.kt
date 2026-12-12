package dev.asl.codec

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat

internal object HostVideoCodecs {
    // VVC constants are public from API 37. ASL still compiles against API 36.
    private const val VVC_MIME = "video/vvc"
    private const val VVC_MAIN10_PROFILE = 2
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

    private fun decoderProfiles(mime: String): Set<Int> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isHardwareAccelerated && !it.isAlias && !it.isEncoder && mime in it.supportedTypes }
            .flatMap { it.getCapabilitiesForType(mime).profileLevels.map { capability -> capability.profile } }
            .toSet()

    private val vaProfiles by lazy {
        val avc = decoderProfiles(MediaFormat.MIMETYPE_VIDEO_AVC)
        val vp9 = decoderProfiles(MediaFormat.MIMETYPE_VIDEO_VP9)
        val hevc = decoderProfiles(MediaFormat.MIMETYPE_VIDEO_HEVC)
        val vvc = decoderProfiles(VVC_MIME)
        val av1 = decoderProfiles(MediaFormat.MIMETYPE_VIDEO_AV1)
        buildMap {
            if (MediaCodecInfo.CodecProfileLevel.AV1ProfileMain8 in av1 &&
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 in av1
            ) {
                put("ASL_EXPERIMENTAL_AV1_VA", "1")
            }
            if (MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 in avc) put("ASL_H264_VA_HIGH10", "1")
            if (VVC_MAIN10_PROFILE in vvc) put("ASL_VVC_VA_MAIN10", "1")
            if (MediaCodecInfo.CodecProfileLevel.VP9Profile0 in vp9) put("ASL_VP9_VA_PROFILE0", "1")
            if (MediaCodecInfo.CodecProfileLevel.VP9Profile2 in vp9) put("ASL_VP9_VA_PROFILE2", "1")
            if (MediaCodecInfo.CodecProfileLevel.HEVCProfileMain in hevc) put("ASL_HEVC_VA_MAIN", "1")
            if (MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 in hevc) put("ASL_HEVC_VA_MAIN10", "1")
        }
    }

    fun vaProfileEnvironment() = vaProfiles
    fun supportsAvcDecode() = components.any { !it.encoder && it.mime == MediaFormat.MIMETYPE_VIDEO_AVC }
}
