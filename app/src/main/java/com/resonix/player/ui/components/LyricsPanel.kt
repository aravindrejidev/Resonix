package com.resonix.player.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resonix.player.lyrics.LyricLine
import com.resonix.player.lyrics.Lyrics
import com.resonix.player.lyrics.LyricsState
import com.resonix.player.ui.neo.NeoAccentIconButton
import com.resonix.player.ui.neo.NeoIconButton
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.rememberAlbumArt
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType
import kotlin.math.abs

/** After the person has scrolled the lyrics themselves, they are left where they are this long before following the song again. */
private const val FOLLOW_PAUSE_MS = 3500L

/** How dim every line but the one being sung is. */
private const val DIM = 0.40f

/**
 * The lyrics of the song that is playing, over its own blurred cover.
 *
 * Synced lyrics follow the song: the line being sung is bright and big and stays about a quarter of the way down the
 * screen; word-synced ones (ELRC, TTML) light up word by word. A tap on a line plays from there; scrolling by hand
 * pauses the following for a few seconds. Plain lyrics are just text to scroll. Without lyrics the page says where
 * Resonix looks for them.
 */
@Composable
fun LyricsPanel(
    visible: Boolean,
    state: LyricsState,
    artUri: String,
    title: String,
    artist: String,
    positionMs: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 10 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 10 },
    ) {
        val dark = rememberDarkNeoColors()
        val art by rememberAlbumArt(artUri, 1024)
        CompositionLocalProvider(LocalNeoColors provides dark) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Swallow taps so nothing under the page reacts.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
            ) {
                CoverBackdrop(art = art, areaPx = 0, blurOnly = true)
                Column(modifier = Modifier.fillMaxSize()) {
                    LyricsHeader(state = state, title = title, artist = artist, onClose = onClose)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (state) {
                            // keyed by the lyrics, so the next song starts at the top
                            is LyricsState.Ready -> key(state.lyrics) {
                                LyricsList(
                                    lyrics = state.lyrics,
                                    positionMs = positionMs,
                                    isPlaying = isPlaying,
                                    onSeek = onSeek,
                                )
                            }
                            LyricsState.Loading -> LyricsMessage("Looking for lyrics…", hint = null)
                            LyricsState.None -> LyricsMessage(
                                "No lyrics for this song",
                                hint = "Put a .lrc, .elrc or .ttml file with the song's name next to it, or keep the lyrics in the song's own tags.",
                            )
                        }
                    }
                    LyricsFooter(isPlaying = isPlaying, onPlayPause = onPlayPause, onPrevious = onPrevious, onNext = onNext)
                }
            }
        }
    }
}

@Composable
private fun LyricsHeader(state: LyricsState, title: String, artist: String, onClose: () -> Unit) {
    val neo = LocalNeoColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NeoIconButton(icon = NeoIcons.Down, onClick = onClose, diameter = 44.dp, iconSize = 22.dp, contentDescription = "Close lyrics")
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                color = Color.White,
                style = NeoType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = artist,
                color = Color.White.copy(alpha = 0.65f),
                style = NeoType.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state is LyricsState.Ready) {
                val l = state.lyrics
                val kind = buildString {
                    append(l.format.label)
                    if (l.wordSynced) append(" · word by word") else if (l.synced) append(" · line by line")
                }
                Text(
                    text = kind,
                    color = neo.accent,
                    style = NeoType.tiny,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(44.dp))   // balances the close button, so the title stays in the middle
    }
}

@Composable
private fun LyricsFooter(isPlaying: Boolean, onPlayPause: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NeoIconButton(icon = NeoIcons.Previous, onClick = onPrevious, diameter = 48.dp, iconSize = 24.dp, contentDescription = "Previous")
        NeoAccentIconButton(
            icon = if (isPlaying) NeoIcons.Pause else NeoIcons.Play,
            onClick = onPlayPause,
            diameter = 62.dp,
            iconSize = 30.dp,
            contentDescription = if (isPlaying) "Pause" else "Play",
        )
        NeoIconButton(icon = NeoIcons.Next, onClick = onNext, diameter = 48.dp, iconSize = 24.dp, contentDescription = "Next")
    }
}

@Composable
private fun LyricsMessage(message: String, hint: String?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = NeoIcons.Lyrics,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(text = message, color = Color.White.copy(alpha = 0.85f), style = NeoType.title, textAlign = TextAlign.Center)
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            Text(text = hint, color = Color.White.copy(alpha = 0.55f), style = NeoType.caption, textAlign = TextAlign.Center)
        }
    }
}

// ───────────────────────────── the lines ─────────────────────────────

/**
 * The play position, moved on every frame in between the service's updates, so the fill runs smoothly instead of
 * stepping each time a new position arrives. A new report only nudges the running clock (a fifth of the difference), so
 * the small differences between two clocks never show as jerks; a big difference (a seek) puts it right at once.
 */
