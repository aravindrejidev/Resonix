package com.resonix.player.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.resonix.player.lyrics.LyricLine
import com.resonix.player.lyrics.WordSpan
import com.resonix.player.lyrics.WordSweep
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max

/** How dim the words not yet reached are. */
private const val DIM_ALPHA = 0.40f

/** The fill is shown this far ahead of the audio (ms), which makes up for the soft edge trailing behind its front. */
private const val LEAD_MS = 30L

/** How quickly the shown fill follows the singing (ms): the larger, the more every change of speed is smoothed away. */
private const val FOLLOW_MS = 70f

/** How long the halo takes to die away once the line has been sung (ms). */
private const val HALO_FADE_MS = 900f

/** One visual line of the text, drawn on its own so that glows never touch the lines above and below. */
private class LineDraw(val layout: TextLayoutResult, val x: Float, val top: Float, val bottom: Float)

/**
 * Where the front of the fill is while word [k] is being sung: it runs from [startX] to [endX] on visual line [line]. A
 * word's end is where the next word begins (so the front also crosses the space), and the first and last word of a line
 * carry a margin, so that the soft edge starts clear of the first letter and ends clear of the last one.
 */
private class Anchor(val line: Int, val startX: Float, val endX: Float)

private class Geometry(val lines: List<LineDraw>, val anchors: List<Anchor>)

/**
 * The line being sung, filled in smoothly as it is sung.
 *
 * It is drawn dim. Over it the same line is drawn bright, only where the singing has got to, through a **vertical soft
 * mask**: a mask whose edge is a smooth ramp, moving from left to right at the speed the word is sung. Every earlier
 * word is bright and carries a faint glow; where the edge is passing, a stronger white halo travels with it and trails
 * off behind, and it dies away when the line is done. The front itself is smoothed (it follows the singing with a short
 * delay instead of stepping from word to word), and all of this is done while drawing, so a frame costs no recomposition.
 */
@Composable
fun GlowingWords(
    line: LyricLine,
    position: State<Long>,
    style: TextStyle,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val halfFeatherPx = with(density) { 16.dp.toPx() }   // half the width of the soft edge
    val marginPx = with(density) { 30.dp.toPx() }        // how far glows and masks may reach past the text's own box
    val trailPx = with(density) { 84.dp.toPx() }         // how far the halo trails behind the front
    val faintGlowPx = with(density) { 8.dp.toPx() }
    val haloPx = with(density) { 22.dp.toPx() }

    val text = remember(line) { WordSweep.textOf(line) }
    val spans = remember(line) { WordSweep.spans(line) }
    val measurer = rememberTextMeasurer()
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val geometry = remember(layout, style, halfFeatherPx) {
        layout?.let { buildGeometry(it, text, spans, measurer, style, halfFeatherPx) }
    }
    val faintGlow = remember(faintGlowPx) { Shadow(Color.White.copy(alpha = 0.32f), Offset.Zero, faintGlowPx) }

    // The fill, followed frame by frame: where the singing is, smoothed; and how strong the halo still is.
    val sweep = remember(line) { mutableFloatStateOf(WordSweep.coordinate(spans, position.value)) }
    val halo = remember(line) { mutableFloatStateOf(1f) }
    LaunchedEffect(line) {
        val n = spans.size
        var last = 0L
        while (true) {
            val target = WordSweep.coordinate(spans, position.value + LEAD_MS)
            val done = target >= n - 0.001f
            val gap = target - sweep.floatValue
            // (a target a little behind the fill is left alone, see below, so that too counts as nothing to do)
            val atRest = abs(gap) < 0.0005f || (gap < 0f && gap > -0.35f)
            val settled = atRest && (!done || halo.floatValue <= 0f)
            if (settled) {
                // Nothing moves (paused, or between lines): sleep until the position does.
                val seen = position.value
                snapshotFlow { position.value }.first { it != seen }
                last = 0L
                continue
            }
            val now = withFrameNanos { it }
            val dtMs = if (last == 0L) 16f else ((now - last) / 1_000_000f).coerceIn(1f, 64f)
            last = now
            val diff = target - sweep.floatValue
            sweep.floatValue = when {
                abs(diff) > 2.5f -> target                                   // a seek: take it at once
                diff < 0f && diff > -0.35f -> sweep.floatValue               // never run backwards by a little
                else -> sweep.floatValue + diff * (1f - exp(-dtMs / FOLLOW_MS))
            }
            halo.floatValue = if (done) max(0f, halo.floatValue - dtMs / HALO_FADE_MS) else 1f
        }
    }

    Text(
        text = text,
        // Until the line's own layout is known the Text shows it; after that the drawing below does, line by line.
        color = if (geometry == null) Color.White.copy(alpha = DIM_ALPHA) else Color.Transparent,
        style = style,
        textAlign = textAlign,
        onTextLayout = { layout = it },
        modifier = modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                val g = geometry ?: return@drawWithContent
                drawFill(
                    g = g,
                    s = sweep.floatValue,
                    haloStrength = halo.floatValue,
                    halfFeather = halfFeatherPx,
                    margin = marginPx,
                    trail = trailPx,
                    faintGlow = faintGlow,
                    haloBlur = haloPx,
                )
            },
    )
}

// ───────────────────────────── geometry ─────────────────────────────

