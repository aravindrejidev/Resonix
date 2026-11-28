package com.resonix.player.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.resonix.player.audio.isLosslessFormat
import com.resonix.player.playback.OutputRoute
import com.resonix.player.playback.RouteKind
import com.resonix.player.playback.UsbDirectStatus
import com.resonix.player.playback.VolumeMath
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.neo.isHiRes
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Whether a stage changes the samples. [INFO] stages are always there; the others can be switched off. */
enum class StageState { ACTIVE, BYPASSED, INFO }

/** One step of the signal path, as the "Audio pipeline" card shows it. */
data class PipelineStage(
    val title: String,
    /** One line: what this stage is doing right now. */
    val summary: String,
    val state: StageState,
    val icon: ImageVector,
    /** Label → value pairs under the summary. */
    val rows: List<Pair<String, String>> = emptyList(),
)

/** "44.1 kHz", "48 kHz". */
internal fun formatKhz(hz: Int): String {
    val khz = hz / 1000f
    return if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.US, "%.1f kHz", khz)
}

/** "FLAC · 24-bit · 48.0 kHz · 1683 kbps · Stereo" */
internal fun qualityCaption(state: NowPlayingUiState): String {
    val parts = ArrayList<String>(5)
    if (state.format.isNotBlank()) parts.add(state.format.uppercase(Locale.ROOT))
    if (state.bitDepth > 0) parts.add("${state.bitDepth}-bit")
    if (state.sampleRateHz > 0) parts.add(String.format(Locale.US, "%.1f kHz", state.sampleRateHz / 1000f))
    if (state.bitrateKbps > 0) parts.add("${state.bitrateKbps} kbps")
    when (state.channelCount) {
        0 -> Unit
        1 -> parts.add("Mono")
        2 -> parts.add("Stereo")
        else -> parts.add("${state.channelCount} ch")
    }
    return parts.joinToString(" · ")
}

/**
 * The route one song takes from the file to the speaker — decoder, sample-rate conversion, the DSP stages in
 * the order the engine runs them, the final rounding, the output stream and the device — with what each one
 * is doing for the song that is playing now. Built from the same things the engine was told (Settings and
 * Tools) and from the one-line output description the engine reports; nothing here is measured separately.
 */
object SignalPath {

    fun build(
        state: NowPlayingUiState,
        s: SettingsState,
        route: OutputRoute,
        usb: UsbDirectStatus,
    ): List<PipelineStage> {
        val stream = StreamFacts.parse(state.outputInfo)
        val playing = state.hasTrack
        val srcRate = if (playing) state.sampleRateHz else 0
        val outRate = stream.rateHz
        val stages = ArrayList<PipelineStage>(13)

        // ── 1 · the file ──
        stages.add(PipelineStage(
            title = "Source file",
            summary = if (playing) qualityCaption(state).ifBlank { "—" } else "Nothing playing",
            state = StageState.INFO,
            icon = NeoIcons.Music,
            rows = if (!playing) emptyList() else listOf(
                "Format" to state.format.ifBlank { "—" },
                "Bit depth" to (if (state.bitDepth > 0) "${state.bitDepth}-bit" else "—"),
                "Sample rate" to (if (srcRate > 0) formatKhz(srcRate) else "—"),
                "Channels" to channelsText(state.channelCount),
                "Bitrate" to (if (state.bitrateKbps > 0) "${state.bitrateKbps} kbps" else "—"),
                "Quality" to qualityName(state),
            ),
        ))

        // ── 2 · decoder ──
        stages.add(PipelineStage(
            title = "Decoder",
            summary = "FFmpeg · 64-bit float",
            state = StageState.INFO,
            icon = NeoIcons.Code,
            rows = listOf(
                "Decoder" to "FFmpeg (libavcodec)",
                "Precision" to "64-bit floating point",
            ),
        ))

        // ── 3 · sample-rate conversion ──
        stages.add(resamplerStage(s, stream, srcRate, outRate))

        // ── 4 · buffer ──
        stages.add(PipelineStage(
            title = "Ring buffer",
            summary = "Lock-free · 64-bit float",
            state = StageState.INFO,
            icon = NeoIcons.Storage,
            rows = listOf(
                "Holds" to "about 2 s of 192 kHz stereo",
                "Threads" to "the decoder writes, the audio callback reads; neither waits for the other",
            ),
        ))

        // ── 5 · equalizer ──
        stages.add(equalizerStage(s))

        // ── 6 · bass shelf ──
        val bassDb = s.bassBoost * 10f
        val bassStage = if (s.bassBoost > 0.001f) {
            PipelineStage(
                title = "Bass shelf",
                summary = "${formatDb(bassDb)} low shelf at 120 Hz",
                state = StageState.ACTIVE,
                icon = NeoIcons.Haptics,
                rows = listOf("Amount" to "${(s.bassBoost * 100f).roundToInt()}%"),
            )
        } else {
            PipelineStage("Bass shelf", "Off", StageState.BYPASSED, NeoIcons.Haptics)
        }
        stages.add(bassStage)

        // ── 7 · stereo width ──
        val widthOff = abs(s.stereoWidth - 0.5f) < 0.005f
        val widthStage = when {
            widthOff -> PipelineStage("Stereo width", "Original image", StageState.BYPASSED, NeoIcons.Surround)
            state.channelCount > 2 -> PipelineStage(
                title = "Stereo width",
                summary = "Skipped — stereo audio only",
                state = StageState.BYPASSED,
                icon = NeoIcons.Surround,
                rows = listOf("Channels" to channelsText(state.channelCount)),
            )
            else -> PipelineStage(
                title = "Stereo width",
                summary = "${(s.stereoWidth * 200f).roundToInt()}% of the original image",
                state = StageState.ACTIVE,
                icon = NeoIcons.Surround,
                rows = listOf("Method" to "mid / side scaling"),
            )
        }
        stages.add(widthStage)

        // ── 8 · gain, volume, ReplayGain, balance ──
        stages.add(gainStage(state, s, stream, route))

        // ── 9 · limiter ──
        val limiterStage = if (s.peakLimiter) {
            PipelineStage(
                title = "Peak limiter",
                summary = "Armed · ceiling about −0.18 dBFS",
                state = StageState.ACTIVE,
                icon = NeoIcons.Shield,
                rows = listOf("Acts" to "only when the chain can raise the level (gain above unity, bass, wider image)"),
            )
        } else {
            PipelineStage("Peak limiter", "Off", StageState.BYPASSED, NeoIcons.Shield)
        }
        stages.add(limiterStage)

        // ── 10 · final rounding ──
        stages.add(quantizerStage(s, stream))

        // ── 11 · output stream ──
        stages.add(streamStage(stream))

        // ── 12 · device ──
        stages.add(deviceStage(route, stream, usb))

        return stages
    }

