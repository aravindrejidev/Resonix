package com.resonix.player.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.resonix.player.data.Track
import com.resonix.player.playback.QueueSnapshot
import com.resonix.player.ui.NowPlayingUiState
import com.resonix.player.lyrics.LyricsState
import com.resonix.player.ui.OutputChoice
import com.resonix.player.ui.OutputUiState
import com.resonix.player.ui.PipelineStage
import com.resonix.player.ui.components.CoverBackdrop
import com.resonix.player.ui.components.rememberDarkNeoColors
import com.resonix.player.ui.components.LyricsPanel
import com.resonix.player.ui.components.MarqueeText
import com.resonix.player.ui.components.OutputSheet
import com.resonix.player.ui.components.PipelineCard
import com.resonix.player.ui.components.PlayerMenu
import com.resonix.player.ui.neo.NeoAccentIconButton
import com.resonix.player.ui.neo.NeoAlbumArt
import com.resonix.player.ui.neo.NeoHiResTag
import com.resonix.player.ui.neo.NeoIconButton
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.neo.NeoQualityPill
import com.resonix.player.ui.neo.NeoSlider
import com.resonix.player.ui.neo.formatDuration
import com.resonix.player.ui.neo.isHiRes
import com.resonix.player.ui.neo.neoBackground
import com.resonix.player.ui.neo.neoFlat
import com.resonix.player.ui.neo.neoFloating
import com.resonix.player.ui.neo.rememberHaptic
import com.resonix.player.ui.outputIcon
import com.resonix.player.ui.rememberAlbumArt
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * The full-screen player. One structure, two looks, top to bottom:
 *
 *   top bar (close · where from · more)
 *   artwork
 *   what the file is (format · bit depth · rate) — title — artist   (long ones slide sideways)
 *   seek bar + times
 *   transport (previous · play/pause · next)
 *   [volume, with Direct volume control]
 *   Output: the button for where the sound goes (and the Audio pipeline behind it)
 *
 * With [fullFrameArt] on, the cover fills the top of the screen edge to edge and fades into a
 * background tinted from the cover's own colours, and the foot of the screen is a row of three buttons:
 * sound tools · output · queue. Off, the cover sits on the app's raised plate and the output is a pill
 * under the transport. Both are switched from Settings → Player and from the three-dot menu here.
 */
