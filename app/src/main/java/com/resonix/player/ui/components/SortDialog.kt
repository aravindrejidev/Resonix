package com.resonix.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.resonix.player.ui.SortKey
import com.resonix.player.ui.neo.NeoSegmented
import com.resonix.player.ui.neo.neoFloating
import com.resonix.player.ui.neo.rememberHaptic
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType

/**
 * The Sort window: the direction, then every way the songs of a folder can be ordered. Choosing an
 * order closes it; changing the direction keeps it open.
 *
 * An overlay inside the screen, like [NeoDialog], but its list scrolls and it keeps clear of the
 * floating bar and mini player ([bottomInset]).
 */
@Composable
fun SortDialog(
    visible: Boolean,
    sortKey: SortKey,
    ascending: Boolean,
    bottomInset: Dp,
    onSortChange: (SortKey, Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val neo = LocalNeoColors.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(120)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.40f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .statusBarsPadding()
                .padding(bottom = bottomInset),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .neoFloating(cornerRadius = 24.dp, elevation = 18.dp)
                    // Swallow taps on the panel itself so they don't reach the backdrop.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(vertical = 18.dp),
            ) {
                Text(
                    text = "Sort songs",
                    color = neo.textPrimary,
                    style = NeoType.title,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(12.dp))
                NeoSegmented(
                    options = listOf("Ascending", "Descending"),
                    selectedIndex = if (ascending) 0 else 1,
                    onSelect = { onSortChange(sortKey, it == 0) },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SortKey.entries.forEach { key ->
                        SortChoice(
                            key = key,
                            selected = key == sortKey,
                            onClick = {
                                onSortChange(key, ascending)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortChoice(key: SortKey, selected: Boolean, onClick: () -> Unit) {
    val neo = LocalNeoColors.current
    val haptic = rememberHaptic()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) neo.accent.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(interactionSource = source, indication = null, role = Role.RadioButton) {
                haptic()
                onClick()
            }
            .semantics { this.selected = selected }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ring = if (selected) neo.accent else neo.textTertiary
        Canvas(modifier = Modifier.size(20.dp)) {
            val stroke = 2.dp.toPx()
            drawCircle(color = ring, radius = size.minDimension / 2f - stroke / 2f, style = Stroke(width = stroke))
            if (selected) drawCircle(color = ring, radius = size.minDimension / 4f)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = key.label,
                color = if (selected) neo.accent else neo.textPrimary,
                style = NeoType.body,
            )
            val hint = key.hint
            if (hint != null) {
                Text(text = hint, color = neo.textSecondary, style = NeoType.caption)
            }
        }
    }
}