@Composable
private fun rememberSmoothPosition(positionMs: Long, isPlaying: Boolean, active: Boolean): State<Long> {
    val smooth = remember { mutableLongStateOf(positionMs) }
    val reported = rememberUpdatedState(positionMs)

    // Paused, or nothing to animate: just what the service says.
    LaunchedEffect(positionMs, isPlaying, active) {
        if (!(isPlaying && active)) smooth.longValue = positionMs
    }
    // Playing: a clock of our own, one frame at a time.
    LaunchedEffect(isPlaying, active) {
        if (!(isPlaying && active)) return@LaunchedEffect
        var anchorPos = reported.value.toDouble()
        var anchorNanos = withFrameNanos { it }
        var lastReported = reported.value
        while (true) {
            val now = withFrameNanos { it }
            val r = reported.value
            if (r != lastReported) {
                lastReported = r
                val predicted = anchorPos + (now - anchorNanos) / 1_000_000.0
                val error = r - predicted
                anchorPos = if (abs(error) > 200.0) r.toDouble() else predicted + error * 0.2
                anchorNanos = now
            }
            smooth.longValue = (anchorPos + (now - anchorNanos) / 1_000_000.0).toLong()
        }
    }
    return smooth
}

@Composable
private fun LyricsList(lyrics: Lyrics, positionMs: Long, isPlaying: Boolean, onSeek: (Long) -> Unit) {
    val position = rememberSmoothPosition(positionMs, isPlaying, active = lyrics.synced)
    val currentIndex by remember(lyrics) { derivedStateOf { lyrics.lineIndexAt(position.value) } }
    // A duet (two singers): each side keeps a margin on the other side, so left and right read as two voices.
    val duet = remember(lyrics) { lyrics.lines.any { it.voice == 1 } }
    val listState = rememberLazyListState()

    // Following the song, unless the person is scrolling it themselves.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var wasDragged by remember { mutableStateOf(false) }
    var lastTouchAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) {
        if (dragged || wasDragged) lastTouchAt = SystemClock.elapsedRealtime()
        wasDragged = wasDragged || dragged
    }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(currentIndex) {
        if (!lyrics.synced || currentIndex < 0) return@LaunchedEffect
        if (!placed) {
            placed = true
            listState.scrollToItem(currentIndex)
        } else if (SystemClock.elapsedRealtime() - lastTouchAt >= FOLLOW_PAUSE_MS) {
            listState.animateScrollToItem(currentIndex)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // The sung line rests a quarter of the way down; room below lets the last lines get there too.
        val topPad = maxHeight * 0.26f
        val bottomPad = maxHeight * 0.60f
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                // The lines fade out at the top and the bottom edge instead of being cut off.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.07f to Color.Black,
                            0.80f to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = topPad, bottom = bottomPad),
        ) {
            itemsIndexed(lyrics.lines) { index, line ->
                LyricRow(
                    line = line,
                    synced = lyrics.synced,
                    current = index == currentIndex,
                    duet = duet,
                    position = position,
                    onClick = {
                        lastTouchAt = 0L
                        onSeek(line.startMs)
                    },
                )
            }
        }
    }
}

private val LineStyle = NeoType.title.copy(fontSize = 26.sp, lineHeight = 35.sp)

/** Background vocals, written in brackets — "(ooh)" — are set smaller, the way lyric pages usually do. */
private val BackgroundStyle = NeoType.title.copy(fontSize = 19.sp, lineHeight = 26.sp)

private fun isBackgroundVocal(text: String): Boolean = text.length > 2 && text.startsWith("(") && text.endsWith(")")

@Composable
private fun LyricRow(
    line: LyricLine,
    synced: Boolean,
    current: Boolean,
    duet: Boolean,
    position: State<Long>,
    onClick: () -> Unit,
) {
    val alpha by animateFloatAsState(
        targetValue = if (!synced || current) 1f else DIM,
        animationSpec = tween(300),
        label = "lyricAlpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (!synced || current) 1f else 0.93f,
        animationSpec = tween(300),
        label = "lyricScale",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (synced && current) 1f else 0f,
        animationSpec = tween(450),
        label = "lyricGlow",
    )
    val glowRadius = with(LocalDensity.current) { 14.dp.toPx() }

    // The second singer of a duet is on the right, the first on the left.
    val right = line.voice == 1
    val align = if (right) TextAlign.End else TextAlign.Start
    val origin = TransformOrigin(if (right) 1f else 0f, 0.5f)
    val style = if (isBackgroundVocal(line.text)) BackgroundStyle else LineStyle
    val inset = if (duet) 44.dp else 0.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable(
                enabled = synced,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(
                start = if (right) inset else 0.dp,
                end = if (right) 0.dp else inset,
                top = 9.dp,
                bottom = 9.dp,
            ),
        horizontalAlignment = if (right) Alignment.End else Alignment.Start,
    ) {
        if (line.text.isEmpty()) {
            // A pause between lines: nothing to read, a small note while it lasts.
            if (current) {
                Text(text = "♪", color = Color.White.copy(alpha = 0.6f), style = LineStyle)
            } else {
                Spacer(Modifier.height(18.dp))
            }
        } else if (current && line.words.isNotEmpty()) {
            GlowingWords(line = line, position = position, style = style, textAlign = align)
        } else {
            Text(
                text = line.text,
                color = Color.White.copy(alpha = alpha),
                // A line synced only as a whole glows softly while it is sung, easing in and out with its brightness.
                style = if (glowAlpha > 0.01f) {
                    style.copy(shadow = Shadow(Color.White.copy(alpha = 0.6f * glowAlpha), Offset.Zero, glowRadius))
                } else {
                    style
                },
                textAlign = align,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        for (extra in line.secondary) {
            Text(
                text = extra,
                color = Color.White.copy(alpha = alpha * 0.65f),
                style = NeoType.body.copy(fontSize = 17.sp, lineHeight = 24.sp),
                textAlign = align,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        }
    }
}