    // ───────────────────────────── stages ─────────────────────────────

    private fun resamplerStage(s: SettingsState, stream: StreamFacts, srcRate: Int, outRate: Int): PipelineStage {
        val title = "Sample-rate conversion"
        val icon = NeoIcons.Refresh
        if (srcRate <= 0 || outRate <= 0) {
            return PipelineStage(title, "—", StageState.INFO, icon)
        }
        if (srcRate == outRate) {
            return PipelineStage(title, "Not needed · ${formatKhz(srcRate)} kept", StageState.BYPASSED, icon)
        }
        val reason = when {
            stream.direct -> "The DAC has no ${formatKhz(srcRate)}, so the nearest rate it has is used"
            stream.resampledNote.isNotEmpty() -> "Android would have resampled; Resonix does it instead, at your quality setting"
            !s.bitPerfect -> "Bit-perfect output is off, so every song goes out at the device rate"
            else -> "The output does not take this rate"
        }
        return PipelineStage(
            title = title,
            summary = "${formatKhz(srcRate)} → ${formatKhz(outRate)}",
            state = StageState.ACTIVE,
            icon = icon,
            rows = listOf(
                "Quality" to s.resamplerQuality.label,
                "Method" to "libswresample, 64-bit",
                "Why" to reason,
            ),
        )
    }

    private fun equalizerStage(s: SettingsState): PipelineStage {
        val title = "Equalizer"
        val icon = NeoIcons.Tools
        val headroom = "Auto headroom" to (if (s.eqAutoHeadroom) "on" else "off")
        return when {
            s.peqEnabled && s.peqBands.any { it.enabled } -> PipelineStage(
                title = title,
                summary = "Parametric · ${s.peqBands.count { it.enabled }} bands",
                state = StageState.ACTIVE,
                icon = icon,
                rows = listOf("Filters" to "biquads in 64-bit", headroom),
            )
            s.eqEnabled && s.eqBands.any { it != 0f } -> PipelineStage(
                title = title,
                summary = "Graphic · ${s.eqBands.size} bands · ${s.eqPreset}",
                state = StageState.ACTIVE,
                icon = icon,
                rows = listOf("Filters" to "biquads in 64-bit", headroom),
            )
            s.eqEnabled || s.peqEnabled -> PipelineStage(title, "On, but flat · skipped", StageState.BYPASSED, icon)
            else -> PipelineStage(title, "Off", StageState.BYPASSED, icon)
        }
    }

