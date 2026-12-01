package com.resonix.player.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.resonix.player.ui.ArtPalette
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.theme.AccentColor
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoColors
import com.resonix.player.ui.theme.neoColors
import com.resonix.player.ui.tintFromBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The sharp cover is never made taller than this many times the screen width (it is cropped at the sides to get there). */
private const val MAX_COVER_RATIO = 1.25f

/** ...and never shorter than this, so there is always a proper picture even on a short screen. */
private const val MIN_COVER_RATIO = 0.80f

/** The lower share of the sharp cover that dissolves into the blurred copy behind it. */
private const val DISSOLVE_FRACTION = 0.34f

/** Which part of a cover that is not square is kept: 0 = its top, 1 = its bottom (titles are usually at the top). */
private const val COVER_ALIGN_Y = 0.30f

/** The blurred copy is made at this width (px) and then stretched over the screen, which is most of the blur. */
private const val BLUR_WIDTH_PX = 64

/** Box-blur radius (px of the small picture) and number of passes; three passes of a box blur is very nearly a Gaussian. */
private const val BLUR_RADIUS = 5
private const val BLUR_PASSES = 3

/** How far the sharp cover reaches down under the controls, so the title starts inside its fade (dp). */
private val RIDE_UP = 36.dp

/**
 * One continuous background made from the cover itself:
 *
 *  - the sharp cover, as wide as the screen, up to the very top edge (and under the status bar);
 *  - below it, the same cover **flipped upside down and blurred heavily**. Flipping makes it start with exactly the
 *    colours the sharp cover ends with, so the two meet without a seam; the blurred copy also lies *under* the sharp
 *    cover's lower part, which dissolves into it along a smooth curve instead of ending in an edge;
 *  - a wash of the cover's dominant colour, deepening towards the bottom, so the controls sit on a calm, readable
 *    background that still has the cover's colours in it.
 *
 * [areaPx] is the height of the part of the screen above the controls (the picture is drawn a little longer than
 * that); pass 0 until it is known.
 */
@Composable
fun CoverBackdrop(
    art: ImageBitmap?,
    areaPx: Int,
    modifier: Modifier = Modifier,
    /** Only the blurred cover and the colour wash, with no sharp cover on top (the lyrics page). */
    blurOnly: Boolean = false,
) {
    val neo = LocalNeoColors.current
    val fallbackTint = remember(neo.accent) { Color(ArtPalette.tintFor(neo.accent.toArgb())) }
    val tint by rememberArtTint(art, fallbackTint)
    val deep = lerp(tint, Color.Black, 0.55f)
    val blurred by rememberBlurredCover(art)
    // How bright the lower part of the cover is: a bright cover gets a deeper wash, so white text stays readable.
    val extraWash = remember(blurred) { (((blurred?.lowerBrightness() ?: 0.30f) - 0.30f) * 0.9f).coerceIn(0f, 0.32f) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth.toFloat()
        val wanted = if (areaPx > 0) areaPx + with(density) { RIDE_UP.toPx() } else widthPx * 1.15f
        val coverPx = if (blurOnly) widthPx * MAX_COVER_RATIO else wanted.coerceIn(widthPx * MIN_COVER_RATIO, widthPx * MAX_COVER_RATIO)
        val coverDp = with(density) { coverPx.toDp() }

        // 1 · the base: the cover's deep tint
        Box(modifier = Modifier.fillMaxSize().background(deep))

        // 2 · the blurred copy: right way up behind the sharp cover, then flipped (and flipped back again, for a
        //     very tall screen) below it, every copy mirroring the one before so the joins are continuous
        Crossfade(
            targetState = blurred,
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(400),
            label = "coverBlur",
        ) { blur ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        if (blur != null) {
                            drawBlurTiles(blur, coverPx)
                        } else if (art == null) {
                            // No cover at all: a plain wash of the tint.
                            drawRect(Brush.verticalGradient(listOf(lerp(tint, Color.White, 0.10f), deep)))
                        }
                    },
            )
        }

        // 3 · the sharp cover, dissolving along its lower part into what is behind it
        if (!blurOnly) Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(coverDp)
                .dissolveBottom(DISSOLVE_FRACTION),
        ) {
            Crossfade(
                targetState = art,
                modifier = Modifier.fillMaxSize(),
                animationSpec = tween(350),
                label = "coverSharp",
            ) { shown ->
                if (shown != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCover(shown, size.width, size.height, top = 0f, flip = false, quality = FilterQuality.Medium)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(listOf(lerp(tint, Color.White, 0.12f), tint))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = NeoIcons.Music,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier.size(110.dp),
                        )
                    }
                }
            }
        }

        // 4 · the dominant colour, deepening from where the cover ends to the bottom of the screen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (blurOnly) {
                        drawRect(deep.copy(alpha = (0.52f + extraWash).coerceAtMost(0.92f)))
                        return@drawBehind
                    }
                    val h = size.height
                    val seam = (coverPx / h).coerceIn(0.05f, 0.95f)
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            (seam * 0.80f) to Color.Transparent,
                            seam to deep.copy(alpha = (0.34f + extraWash).coerceAtMost(0.95f)),
                            (seam + (1f - seam) * 0.55f) to deep.copy(alpha = (0.62f + extraWash * 0.8f).coerceAtMost(0.95f)),
                            1f to deep.copy(alpha = (0.82f + extraWash * 0.5f).coerceAtMost(0.95f)),
                        ),
                    )
                },
        )

        // 5 · keeps the status bar and the top buttons readable on any cover
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(150.dp)
                .background(Brush.verticalGradient(*TopScrimStops)),
        )
    }
}

