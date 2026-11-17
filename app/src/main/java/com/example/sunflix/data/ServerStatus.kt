package com.example.sunflix.data

import org.json.JSONObject

/** Allgemeine Server-Infos. */
data class ServerInfo(
    val name: String,
    val version: String,
    val os: String?,
    val movies: Int?,
    val series: Int?,
    val episodes: Int?,
)

/** Eine laufende Wiedergabe. */
data class NowPlaying(
    val itemId: String,
    val title: String,
    val subtitle: String?,
    val imageTag: String?,
    val imageItemId: String,
    val positionMs: Long,
    val runtimeMs: Long,
    val paused: Boolean,
    val playMethod: String,          // DirectPlay | DirectStream | Transcode
    val bitrate: Long?,              // bit/s
    val sourceVideo: String?,        // z. B. "1920×1080 H264"
    val sourceAudio: String?,        // z. B. "AC3 5.1"
    val targetVideo: String?,        // nur beim Umwandeln
    val targetAudio: String?,
    val transcodeReasons: List<String>,
    val transcodeProgress: Double?,
) {
    val progress: Float get() = if (runtimeMs > 0) (positionMs.toFloat() / runtimeMs).coerceIn(0f, 1f) else 0f
}

/** Ein verbundenes Gerät / eine Sitzung. */
data class SessionInfo(
    val id: String,
    val user: String?,
    val client: String,
    val device: String,
    val appVersion: String?,
    val remoteAddress: String?,
    val nowPlaying: NowPlaying?,
)

internal object ServerStatusParser {

    fun sessions(json: org.json.JSONArray): List<SessionInfo> = (0 until json.length()).map { i ->
        val s = json.getJSONObject(i)
        SessionInfo(
            id = s.optString("Id"),
            user = s.str("UserName"),
            client = s.str("Client") ?: "Unbekannte App",
            device = s.str("DeviceName") ?: "Unbekanntes Gerät",
            appVersion = s.str("ApplicationVersion"),
            remoteAddress = s.str("RemoteEndPoint"),
            nowPlaying = s.optJSONObject("NowPlayingItem")?.let { nowPlaying(it, s) },
        )
    }

    private fun nowPlaying(item: JSONObject, session: JSONObject): NowPlaying {
        val state = session.optJSONObject("PlayState") ?: JSONObject()
        val tc = session.optJSONObject("TranscodingInfo")
        val streams = item.optJSONArray("MediaStreams")
        var video: JSONObject? = null
        var audio: JSONObject? = null
        if (streams != null) for (i in 0 until streams.length()) {
            val st = streams.getJSONObject(i)
            when (st.optString("Type")) {
                "Video" -> if (video == null) video = st
                "Audio" -> if (audio == null || st.optBoolean("IsDefault")) audio = st
            }
        }
        val isEpisode = item.optString("Type") == "Episode"
        val season = item.int("ParentIndexNumber")
        val episode = item.int("IndexNumber")

        val sourceBitrate = video?.optLong("BitRate")?.takeIf { it > 0 }
            ?: item.optLong("Bitrate").takeIf { it > 0 }
        val transcoding = state.optString("PlayMethod") == "Transcode" && tc != null

        return NowPlaying(
            itemId = item.optString("Id"),
            title = if (isEpisode) item.str("SeriesName") ?: item.optString("Name") else item.optString("Name"),
            subtitle = if (isEpisode) listOfNotNull(
                if (season != null && episode != null) "S$season E$episode" else null,
                item.str("Name")
            ).joinToString(" · ") else item.int("ProductionYear")?.toString(),
            imageTag = item.optJSONObject("ImageTags")?.str("Primary") ?: item.str("SeriesPrimaryImageTag"),
            imageItemId = if (item.optJSONObject("ImageTags")?.str("Primary") != null) item.optString("Id")
                else item.str("SeriesId") ?: item.optString("Id"),
            positionMs = state.optLong("PositionTicks") / 10_000,
            runtimeMs = item.optLong("RunTimeTicks") / 10_000,
            paused = state.optBoolean("IsPaused"),
            playMethod = state.str("PlayMethod") ?: "?",
            bitrate = if (transcoding) tc?.optLong("Bitrate")?.takeIf { it > 0 } ?: sourceBitrate else sourceBitrate,
            sourceVideo = video?.let { v ->
                listOfNotNull(
                    if (v.optInt("Width") > 0) "${v.optInt("Width")}×${v.optInt("Height")}" else null,
                    v.str("Codec")?.uppercase(),
                    v.str("VideoRange")?.takeIf { it != "SDR" },
                ).joinToString(" ")
            },
            sourceAudio = audio?.let { a ->
                listOfNotNull(a.str("Codec")?.uppercase(), channels(a.optInt("Channels")), a.str("Language")).joinToString(" ")
            },
            targetVideo = if (transcoding) tc?.let { t ->
                if (t.optBoolean("IsVideoDirect")) "unverändert" else listOfNotNull(
                    if (t.optInt("Width") > 0) "${t.optInt("Width")}×${t.optInt("Height")}" else null,
                    t.str("VideoCodec")?.uppercase(),
                ).joinToString(" ")
            } else null,
            targetAudio = if (transcoding) tc?.let { t ->
                if (t.optBoolean("IsAudioDirect")) "unverändert"
                else listOfNotNull(t.str("AudioCodec")?.uppercase(), channels(t.optInt("AudioChannels"))).joinToString(" ")
            } else null,
            transcodeReasons = tc?.optJSONArray("TranscodeReasons")?.let { a -> List(a.length()) { reason(a.getString(it)) } }
                ?: emptyList(),
            transcodeProgress = tc?.optDouble("CompletionPercentage")?.takeIf { !it.isNaN() },
        )
    }

    private fun channels(n: Int) = when (n) {
        0 -> null; 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n Kanäle"
    }

    /** Emby-Gründe fürs Umwandeln auf Deutsch. */
    private fun reason(r: String) = when (r) {
        "ContainerNotSupported" -> "Container nicht unterstützt"
        "VideoCodecNotSupported" -> "Video-Codec nicht unterstützt"
        "AudioCodecNotSupported" -> "Audio-Codec nicht unterstützt"
        "SubtitleCodecNotSupported" -> "Untertitel müssen eingebrannt werden"
        "ContainerBitrateExceedsLimit", "VideoBitrateNotSupported" -> "Bitrate über dem Limit"
        "AudioChannelsNotSupported" -> "Zu viele Tonkanäle"
        "VideoResolutionNotSupported" -> "Auflösung zu hoch"
        "VideoLevelNotSupported", "VideoProfileNotSupported" -> "Video-Profil nicht unterstützt"
        "DirectPlayError" -> "Direktwiedergabe fehlgeschlagen"
        else -> r
    }
}
