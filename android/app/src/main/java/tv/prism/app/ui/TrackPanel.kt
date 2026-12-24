package tv.prism.app.ui

import android.view.KeyEvent as AndroidKey
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.prism.app.data.RemoteSubtitle
import tv.prism.app.data.SubtitleSearch
import tv.prism.app.player.PlayerManager
import tv.prism.app.player.SubtitleAppearance
import tv.prism.app.player.SubtitleSpeed
import tv.prism.app.player.SubtitleStyle
import tv.prism.app.player.TrackOption

/**
 * Side panel over the video: subtitles (Off + every text track) and, when there's a choice, audio
 * language. OK picks and closes; Back closes. Focus starts on the current choice.
 */
@Composable
fun TrackPanel(
    player: PlayerManager,
    showPlaybackSpeed: Boolean = false,
    onDownloadSubtitles: (() -> Unit)? = null,
    onOpenSync: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    val text by player.textTracks.collectAsState()
    val audio by player.audioTracks.collectAsState()
    val externalSubs by player.externalSubtitles.collectAsState()
    val activeExternalId by player.activeExternalSubId.collectAsState()
    val appearance by player.subtitleAppearance.collectAsState()
    val aspectMode by player.aspectMode.collectAsState()
    val playbackSpeed by player.playbackSpeed.collectAsState()
    val offsetMs by player.subtitleOffsetMs.collectAsState()
    val canSync = activeExternalId != null
    val start = remember { FocusRequester() }
    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { start.requestFocus() }
    }
    val subsOff = text.none { it.selected } && activeExternalId == null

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
            if (text.isEmpty() && externalSubs.isEmpty() && onDownloadSubtitles == null) {
                item { Text("This stream has no subtitles", color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
            }
            items(externalSubs, key = { it.id }) { ext ->
                val isSelected = ext.id == activeExternalId
                ListItem(
                    selected = isSelected,
                    onClick = { player.selectExternalSubtitle(ext.id); onClose() },
                    onLongClick = { player.removeExternalSubtitle(ext.id) },
                    headlineContent = { Text(ext.label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("Downloaded · Hold OK to delete", fontSize = 12.sp, color = Palette.Muted) },
                    trailingContent = if (isSelected) ({ Text("✓", fontSize = 16.sp) }) else null,
                    colors = ListItemDefaults.colors(selectedContainerColor = Palette.PanelHi, selectedContentColor = Palette.Text, contentColor = Palette.Text),
                    modifier = if (isSelected) Modifier.focusRequester(start) else Modifier,
                )
            }
            items(text) { t ->
                val isSelected = t.selected && activeExternalId == null
                Choice(t.label, selected = isSelected, modifier = if (isSelected) Modifier.focusRequester(start) else Modifier) {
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
            item {
                ListItem(
                    selected = false,
                    onClick = { player.cycleSubtitlePosition() },
                    headlineContent = { Text("Position", fontSize = 16.sp) },
                    trailingContent = { Text(appearance.position.label, fontSize = 14.sp, color = Palette.Accent) },
                    colors = ListItemDefaults.colors(contentColor = Palette.Text),
                )
            }
            if (canSync && onOpenSync != null) {
                item {
                    val label = formatOffset(offsetMs)
                    ListItem(
                        selected = offsetMs != 0L,
                        onClick = onOpenSync,
                        headlineContent = { Text("Sync subtitles…", fontSize = 16.sp, color = Palette.Accent) },
                        supportingContent = { Text("See dialogue lines & snap to audio", fontSize = 12.sp, color = Palette.Muted) },
                        trailingContent = { Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Accent) },
                        colors = ListItemDefaults.colors(
                            selectedContainerColor = Palette.PanelHi,
                            selectedContentColor = Palette.Text,
                            contentColor = Palette.Text,
                        ),
                    )
                }
            }
            item { Spacer(Modifier.height(14.dp)); PanelHeader("Video") }
            item {
                ListItem(
                    selected = false,
                    onClick = { player.cycleAspectMode() },
                    headlineContent = { Text("Aspect ratio", fontSize = 16.sp) },
                    supportingContent = { Text(aspectMode.label, fontSize = 12.sp, color = Palette.Muted) },
                    trailingContent = { Text("›", fontSize = 18.sp, color = Palette.Muted) },
                    colors = ListItemDefaults.colors(contentColor = Palette.Text),
                )
            }
            if (showPlaybackSpeed) {
                item {
                    val speedLabel = if (kotlin.math.abs(playbackSpeed - 1.0f) < 0.05f) "1.0×" else "%.2g×".format(java.util.Locale.US, playbackSpeed)
                    ListItem(
                        selected = kotlin.math.abs(playbackSpeed - 1.0f) >= 0.05f,
                        onClick = { player.cyclePlaybackSpeed() },
                        headlineContent = { Text("Playback speed", fontSize = 16.sp) },
                        trailingContent = { Text(speedLabel, fontSize = 14.sp, color = Palette.Accent) },
                        colors = ListItemDefaults.colors(
                            selectedContainerColor = Palette.PanelHi,
                            selectedContentColor = Palette.Text,
                            contentColor = Palette.Text,
                        ),
                    )
                }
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
fun CcBadge(options: List<TrackOption>, externalActive: Boolean = false) {
    if (!externalActive && options.none { it.selected }) return
    Text(
        "CC", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(Palette.Text, RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/**
 * Pure-Compose subtitle overlay for downloaded .srt files. Renders directly over the video with
 * zero ExoPlayer reloads, enabling instant switching, downloading, deletion, and live ±0.5s sync.
 */
@Composable
fun SrtSubtitleOverlay(player: PlayerManager, appearance: SubtitleAppearance, modifier: Modifier = Modifier) {
    val externalSubs by player.externalSubtitles.collectAsState()
    val activeId by player.activeExternalSubId.collectAsState()
    val offsetMs by player.subtitleOffsetMs.collectAsState()
    val speedMode by player.subtitleSpeed.collectAsState()
    val activeTrack = remember(externalSubs, activeId) { externalSubs.firstOrNull { it.id == activeId } }
    var cueText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeTrack, offsetMs, speedMode) {
        if (activeTrack == null) {
            cueText = null
            return@LaunchedEffect
        }
        while (true) {
            val pos = player.player.currentPosition
            val scale = player.effectiveFpsScale(activeTrack.fps)
            cueText = SubtitleSearch.activeText(activeTrack.cues, pos, offsetMs, scale)
            delay(120)
        }
    }

    val text = cueText ?: return
    val fontSize = (24f * appearance.size.scale).sp
    val lineHeight = (30f * appearance.size.scale).sp
    val textColor = when (appearance.style) {
        SubtitleStyle.Yellow -> Color(0xFFFFE066)
        SubtitleStyle.HighContrast -> Color(0xFFFFEB3B)
        else -> Color.White
    }
    val boxColor = when (appearance.style) {
        SubtitleStyle.Boxed -> Color(0xB3000000)
        SubtitleStyle.HighContrast -> Color(0xEE000000)
        else -> Color.Transparent
    }
    val shadow = when (appearance.style) {
        SubtitleStyle.Shadow, SubtitleStyle.Yellow -> Shadow(Color.Black, Offset(2f, 2f), 4f)
        else -> null
    }

    Box(
        modifier = modifier.fillMaxSize().padding(start = 64.dp, end = 64.dp, bottom = appearance.position.bottomPaddingDp.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(boxColor)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (appearance.style == SubtitleStyle.Outline) {
                Text(
                    text = text,
                    color = Color.Black,
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        drawStyle = Stroke(width = 6f),
                    ),
                )
            }
            Text(
                text = text,
                color = textColor,
                style = TextStyle(
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    shadow = shadow,
                ),
            )
        }
    }
}

/** Side panel for searching and downloading online subtitles (.srt) for a movie or episode. */
@Composable
fun SubtitleDownloadPanel(
    state: SubtitleDownloadState,
    onSelect: (RemoteSubtitle) -> Unit,
    onRetry: () -> Unit,
    onCustomSearch: (String) -> Unit,
    onClose: () -> Unit,
) {
    val firstItem = remember { FocusRequester() }
    var editingQuery by remember { mutableStateOf(false) }
    var customQuery by remember(state.queryTitle) { mutableStateOf(state.queryTitle) }
    BackHandler { if (editingQuery) editingQuery = false else onClose() }
    LaunchedEffect(state.searching, state.results.size, state.error, editingQuery) {
        if (!state.searching && !editingQuery) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { firstItem.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.CenterEnd) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.width(500.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.94f)).padding(horizontal = 20.dp, vertical = 28.dp),
        ) {
            item {
                Column(Modifier.padding(start = 12.dp, end = 8.dp, bottom = 10.dp)) {
                    Text("DOWNLOAD SUBTITLES", color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    val titleText = state.rawTitle.ifBlank { state.queryTitle }
                    if (titleText.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(titleText, color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.videoInfoLine.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(state.videoInfoLine, color = Palette.Accent, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (editingQuery) {
                item(key = "__edit_query") {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        TvTextField(
                            label = "Search movie or show title",
                            value = customQuery,
                            onValueChange = { customQuery = it },
                            placeholder = "Enter title (e.g. Inception)",
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                            autoEdit = true,
                            onDone = {
                                if (customQuery.isNotBlank()) {
                                    editingQuery = false
                                    onCustomSearch(customQuery.trim())
                                }
                            },
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = {
                                if (customQuery.isNotBlank()) {
                                    editingQuery = false
                                    onCustomSearch(customQuery.trim())
                                }
                            }) { Text("Search") }
                            OutlinedButton(onClick = { customQuery = "" }) { Text("Clear") }
                            OutlinedButton(onClick = { editingQuery = false }) { Text("Cancel") }
                        }
                    }
                }
            } else {
                item {
                    ListItem(
                        selected = false,
                        onClick = { editingQuery = true },
                        headlineContent = { Text("✎  Edit search title…", fontSize = 15.sp, color = Palette.Accent) },
                        supportingContent = { Text("Searching: \"${state.queryTitle}\"", fontSize = 12.sp, color = Palette.Muted) },
                        colors = ListItemDefaults.colors(contentColor = Palette.Text),
                        modifier = if (state.results.isEmpty() && !state.searching) Modifier.focusRequester(firstItem) else Modifier,
                    )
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
                        val downloaded = sub.id in state.downloadedIds
                        val fpsMatch = SubtitleSearch.fpsMatches(sub.fps, state.videoFps)
                        val fpsLabel = if (sub.fps > 0f) {
                            "%.2f fps".format(java.util.Locale.US, sub.fps).removeSuffix(".00 fps").let { if (it.endsWith("fps")) it else "$it fps" }
                        } else ""
                        ListItem(
                            selected = busy || downloaded,
                            enabled = state.downloadingId == null,
                            onClick = { onSelect(sub) },
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(sub.language, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                    if (fpsLabel.isNotEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            fpsLabel,
                                            fontSize = 12.sp,
                                            color = if (fpsMatch) Palette.Accent else Palette.Muted,
                                            fontWeight = if (fpsMatch) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                    if (fpsMatch) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "MATCH",
                                            color = Color.Black,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(Palette.Accent).padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Text(
                                    when {
                                        busy -> "Downloading…"
                                        downloaded -> "Downloaded · ${sub.release}"
                                        else -> sub.release
                                    },
                                    fontSize = 12.sp,
                                    color = if (busy) Palette.Accent else Palette.Muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = if (downloaded && !busy) ({ Text("✓", fontSize = 16.sp, color = Palette.Accent) }) else null,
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

private fun formatOffset(offsetMs: Long): String = when {
    offsetMs == 0L -> "0.0s"
    offsetMs > 0L -> "+%.1fs".format(offsetMs / 1000f)
    else -> "%.1fs".format(offsetMs / 1000f)
}

/**
 * Unobstructed top-bar sync mode: shows the previous, current, and next subtitle lines relative to
 * the live video timestamp so the viewer can snap directly to a spoken line (▲/▼) or fine-tune (◀/▶).
 */
@Composable
fun SubtitleSyncOverlay(player: PlayerManager, onClose: () -> Unit) {
    val externalSubs by player.externalSubtitles.collectAsState()
    val activeId by player.activeExternalSubId.collectAsState()
    val offsetMs by player.subtitleOffsetMs.collectAsState()
    val speedMode by player.subtitleSpeed.collectAsState()
    val activeTrack = remember(externalSubs, activeId) { externalSubs.firstOrNull { it.id == activeId } }
    val focus = remember { FocusRequester() }
    var posMs by remember { mutableLongStateOf(player.player.currentPosition) }
    var paused by remember { mutableStateOf(!player.player.playWhenReady) }

    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(activeTrack) {
        if (activeTrack == null) { onClose(); return@LaunchedEffect }
        while (true) {
            posMs = player.player.currentPosition
            paused = !player.player.playWhenReady
            delay(120)
        }
    }

    val track = activeTrack ?: return
    val videoFps = player.player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
    val fpsScale = remember(track.fps, videoFps, speedMode) { player.effectiveFpsScale(track.fps) }
    val nearby = remember(track, posMs, offsetMs, fpsScale) { SubtitleSearch.nearbyCues(track.cues, posMs, offsetMs, fpsScale) }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val ne = e.nativeKeyEvent
                val step = if (ne.repeatCount > 4) 2_000L else 500L
                val now = player.player.currentPosition
                when (ne.keyCode) {
                    AndroidKey.KEYCODE_DPAD_LEFT, AndroidKey.KEYCODE_MEDIA_REWIND -> player.shiftSubtitleSync(-step)
                    AndroidKey.KEYCODE_DPAD_RIGHT, AndroidKey.KEYCODE_MEDIA_FAST_FORWARD -> player.shiftSubtitleSync(+step)
                    AndroidKey.KEYCODE_DPAD_UP -> nearby.prev?.let { player.setSubtitleSync(now - (it.startMs * fpsScale).toLong()) }
                    AndroidKey.KEYCODE_DPAD_DOWN -> nearby.next?.let { player.setSubtitleSync(now - (it.startMs * fpsScale).toLong()) }
                    AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
                    AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKey.KEYCODE_SPACE -> if (ne.repeatCount == 0) player.togglePause()
                    AndroidKey.KEYCODE_CHANNEL_UP, AndroidKey.KEYCODE_CHANNEL_DOWN,
                    AndroidKey.KEYCODE_MENU, AndroidKey.KEYCODE_1, AndroidKey.KEYCODE_NUMPAD_1 -> if (ne.repeatCount == 0) player.cycleSubtitleSpeed()
                    AndroidKey.KEYCODE_0, AndroidKey.KEYCODE_NUMPAD_0 -> player.resetSubtitleSync()
                    else -> return@onKeyEvent false
                }
                true
            }
            .padding(top = 28.dp, start = 64.dp, end = 64.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.78f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SYNC SUBTITLES", color = Palette.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.width(14.dp))
                Text(formatOffset(offsetMs), color = Palette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                val speedTag = when {
                    speedMode != SubtitleSpeed.Auto -> "Speed: ${speedMode.label}"
                    fpsScale != 1.0 -> "Auto FPS %.2f→%.2f".format(java.util.Locale.US, track.fps, videoFps)
                    else -> "Speed: Auto"
                }
                Text(
                    speedTag,
                    color = if (speedMode != SubtitleSpeed.Auto || fpsScale != 1.0) Palette.Accent else Palette.Muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (paused) {
                    Spacer(Modifier.width(12.dp))
                    Text("PAUSED", color = Palette.Fav, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                Text(track.label, color = Palette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            SyncCueRow(
                arrow = "▲",
                delta = nearby.prev?.let { formatOffset(((it.startMs * fpsScale).toLong() + offsetMs) - posMs) } ?: "—",
                text = nearby.prev?.text?.replace('\n', ' ') ?: "(start of subtitles)",
                highlight = false,
            )
            SyncCueRow(
                arrow = "●",
                delta = "NOW",
                text = nearby.current?.text?.replace('\n', ' ') ?: "(silence)",
                highlight = true,
            )
            SyncCueRow(
                arrow = "▼",
                delta = nearby.next?.let { formatOffset(((it.startMs * fpsScale).toLong() + offsetMs) - posMs) } ?: "—",
                text = nearby.next?.text?.replace('\n', ' ') ?: "(end of subtitles)",
                highlight = false,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "▲▼ Snap to line    ◀▶ ±0.5s    CH+/Menu Speed (24↔25fps)    OK Pause    0 Reset    Back Done",
                color = Palette.Muted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SyncCueRow(arrow: String, delta: String, text: String, highlight: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) Palette.PanelHi else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(arrow, color = if (highlight) Palette.Accent else Palette.Muted, fontSize = 12.sp, modifier = Modifier.width(22.dp))
        Text(
            delta,
            color = if (highlight) Palette.Accent else Palette.Muted,
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text,
            color = if (highlight) Palette.Text else Palette.Muted,
            fontSize = if (highlight) 15.sp else 13.sp,
            fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Language picker side panel for batch-downloading subtitles for an entire season. */
@Composable
fun SeasonSubtitleLanguagePanel(
    seasonLabel: String,
    episodeCount: Int,
    onSelect: (langCode: String, langName: String) -> Unit,
    onClose: () -> Unit,
) {
    val firstItem = remember { FocusRequester() }
    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { firstItem.requestFocus() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.CenterEnd) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.width(400.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.94f)).padding(horizontal = 20.dp, vertical = 28.dp),
        ) {
            item {
                Column(Modifier.padding(start = 12.dp, bottom = 10.dp)) {
                    Text("SEASON SUBTITLES", color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("$seasonLabel · $episodeCount episodes", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("Choose language to download for all episodes", color = Palette.Muted, fontSize = 13.sp)
                }
            }
            itemsIndexed(SubtitleSearch.SEASON_LANGUAGES) { i, (code, name) ->
                ListItem(
                    selected = false,
                    onClick = { onSelect(code, name) },
                    headlineContent = { Text(name, fontSize = 16.sp) },
                    colors = ListItemDefaults.colors(contentColor = Palette.Text),
                    modifier = if (i == 0) Modifier.focusRequester(firstItem) else Modifier,
                )
            }
        }
    }
}