    private fun gainStage(
        state: NowPlayingUiState,
        s: SettingsState,
        stream: StreamFacts,
        route: OutputRoute,
    ): PipelineStage {
        // The level inside the engine counts when Direct volume is on, and whenever Android's volume cannot
        // reach the output (Direct USB, the USB bit-perfect mixer).
        val engineVolume = s.directVolume || stream.direct ||
            (stream.bitPerfect && route.kind == RouteKind.USB_DAC)
        val level = s.directVolumeLevel
        val rows = ArrayList<Pair<String, String>>(4)
        val volumeText = if (engineVolume) {
            "Resonix · ${(level * 100f).roundToInt()}% (${formatLevelDb(level)})"
        } else {
            "Android's own volume, after Resonix"
        }
        val balanceText = when {
            abs(s.balance) < 0.01f || state.channelCount > 2 -> "Centre"
            s.balance < 0f -> "Left ${(abs(s.balance) * 100f).roundToInt()}%"
            else -> "Right ${(abs(s.balance) * 100f).roundToInt()}%"
        }
        rows.add("Volume" to volumeText)
        rows.add("ReplayGain" to s.replayGain.label)
        rows.add("Preamp" to formatDb(s.preamp))
        rows.add("Balance" to balanceText)
        val changed = (engineVolume && level < 0.995f) ||
            s.replayGain.ordinal != 0 || abs(s.preamp) >= 0.05f || abs(s.balance) >= 0.01f
        return PipelineStage(
            title = "Gain and balance",
            summary = if (changed) "Applied in one smoothed step" else "Unity · 0 dB",
            state = if (changed) StageState.ACTIVE else StageState.BYPASSED,
            icon = NeoIcons.Volume,
            rows = rows,
        )
    }

    private fun quantizerStage(s: SettingsState, stream: StreamFacts): PipelineStage {
        val title = "Final rounding"
        val icon = NeoIcons.HiRes
        val format = stream.format
        return when {
            format.isEmpty() -> PipelineStage(
                title = title,
                summary = "—",
                state = StageState.INFO,
                icon = icon,
                rows = listOf("Output format" to s.outputFormat.label, "Dither" to s.dither.label),
            )
            format == "float" -> PipelineStage(
                title = title,
                summary = "32-bit float · nothing to round",
                state = StageState.BYPASSED,
                icon = icon,
                rows = listOf("Output format" to "32-bit float", "Dither" to "not needed"),
            )
            else -> PipelineStage(
                title = title,
                summary = "$format · dither ${s.dither.label}",
                state = StageState.ACTIVE,
                icon = icon,
                rows = listOf(
                    "Output format" to "$format integer",
                    "Dither" to when (s.dither.ordinal) {
                        0 -> "Off"
                        1 -> "Auto · skipped when the signal is already on the grid"
                        else -> "Always · TPDF ±1 LSB"
                    },
                ),
            )
        }
    }

    private fun streamStage(stream: StreamFacts): PipelineStage {
        val title = "Output stream"
        val icon = NeoIcons.Equalizer
        if (stream.isEmpty) return PipelineStage(title, "—", StageState.INFO, icon)

        val summary = listOf(
            stream.api,
            stream.mode,
            if (stream.rateHz > 0) formatKhz(stream.rateHz) else "",
            stream.format,
        ).filter { it.isNotBlank() }.joinToString(" · ")

        val rows = ArrayList<Pair<String, String>>(6)
        if (stream.direct) {
            rows.add("Driver" to "Resonix, over USB (isochronous)")
            if (stream.rateHz > 0) rows.add("Sample rate" to formatKhz(stream.rateHz))
            if (stream.format.isNotBlank()) rows.add("Format" to stream.format)
            if (stream.sync.isNotBlank()) rows.add("Clock" to stream.sync)
            rows.add("Android audio" to "bypassed")
        } else {
            if (stream.api.isNotBlank()) rows.add("API" to stream.api)
            if (stream.mode.isNotBlank()) rows.add("Mode" to stream.mode)
            if (stream.rateHz > 0) rows.add("Sample rate" to formatKhz(stream.rateHz))
            if (stream.format.isNotBlank()) rows.add("Format" to stream.format)
            rows.add("Bit-perfect" to (if (stream.bitPerfect) "yes" else "no"))
            if (stream.bitPerfect) {
                rows.add("Android mixer" to "bypassed")
            } else if (stream.deviceRateHz > 0) {
                rows.add("Android mixer" to "${formatKhz(stream.deviceRateHz)} · not resampling")
            }
        }
        return PipelineStage(title, summary.ifBlank { "—" }, StageState.INFO, icon, rows)
    }

