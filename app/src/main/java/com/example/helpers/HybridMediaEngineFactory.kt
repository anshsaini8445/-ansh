package com.example.helpers

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.amr.AmrExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.ts.AdtsExtractor

/**
 * Unified Dual HW + SW Hybrid Playback Engine Factory for 8K / 4K / 2K / 1080p / 720p / 480p
 * videos and all local/streaming audio formats across Android 5–17 (including 4K-capped SoCs
 * like Helio G90T / Realme 6 where 8K requires automatic software decoder routing).
 */
@OptIn(UnstableApi::class)
object HybridMediaEngineFactory {

    private val MIME_ALIASES: Map<String, List<String>> = mapOf(
        "video/h265" to listOf("video/hevc"),
        "video/hevc" to listOf("video/x-hev", "video/h265"),
        "video/x-h264" to listOf("video/avc"),
        "video/h264" to listOf("video/avc"),
        "video/avc" to listOf("video/h264", "video/x-h264"),
        "video/vp9" to listOf("video/x-vnd.on2.vp9"),
        "video/x-vnd.on2.vp9" to listOf("video/vp9"),
        "video/vp8" to listOf("video/x-vnd.on2.vp8"),
        "video/x-vnd.on2.vp8" to listOf("video/vp8"),
        "audio/mp3" to listOf("audio/mpeg"),
        "audio/mpeg-l1" to listOf("audio/mpeg"),
        "audio/mpeg-l2" to listOf("audio/mpeg"),
        "audio/x-mpeg" to listOf("audio/mpeg"),
        "audio/mp4" to listOf("audio/mp4a-latm", "audio/aac"),
        "audio/x-aac" to listOf("audio/mp4a-latm", "audio/aac"),
        "audio/aac" to listOf("audio/mp4a-latm", "audio/x-aac"),
        "audio/x-flac" to listOf("audio/flac"),
        "audio/flac" to listOf("audio/x-flac"),
        "audio/x-alac" to listOf("audio/alac", "audio/flac"),
        "audio/alac" to listOf("audio/x-alac"),
        "audio/ac-3" to listOf("audio/ac3"),
        "audio/ec-3" to listOf("audio/eac3"),
        "audio/eac3-joc" to listOf("audio/eac3", "audio/ec-3"),
        "audio/amr" to listOf("audio/3gpp", "audio/amr-wb"),
        "audio/3gpp" to listOf("audio/amr", "audio/amr-wb"),
        "audio/amr-wb" to listOf("audio/3gpp", "audio/amr"),
        "audio/x-wav" to listOf("audio/wav", "audio/raw", "audio/l16"),
        "audio/wav" to listOf("audio/x-wav", "audio/raw", "audio/l16"),
        "audio/vnd.wave" to listOf("audio/wav", "audio/raw"),
        "audio/x-aiff" to listOf("audio/aiff", "audio/raw"),
        "audio/aiff" to listOf("audio/x-aiff", "audio/raw"),
        "audio/ogg" to listOf("audio/vorbis", "audio/opus", "audio/x-vorbis+ogg"),
        "audio/vorbis" to listOf("audio/ogg", "audio/x-vorbis+ogg"),
        "audio/opus" to listOf("audio/ogg"),
        "audio/x-ms-wma" to listOf("audio/wma"),
        "audio/wma" to listOf("audio/x-ms-wma"),
        "audio/vnd.dts.hd" to listOf("audio/vnd.dts"),
        "audio/midi" to listOf("audio/x-midi"),
        "audio/x-midi" to listOf("audio/midi"),
        "audio/l16" to listOf("audio/raw", "audio/wav")
    )

    @JvmStatic
    fun isSoftwareCodecName(codecName: String): Boolean {
        val lower = codecName.lowercase()
        return lower.startsWith("c2.android.") ||
            lower.startsWith("c2.google.") ||
            lower.startsWith("omx.google.") ||
            lower.contains(".sw.") ||
            lower.contains("ffmpeg")
    }

    @JvmStatic
    fun isDecoderOrFormatError(errorCode: Int): Boolean {
        return errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
    }

    fun isDecoderOrFormatError(error: PlaybackException): Boolean {
        return isDecoderOrFormatError(error.errorCode)
    }

    @JvmStatic
    fun isEightKOrHigher(width: Int, height: Int): Boolean {
        return maxOf(width, height) >= 6000 || minOf(width, height) >= 3200
    }

    fun createUniversalExtractorsFactory(): DefaultExtractorsFactory {
        return DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
            .setAdtsExtractorFlags(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            .setAmrExtractorFlags(AmrExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
    }

    fun createHybridMediaCodecSelector(
        preferSoftwareVideo: Boolean = false,
        preferSoftwareAudio: Boolean = false
    ): MediaCodecSelector {
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val candidates = mutableListOf<MediaCodecInfo>()
            val primary = runCatching {
                MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
            }.getOrDefault(emptyList())
            candidates.addAll(primary)

            val aliases = MIME_ALIASES[mimeType.lowercase()].orEmpty()
            for (alias in aliases) {
                val extra = runCatching {
                    MediaCodecUtil.getDecoderInfos(alias, requiresSecureDecoder, requiresTunnelingDecoder)
                }.getOrDefault(emptyList())
                for (info in extra) {
                    if (candidates.none { it.name == info.name }) {
                        candidates.add(info)
                    }
                }
            }

            if (candidates.isEmpty()) {
                return@MediaCodecSelector emptyList()
            }

            val shouldPreferSw =
                (preferSoftwareVideo && mimeType.startsWith("video/", ignoreCase = true)) ||
                    (preferSoftwareAudio && mimeType.startsWith("audio/", ignoreCase = true))

            if (!shouldPreferSw) {
                candidates
            } else {
                val swFirst = candidates.filter { it.softwareOnly || isSoftwareCodecName(it.name) }
                val hwRest = candidates.filterNot { it.softwareOnly || isSoftwareCodecName(it.name) }
                swFirst + hwRest
            }
        }
    }

    fun createVideoRenderersFactory(
        context: Context,
        preferSoftwareVideo: Boolean = false
    ): DefaultRenderersFactory {
        return DefaultRenderersFactory(context)
            .setExtensionRendererMode(
                if (preferSoftwareVideo) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                }
            )
            .setEnableDecoderFallback(true)
            .setAllowedVideoJoiningTimeMs(5_000L)
            .setMediaCodecSelector(
                createHybridMediaCodecSelector(
                    preferSoftwareVideo = preferSoftwareVideo,
                    preferSoftwareAudio = false
                )
            )
    }

    fun createAudioRenderersFactory(
        context: Context,
        stereoProcessor: AudioProcessor?,
        preferSoftwareAudio: Boolean = false
    ): DefaultRenderersFactory {
        return object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val builder = DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                if (stereoProcessor != null) {
                    builder.setAudioProcessors(arrayOf(stereoProcessor))
                }
                return builder.build()
            }
        }
            .setExtensionRendererMode(
                if (preferSoftwareAudio) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                }
            )
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(
                createHybridMediaCodecSelector(
                    preferSoftwareVideo = false,
                    preferSoftwareAudio = preferSoftwareAudio
                )
            )
    }
}