@Composable
fun NowPlayingScreen(
    state: NowPlayingUiState,
    fullFrameArt: Boolean,
    keepScreenOn: Boolean,
    /** Direct volume control is on: show the in-engine volume slider. */
    showVolume: Boolean,
    /** 0 … 1, the in-engine volume (only meaningful while [showVolume]). */
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onToggleFullFrameArt: () -> Unit,
    onToggleKeepScreenOn: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    onOpenTools: () -> Unit,
    /** The queue behind the three-dot menu's "Queue": songs in play order and the one playing. */
    queue: QueueSnapshot,
    onQueueJump: (index: Int) -> Unit,
    onQueueRemove: (index: Int) -> Unit,
    onQueueClear: () -> Unit,
    onQueueMove: (from: Int, to: Int) -> Unit,
    /** Press and hold on a queued song: its actions (play next, playlists …). */
    onTrackMenu: (Track) -> Unit,
    /** The lyrics of the song that is playing (the Lyrics button, left of the Output pill). */
    lyrics: LyricsState,
    /** The Output button: where the sound goes now, and everything it can be sent to. */
    output: OutputUiState,
    onSelectOutput: (OutputChoice) -> Unit,
    /** Builds the stages of the signal path; only called while the Audio pipeline card is open. */
    pipeline: () -> List<PipelineStage>,
    modifier: Modifier = Modifier,
) {
    val neo = LocalNeoColors.current

    val view = LocalView.current
    DisposableEffect(keepScreenOn) {
        val previous = view.keepScreenOn
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = previous }
    }

    // A full-bleed cover needs a tall, narrow window: the controls under it take a fixed amount of
    // room, and in landscape or on a very short screen nothing would be left for the picture. There
    // the framed look is used instead, whatever the setting says (the setting itself is untouched).
    val config = LocalConfiguration.current
    val roomForBleed = config.screenWidthDp.toFloat() <= config.screenHeightDp * BLEED_MAX_ASPECT &&
        config.screenHeightDp >= BLEED_MIN_HEIGHT_DP
    val bleeding = fullFrameArt && roomForBleed

    // The full-frame background is always dark, so the status / navigation bar icons have to be
    // light while it is showing — whatever the app theme says. Handed back when it goes away.
    if (bleeding && !view.isInEditMode) {
        SideEffect { setLightSystemBars(view, light = false) }
    }
    DisposableEffect(bleeding, neo.isDark) {
        onDispose { if (!view.isInEditMode) setLightSystemBars(view, light = !neo.isDark) }
    }

    var menuOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = menuOpen) { menuOpen = false }
    var queueOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = queueOpen) { queueOpen = false }
    var lyricsOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = lyricsOpen) { lyricsOpen = false }
    var outputOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = outputOpen) { outputOpen = false }
    // Declared after the Output panel, so Back closes the pipeline card first and the panel second.
    var pipelineOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = pipelineOpen) { pipelineOpen = false }

    // While the thumb is being dragged (and for a moment after release, until the player
    // reports the new position) show the dragged value instead of the polled one.
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var releaseToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(releaseToken) {
        if (releaseToken > 0) {
            delay(450)
            if (!dragging) dragFraction = null
        }
    }
    val playedFraction = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownFraction = dragFraction ?: playedFraction
    val shownPositionMs = (shownFraction * state.durationMs).toLong()

    val controls = PlayerControls(
        state = state,
        seekFraction = shownFraction,
        seekPositionMs = shownPositionMs,
        onSeekChange = {
            dragging = true
            dragFraction = it
        },
        onSeekFinish = {
            dragging = false
            dragFraction?.let { fraction -> onSeek((fraction * state.durationMs).toLong()) }
            releaseToken++
        },
        showVolume = showVolume,
        volume = volume,
        onVolumeChange = onVolumeChange,
        onPlayPause = onPlayPause,
        onNext = onNext,
        onPrevious = onPrevious,
        onClose = onClose,
        onMore = { menuOpen = true },
        lyrics = lyrics,
        onOpenLyrics = { lyricsOpen = true },
        output = output,
        onOpenOutput = { outputOpen = true },
        onOpenQueue = { queueOpen = true },
        onOpenTools = onOpenTools,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            // Swallow touches so nothing underneath this overlay reacts to them.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Crossfade(
            targetState = bleeding,
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(260),
            label = "nowPlayingLook",
        ) { full ->
            if (full) BleedLayout(controls) else FramedLayout(controls)
        }

        PlayerMenu(
            visible = menuOpen,
            onDismiss = { menuOpen = false },
            fullFrameArt = fullFrameArt,
            keepScreenOn = keepScreenOn,
            onToggleFullFrameArt = onToggleFullFrameArt,
            onToggleKeepScreenOn = onToggleKeepScreenOn,
            onOpenTools = onOpenTools,
            onOpenQueue = { queueOpen = true },
        )

        AnimatedVisibility(
            visible = queueOpen,
            enter = slideInVertically(tween(260)) { it / 8 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 8 } + fadeOut(tween(160)),
        ) {
            QueueScreen(
                queue = queue,
                isPlaying = state.isPlaying,
                onJump = onQueueJump,
                onRemove = onQueueRemove,
                onClear = onQueueClear,
                onTrackMenu = onTrackMenu,
                onClose = { queueOpen = false },
                onMove = onQueueMove,
            )
        }

        LyricsPanel(
            visible = lyricsOpen,
            state = lyrics,
            artUri = state.albumArtUri.ifBlank { state.contentUri },
            title = state.title,
            artist = state.artist,
            positionMs = state.positionMs,
            isPlaying = state.isPlaying,
            onSeek = onSeek,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onClose = { lyricsOpen = false },
        )

        OutputSheet(
            visible = outputOpen,
            output = output,
            streamInfo = state.outputInfo,
            onSelect = onSelectOutput,
            onOpenPipeline = { pipelineOpen = true },
            onDismiss = { outputOpen = false },
        )

        PipelineCard(
            visible = pipelineOpen,
            trackTitle = state.title,
            stages = pipeline,
            onDismiss = { pipelineOpen = false },
        )
    }
}

/** Everything the two layouts need, so each gets the same inputs. */
private class PlayerControls(
    val state: NowPlayingUiState,
    val seekFraction: Float,
    val seekPositionMs: Long,
    val onSeekChange: (Float) -> Unit,
    val onSeekFinish: () -> Unit,
    val showVolume: Boolean,
    val volume: Float,
    val onVolumeChange: (Float) -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onClose: () -> Unit,
    val onMore: () -> Unit,
    val lyrics: LyricsState,
    val onOpenLyrics: () -> Unit,
    val output: OutputUiState,
    val onOpenOutput: () -> Unit,
    val onOpenQueue: () -> Unit,
    val onOpenTools: () -> Unit,
)

// ───────── the full-bleed cover ─────────

/** The window is at most this wide for its height (width ÷ height) for the cover to bleed. */
private const val BLEED_MAX_ASPECT = 0.75f

/** ...and at least this tall (dp), so there is room for the picture above the controls. */
private const val BLEED_MIN_HEIGHT_DP = 600