    private fun deviceStage(route: OutputRoute, stream: StreamFacts, usb: UsbDirectStatus): PipelineStage {
        val name = if (stream.direct) {
            stream.directName.ifBlank { usb.message.substringBefore(" · ").trim() }
        } else {
            route.name
        }
        val rows = ArrayList<Pair<String, String>>(5)
        rows.add("Type" to (if (stream.direct) "USB DAC (direct)" else route.kind.label))
        rows.add("Name" to name.ifBlank { "—" })
        if (!stream.direct && route.maxSampleRateHz > 0) rows.add("Highest rate" to formatKhz(route.maxSampleRateHz))
        if (!stream.direct && route.bitPerfectFormats > 0) {
            rows.add("Bit-perfect formats" to "${route.bitPerfectFormats} offered by the DAC")
        }
        val path = when {
            stream.direct -> "Resonix → USB → DAC"
            stream.bitPerfect -> "Resonix → Android bit-perfect mixer → device"
            else -> "Resonix → Android audio → device"
        }
        rows.add("Path" to path)
        return PipelineStage(
            title = "Output device",
            summary = name.ifBlank { route.kind.label },
            state = StageState.INFO,
            icon = outputIcon(route.kind),
            rows = rows,
        )
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private val LOSSLESS_NAMES = setOf("PCM", "DSD", "WAV", "AIFF", "ALAC", "FLAC", "APE", "WAVPACK", "TTA")

    private fun qualityName(state: NowPlayingUiState): String {
        if (state.format.isBlank()) return "—"
        val lossless = isLosslessFormat(state.format) || state.format.uppercase(Locale.ROOT) in LOSSLESS_NAMES
        return when {
            lossless && isHiRes(state.bitDepth, state.sampleRateHz) -> "Hi-Res Lossless"
            lossless -> "Lossless"
            else -> "Lossy"
        }
    }

    private fun channelsText(count: Int): String = when (count) {
        0 -> "—"
        1 -> "Mono"
        2 -> "Stereo"
        else -> "$count channels"
    }

    private fun formatDb(db: Float): String =
        if (abs(db) < 0.05f) "0 dB" else String.format(Locale.US, "%+.1f dB", db)

    private fun formatLevelDb(level: Float): String {
        val db = VolumeMath.dbForLevel(level)
        return if (db.isInfinite()) "−∞ dB" else String.format(Locale.US, "%.1f dB", db)
    }
}

/**
 * What the engine's one-line output description says, taken apart. The line looks like
 * "USB DAC · AAudio · Exclusive · 96 kHz · 24-bit · Bit-perfect" (the first part is the kind of output, added by
 * the service) or "USB DAC · Direct USB · FiiO KA3 · 96 kHz · 24-bit · async (feedback)". Anything not
 * recognised is left alone, so a wording change can only blank a row, never break the card.
 */
internal class StreamFacts(
    val api: String,
    val mode: String,
    val rateHz: Int,
    val format: String,
    val bitPerfect: Boolean,
    val deviceRateHz: Int,
    val direct: Boolean,
    val directName: String,
    val sync: String,
    val resampledNote: String,
) {
    val isEmpty: Boolean get() = api.isEmpty() && rateHz == 0 && format.isEmpty()

    companion object {
        private val RATE = Regex("""^(\d+(?:\.\d+)?) kHz$""")
        private val DEVICE_RATE = Regex("""^device (\d+(?:\.\d+)?) kHz$""")
        private val BITS = Regex("""^(\d+)-bit""")

        fun parse(text: String): StreamFacts {
            var api = ""
            var mode = ""
            var rate = 0
            var format = ""
            var bitPerfect = false
            var deviceRate = 0
            var direct = false
            var directName = ""
            var sync = ""
            var note = ""

            val parts = text.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            var i = 0
            while (i < parts.size) {
                val part = parts[i]
                when {
                    part == "AAudio" || part == "OpenSL ES" -> api = part
                    part == "Exclusive" || part == "Shared" -> mode = part
                    part == "Direct USB" -> {
                        direct = true
                        api = part
                        // The next part is the DAC's own name — whatever it is.
                        if (i + 1 < parts.size) {
                            directName = parts[i + 1]
                            i++
                        }
                    }
                    part == "Bit-perfect" -> bitPerfect = true
                    part.startsWith("Resonix resampled") -> note = part
                    part == "float" -> if (format.isEmpty()) format = "float"
                    part == "adaptive" || part == "synchronous" || part.startsWith("async") -> sync = part
                    else -> {
                        val rateMatch = RATE.matchEntire(part)
                        val deviceMatch = DEVICE_RATE.matchEntire(part)
                        val bitsMatch = BITS.find(part)
                        if (deviceMatch != null) {
                            deviceRate = ((deviceMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 1000.0).roundToInt()
                        } else if (rateMatch != null) {
                            if (rate == 0) rate = ((rateMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 1000.0).roundToInt()
                        } else if (bitsMatch != null && format.isEmpty()) {
                            format = "${bitsMatch.groupValues[1]}-bit"
                        }
                    }
                }
                i++
            }
            return StreamFacts(api, mode, rate, format, bitPerfect, deviceRate, direct, directName, sync, note)
        }
    }
}