/**
 * The app's dark palette (in the accent the light one uses), for controls drawn over a backdrop that is always dark —
 * the full-frame cover and the lyrics page — whatever the app's own theme says.
 */
@Composable
fun rememberDarkNeoColors(): NeoColors {
    val neo = LocalNeoColors.current
    return remember(neo) {
        if (neo.isDark) {
            neo
        } else {
            val accent = AccentColor.values().firstOrNull { it.onLight == neo.accent } ?: AccentColor.CRIMSON
            neoColors(dark = true, accent = accent)
        }
    }
}

// ───────────────────────────── drawing ─────────────────────────────

/**
 * Draws [image] to fill a [dstW] × [dstH] box starting at [top], cropped to fit (never stretched), upside down when
 * [flip]. The flip is about the box's own middle, so the box stays where it is.
 */
private fun DrawScope.drawCover(
    image: ImageBitmap,
    dstW: Float,
    dstH: Float,
    top: Float,
    flip: Boolean,
    quality: FilterQuality,
) {
    val scale = max(dstW / image.width, dstH / image.height)
    val srcW = min(image.width.toFloat(), dstW / scale)
    val srcH = min(image.height.toFloat(), dstH / scale)
    val srcX = (image.width - srcW) / 2f
    val srcY = (image.height - srcH) * COVER_ALIGN_Y
    val draw: DrawScope.() -> Unit = {
        drawImage(
            image = image,
            srcOffset = IntOffset(srcX.roundToInt(), srcY.roundToInt()),
            srcSize = IntSize(srcW.roundToInt().coerceAtLeast(1), srcH.roundToInt().coerceAtLeast(1)),
            dstOffset = IntOffset(0, top.roundToInt()),
            dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt()),
            filterQuality = quality,
        )
    }
    if (flip) {
        withTransform({ scale(1f, -1f, Offset(0f, top + dstH / 2f)) }) { draw() }
    } else {
        draw()
    }
}

/** Copy 0 is right way up from the top, copy 1 below it is flipped, copy 2 flipped back, and so on until the screen is full. */
private fun DrawScope.drawBlurTiles(blur: ImageBitmap, tileH: Float) {
    var index = 0
    while (index * tileH < size.height && index < 4) {
        drawCover(blur, size.width, tileH, top = index * tileH, flip = index % 2 == 1, quality = FilterQuality.High)
        index++
    }
}

// ───────────────────────────── the fade ─────────────────────────────

/** Smootherstep: 0 → 1 with zero slope at both ends, so an eased ramp has no visible start or stop. */
private fun smootherStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

/** The cover's alpha along the fade: opaque at the top of it, gone at the bottom. */
private val DissolveStops: Array<Pair<Float, Color>> = Array(13) { i ->
    val t = i / 12f
    t to Color.Black.copy(alpha = 1f - smootherStep(t))
}

/** The darkening behind the status bar and top buttons: strongest at the edge, eased to nothing. */
private val TopScrimStops: Array<Pair<Float, Color>> = Array(9) { i ->
    val t = i / 8f
    t to Color.Black.copy(alpha = 0.55f * (1f - smootherStep(t)))
}

/**
 * Fades the bottom [fraction] of whatever this wraps to transparent, along a smootherstep curve. The fade is a mask on
 * the content's own alpha, which is why it needs a layer of its own.
 */
