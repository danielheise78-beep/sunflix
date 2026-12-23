package com.example.sunflix.data

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList

/** Kann dieses Gerät die Datei direkt abspielen? (Android: Prüfung der Hardware-Decoder) */
object CodecSupport {
    data class Verdict(val direct: Boolean, val reason: String?, val note: String? = null)

    private val decoders: List<Pair<String, MediaCodecInfo>> by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
                .flatMap { ci -> ci.supportedTypes.map { it.lowercase() to ci } }
        }.getOrDefault(emptyList())
    }

    private fun videoMime(c: String?) = when (c?.lowercase()) {
        "h264", "avc" -> "video/avc"
        "hevc", "h265" -> "video/hevc"
        "av1" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"
        "vp8" -> "video/x-vnd.on2.vp8"
        "mpeg2video", "mpeg2" -> "video/mpeg2"
        "mpeg4" -> "video/mp4v-es"
        else -> null
    }

    private fun audioMime(c: String?) = when (c?.lowercase()) {
        "aac" -> "audio/mp4a-latm"
        "mp3" -> "audio/mpeg"
        "ac3" -> "audio/ac3"
        "eac3" -> "audio/eac3"
        "dts", "dca" -> "audio/vnd.dts"
        "truehd" -> "audio/true-hd"
        "flac" -> "audio/flac"
        "opus" -> "audio/opus"
        "vorbis" -> "audio/vorbis"
        else -> if (c?.startsWith("pcm") == true) "audio/raw" else null
    }

    private fun has(mime: String) = decoders.any { it.first == mime }

    /** Kann ein Receiver/Fernseher den Ton direkt annehmen? (Durchleitung über HDMI) */
    private fun passthrough(context: Context, codec: String?): Boolean = runCatching {
        val caps = androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(context)
        val enc = when (codec?.lowercase()) {
            "ac3" -> androidx.media3.common.C.ENCODING_AC3
            "eac3" -> androidx.media3.common.C.ENCODING_E_AC3
            "dts", "dca" -> androidx.media3.common.C.ENCODING_DTS
            "truehd" -> androidx.media3.common.C.ENCODING_DOLBY_TRUEHD
            else -> return@runCatching false
        }
        caps.supportsEncoding(enc)
    }.getOrDefault(false)

    fun check(context: Context, src: MediaSourceInfo?): Verdict {
        if (src == null) return Verdict(true, null)
        val v = videoMime(src.videoCodec)
        if (src.videoCodec != null) {
            if (v == null || !has(v)) return Verdict(false, "Gerät kann ${prettyName(src.videoCodec)}-Video nicht abspielen")
            if (v == "video/hevc" && (src.bitDepth ?: 8) > 8) {
                val ok = decoders.filter { it.first == v }.any { (_, ci) ->
                    runCatching { ci.getCapabilitiesForType(v).profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 } }.getOrDefault(false)
                }
                if (!ok) return Verdict(false, "Gerät kann HEVC 10-Bit nicht abspielen")
            }
            val w = src.width; val h = src.height
            if (w != null && h != null) {
                val ok = decoders.filter { it.first == v }.any { (_, ci) ->
                    runCatching { ci.getCapabilitiesForType(v).videoCapabilities?.isSizeSupported(w, h) == true }.getOrDefault(false)
                }
                if (!ok) return Verdict(false, "Auflösung ${w}×${h} zu groß für dieses Gerät")
            }
        }
        val a = audioMime(src.audioCodec)
        if (src.audioCodec != null) {
            val canDecode = a != null && has(a)
            // Nachtmodus braucht dekodierten Ton – sonst übernimmt die VLC-Engine
            val pass = Settings(context).audioPassthrough && !Settings(context).nightMode && passthrough(context, src.audioCodec)
            if (!canDecode && !pass) return Verdict(false, "Ton ${prettyName(src.audioCodec)} wird hier nicht unterstützt")
            if (!canDecode && pass) return Verdict(true, null, "Ton wird an den Receiver durchgeleitet")
        }
        val note = if (src.isDolbyVision && !has("video/dolby-vision")) "Dolby Vision wird als HDR10 gezeigt" else null
        return Verdict(true, null, note)
    }

    private fun prettyName(c: String?) = com.example.sunflix.ui.prettyCodec(c)
}
