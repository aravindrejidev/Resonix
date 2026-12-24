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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.resonix.player.ui.SortKey
import com.resonix.player.ui.neo.NeoDivider
import com.resonix.player.ui.neo.NeoIconBadge
import com.resonix.player.ui.neo.NeoIcons
import com.resonix.player.ui.neo.NeoSwitch
import com.resonix.player.ui.neo.neoFloating
import com.resonix.player.ui.neo.rememberHaptic
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType

/**
 * The three-dot menu on Home: add / scan / remove folders, the way to the Sort window, and a couple
 * of quick display toggles. Drawn as an overlay inside the screen (not a separate window) so its shadows aren't
 * clipped.
 */
@Composable
fun HomeMenu(
    visible: Boolean,
    onDismiss: () -> Unit,
    canRescan: Boolean,
    sortKey: SortKey,
    sortAscending: Boolean,
    showBadges: Boolean,
    showArt: Boolean,
    onAddFolder: () -> Unit,
    onScanDevice: () -> Unit,
    onRescan: () -> Unit,
    onRemoveFolder: () -> Unit,
    onOpenSort: () -> Unit,
    onToggleBadges: () -> Unit,
    onToggleArt: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylists: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(140)) + scaleIn(
            animationSpec = tween(180),
            initialScale = 0.88f,
            transformOrigin = TransformOrigin(1f, 0f),
        ),
        exit = fadeOut(tween(110)) + scaleOut(
            animationSpec = tween(120),
            targetScale = 0.92f,
            transformOrigin = TransformOrigin(1f, 0f),
        ),
    ) {
        // Full-screen, invisible: a tap anywhere outside the panel closes the menu.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 70.dp, end = 12.dp, start = 28.dp, bottom = 28.dp),
            ) {
                Column(
                    modifier = Modifier
                        .width(240.dp)
                        .neoFloating(cornerRadius = 20.dp, elevation = 14.dp)
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp)
                        // Swallow taps on the panel itself so they don't reach the dismiss layer.
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    MenuItem(NeoIcons.Playlists, "Playlists", onClick = { onDismiss(); onOpenPlaylists() })
                    NeoDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    MenuItem(NeoIcons.FolderAdd, "Add music folder", onClick = { onDismiss(); onAddFolder() })
                    MenuItem(NeoIcons.Phone, "Scan device library", onClick = { onDismiss(); onScanDevice() })
                    MenuItem(
                        icon = NeoIcons.Refresh,
                        label = "Rescan this folder",
                        enabled = canRescan,
                        onClick = { onDismiss(); onRescan() },
                    )
                    MenuItem(
                        icon = NeoIcons.Delete,
                        label = "Remove this folder",
                        enabled = canRescan,
                        onClick = { onDismiss(); onRemoveFolder() },
                    )
                    NeoDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    MenuItem(
                        icon = if (sortAscending) NeoIcons.Ascending else NeoIcons.Descending,
                        label = "Sort songs",
                        caption = "${sortKey.label} · ${if (sortAscending) "ascending" else "descending"}",
                        onClick = { onDismiss(); onOpenSort() },
                    )

                    NeoDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    ToggleItem("Quality badges", showBadges, onToggleBadges)
                    ToggleItem("Album art", showArt, onToggleArt)
                    NeoDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    MenuItem(NeoIcons.Settings, "Settings", onClick = { onDismiss(); onOpenSettings() })
                }
            }
        }
    }
}

@Composable
private fun MenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    /** A second, smaller line: what is chosen at the moment. */
    caption: String? = null,
) {
    val neo = LocalNeoColors.current
    val haptic = rememberHaptic()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .background(
                color = if (pressed && enabled) neo.accent.copy(alpha = 0.12f) else Color.Transparent,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) {
                haptic()
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NeoIconBadge(
            icon = icon,
            diameter = 32.dp,
            tint = if (enabled) neo.accent else neo.textTertiary,
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                color = if (enabled) neo.textPrimary else neo.textTertiary,
                style = NeoType.body,
                maxLines = 1,
            )
            if (caption != null) {
                Text(
                    text = caption,
                    color = neo.textSecondary,
                    style = NeoType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToggleItem(label: String, checked: Boolean, onToggle: () -> Unit) {
    val neo = LocalNeoColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = neo.textPrimary,
            style = NeoType.body,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        NeoSwitch(checked = checked, onCheckedChange = { onToggle() })
    }
}