private fun Modifier.dissolveBottom(fraction: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val mask = Brush.verticalGradient(
            *DissolveStops,
            startY = size.height * (1f - fraction),
            endY = size.height,
        )
        onDrawWithContent {
            drawContent()
            drawRect(brush = mask, blendMode = BlendMode.DstIn)
        }
    }

// ───────────────────────────── colour and blur ─────────────────────────────

/**
 * The dominant colour of the lower part of the cover — the part that dissolves into the page — as a dark background
 * tint; eases from one song's to the next.
 */
@Composable
private fun rememberArtTint(art: ImageBitmap?, fallback: Color): State<Color> {
    val target = remember { mutableStateOf(fallback) }
    LaunchedEffect(art, fallback) {
        val argb = if (art == null) {
            null
        } else {
            withContext(Dispatchers.Default) { tintFromBitmap(art.asAndroidBitmap(), fromFraction = 0.45f) }
        }
        target.value = if (argb != null) Color(argb) else fallback
    }
    return animateColorAsState(targetValue = target.value, animationSpec = tween(500), label = "artTint")
}

/** The heavily blurred copy of the cover; made off the main thread, and `null` until it is ready (or if there is no cover). */
@Composable
private fun rememberBlurredCover(art: ImageBitmap?): State<ImageBitmap?> {
    val blurred = remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(art) {
        blurred.value = if (art == null) {
            null
        } else {
            withContext(Dispatchers.Default) { blurredCopy(art.asAndroidBitmap())?.asImageBitmap() }
        }
    }
    return blurred
}

/** Average brightness (0 … 1) of the lower part of this picture — the part that ends up right under the sharp cover. */
private fun ImageBitmap.lowerBrightness(): Float {
    val rows = (height * 0.45f).toInt().coerceAtLeast(1)
    val buffer = IntArray(width * rows)
    readPixels(buffer, startX = 0, startY = height - rows, width = width, height = rows)
    var sum = 0.0
    for (p in buffer) {
        sum += 0.2126 * ((p shr 16) and 0xFF) + 0.7152 * ((p shr 8) and 0xFF) + 0.0722 * (p and 0xFF)
    }
    return (sum / buffer.size / 255.0).toFloat()
}

/**
 * [source] shrunk to a few dozen pixels across and blurred. Shrinking is done in halves, so each pixel of the small
 * picture is an honest average of the area it stands for (a single big step would just skip pixels and flicker from
 * one cover to the next).
 */
private fun blurredCopy(source: Bitmap): Bitmap? {
    return try {
        if (source.width <= 0 || source.height <= 0) return null
        val ratio = source.height.toFloat() / source.width.toFloat()
        val w = BLUR_WIDTH_PX
        val h = (w * ratio).roundToInt().coerceIn(BLUR_WIDTH_PX / 2, BLUR_WIDTH_PX * 2)

        var current = source
        while (current.width / 2 >= w && current.height / 2 >= h) {
            current = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
        }
        val small = Bitmap.createScaledBitmap(current, w, h, true)

        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        boxBlurArgb(pixels, w, h, BLUR_RADIUS, BLUR_PASSES)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        out
    } catch (e: Throwable) {
        null
    }
}

/**
 * Blurs [px] (ARGB, [w] × [h]) in place: [passes] rounds of a box blur of the given [radius], horizontal then vertical.
 * The picture's own edge is repeated outward, so the border does not darken. The result is fully opaque.
 */
internal fun boxBlurArgb(px: IntArray, w: Int, h: Int, radius: Int, passes: Int) {
    if (w <= 0 || h <= 0 || radius <= 0) return
    val tmp = IntArray(px.size)
    repeat(passes) {
        blurLines(px, tmp, w, h, radius, horizontal = true)
        blurLines(tmp, px, w, h, radius, horizontal = false)
    }
    for (i in px.indices) px[i] = px[i] or (0xFF shl 24)
}

private fun blurLines(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val length = if (horizontal) w else h
    val step = if (horizontal) 1 else w
    val div = 2 * r + 1
    for (line in 0 until lines) {
        val base = if (horizontal) line * w else line
        var sr = 0
        var sg = 0
        var sb = 0
        for (k in -r..r) {
            val p = src[base + k.coerceIn(0, length - 1) * step]
            sr += (p shr 16) and 0xFF
            sg += (p shr 8) and 0xFF
            sb += p and 0xFF
        }
        for (i in 0 until length) {
            dst[base + i * step] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            val out = src[base + (i - r).coerceIn(0, length - 1) * step]
            val inn = src[base + (i + r + 1).coerceIn(0, length - 1) * step]
            sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            sb += (inn and 0xFF) - (out and 0xFF)
        }
    }
}
