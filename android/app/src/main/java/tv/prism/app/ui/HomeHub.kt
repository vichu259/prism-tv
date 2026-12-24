package tv.prism.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tv.prism.app.data.Channel
import tv.prism.app.data.HistoryEntry
import tv.prism.app.data.RecommendationRow
import tv.prism.app.data.RecommendedTitle

/**
 * Netflix TV–inspired Home on pure pitch black (#000000):
 * full-bleed cinematic hero banner with crimson Prism mark eyebrow + crisp 2:3 vertical poster
 * rails with Netflix Red (#E50914) progress bars and razor-sharp white focus borders.
 */
@Composable
fun HomeHub(vm: AppViewModel, state: UiState) {
    val firstFocus = remember { FocusRequester() }
    val history = state.history.filter { it.vod != null || vm.channelFor(it) != null }
    val continueRow = history.filter { it.inProgress }
    val seenRow = history.filter { it.vod != null && !it.inProgress }
    val favoriteTitles = state.vodFavorites
    val favorites = state.lineup.channels.filter { it.id in state.favorites }
    val recRows = if (state.hasVod) state.recommendations else emptyList()

    var actionEntry by remember { mutableStateOf<HistoryEntry?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    var focusedEntry by remember(continueRow.firstOrNull()?.key, seenRow.firstOrNull()?.key, favoriteTitles.firstOrNull()?.key) {
        mutableStateOf(continueRow.firstOrNull() ?: seenRow.firstOrNull() ?: favoriteTitles.firstOrNull())
    }
    var focusedChannel by remember(favorites.firstOrNull()?.id) {
        mutableStateOf(if (continueRow.isEmpty() && seenRow.isEmpty() && favoriteTitles.isEmpty()) favorites.firstOrNull() else null)
    }
    var focusedRec by remember(recRows.firstOrNull()?.items?.firstOrNull()?.id) {
        mutableStateOf(
            if (continueRow.isEmpty() && seenRow.isEmpty() && favoriteTitles.isEmpty() && favorites.isEmpty()) {
                recRows.firstOrNull()?.items?.firstOrNull()
            } else null,
        )
    }
    val onEntry: (HistoryEntry) -> Unit = { focusedEntry = it; focusedChannel = null; focusedRec = null }
    val onChannel: (Channel) -> Unit = { focusedChannel = it; focusedEntry = null; focusedRec = null }
    val onRec: (RecommendedTitle) -> Unit = { focusedRec = it; focusedEntry = null; focusedChannel = null }
    val canClearHistory = history.isNotEmpty()

    val rows = buildList<@Composable () -> Unit> {
        if (continueRow.isNotEmpty()) add {
            NetflixPosterRow(
                title = "Continue Watching",
                entries = continueRow,
                vm = vm,
                onFocus = onEntry,
                onLongClick = { actionEntry = it },
                headerAction = if (canClearHistory) ("Clear all" to { confirmClearAll = true }) else null,
            )
        }
        if (seenRow.isNotEmpty()) add {
            NetflixPosterRow(
                title = "Recently Watched",
                entries = seenRow,
                vm = vm,
                onFocus = onEntry,
                onLongClick = { actionEntry = it },
                headerAction = if (continueRow.isEmpty() && canClearHistory) ("Clear all" to { confirmClearAll = true }) else null,
            )
        }
        if (favoriteTitles.isNotEmpty()) add { NetflixPosterRow("My List", favoriteTitles, vm, onEntry, onClick = vm::openFromHistory) }
        if (favorites.isNotEmpty()) add { NetflixChannelRow("Favorite Channels", favorites, state, vm, onChannel) }
        recRows.forEach { recRow ->
            if (recRow.items.isNotEmpty()) add { RecommendationPosterRow(recRow, vm, onRec) }
        }
    }

    if (rows.isEmpty()) {
        Welcome(vm, state, firstFocus)
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { firstFocus.requestFocus() } }
        return
    }

    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    val heroChannel = focusedChannel ?: focusedEntry?.let { vm.channelFor(it) }
    val heroArt = focusedRec?.backdropUrl ?: focusedEntry?.vod?.poster ?: heroChannel?.logo

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Full-bleed Netflix-style hero backdrop fading into pure #000000.
        if (heroArt != null) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.74f)) {
                AsyncImage(
                    model = heroArt,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.74f).fillMaxHeight().alpha(0.66f),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0.22f to Color.Black,
                            0.52f to Color.Black.copy(alpha = 0.78f),
                            0.82f to Color.Black.copy(alpha = 0.18f),
                            1.0f to Color.Transparent,
                        ),
                    ),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.62f),
                            0.20f to Color.Transparent,
                            0.62f to Color.Black.copy(alpha = 0.50f),
                            1.0f to Color.Black,
                        ),
                    ),
                )
            }
        }

        Column(Modifier.fillMaxSize().padding(top = 74.dp)) {
            NetflixHeroDetails(state, focusedEntry, heroChannel, focusedRec)
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(rows.size) { i ->
                    androidx.compose.runtime.CompositionLocalProvider(LocalFirstFocus provides if (i == 0) firstFocus else null) {
                        rows[i]()
                    }
                }
            }
        }

        actionEntry?.let { entry ->
            HistoryActionOverlay(
                entry = entry,
                onPlay = { actionEntry = null; vm.playFromHistory(entry) },
                onDetails = { actionEntry = null; vm.openFromHistory(entry) },
                onRemove = { actionEntry = null; vm.removeFromHistory(entry) },
                onDismiss = { actionEntry = null },
            )
        }

        if (confirmClearAll) {
            ConfirmClearHistoryOverlay(
                count = history.size,
                onConfirm = { confirmClearAll = false; vm.clearHistory() },
                onDismiss = { confirmClearAll = false },
            )
        }
    }
}

