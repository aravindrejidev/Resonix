package com.resonix.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.resonix.player.update.ReleaseInfo
import com.resonix.player.update.UpdateState
import com.resonix.player.ui.neo.NeoPillButton
import com.resonix.player.ui.theme.LocalNeoColors
import com.resonix.player.ui.theme.NeoType
import java.util.Locale

/**
 * The window that offers an update, and follows it through: what is new, the download with its progress, "ready to
 * install", and what to do when something went wrong. Every step has a way out; nothing installs without a tap.
 */
@Composable
fun UpdateDialog(
    visible: Boolean,
    state: UpdateState,
    currentVersion: String,
    waitingForPermission: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenPage: (String) -> Unit,
    onSkip: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val neo = LocalNeoColors.current
    // What the window is about: only these states have something to say.
    val shown = visible && (state is UpdateState.Available || state is UpdateState.Downloading ||
        state is UpdateState.Ready || (state is UpdateState.Failed && state.release != null))

    NeoDialog(visible = shown, onDismiss = onClose, modifier = modifier) {
        when (state) {
            is UpdateState.Available -> {
                UpdateHeader("Update available", "Resonix $currentVersion  →  ${state.release.versionName}", state.release)
                UpdateNotes(state.release)
                Spacer(Modifier.height(16.dp))
                if (state.asset != null) {
                    Text(
                        text = "${state.asset.name}  ·  ${formatSize(state.asset.size)}",
                        color = neo.textTertiary,
                        style = NeoType.caption,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NeoPillButton(text = "Later", onClick = onClose, modifier = Modifier.weight(1f))
                        NeoPillButton(text = "Update", onClick = onDownload, modifier = Modifier.weight(1f), accent = true)
                    }
                    Spacer(Modifier.height(10.dp))
                    NeoPillButton(text = "Skip this version", onClick = onSkip, modifier = Modifier.fillMaxWidth())
                } else {
                    Text(
                        text = "This release has no app file for this phone's processor. You can still get it from its page.",
                        color = neo.textSecondary,
                        style = NeoType.bodyRegular,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NeoPillButton(text = "Close", onClick = onClose, modifier = Modifier.weight(1f))
                        NeoPillButton(
                            text = "Open page",
                            onClick = { onOpenPage(state.release.pageUrl) },
                            modifier = Modifier.weight(1f),
                            accent = true,
                        )
                    }
                }
            }

            is UpdateState.Downloading -> {
                Text(text = "Downloading ${state.release.versionName}", color = neo.textPrimary, style = NeoType.title)
                Spacer(Modifier.height(16.dp))
                val fraction = if (state.total > 0) (state.bytes.toFloat() / state.total.toFloat()).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = neo.accent,
                    trackColor = neo.well,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (state.total > 0) {
                        "${formatSize(state.bytes)} of ${formatSize(state.total)}  ·  ${(fraction * 100).toInt()}%"
                    } else {
                        formatSize(state.bytes)
                    },
                    color = neo.textSecondary,
                    style = NeoType.caption,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NeoPillButton(text = "Cancel", onClick = onCancelDownload, modifier = Modifier.weight(1f))
                    NeoPillButton(text = "Hide", onClick = onClose, modifier = Modifier.weight(1f))
                }
            }

            is UpdateState.Ready -> {
                Text(text = "Ready to install", color = neo.textPrimary, style = NeoType.title)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (waitingForPermission) {
                        "Android needs your permission first: switch on \"Allow from this source\" for Resonix, come back, and tap Install again."
                    } else {
                        "Resonix ${state.release.versionName} is downloaded and checked. Android will ask you to confirm, then the app restarts."
                    },
                    color = neo.textSecondary,
                    style = NeoType.bodyRegular,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NeoPillButton(text = "Later", onClick = onClose, modifier = Modifier.weight(1f))
                    NeoPillButton(text = "Install", onClick = onInstall, modifier = Modifier.weight(1f), accent = true)
                }
            }

            is UpdateState.Failed -> {
                Text(text = "The update did not work", color = neo.textPrimary, style = NeoType.title)
                Spacer(Modifier.height(10.dp))
                Text(text = state.message, color = neo.textSecondary, style = NeoType.bodyRegular)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NeoPillButton(text = "Close", onClick = onClose, modifier = Modifier.weight(1f))
                    if (state.asset != null) {
                        NeoPillButton(text = "Try again", onClick = onDownload, modifier = Modifier.weight(1f), accent = true)
                    } else {
                        NeoPillButton(
                            text = "Open page",
                            onClick = { onOpenPage(state.release?.pageUrl.orEmpty()) },
                            modifier = Modifier.weight(1f),
                            accent = true,
                        )
                    }
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun UpdateHeader(title: String, versions: String, release: ReleaseInfo) {
    val neo = LocalNeoColors.current
    Text(text = title, color = neo.textPrimary, style = NeoType.title)
    Spacer(Modifier.height(4.dp))
    Text(text = versions, color = neo.accent, style = NeoType.body)
    if (release.title.isNotBlank() && !release.title.contains(release.versionName)) {
        Spacer(Modifier.height(2.dp))
        Text(text = release.title, color = neo.textSecondary, style = NeoType.caption)
    }
}

@Composable
private fun UpdateNotes(release: ReleaseInfo) {
    val neo = LocalNeoColors.current
    if (release.notes.isBlank()) return
    Spacer(Modifier.height(14.dp))
    Text(text = "What's new", color = neo.textTertiary, style = NeoType.tiny)
    Spacer(Modifier.height(6.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 200.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(text = plainNotes(release.notes), color = neo.textSecondary, style = NeoType.bodyRegular)
    }
}

/** GitHub release notes are markdown; the window shows them as plain lines (no `#`, no `**`, bullets as dots). */
internal fun plainNotes(markdown: String): String =
    markdown.lines().joinToString("\n") { raw ->
        var line = raw.trimEnd()
        line = line.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "")
        line = line.replace(Regex("^\\s*[-*+]\\s+"), "•  ")
        line = line.replace("**", "").replace("__", "").replace("`", "")
        line = line.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        line
    }.replace(Regex("\n{3,}"), "\n\n").trim()

internal fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
