package com.resonix.player.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.resonix.player.playback.OutputDevice
import com.resonix.player.playback.OutputRoute
import com.resonix.player.playback.RouteKind
import com.resonix.player.playback.UsbDirectStatus
import com.resonix.player.ui.neo.NeoIcons

/** One row of the Output panel. */
data class OutputChoice(
    /** What to hand to `PlaybackController.selectOutput` when this row is tapped (0 = "let Android decide"). */
    val key: Int,
    val kind: RouteKind,
    val title: String,
    val detail: String,
    val selected: Boolean,
)

/** What the Output button on Now Playing shows and what its panel offers. */
data class OutputUiState(
    /** Where the sound goes right now, e.g. "Phone speaker" or "FiiO KA3". */
    val label: String = "",
    val kind: RouteKind = RouteKind.SPEAKER,
    val choices: List<OutputChoice> = emptyList(),
)

/** The glyph for a kind of output: the Output button, the rows of its panel, the device stage of the pipeline. */
fun outputIcon(kind: RouteKind): ImageVector = when (kind) {
    RouteKind.SPEAKER -> NeoIcons.Speaker
    RouteKind.WIRED -> NeoIcons.Headphones
    RouteKind.USB_DAC -> NeoIcons.Usb
    RouteKind.BLUETOOTH -> NeoIcons.Bluetooth
    RouteKind.HDMI -> NeoIcons.Tv
    RouteKind.OTHER -> NeoIcons.Speaker
}

/**
 * Turns what the audio monitor sees into the Output panel.
 *
 * With Direct USB on and a DAC ready, the DAC is where the sound goes unless another output was picked, and
 * Android no longer lists it (Resonix has taken it over), so it gets a row of its own, first in the list.
 *
 * [OutputChoice.key] is what the service understands: 0 for "Android decides" — the system's own choice, or
 * the DAC when Direct USB is on — and the device id for anything else. While Direct USB is ready, every
 * Android output needs its id, because "Android decides" would mean the DAC.
 */
fun buildOutputUi(
    devices: List<OutputDevice>,
    route: OutputRoute,
    preferredId: Int,
    usbDirectOn: Boolean,
    usb: UsbDirectStatus,
): OutputUiState {
    val directReady = usbDirectOn && usb.state == UsbDirectStatus.State.READY
    val directPlaying = directReady && preferredId == 0
    val choices = ArrayList<OutputChoice>(devices.size + 1)

    if (directReady) {
        val dacName = usb.message.substringBefore(" · ").trim().ifBlank { "USB DAC" }
        choices += OutputChoice(
            key = 0,
            kind = RouteKind.USB_DAC,
            title = dacName,
            detail = "Direct USB · Android's audio is bypassed",
            selected = directPlaying,
        )
    }
    for (d in devices) {
        choices += OutputChoice(
            key = if (!directReady && d.isSystemDefault) 0 else d.id,
            kind = d.kind,
            title = titleOf(d),
            detail = detailOf(d),
            selected = !directPlaying && d.id == route.deviceId,
        )
    }

    val current = choices.firstOrNull { it.selected }
    return OutputUiState(
        label = current?.title ?: route.name.ifBlank { route.kind.label },
        kind = current?.kind ?: route.kind,
        choices = choices,
    )
}

private fun titleOf(d: OutputDevice): String = when (d.kind) {
    RouteKind.SPEAKER -> "Phone speaker"
    RouteKind.WIRED -> "Headphones (AUX)"
    RouteKind.USB_DAC -> d.name.ifBlank { "USB DAC" }
    RouteKind.BLUETOOTH -> d.name.ifBlank { "Bluetooth" }
    RouteKind.HDMI -> "HDMI"
    RouteKind.OTHER -> d.name.ifBlank { "Output" }
}

private fun detailOf(d: OutputDevice): String {
    val parts = ArrayList<String>(2)
    parts += when (d.kind) {
        RouteKind.SPEAKER -> "Built in"
        RouteKind.WIRED -> "Wired"
        RouteKind.USB_DAC -> "USB DAC"
        RouteKind.BLUETOOTH -> "Bluetooth"
        RouteKind.HDMI -> "HDMI"
        RouteKind.OTHER -> "Output"
    }
    if (d.maxSampleRateHz > 0) parts += "up to ${formatKhz(d.maxSampleRateHz)}"
    return parts.joinToString(" · ")
}