private val LocalFirstFocus = androidx.compose.runtime.compositionLocalOf<FocusRequester?> { null }

@Composable
private fun NetflixHeroDetails(state: UiState, entry: HistoryEntry?, ch: Channel?, rec: RecommendedTitle? = null) {
    val item = entry?.vod
    Column(
        Modifier
            .fillMaxWidth(0.56f)
            .height(218.dp)
            .padding(start = 48.dp, end = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        when {
            rec != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrismMark(size = 16.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (rec.isSeries) "SERIES" else "FILM",
                        color = Palette.Text.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                    )
                    Spacer(Modifier.width(10.dp))
                    MetaPill(
                        rec.platformBadge,
                        bg = Color(rec.accentHex).copy(alpha = 0.28f),
                        fg = Palette.Text,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    rec.title,
                    color = Palette.Text,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    rec.year.ifBlank { null },
                    rec.rating.ifBlank { null }?.let { "★ $it" },
                ).joinToString("   ·   ")
                if (meta.isNotEmpty()) {
                    Text(meta, color = Palette.Text.copy(alpha = 0.75f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                if (rec.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        rec.description,
                        color = Palette.Text.copy(alpha = 0.78f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("OK  Search in Video Club", color = Palette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            item != null -> {
                // Iconic Netflix "N SERIES" / "N FILM" style eyebrow using our crimson PrismMark.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrismMark(size = 16.dp)
                    Spacer(Modifier.width(7.dp))
                    val kindLabel = when {
                        entry.episode != null || item.isSeries -> "SERIES"
                        item.network != null -> item.network!!.uppercase()
                        else -> "FILM"
                    }
                    Text(kindLabel, color = Palette.Text.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    entry.episode?.let {
                        Spacer(Modifier.width(10.dp))
                        MetaPill(episodeLabel(entry), bg = Palette.Accent.copy(alpha = 0.28f), fg = Palette.Text)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    item.displayName,
                    color = Palette.Text,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    item.year.ifBlank { null },
                    item.rating.ifBlank { null }?.let { "★ $it" },
                    if (entry.durationMs > 0 && !entry.finished) timeLeft(entry) else null,
                ).joinToString("   ·   ")
                if (meta.isNotEmpty()) {
                    Text(meta, color = Palette.Text.copy(alpha = 0.75f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        item.description,
                        color = Palette.Text.copy(alpha = 0.78f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.durationMs > 0 && !entry.finished) {
                    Spacer(Modifier.height(12.dp))
                    ProgressLine(entry.progress, Modifier.width(260.dp), color = Palette.Accent)
                }
                Spacer(Modifier.height(10.dp))
                Text("OK  Play    ·    Hold OK  Options / Remove", color = Palette.Muted, fontSize = 12.sp)
            }
            ch != null -> {
                val now = state.epg[ch.id]?.firstOrNull { it.startMs <= System.currentTimeMillis() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrismMark(size = 16.dp)
                    Spacer(Modifier.width(7.dp))
                    Text("LIVE TV", color = Palette.Text.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.width(10.dp))
                    MetaPill("● LIVE", bg = Palette.Accent.copy(alpha = 0.25f), fg = Palette.AccentWarm)
                    Spacer(Modifier.width(6.dp))
                    MetaPill("CH ${ch.number}")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    ch.name,
                    color = Palette.Text,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (now != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(now.title, color = Palette.Text.copy(alpha = 0.82f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    ProgressLine(now.progress(System.currentTimeMillis()), Modifier.width(260.dp), color = Palette.Accent)
                }
                Spacer(Modifier.height(10.dp))
                Text("OK  Watch live    ·    Hold OK  Favorite", color = Palette.Muted, fontSize = 12.sp)
            }
            else -> {
                Text("Welcome back", color = Palette.Text, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                Text("Pick up right where you left off.", color = Palette.Muted, fontSize = 16.sp)
            }
        }
    }
}

// --- Welcome ---------------------------------------------------------------------------------

@Composable
private fun Welcome(vm: AppViewModel, state: UiState, focus: FocusRequester) {
    Box(Modifier.fillMaxSize().background(Color.Black).padding(start = 48.dp, end = 48.dp, top = 96.dp, bottom = 32.dp), contentAlignment = Alignment.CenterStart) {
        Column(
            Modifier
                .fillMaxWidth(0.58f)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.Panel)
                .border(1.dp, Palette.Hairline, RoundedCornerShape(16.dp))
                .padding(36.dp),
        ) {
            PrismLogo()
            Spacer(Modifier.height(18.dp))
            Text("Welcome to Prism", color = Palette.Text, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Movies, shows, and live channels you watch will appear here so you can jump right back in.",
                color = Palette.Muted,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Button(onClick = { vm.setSection(Section.Live) }, modifier = Modifier.focusRequester(focus)) { Text("Browse Live TV") }
                if (state.hasVod) OutlinedButton(onClick = { vm.setSection(Section.Vod) }) { Text("Open Video Club") }
            }
        }
    }
}

// --- Netflix Vertical 2:3 Poster Rows --------------------------------------------------------

@Composable
private fun NetflixPosterRow(
    title: String,
    entries: List<HistoryEntry>,
    vm: AppViewModel,
    onFocus: (HistoryEntry) -> Unit,
    onClick: (HistoryEntry) -> Unit = vm::playFromHistory,
    onLongClick: (HistoryEntry) -> Unit = vm::openFromHistory,
    headerAction: Pair<String, () -> Unit>? = null,
) {
    val first = LocalFirstFocus.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 2.dp),
        ) {
            SectionTitle(title)
            if (headerAction != null) {
                Spacer(Modifier.width(16.dp))
                ClearHistoryPill(headerAction.first, headerAction.second)
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 8.dp),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                NetflixPosterCard(e, onFocus, onClick, onLongClick, if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
            }
        }
    }
}

@Composable
private fun ClearHistoryPill(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Palette.Hairline), shape = RoundedCornerShape(50)),
            focusedBorder = Border(BorderStroke(2.dp, Palette.Error), shape = RoundedCornerShape(50)),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.Panel,
            focusedContainerColor = Palette.Error,
            contentColor = Palette.Muted,
            focusedContentColor = Color.White,
        ),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun HistoryActionOverlay(
    entry: HistoryEntry,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val playFocus = remember { FocusRequester() }
    val detailsFocus = remember { FocusRequester() }
    val removeFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    // Swallow the trailing OK KeyUp from the Hold-OK gesture that opened this menu so releasing
    // OK doesn't immediately click the focused button.
    var ready by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler { onDismiss() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { playFocus.requestFocus() }
        kotlinx.coroutines.delay(450)
        ready = true
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                val isOk = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                if (!ready && isOk) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) ready = true
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.Panel)
                .border(1.dp, Palette.Hairline, RoundedCornerShape(16.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                entry.vod?.displayName ?: "History item",
                color = Palette.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("Choose an action", color = Palette.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { if (ready) onPlay() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(playFocus)
                    .focusProperties {
                        up = playFocus
                        down = detailsFocus
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    },
            ) { Text(if (entry.inProgress) "▶  Resume" else "▶  Play again") }
            OutlinedButton(
                onClick = { if (ready) onDetails() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(detailsFocus)
                    .focusProperties {
                        up = playFocus
                        down = removeFocus
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    },
            ) { Text("More info & episodes") }
            Button(
                onClick = { if (ready) onRemove() },
                colors = androidx.tv.material3.ButtonDefaults.colors(
                    containerColor = Palette.Error.copy(alpha = 0.25f),
                    focusedContainerColor = Palette.Error,
                    contentColor = Palette.Text,
                    focusedContentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(removeFocus)
                    .focusProperties {
                        up = detailsFocus
                        down = cancelFocus
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    },
            ) { Text("✕  Remove from history") }
            OutlinedButton(
                onClick = { if (ready) onDismiss() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(cancelFocus)
                    .focusProperties {
                        up = removeFocus
                        down = cancelFocus
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    },
            ) { Text("Cancel") }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ConfirmClearHistoryOverlay(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    androidx.activity.compose.BackHandler { onDismiss() }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { cancelFocus.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(400.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.Panel)
                .border(1.dp, Palette.Hairline, RoundedCornerShape(16.dp))
                .padding(26.dp),
        ) {
            Text("Clear all watch history?", color = Palette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "This removes all $count watched item${if (count == 1) "" else "s"} and saved resume positions for this source.",
                color = Palette.Muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(cancelFocus)
                        .focusProperties {
                            left = cancelFocus
                            right = confirmFocus
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
                ) { Text("Cancel") }
                Button(
                    onClick = onConfirm,
                    colors = androidx.tv.material3.ButtonDefaults.colors(
                        containerColor = Palette.Error.copy(alpha = 0.30f),
                        focusedContainerColor = Palette.Error,
                        contentColor = Palette.Text,
                        focusedContentColor = Color.White,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(confirmFocus)
                        .focusProperties {
                            left = cancelFocus
                            right = confirmFocus
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
                ) { Text("Clear all") }
            }
        }
    }
}

/** Authentic Netflix TV poster card: sharp 4dp corners, zero text underneath (hero shows details), cyan bottom progress bar, crisp white focus ring. */
@Composable
private fun NetflixPosterCard(
    e: HistoryEntry,
    onFocus: (HistoryEntry) -> Unit,
    onClick: (HistoryEntry) -> Unit,
    onLongClick: (HistoryEntry) -> Unit,
    modifier: Modifier,
) {
    val item = e.vod ?: return
    Surface(
        onClick = { onClick(e) },
        onLongClick = { onLongClick(e) },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(3.dp, Palette.Text), shape = RoundedCornerShape(4.dp)),
        ),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.Panel, focusedContainerColor = Palette.PanelHi),
        modifier = modifier.width(132.dp).aspectRatio(2f / 3f).onFocusChanged { if (it.isFocused) onFocus(e) },
    ) {
        Box(Modifier.fillMaxSize()) {
            Poster(item, Modifier.fillMaxSize())
            // Subtle bottom-edge red progress bar (no cluttered text over the artwork — hero displays full info).
            if (e.durationMs > 0 && !e.finished) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 7.dp),
                ) {
                    ProgressLine(e.progress, color = Palette.Accent)
                }
            }
        }
    }
}

@Composable
private fun RecommendationPosterRow(
    row: RecommendationRow,
    vm: AppViewModel,
    onFocus: (RecommendedTitle) -> Unit,
) {
    val first = LocalFirstFocus.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 2.dp),
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(row.accentHex)),
            )
            Spacer(Modifier.width(10.dp))
            SectionTitle(row.title)
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 8.dp),
        ) {
            itemsIndexed(row.items, key = { _, it -> it.id }) { i, rec ->
                Surface(
                    onClick = { vm.openRecommendation(rec) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
                    border = ClickableSurfaceDefaults.border(
                        border = Border.None,
                        focusedBorder = Border(BorderStroke(3.dp, Palette.Text), shape = RoundedCornerShape(4.dp)),
                    ),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Palette.Panel, focusedContainerColor = Palette.PanelHi),
                    modifier = (if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
                        .width(132.dp)
                        .aspectRatio(2f / 3f)
                        .onFocusChanged { if (it.isFocused) onFocus(rec) },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!rec.posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rec.posterUrl,
                                contentDescription = rec.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                rec.title,
                                color = Palette.Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetflixChannelRow(title: String, channels: List<Channel>, state: UiState, vm: AppViewModel, onFocus: (Channel) -> Unit) {
    val first = LocalFirstFocus.current
    Column {
        SectionTitle(title, Modifier.padding(start = 48.dp, bottom = 2.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 8.dp),
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.id }) { i, ch ->
                NetflixChannelCard(ch, state, vm, onFocus, if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
            }
        }
    }
}

@Composable
private fun NetflixChannelCard(ch: Channel, state: UiState, vm: AppViewModel, onFocus: (Channel) -> Unit, modifier: Modifier) {
    val now = state.epg[ch.id]?.firstOrNull { it.startMs <= System.currentTimeMillis() }
    Surface(
        onClick = { vm.openPlayer(ch) },
        onLongClick = { vm.toggleFavorite(ch) },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Palette.Hairline), shape = RoundedCornerShape(4.dp)),
            focusedBorder = Border(BorderStroke(3.dp, Palette.Text), shape = RoundedCornerShape(4.dp)),
        ),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.Panel, focusedContainerColor = Palette.PanelHi),
        modifier = modifier.width(210.dp).aspectRatio(16f / 9f).onFocusChanged { if (it.isFocused) onFocus(ch) },
    ) {
        Box(Modifier.fillMaxSize().padding(12.dp)) {
            Logo(ch.logo, ch.name, 50.dp, Modifier.align(Alignment.Center))
            MetaPill("● LIVE", bg = Color.Black.copy(alpha = 0.75f), fg = Palette.Live, modifier = Modifier.align(Alignment.TopStart))
            if (ch.id in state.favorites) {
                Icon(Icons.Default.Star, "Favorite", tint = Palette.Fav, modifier = Modifier.align(Alignment.TopEnd).size(15.dp))
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                Text(ch.name, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now != null) Text(now.title, color = Palette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// --- Labels ----------------------------------------------------------------------------------

private fun episodeLabel(e: HistoryEntry): String {
    val s = e.season?.number?.takeIf { it > 0 }?.let { "S$it · " }.orEmpty()
    return s + "E${e.episode?.number ?: 0}"
}

private fun timeLeft(e: HistoryEntry): String {
    val left = ((e.durationMs - e.positionMs) / 60_000).coerceAtLeast(1)
    return if (left >= 60) "${left / 60}h ${left % 60}m left" else "${left}m left"
}