private fun buildGeometry(
    l: TextLayoutResult,
    text: String,
    spans: List<WordSpan>,
    measurer: TextMeasurer,
    style: TextStyle,
    margin: Float,
): Geometry {
    val lines = ArrayList<LineDraw>(l.lineCount)
    for (i in 0 until l.lineCount) {
        val a = l.getLineStart(i).coerceIn(0, text.length)
        val b = l.getLineEnd(i, visibleEnd = true).coerceIn(a, text.length)
        val piece = text.substring(a, b).ifEmpty { " " }
        val one = measurer.measure(text = piece, style = style, softWrap = false, maxLines = 1)
        lines.add(LineDraw(one, l.getLineLeft(i), l.getLineTop(i), l.getLineBottom(i)))
    }

    val anchors = ArrayList<Anchor>(spans.size)
    if (text.isNotEmpty()) {
        fun lineOf(char: Int) = l.getLineForOffset(char.coerceIn(0, text.length - 1))
        for ((k, w) in spans.withIndex()) {
            val firstChar = w.start.coerceIn(0, text.length - 1)
            val lastChar = (w.end - 1).coerceIn(firstChar, text.length - 1)
            val line = lineOf(firstChar)
            val left = l.getBoundingBox(firstChar).left
            val right = if (lineOf(lastChar) == line) l.getBoundingBox(lastChar).right else l.getLineRight(line)
            val previousLine = if (k > 0) lineOf(spans[k - 1].start) else -1
            val next = spans.getOrNull(k + 1)
            val nextOnSameLine = next != null && lineOf(next.start) == line
            val startX = if (previousLine != line) left - margin else left
            val endX = if (next != null && nextOnSameLine) l.getBoundingBox(next.start.coerceIn(0, text.length - 1)).left else right + margin
            anchors.add(Anchor(line, startX, max(endX, startX)))
        }
    }
    return Geometry(lines, anchors)
}

// ───────────────────────────── drawing ─────────────────────────────

/** 0 → 1 with no corner at either end: what makes a ramp look soft. */
private fun smooth(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/** A mask that is solid to the left of the front, ramps down to nothing across the front, and is nothing to the right. */
private fun frontMask(front: Float, half: Float, left: Float): Brush {
    val right = front + half
    val span = (right - left).coerceAtLeast(1f)
    val stops = ArrayList<Pair<Float, Color>>(10)
    stops.add(0f to Color.Black)
    for (i in 0..8) {
        val t = i / 8f
        val x = front - half + 2f * half * t
        stops.add(((x - left) / span).coerceIn(0f, 1f) to Color.Black.copy(alpha = 1f - smooth(t)))
    }
    return Brush.horizontalGradient(*stops.toTypedArray(), startX = left, endX = right)
}

/** The same ramp, but also nothing far behind the front: so a halo only shows around what has just been sung. */
private fun haloMask(front: Float, half: Float, trail: Float): Brush {
    val x0 = front - trail
    val xEnd = front + half
    val span = (xEnd - x0).coerceAtLeast(1f)
    val stops = ArrayList<Pair<Float, Color>>(18)
    for (i in 0..16) {
        val t = i / 16f
        val x = x0 + span * t
        val rise = smooth((x - x0) / (trail * 0.55f))
        val fall = 1f - smooth((x - (front - half)) / (2f * half))
        stops.add(t to Color.Black.copy(alpha = (rise * fall).coerceIn(0f, 1f)))
    }
    return Brush.horizontalGradient(*stops.toTypedArray(), startX = x0, endX = xEnd)
}

private fun DrawScope.drawFill(
    g: Geometry,
    s: Float,
    haloStrength: Float,
    halfFeather: Float,
    margin: Float,
    trail: Float,
    faintGlow: Shadow,
    haloBlur: Float,
) {
    val dim = Color.White.copy(alpha = DIM_ALPHA)
    // 1 · the whole line, dim
    for (ld in g.lines) drawText(textLayoutResult = ld.layout, color = dim, topLeft = Offset(ld.x, ld.top))

    val n = g.anchors.size
    if (n == 0 || s <= 0.0005f) return
    val done = s >= n - 0.0005f
    val k = if (done) n - 1 else floor(s).toInt().coerceIn(0, n - 1)
    val p = if (done) 1f else (s - k).coerceIn(0f, 1f)
    val a = g.anchors[k]
    val frontX = a.startX + (a.endX - a.startX) * p
    val frontLine = a.line.coerceIn(0, g.lines.size - 1)

    val bounds = Rect(-margin, -margin, size.width + margin, size.height + margin)
    val litLines = if (done) g.lines.size else frontLine   // the lines before the front's line are bright all through

    // 2 · lines that have been sung: bright, with a faint glow
    for (i in 0 until litLines) {
        val ld = g.lines[i]
        drawText(
            textLayoutResult = ld.layout,
            color = Color.White,
            topLeft = Offset(ld.x, ld.top),
            shadow = faintGlow,
        )
    }

    val ld = g.lines[frontLine]

    // 3 · the line being sung: drawn bright, then the vertical soft mask is laid over it (DstIn keeps the text where the
    //     mask is solid and fades it out across the edge; the brush stays at its last stop beyond its ends, so
    //     everything right of the front is gone)
    if (!done) {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(bounds, Paint())
            drawText(
                textLayoutResult = ld.layout,
                color = Color.White,
                topLeft = Offset(ld.x, ld.top),
                shadow = faintGlow,
            )
            drawRect(
                brush = frontMask(frontX, halfFeather, bounds.left),
                topLeft = bounds.topLeft,
                size = bounds.size,
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        }
    }

    // 4 · the halo: a stronger white glow around what has just been sung, travelling with the front
    if (haloStrength > 0.01f) {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(bounds, Paint())
            drawText(
                textLayoutResult = ld.layout,
                color = Color.White,
                topLeft = Offset(ld.x, ld.top),
                shadow = Shadow(Color.White.copy(alpha = 0.95f * haloStrength), Offset.Zero, haloBlur),
            )
            drawRect(
                brush = haloMask(frontX, halfFeather, trail),
                topLeft = bounds.topLeft,
                size = bounds.size,
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        }
    }
}
