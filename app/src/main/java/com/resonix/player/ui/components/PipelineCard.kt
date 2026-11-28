package com.resonix.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.resonix.player.ui.PipelineStage
import com.resonix.player.ui.StageState
import com.resonix.player.ui.neo.NeoDivider
import com.resonix.player.ui.neo.NeoIconButton
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.neo.neoFloating
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType

/**
 * A card in the middle of the screen with the signal path of the song that is playing: every step from the
 * file to the device, top to bottom, joined by a line. Steps that can be switched off say whether they are
 * doing something to the samples or are out of the way. The list scrolls inside the card.
 *
 * [stages] is only called while the card is on screen, so nothing is built while it is closed.
 */
@Composable
fun PipelineCard(
    visible: Boolean,
    trackTitle: String,
    stages: () -> List<PipelineStage>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val neo = LocalNeoColors.current
    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(130)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.94f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.96f),
        ) {
            val list = stages()
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .neoFloating(cornerRadius = 26.dp, elevation = 18.dp)
                    // Swallow taps on the card itself so they don't reach the backdrop.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Audio pipeline", color = neo.textPrimary, style = NeoType.title)
                        Text(
                            text = trackTitle.ifBlank { "Nothing playing" },
                            color = neo.textTertiary,
                            style = NeoType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    NeoIconButton(
                        icon = NeoIcons.Close,
                        onClick = onDismiss,
                        diameter = 40.dp,
                        iconSize = 20.dp,
                        contentDescription = "Close",
                    )
                }
                NeoDivider()
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    list.forEachIndexed { index, stage ->
                        StageRow(stage = stage, last = index == list.lastIndex)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Stages marked OFF are out of the way: they leave the samples untouched.",
                        color = neo.textTertiary,
                        style = NeoType.caption,
                    )
                }
            }
        }
    }
}

@Composable
private fun StageRow(stage: PipelineStage, last: Boolean) {
    val neo = LocalNeoColors.current
    val rail = neo.textTertiary.copy(alpha = 0.30f)
    val nodeFill = if (stage.state == StageState.ACTIVE) neo.accent.copy(alpha = 0.16f) else neo.well
    val nodeTint = when (stage.state) {
        StageState.ACTIVE -> neo.accent
        StageState.BYPASSED -> neo.textTertiary
        StageState.INFO -> neo.textSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                // The line from this step down to the next one.
                if (!last) {
                    val x = 16.dp.toPx()
                    drawLine(
                        color = rail,
                        start = Offset(x, 38.dp.toPx()),
                        end = Offset(x, size.height - 4.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            },
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(nodeFill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = stage.icon, contentDescription = null, tint = nodeTint, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (last) 0.dp else 20.dp),
        ) {
            Row(
                modifier = Modifier.height(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stage.title,
                    color = if (stage.state == StageState.BYPASSED) neo.textSecondary else neo.textPrimary,
                    style = NeoType.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                when (stage.state) {
                    StageState.ACTIVE -> StateChip("ACTIVE", neo.accent)
                    StageState.BYPASSED -> StateChip("OFF", neo.textTertiary)
                    StageState.INFO -> Unit
                }
            }
            Text(
                text = stage.summary,
                color = neo.textSecondary,
                style = NeoType.caption,
                modifier = Modifier.padding(top = 1.dp),
            )
            if (stage.rows.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((label, value) in stage.rows) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = label,
                                color = neo.textTertiary,
                                style = NeoType.caption,
                                modifier = Modifier.width(104.dp),
                            )
                            Text(
                                text = value,
                                color = neo.textSecondary,
                                style = NeoType.caption,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StateChip(text: String, color: Color) {
    Spacer(Modifier.width(8.dp))
    Text(
        text = text,
        color = color,
        style = NeoType.tiny,
        maxLines = 1,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}
