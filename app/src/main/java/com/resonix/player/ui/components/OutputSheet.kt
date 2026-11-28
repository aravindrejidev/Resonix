package com.resonix.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.resonix.player.ui.OutputChoice
import com.resonix.player.ui.OutputUiState
import com.resonix.player.ui.neo.NeoIconButton
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.neo.NeoPillButton
import com.resonix.player.ui.neo.neoFloating
import com.resonix.player.ui.neo.rememberHaptic
import com.resonix.player.ui.outputIcon
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType

/**
 * The panel behind the Output button of Now Playing: where the sound can go right now (the phone's speaker,
 * AUX, a USB DAC, Bluetooth, HDMI — only what is actually connected), the one in use ticked, and under the
 * list the "Audio pipeline" button that opens the signal path.
 *
 * Drawn as an overlay inside the screen like the other menus: a dimmed backdrop (tap to close) and a card that
 * rises from the bottom.
 */
@Composable
fun OutputSheet(
    visible: Boolean,
    output: OutputUiState,
    /** The engine's own line about the stream, e.g. "AAudio · Exclusive · 96 kHz · 24-bit" (may be empty). */
    streamInfo: String,
    onSelect: (OutputChoice) -> Unit,
    onOpenPipeline: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val neo = LocalNeoColors.current
    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(160)),
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(12.dp)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .neoFloating(cornerRadius = 28.dp, elevation = 18.dp)
                    // Swallow taps on the card itself so they don't reach the backdrop.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Output", color = neo.textPrimary, style = NeoType.title)
                        Text(
                            text = streamInfo.ifBlank { "Choose where the sound goes" },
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

                Spacer(Modifier.height(12.dp))
                if (output.choices.isEmpty()) {
                    Text(
                        text = "No output devices found",
                        color = neo.textTertiary,
                        style = NeoType.bodyRegular,
                        modifier = Modifier.padding(vertical = 14.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (choice in output.choices) {
                            OutputRow(choice = choice, onClick = { onSelect(choice) })
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                NeoPillButton(
                    text = "Audio pipeline",
                    onClick = onOpenPipeline,
                    icon = NeoIcons.Timeline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun OutputRow(choice: OutputChoice, onClick: () -> Unit) {
    val neo = LocalNeoColors.current
    val haptic = rememberHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (choice.selected) neo.accent.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
            ) {
                haptic()
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(if (choice.selected) neo.accent.copy(alpha = 0.18f) else neo.well, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = outputIcon(choice.kind),
                contentDescription = null,
                tint = if (choice.selected) neo.accent else neo.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = choice.title,
                color = neo.textPrimary,
                style = NeoType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (choice.detail.isNotBlank()) {
                Text(
                    text = choice.detail,
                    color = neo.textTertiary,
                    style = NeoType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (choice.selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = NeoIcons.Check,
                contentDescription = "In use",
                tint = neo.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
