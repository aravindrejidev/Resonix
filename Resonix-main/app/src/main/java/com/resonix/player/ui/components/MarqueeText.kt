package com.resonix.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/** How long a title rests at the start before it begins to move (ms). */
private const val START_DELAY_MS = 2000L

/** How long it rests again each time it has come all the way round (ms). */
private const val REPEAT_DELAY_MS = 2000L

/** How fast it moves, in dp per second. Constant, so a long title is not rushed and a short one not dragged. */
private val SPEED = 34.dp

/** The empty stretch between the end of the text and its next copy coming in from the right. */
private val GAP = 56.dp

/** How wide the soft edge is where the text runs out under the left / right border. */
private val FADE = 20.dp

/**
 * One line of text that never wraps. If it fits it simply sits there; if it is wider than the space it has, it
 * rests for two seconds, slides left at a steady pace until its next copy is exactly where it started, rests
 * again, and so on. Because the copy that follows is identical, the loop point cannot be seen. The edges fade
 * out while it is moving, and the line starts over whenever [text] changes.
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { GAP.toPx() }
    val fadePx = with(density) { FADE.toPx() }
    val speedPxPerSec = with(density) { SPEED.toPx() }

    var boxWidth by remember { mutableIntStateOf(0) }
    // Not keyed by the text: the size callback below only fires when the size changes, so a new title of the
    // very same width would otherwise never report itself again.
    var textWidth by remember { mutableIntStateOf(0) }

    val overflow = boxWidth > 0 && textWidth > boxWidth
    val cycle = textWidth + gapPx
    val offset = remember(text, style) { Animatable(0f) }

    LaunchedEffect(text, style, overflow, textWidth, boxWidth) {
        offset.snapTo(0f)
        if (!overflow) return@LaunchedEffect
        val duration = (cycle / speedPxPerSec * 1000f).roundToInt().coerceAtLeast(400)
        delay(START_DELAY_MS)
        while (true) {
            offset.animateTo(cycle, tween(durationMillis = duration, easing = LinearEasing))
            offset.snapTo(0f)  // looks identical: the second copy is now exactly where the first one began
            delay(REPEAT_DELAY_MS)
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { boxWidth = it.width }
            .graphicsLayer {
                compositingStrategy = if (overflow) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                if (overflow) {
                    val width = size.width
                    val edge = (fadePx / width).coerceIn(0f, 0.5f)
                    // The left edge only fades while the text is away from its resting place.
                    val away = min(offset.value, cycle - offset.value)
                    val leftAlpha = 1f - (away / fadePx).coerceIn(0f, 1f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = leftAlpha),
                            edge to Color.Black,
                            (1f - edge) to Color.Black,
                            1f to Color.Transparent,
                            startX = 0f,
                            endX = width,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        Row(
            modifier = Modifier
                // Lets the text be as wide as it is, instead of being squeezed to the box.
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .graphicsLayer { translationX = -offset.value },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                color = color,
                style = style,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier.onSizeChanged { textWidth = it.width },
            )
            if (overflow) {
                Spacer(Modifier.width(GAP))
                Text(
                    text = text,
                    color = color,
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    // The same words twice: a screen reader should say them once.
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }
}