// ──────────────────────────── framed look ────────────────────────────

@Composable
private fun FramedLayout(c: PlayerControls) {
    val state = c.state
    val neo = LocalNeoColors.current
    val currentOnClose by rememberUpdatedState(c.onClose)

    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 220f),
        label = "nowPlayingArtScale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .neoBackground()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        TopBar(c = c, onArt = false, modifier = Modifier.fillMaxWidth())

        // Album art on its plate — as large as the screen allows.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (total > 140f) currentOnClose()
                            total = 0f
                        },
                        onDragCancel = { total = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            total += dragAmount
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val side = (minOf(maxWidth, maxHeight) - 20.dp).coerceAtLeast(120.dp)
            Column(
                modifier = Modifier
                    .size(side)
                    .graphicsLayer {
                        scaleX = artScale
                        scaleY = artScale
                    }
                    .neoFloating(cornerRadius = 28.dp, elevation = 18.dp),
            ) {
                NeoAlbumArt(
                    uri = state.albumArtUri.ifBlank { state.contentUri },
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 28.dp,
                    sizePx = 1024,
                    iconSize = 72.dp,
                )
            }
        }

        ControlsSection(c)
    }
}

// ──────────────────────────── full-frame look ────────────────────────────

/**
 * The same screen as the framed look — the same controls in the same order — with the cover turned into the
 * background instead of sitting on a plate: the sharp cover as wide as the screen, up to the top edge, and under it
 * the same cover flipped upside down and blurred, blending into the dominant colour ([CoverBackdrop]).
 *
 * The background is always dark, so the controls are drawn with the dark palette whatever the app theme says.
 */
@Composable
private fun BleedLayout(c: PlayerControls) {
    val dark = rememberDarkNeoColors()
    val art by rememberAlbumArt(c.state.albumArtUri.ifBlank { c.state.contentUri }, 1024)
    // The height of the part above the controls: that is how tall the cover can be.
    var areaPx by remember { mutableIntStateOf(0) }
    val currentOnClose by rememberUpdatedState(c.onClose)

    CompositionLocalProvider(LocalNeoColors provides dark) {
        Box(modifier = Modifier.fillMaxSize()) {
            CoverBackdrop(art = art, areaPx = areaPx)

            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { areaPx = it.height }
                        // Drag the cover down to close, like a sheet.
                        .pointerInput(Unit) {
                            var total = 0f
                            detectVerticalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = {
                                    if (total > 140f) currentOnClose()
                                    total = 0f
                                },
                                onDragCancel = { total = 0f },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    total += dragAmount
                                },
                            )
                        },
                ) {
                    TopBar(
                        c = c,
                        onArt = true,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding(),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp),
                ) {
                    ControlsSection(c)
                }
            }
        }
    }
}

// ──────────────────────────── the controls (both looks) ────────────────────────────

