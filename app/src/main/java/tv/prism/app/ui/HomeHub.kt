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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    val favoriteTitles = state.vodFavorites
    val favorites = state.lineup.channels.filter { it.id in state.favorites }

    var focusedEntry by remember(continueRow.firstOrNull()?.key, favoriteTitles.firstOrNull()?.key) {
        mutableStateOf(continueRow.firstOrNull() ?: favoriteTitles.firstOrNull())
    }
    var focusedChannel by remember(favorites.firstOrNull()?.id) {
        mutableStateOf(if (continueRow.isEmpty() && favoriteTitles.isEmpty()) favorites.firstOrNull() else null)
    }
    val onEntry: (HistoryEntry) -> Unit = { focusedEntry = it; focusedChannel = null }
    val onChannel: (Channel) -> Unit = { focusedChannel = it; focusedEntry = null }

    val rows = buildList<@Composable () -> Unit> {
        if (continueRow.isNotEmpty()) add { NetflixPosterRow("Continue Watching", continueRow, vm, onEntry) }
        if (favoriteTitles.isNotEmpty()) add { NetflixPosterRow("My List", favoriteTitles, vm, onEntry, onClick = vm::openFromHistory) }
        if (favorites.isNotEmpty()) add { NetflixChannelRow("Favorite Channels", favorites, state, vm, onChannel) }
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
    val heroArt = focusedEntry?.vod?.poster ?: heroChannel?.logo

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
            NetflixHeroDetails(state, focusedEntry, heroChannel)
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
    }
}

private val LocalFirstFocus = androidx.compose.runtime.compositionLocalOf<FocusRequester?> { null }

@Composable
private fun NetflixHeroDetails(state: UiState, entry: HistoryEntry?, ch: Channel?) {
    val item = entry?.vod
    Column(
        Modifier
            .fillMaxWidth(0.56f)
            .height(218.dp)
            .padding(start = 48.dp, end = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        when {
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
                Text("OK  Play    ·    Hold OK  More info", color = Palette.Muted, fontSize = 12.sp)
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
) {
    val first = LocalFirstFocus.current
    Column {
        SectionTitle(title, Modifier.padding(start = 48.dp, bottom = 2.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 8.dp),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                NetflixPosterCard(e, vm, onFocus, onClick, if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
            }
        }
    }
}

/** Authentic Netflix TV poster card: sharp 4dp corners, zero text underneath (hero shows details), red bottom progress bar, crisp white focus ring. */
@Composable
private fun NetflixPosterCard(
    e: HistoryEntry,
    vm: AppViewModel,
    onFocus: (HistoryEntry) -> Unit,
    onClick: (HistoryEntry) -> Unit,
    modifier: Modifier,
) {
    val item = e.vod ?: return
    Surface(
        onClick = { onClick(e) },
        onLongClick = { vm.openFromHistory(e) },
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
