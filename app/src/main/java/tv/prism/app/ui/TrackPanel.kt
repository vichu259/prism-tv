package tv.prism.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Text
import tv.prism.app.data.RemoteSubtitle
import tv.prism.app.player.PlayerManager
import tv.prism.app.player.TrackOption

/**
 * Side panel over the video: subtitles (Off + every text track) and, when there's a choice, audio
 * language. OK picks and closes; Back closes. Focus starts on the current choice.
 */
@Composable
fun TrackPanel(
    player: PlayerManager,
    onDownloadSubtitles: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    val text by player.textTracks.collectAsState()
    val audio by player.audioTracks.collectAsState()
    val appearance by player.subtitleAppearance.collectAsState()
    val start = remember { FocusRequester() }
    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { start.requestFocus() }
    }
    val subsOff = text.none { it.selected }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.width(380.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.92f)).padding(horizontal = 20.dp, vertical = 28.dp),
        ) {
            item { PanelHeader("Subtitles") }
            item {
                Choice("Off", selected = subsOff, modifier = if (subsOff) Modifier.focusRequester(start) else Modifier) {
                    player.selectSubtitles(null); onClose()
                }
            }
            if (text.isEmpty() && onDownloadSubtitles == null) {
                item { Text("This stream has no subtitles", color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
            }
            items(text) { t ->
                Choice(t.label, selected = t.selected, modifier = if (t.selected) Modifier.focusRequester(start) else Modifier) {
                    player.selectSubtitles(t); onClose()
                }
            }
            if (onDownloadSubtitles != null) {
                item {
                    ListItem(
                        selected = false,
                        onClick = onDownloadSubtitles,
                        headlineContent = { Text("↓  Download subtitles…", fontSize = 16.sp, color = Palette.Accent) },
                        supportingContent = { Text("Search OpenSubtitles", fontSize = 12.sp, color = Palette.Muted) },
                        colors = ListItemDefaults.colors(contentColor = Palette.Text),
                    )
                }
            }
            item { Spacer(Modifier.height(14.dp)); PanelHeader("Subtitle appearance") }
            item {
                ListItem(
                    selected = false,
                    onClick = { player.cycleSubtitleSize() },
                    headlineContent = { Text("Size", fontSize = 16.sp) },
                    trailingContent = { Text(appearance.size.label, fontSize = 14.sp, color = Palette.Accent) },
                    colors = ListItemDefaults.colors(contentColor = Palette.Text),
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { player.cycleSubtitleStyle() },
                    headlineContent = { Text("Style", fontSize = 16.sp) },
                    supportingContent = { Text(appearance.style.label, fontSize = 12.sp, color = Palette.Muted) },
                    trailingContent = { Text("›", fontSize = 18.sp, color = Palette.Muted) },
                    colors = ListItemDefaults.colors(contentColor = Palette.Text),
                )
            }
            if (audio.size > 1) {
                item { Spacer(Modifier.height(16.dp)); PanelHeader("Audio") }
                items(audio) { a ->
                    Choice(a.label, selected = a.selected) { player.selectAudio(a); onClose() }
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(title: String) {
    Text(title, color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp, top = 4.dp))
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(
        selected = selected,
        onClick = onClick,
        headlineContent = { Text(label, fontSize = 16.sp) },
        trailingContent = if (selected) ({ Text("✓", fontSize = 16.sp) }) else null,
        colors = ListItemDefaults.colors(selectedContainerColor = Palette.PanelHi, selectedContentColor = Palette.Text, contentColor = Palette.Text),
        modifier = modifier,
    )
}

/** Small "CC" tag for info bars when subtitles are showing. */
@Composable
fun CcBadge(options: List<TrackOption>) {
    if (options.none { it.selected }) return
    Text(
        "CC", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(Palette.Text, androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** Side panel for searching and downloading online subtitles (.srt) for a movie or episode. */
@Composable
fun SubtitleDownloadPanel(
    state: SubtitleDownloadState,
    onSelect: (RemoteSubtitle) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val firstItem = remember { FocusRequester() }
    BackHandler { onClose() }
    LaunchedEffect(state.searching, state.results.size, state.error) {
        if (!state.searching) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { firstItem.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.CenterEnd) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.width(440.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.94f)).padding(horizontal = 20.dp, vertical = 28.dp),
        ) {
            item {
                Column(Modifier.padding(start = 12.dp, bottom = 10.dp)) {
                    Text("DOWNLOAD SUBTITLES", color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    if (state.queryTitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(state.queryTitle, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            when {
                state.searching -> item {
                    Text("Searching OpenSubtitles…", color = Palette.Muted, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
                }
                state.error != null && state.results.isEmpty() -> {
                    item {
                        Text(state.error, color = Palette.Error, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                    item {
                        ListItem(
                            selected = false,
                            onClick = onRetry,
                            headlineContent = { Text("Try again", fontSize = 16.sp) },
                            colors = ListItemDefaults.colors(contentColor = Palette.Text),
                            modifier = Modifier.focusRequester(firstItem),
                        )
                    }
                }
                else -> {
                    if (state.error != null) {
                        item {
                            Text(state.error, color = Palette.Error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                    itemsIndexed(state.results, key = { i, s -> "${s.id}#$i" }) { i, sub ->
                        val busy = state.downloadingId == sub.id
                        ListItem(
                            selected = busy,
                            enabled = state.downloadingId == null,
                            onClick = { onSelect(sub) },
                            headlineContent = { Text(sub.language, fontSize = 16.sp, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                Text(
                                    if (busy) "Downloading…" else sub.release,
                                    fontSize = 12.sp,
                                    color = if (busy) Palette.Accent else Palette.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = ListItemDefaults.colors(
                                selectedContainerColor = Palette.PanelHi,
                                selectedContentColor = Palette.Text,
                                contentColor = Palette.Text,
                            ),
                            modifier = if (i == 0) Modifier.focusRequester(firstItem) else Modifier,
                        )
                    }
                }
            }
        }
    }
}