/** Title, artist, what the file is, seek bar, volume (if shown), transport and the Output pill — the same in both looks. */
@Composable
private fun ControlsSection(c: PlayerControls) {
    val state = c.state
    val neo = LocalNeoColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(18.dp))
        TitleBlock(state, neo.textPrimary, neo.textSecondary)

        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.format.isNotBlank()) NeoQualityPill(state.format.uppercase())
            if (state.bitDepth > 0) NeoQualityPill("${state.bitDepth}-bit")
            if (state.sampleRateHz > 0) {
                val khz = state.sampleRateHz / 1000f
                val khzText = if (khz % 1f == 0f) khz.toInt().toString() else "%.1f".format(Locale.US, khz)
                NeoQualityPill("$khzText kHz")
            }
            if (isHiRes(state.bitDepth, state.sampleRateHz)) NeoHiResTag()
        }

        Spacer(Modifier.height(18.dp))
        NeoSlider(
            value = c.seekFraction,
            onValueChange = c.onSeekChange,
            onValueChangeFinished = c.onSeekFinish,
            enabled = state.durationMs > 0L,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = formatDuration(c.seekPositionMs), color = neo.textSecondary, style = NeoType.caption)
            Text(text = formatDuration(state.durationMs), color = neo.textSecondary, style = NeoType.caption)
        }

        if (c.showVolume) {
            // Direct volume control (Settings → Audio engine): the level inside the engine.
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = NeoIcons.Volume,
                    contentDescription = "Volume",
                    tint = neo.textSecondary,
                    modifier = Modifier.size(22.dp),
                )
                NeoSlider(
                    value = c.volume,
                    onValueChange = c.onVolumeChange,
                    modifier = Modifier.weight(1f),
                    trackHeight = 8.dp,
                    thumbDiameter = 22.dp,
                )
                Text(
                    text = "${(c.volume * 100f).toInt()}%",
                    color = neo.textSecondary,
                    style = NeoType.caption,
                    modifier = Modifier.widthIn(min = 36.dp),
                    textAlign = TextAlign.End,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NeoIconButton(
                icon = NeoIcons.Previous,
                onClick = c.onPrevious,
                diameter = 62.dp,
                iconSize = 28.dp,
                contentDescription = "Previous",
            )
            NeoAccentIconButton(
                icon = if (state.isPlaying) NeoIcons.Pause else NeoIcons.Play,
                onClick = c.onPlayPause,
                diameter = 86.dp,
                iconSize = 40.dp,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
            )
            NeoIconButton(
                icon = NeoIcons.Next,
                onClick = c.onNext,
                diameter = 62.dp,
                iconSize = 28.dp,
                contentDescription = "Next",
            )
        }

        Spacer(Modifier.height(14.dp))
        // Lyrics · where the sound goes · queue
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NeoIconButton(
                icon = NeoIcons.Lyrics,
                onClick = c.onOpenLyrics,
                diameter = 44.dp,
                iconSize = 20.dp,
                contentDescription = "Lyrics",
                // Dimmed while there are none; it still opens the page, which says where they are looked for.
                tint = if (c.lyrics is LyricsState.Ready) Color.Unspecified else neo.textTertiary,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                OutputPill(c.output, onClick = c.onOpenOutput)
            }
            NeoIconButton(
                icon = NeoIcons.Queue,
                onClick = c.onOpenQueue,
                diameter = 44.dp,
                iconSize = 20.dp,
                contentDescription = "Queue",
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

// ──────────────────────────── shared pieces ────────────────────────────

/** Close · "Playing from …" · more. On the full-frame cover the buttons are dark glass circles. */
@Composable
private fun TopBar(c: PlayerControls, onArt: Boolean, modifier: Modifier = Modifier) {
    val neo = LocalNeoColors.current
    val state = c.state
    val labelColor = if (onArt) Color.White.copy(alpha = 0.70f) else neo.textTertiary
    val nameColor = if (onArt) Color.White else neo.textPrimary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (onArt) 16.dp else 0.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onArt) {
            GlassButton(NeoIcons.Down, "Close player", c.onClose)
        } else {
            NeoIconButton(icon = NeoIcons.Down, onClick = c.onClose, contentDescription = "Close player")
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.source.isNotBlank()) {
                Text(text = "PLAYING FROM", color = labelColor, style = NeoType.tiny, maxLines = 1)
                Text(
                    text = state.source,
                    color = nameColor,
                    style = NeoType.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(text = "NOW PLAYING", color = if (onArt) Color.White else neo.accent, style = NeoType.overline)
            }
        }
        if (onArt) {
            GlassButton(NeoIcons.More, "More options", c.onMore)
        } else {
            NeoIconButton(icon = NeoIcons.More, onClick = c.onMore, contentDescription = "More options")
        }
    }
}

@Composable
private fun GlassButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(46.dp)
            .background(Color.Black.copy(alpha = if (pressed) 0.58f else 0.34f), CircleShape)
            .clickable(interactionSource = source, indication = null, role = Role.Button) {
                haptic()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/**
 * Title and artist, one line each. A name that is too long for the width does not wrap to a second line:
 * it slides sideways, resting for a moment at each end ([MarqueeText]).
 */
@Composable
private fun TitleBlock(state: NowPlayingUiState, titleColor: Color, artistColor: Color) {
    MarqueeText(
        text = state.title.trim().ifBlank { "Unknown title" },
        style = NeoType.title,
        color = titleColor,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(2.dp))
    MarqueeText(
        text = state.artist.trim().ifBlank { "Unknown artist" },
        style = NeoType.body.copy(fontSize = 16.sp, lineHeight = 22.sp),
        color = artistColor,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The Output button of the framed look: a flat pill with the kind of output and where the sound goes. */
@Composable
private fun OutputPill(output: OutputUiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val neo = LocalNeoColors.current
    val haptic = rememberHaptic()
    Row(
        modifier = modifier
            .widthIn(max = 280.dp)
            .height(40.dp)
            .neoFlat(cornerRadius = 20.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                haptic()
                onClick()
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(imageVector = outputIcon(output.kind), contentDescription = null, tint = neo.accent, modifier = Modifier.size(18.dp))
        Text(
            text = output.label.ifBlank { "Output" },
            color = neo.textSecondary,
            style = NeoType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Light or dark status / navigation bar icons, on whichever window hosts [view]. */
private fun setLightSystemBars(view: View, light: Boolean) {
    var context: Context = view.context
    while (context is ContextWrapper) {
        if (context is Activity) {
            val controller = WindowCompat.getInsetsController(context.window, view)
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
            return
        }
        context = context.baseContext
    }
}
