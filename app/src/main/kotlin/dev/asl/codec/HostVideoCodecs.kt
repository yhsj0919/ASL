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

    // Width and height maxima are not necessarily valid together. Encode runs of
    // aligned widths sharing the same height ceiling, independently for each MIME.
    private fun limits(video: MediaCodecInfo.VideoCapabilities): String {
        val widths = video.supportedWidths
        val heights = video.supportedHeights
        val runs = mutableListOf<String>()
        var lastHeight = 0
        for (w in widths.lower..widths.upper step video.widthAlignment) {
            val h = try {
                video.getSupportedHeightsFor(w).upper
            } catch (_: IllegalArgumentException) {
                0
            }
            if (h != lastHeight && w > widths.lower) runs.add("${w - video.widthAlignment}:$lastHeight")
            lastHeight = h
        }
        runs.add("${widths.upper}:$lastHeight")
        val rates = listOf(1280 to 720, 1920 to 1080, 3840 to 2160, 7680 to 4320, 8192 to 4320)
            .mapNotNull { (w, h) ->
                if (!video.isSizeSupported(w, h)) return@mapNotNull null
                val fps = video.getSupportedFrameRatesFor(w, h).upper.toInt()
                "${w}x$h@$fps"
            }
        return "${widths.lower},${heights.lower},${widths.upper},${heights.upper};" +
            runs.joinToString(",") + ";" + rates.joinToString(",")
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
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            fun publishEncoder(key: String, mime: String, profile: Int, format: Int) {
                for (codec in codecs) {
                    if (!codec.isEncoder || codec.isAlias || !codec.isHardwareAccelerated || mime !in codec.supportedTypes) continue
                    val caps = codec.getCapabilitiesForType(mime)
                    if (caps.profileLevels.none { it.profile == profile } || format !in caps.colorFormats) continue
                    if (caps.encoderCapabilities?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) != true) continue
                    val video = caps.videoCapabilities ?: continue
                    put("ASL_VA_CAPS_${key}_ENC", limits(video))
                    put("ASL_VA_${key}_ENCODER", codec.name)
                    if (MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in caps.colorFormats) {
                        put("ASL_VA_${key}_SURFACE", "1")
                    }
                    return
                }
            }
            val nv12 = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            publishEncoder("AVC", MediaFormat.MIMETYPE_VIDEO_AVC, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, nv12)
            publishEncoder("HEVC", MediaFormat.MIMETYPE_VIDEO_HEVC, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain, nv12)
            publishEncoder("HEVC10", MediaFormat.MIMETYPE_VIDEO_HEVC, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010)
            for ((key, mime) in mapOf("AVC" to MediaFormat.MIMETYPE_VIDEO_AVC,
                "HEVC" to MediaFormat.MIMETYPE_VIDEO_HEVC, "VP9" to MediaFormat.MIMETYPE_VIDEO_VP9,
                "AV1" to MediaFormat.MIMETYPE_VIDEO_AV1, "VVC" to VVC_MIME)) {
                val decoder = codecs.firstOrNull {
                    !it.isEncoder && !it.isAlias && it.isHardwareAccelerated && mime in it.supportedTypes
                } ?: continue
                val video = decoder.getCapabilitiesForType(mime).videoCapabilities ?: continue
                put("ASL_VA_CAPS_$key", limits(video))
            }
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
