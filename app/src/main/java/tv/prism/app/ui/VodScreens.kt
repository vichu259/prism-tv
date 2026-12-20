package tv.prism.app.ui

import android.view.KeyEvent as AndroidKey
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.tv.material3.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
import tv.prism.app.data.AddedDate
import tv.prism.app.data.HistoryEntry
import tv.prism.app.data.VodEpisode
import tv.prism.app.data.VodItem
import tv.prism.app.player.PlayState

// --- Browser ---------------------------------------------------------------------------------

@Composable
fun VodSection(vm: AppViewModel, state: UiState) {
    val v = state.vod
    // Read favorites from UI state (not the view model directly) so hearts/buttons redraw on toggle.
    val favIds = state.vodFavorites.mapTo(HashSet()) { it.key }
    v.selected?.let {
        VodDetail(vm, it, v, favIds)
        return
    }
    val fixed = v.categories.filter { it.id == "*" }.map { it.id to it.title }
    val activeCategoryTitle = remember(v.categoryId, v.groups) {
        resolveCategoryTitle(v.categoryId, fixed, v.groups, "All titles")
    }

    Row(Modifier.fillMaxSize().padding(top = 4.dp, bottom = 14.dp)) {
        CategorySidebar(
            title = "CATEGORIES",
            fixed = fixed,
            groups = v.groups,
            expanded = v.expanded,
            selectedId = v.categoryId,
            allEntry = false,
            selectOnFocus = false,
            onSelect = vm::selectVodCategory,
            onToggle = vm::toggleVodGroup,
            modifier = Modifier.width(236.dp).fillMaxHeight(),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Hairline))
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 36.dp)) {
            ContentToolbar(
                searchQuery = v.query,
                searchPlaceholder = "⌕  Search in $activeCategoryTitle",
                onSearchChange = vm::searchVod,
                viewToggleLabel = if (state.vodListMode) "▦ Grid" else "☰ List",
                onToggleView = vm::toggleVodListMode,
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    v.error != null && v.items.isEmpty() -> CenterMessage(v.error, Modifier.fillMaxSize())
                    v.items.isEmpty() && v.loading -> CenterMessage("Loading titles…", Modifier.fillMaxSize())
                    v.items.isEmpty() && v.categories.isNotEmpty() && !v.hasMore -> CenterMessage(
                        if (v.query.isNotBlank()) "Nothing matches \"${v.query}\"" else "Nothing in this category", Modifier.fillMaxSize(),
                    )
                    state.vodListMode -> TitleList(vm, v, favIds)
                    else -> PosterGrid(vm, v, favIds)
                }
            }
        }
    }
}

@Composable
private fun PosterGrid(vm: AppViewModel, v: VodState, favIds: Set<String>) {
    val grid = rememberLazyGridState()
    val returnFocus = remember { FocusRequester() }
    val returnIndex = v.items.indexOfFirst { it.id == v.lastOpenedId }
    var focusedItem by remember(v.categoryId, v.query, v.items.firstOrNull()?.id) {
        mutableStateOf(v.items.getOrNull(returnIndex.coerceAtLeast(0)) ?: v.items.firstOrNull())
    }
    LaunchedEffect(grid, v.items.size) {
        androidx.compose.runtime.snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= v.items.size - 12) vm.loadMoreVod() }
    }
    LaunchedEffect(Unit) {
        if (returnIndex >= 0) {
            grid.scrollToItem(returnIndex)
            androidx.compose.runtime.withFrameNanos { }
            runCatching { returnFocus.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        // Sleek live title bar for the focused poster so posters themselves stay pure, clutter-free art.
        focusedItem?.let { f ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Text(
                    f.displayName,
                    color = Palette.Text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val meta = metaLine(f, long = true)
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    Text(meta, color = Palette.Muted, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(134.dp),
            state = grid,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 28.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(v.items, key = { i, it -> "${it.id}#$i" }) { i, item ->
                PosterCard(
                    item,
                    favorite = HistoryEntry.vodKey(item.id) in favIds,
                    onFocus = { focusedItem = item },
                    onLongClick = { vm.toggleVodFavorite(item) },
                    modifier = if (i == returnIndex) Modifier.focusRequester(returnFocus) else Modifier,
                ) { vm.openVod(item) }
            }
        }
    }
}

/** Reimagined Split Cinema Showcase List: ultra-clean solid-white-focus title list on left + full-bleed backdrop showcase on right. */
@Composable
private fun TitleList(vm: AppViewModel, v: VodState, favIds: Set<String>) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val returnFocus = remember { FocusRequester() }
    val returnIndex = v.items.indexOfFirst { it.id == v.lastOpenedId }
    var focusedItem by remember(v.categoryId, v.query, v.items.firstOrNull()?.id) {
        mutableStateOf(v.items.getOrNull(returnIndex.coerceAtLeast(0)) ?: v.items.firstOrNull())
    }
    LaunchedEffect(list, v.items.size) {
        androidx.compose.runtime.snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= v.items.size - 6) vm.loadMoreVod() }
    }
    LaunchedEffect(Unit) {
        if (returnIndex >= 0) {
            list.scrollToItem(returnIndex)
            androidx.compose.runtime.withFrameNanos { }
            runCatching { returnFocus.requestFocus() }
        }
    }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(start = 2.dp, end = 10.dp, top = 4.dp, bottom = 28.dp),
            modifier = Modifier
                .weight(0.45f)
                .fillMaxHeight(),
        ) {
            itemsIndexed(v.items, key = { i, it -> "${it.id}#$i" }) { i, item ->
                val isFav = HistoryEntry.vodKey(item.id) in favIds
                val isFocused = focusedItem?.id == item.id
                Column(Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { vm.openVod(item) },
                        onLongClick = { vm.toggleVodFavorite(item) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                        border = ClickableSurfaceDefaults.border(border = androidx.tv.material3.Border.None),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = Palette.Text,
                            contentColor = Palette.Text,
                            focusedContentColor = Color.Black,
                        ),
                        modifier = (if (i == returnIndex) Modifier.focusRequester(returnFocus) else Modifier)
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) focusedItem = item },
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .width(34.dp)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isFocused) Color.Black.copy(alpha = 0.14f) else Palette.PanelHi),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!item.poster.isNullOrBlank()) {
                                    SubcomposeAsyncImage(
                                        model = item.poster,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        item.displayName.take(1).uppercase(),
                                        color = if (isFocused) Color.Black.copy(alpha = 0.5f) else Palette.Muted,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                item.displayName,
                                fontSize = 15.5.sp,
                                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.year.isNotBlank()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    item.year,
                                    color = if (isFocused) Color.Black.copy(alpha = 0.65f) else Palette.Muted,
                                    fontSize = 13.sp,
                                )
                            }
                            if (item.rating.isNotBlank()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "★ ${item.rating}",
                                    color = if (isFocused) Color.Black else Palette.Fav,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (isFav) {
                                Spacer(Modifier.width(8.dp))
                                Text("♥", color = if (isFocused) Color.Black else Palette.Fav, fontSize = 14.sp)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(0.5.dp).background(Color.White.copy(alpha = 0.06f)))
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        VodListPreviewPane(
            item = focusedItem,
            isFavorite = focusedItem != null && HistoryEntry.vodKey(focusedItem!!.id) in favIds,
            modifier = Modifier.weight(0.56f).fillMaxHeight(),
        )
    }
}

@Composable
private fun VodListPreviewPane(item: VodItem?, isFavorite: Boolean, modifier: Modifier = Modifier) {
    if (item == null) {
        Box(modifier)
        return
    }
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Panel)
            .border(1.dp, Palette.Hairline, RoundedCornerShape(14.dp)),
    ) {
        // Full-bleed atmospheric backdrop artwork fading into dark panel.
        if (item.poster != null) {
            SubcomposeAsyncImage(
                model = item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().then(Modifier),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.55f),
                        0.45f to Color.Black.copy(alpha = 0.82f),
                        1.0f to Color.Black.copy(alpha = 0.96f),
                    ),
                ),
            )
        }
        Column(Modifier.fillMaxSize().padding(26.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box {
                    Poster(item, Modifier.width(142.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)))
                    if (AddedDate.isNew(item.addedMs)) NewBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
                }
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    item.network?.let {
                        Text(it.uppercase(), color = Palette.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        item.displayName,
                        color = Palette.Text,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (item.year.isNotBlank()) MetaPill(item.year)
                        if (item.rating.isNotBlank()) MetaPill("★ ${item.rating}", fg = Palette.Fav)
                        if (item.isSeries) MetaPill("SERIES", bg = Palette.Accent.copy(alpha = 0.22f), fg = Palette.Accent)
                    }
                    AddedDate.label(item.addedMs).ifBlank { null }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text("Added $it", color = Palette.Muted, fontSize = 12.sp)
                    }
                    if (isFavorite) {
                        Spacer(Modifier.height(6.dp))
                        Text("♥  In your favorites", color = Palette.Fav, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (item.description.isNotBlank()) {
                Spacer(Modifier.height(18.dp))
                Text(
                    item.description,
                    color = Palette.Text.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    maxLines = 7,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Text("OK  Open details    ·    Hold OK  Favorite", color = Palette.Muted, fontSize = 12.sp)
        }
    }
}

/** "2024 · ★ 7.1 · Added 3d ago" (cards drop the rating to stay short). */
private fun metaLine(item: VodItem, long: Boolean): String = listOfNotNull(
    item.year.ifBlank { null },
    if (long) item.rating.ifBlank { null }?.let { "★ $it" } else null,
    if (long && item.isSeries) "Series" else null,
    AddedDate.label(item.addedMs).ifBlank { null }?.let { "Added $it" },
).joinToString(" · ")

@Composable
private fun NewBadge(modifier: Modifier = Modifier) {
    Text(
        "NEW", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
        modifier = modifier.clip(RoundedCornerShape(3.dp)).background(Palette.Accent).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** ☰ / ▦ switch between list and cards. */
@Composable
fun ViewModeButton(listMode: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, colors = androidx.tv.material3.ButtonDefaults.colors(containerColor = Palette.Panel)) {
        Text(if (listMode) "▦  Cards" else "☰  List", fontSize = 14.sp)
    }
}

@Composable
private fun PosterCard(
    item: VodItem,
    favorite: Boolean = false,
    onFocus: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        border = ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Palette.Text), shape = RoundedCornerShape(4.dp)),
        ),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.Panel, focusedContainerColor = Palette.PanelHi),
        modifier = modifier.fillMaxWidth().aspectRatio(2f / 3f).onFocusChanged { if (it.isFocused) onFocus() },
    ) {
        Box(Modifier.fillMaxSize()) {
            Poster(item, Modifier.fillMaxSize())
            if (AddedDate.isNew(item.addedMs)) NewBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
            if (favorite) {
                Text(
                    "♥", color = Palette.Fav, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            if (item.rating.isNotBlank()) {
                MetaPill(
                    "★ ${item.rating}",
                    bg = Color.Black.copy(alpha = 0.72f),
                    fg = Palette.Fav,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                )
            }
        }
    }
}

/** Poster with a title card fallback; many portals have gaps in their artwork. */
@Composable
fun Poster(item: VodItem, modifier: Modifier) {
    val fallback: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Palette.PanelHi, Palette.Panel))).padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(item.displayName, color = Palette.Muted, fontSize = 15.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
    if (item.poster == null) Box(modifier) { fallback() }
    else SubcomposeAsyncImage(
        model = item.poster, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = modifier,
        loading = { fallback() }, error = { fallback() },
    )
}

// --- Detail ----------------------------------------------------------------------------------

@Composable
private fun VodDetail(vm: AppViewModel, item: VodItem, v: VodState, favIds: Set<String>) {
    val playFocus = remember { FocusRequester() }
    var subPanelOpen by remember(item.id) { mutableStateOf(false) }
    var seasonSubPickerOpen by remember(item.id) { mutableStateOf(false) }
    var downloadedSubCount by remember(item.id) { mutableIntStateOf(vm.downloadedSubtitleCount(item)) }
    val subState by vm.subtitleDownload.collectAsState()
    val seasonSubState by vm.seasonSubtitles.collectAsState()
    BackHandler {
        when {
            subPanelOpen -> subPanelOpen = false
            seasonSubPickerOpen -> seasonSubPickerOpen = false
            else -> vm.closeVod()
        }
    }
    // Land on Play (movie) or the first season (show) once we know which it is.
    // Only on first arrival: picking another season later must leave focus on the season chips.
    var placed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, v.detailLoading, v.episodesLoading) {
        if (!placed && !v.detailLoading && !v.episodesLoading) {
            androidx.compose.runtime.withFrameNanos { }
            placed = runCatching { playFocus.requestFocus() }.isSuccess
        }
    }
    LaunchedEffect(subPanelOpen, seasonSubPickerOpen) {
        if (!subPanelOpen && !seasonSubPickerOpen && placed) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { playFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 24.dp)) {
            Poster(item, Modifier.width(240.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(32.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                item.network?.let { Text(it.uppercase(), color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
                Text(item.displayName, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    item.year.ifBlank { null },
                    item.rating.ifBlank { null }?.let { "IMDb $it" },
                    item.durationMin.takeIf { it > 0 && v.seasons.isEmpty() }?.let { "${it / 60}h ${it % 60}m".removePrefix("0h ") },
                    v.seasons.size.takeIf { it > 1 }?.let { "$it seasons" },
                    AddedDate.label(item.addedMs).ifBlank { null }?.let { "Added $it" },
                )
                if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = Palette.Muted, fontSize = 16.sp)
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        item.description, color = Palette.Text.copy(alpha = 0.85f), fontSize = 15.sp, lineHeight = 22.sp,
                        maxLines = if (v.seasons.isEmpty()) 8 else 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(18.dp))
                when {
                    v.detailLoading -> Text("Loading…", color = Palette.Muted, fontSize = 16.sp)
                    v.seasons.isEmpty() -> MovieActions(
                        vm = vm,
                        item = item,
                        playFocus = playFocus,
                        isFavorite = HistoryEntry.vodKey(item.id) in favIds,
                        downloadedSubCount = downloadedSubCount,
                        onDownloadSubtitles = {
                            subPanelOpen = true
                            vm.searchSubtitles(item)
                        },
                    )
                    else -> SeasonsAndEpisodes(
                        vm = vm,
                        item = item,
                        v = v,
                        firstFocus = playFocus,
                        isFavorite = HistoryEntry.vodKey(item.id) in favIds,
                        seasonSubState = seasonSubState,
                        onDownloadSeasonSubtitles = { seasonSubPickerOpen = true },
                    )
                }
            }
        }

        if (subPanelOpen) {
            SubtitleDownloadPanel(
                state = subState,
                onSelect = { sub ->
                    vm.downloadSubtitle(sub, item, applyNow = false) {
                        downloadedSubCount = vm.downloadedSubtitleCount(item)
                        subPanelOpen = false
                    }
                },
                onRetry = { vm.searchSubtitles(item) },
                onCustomSearch = { q -> vm.searchSubtitles(item, customQuery = q) },
                onClose = { subPanelOpen = false },
            )
        }

        val activeSeason = v.season
        if (seasonSubPickerOpen && activeSeason != null && v.episodes.isNotEmpty()) {
            val seasonLabel = if (activeSeason.number > 0) "Season ${activeSeason.number}" else activeSeason.name
            SeasonSubtitleLanguagePanel(
                seasonLabel = seasonLabel,
                episodeCount = v.episodes.size,
                onSelect = { code, name ->
                    seasonSubPickerOpen = false
                    vm.downloadSeasonSubtitles(item, activeSeason, v.episodes, code, name)
                },
                onClose = { seasonSubPickerOpen = false },
            )
        }
    }
}

@Composable
private fun MovieActions(
    vm: AppViewModel,
    item: VodItem,
    playFocus: FocusRequester,
    isFavorite: Boolean,
    downloadedSubCount: Int,
    onDownloadSubtitles: () -> Unit,
) {
    val resume = vm.resumeMs(item)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { vm.playVod(item) }, modifier = Modifier.focusRequester(playFocus)) {
            Text(if (resume > 0) "▶  Resume from ${formatTime(resume)}" else "▶  Play")
        }
        if (resume > 0) OutlinedButton(onClick = { vm.playVod(item, fromStart = true) }) { Text("Start over") }
        OutlinedButton(onClick = onDownloadSubtitles) {
            Text(if (downloadedSubCount > 0) "CC  Subtitles ($downloadedSubCount)" else "CC  Download subtitles")
        }
        FavoriteButton(vm, item, isFavorite)
    }
}

@Composable
private fun FavoriteButton(vm: AppViewModel, item: VodItem, fav: Boolean) {
    OutlinedButton(onClick = { vm.toggleVodFavorite(item) }) { Text(if (fav) "♥  In favorites" else "♡  Favorite") }
}

@Composable
private fun SeasonsAndEpisodes(
    vm: AppViewModel,
    item: VodItem,
    v: VodState,
    firstFocus: FocusRequester,
    isFavorite: Boolean,
    seasonSubState: SeasonSubtitleState,
    onDownloadSeasonSubtitles: () -> Unit,
) {
    val last = vm.lastEpisodeOf(item)
    val unnamedSingle = v.seasons.size == 1 && v.seasons.first().name == "Episodes"
    val season = v.season
    val lastIndex = if (season != null && last?.first == season.id) v.episodes.indexOfFirst { it.id == last.second } else -1
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val activeSeasonSub = seasonSubState.takeIf { season != null && it.seasonId == season.id }

    // Show where the viewer left off: scroll the episode list to the last-watched episode.
    LaunchedEffect(season?.id, v.episodes.size) { if (lastIndex > 2) list.scrollToItem(lastIndex - 2) }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (last != null && season != null && last.first == season.id && lastIndex >= 0) {
            val ep = v.episodes[lastIndex]
            val resume = vm.resumeMs(item, ep)
            Button(onClick = { vm.playEpisode(item, season, ep) }, modifier = Modifier.focusRequester(firstFocus)) {
                Text(
                    "▶  Continue " + (if (season.number > 0) "S${season.number} · " else "") + "E${ep.number}" +
                        (if (resume > 0) "  from ${formatTime(resume)}" else ""),
                )
            }
        }
        if (season != null && v.episodes.isNotEmpty()) {
            OutlinedButton(
                onClick = onDownloadSeasonSubtitles,
                enabled = activeSeasonSub?.running != true,
            ) {
                Text(
                    when {
                        activeSeasonSub?.running == true -> "CC  ${activeSeasonSub.done}/${activeSeasonSub.total}…"
                        else -> "CC  Season subtitles"
                    },
                )
            }
        }
        FavoriteButton(vm, item, isFavorite)
    }
    if (activeSeasonSub?.message != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            activeSeasonSub.message,
            color = if (activeSeasonSub.running) Palette.Accent else Palette.Muted,
            fontSize = 13.sp,
        )
    }
    Spacer(Modifier.height(12.dp))
    // The Continue button takes initial focus when present; otherwise the first season chip / episode does.
    val continueShown = last != null && season != null && last.first == season.id && lastIndex >= 0

    if (!unnamedSingle) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(v.seasons, key = { _, s -> s.id }) { i, s ->
                FilterChip(
                    selected = season?.id == s.id,
                    onClick = { vm.selectSeason(s) },
                    colors = FilterChipDefaults.colors(
                        selectedContainerColor = Palette.Accent, selectedContentColor = Color.White,
                        focusedSelectedContainerColor = Palette.Accent, focusedSelectedContentColor = Color.White,
                    ),
                    modifier = if (i == 0 && !continueShown) Modifier.focusRequester(firstFocus) else Modifier,
                ) { Text(if (s.number > 0) "Season ${s.number}" else s.name) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    season ?: return
    when {
        v.episodesLoading -> Text("Loading episodes…", color = Palette.Muted, fontSize = 15.sp)
        v.episodes.isEmpty() -> Text("No episodes in this season", color = Palette.Muted, fontSize = 15.sp)
        else -> LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(v.episodes, key = { _, e -> e.id }) { i, ep ->
                val resume = vm.resumeMs(item, ep)
                val isLast = i == lastIndex
                ListItem(
                    selected = isLast,
                    onClick = { vm.playEpisode(item, season, ep) },
                    onLongClick = if (resume > 0) ({ vm.playEpisode(item, season, ep, fromStart = true) }) else null,
                    leadingContent = { Text("E${ep.number}", color = Palette.Muted, fontSize = 15.sp, modifier = Modifier.width(48.dp)) },
                    headlineContent = { Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp) },
                    supportingContent = if (isLast) ({ Text("Last watched", fontSize = 12.sp) }) else null,
                    trailingContent = if (resume > 0) ({ Text("Resume ${formatTime(resume)}", color = Palette.Accent, fontSize = 13.sp) }) else null,
                    colors = androidx.tv.material3.ListItemDefaults.colors(
                        selectedContainerColor = Palette.Accent.copy(alpha = 0.18f), selectedContentColor = Palette.Text,
                    ),
                    modifier = if (i == 0 && unnamedSingle && !continueShown) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

// --- Movie player ----------------------------------------------------------------------------

@Composable
fun VodPlayerScreen(vm: AppViewModel, state: UiState) {
    val item = state.vod.playing ?: return
    val playState by vm.player.state.collectAsState()
    val playerError by vm.player.error.collectAsState()
    val resolveError by vm.playError.collectAsState()
    val ended by vm.player.ended.collectAsState()
    val focus = remember { FocusRequester() }
    var poke by remember { mutableIntStateOf(1) }
    var barVisible by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var subDownloadOpen by remember { mutableStateOf(false) }
    var syncOpen by remember { mutableStateOf(false) }
    var upNextDismissed by remember(item.id, state.vod.playingEpisode?.id) { mutableStateOf(false) }
    val subtitleTracks by vm.player.textTracks.collectAsState()
    val activeExternalSubId by vm.player.activeExternalSubId.collectAsState()
    val subtitleAppearance by vm.player.subtitleAppearance.collectAsState()
    val aspectMode by vm.player.aspectMode.collectAsState()
    val playbackSpeed by vm.player.playbackSpeed.collectAsState()
    val subState by vm.subtitleDownload.collectAsState()
    val nextEp = remember(state.vod.playingEpisode?.id, state.vod.playingEpisodes) { vm.nextEpisodeOfPlaying() }
    val showUpNext = ended && nextEp != null && !upNextDismissed && !panelOpen && !subDownloadOpen && !syncOpen

    BackHandler { vm.closeVodPlayer() }
    LaunchedEffect(panelOpen, subDownloadOpen, syncOpen, showUpNext) {
        if (!panelOpen && !subDownloadOpen && !syncOpen && !showUpNext) runCatching { focus.requestFocus() }
    }
    LaunchedEffect(poke) {
        barVisible = true
        delay(4_000)
        if (!paused) barVisible = false
    }
    // Periodically save resume position without recomposing VideoSurface every 500 ms.
    LaunchedEffect(item.id, state.vod.playingEpisode?.id) {
        while (true) {
            delay(15_000)
            vm.saveVodPosition()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                // While the subtitle panel, sync bar, or Up Next card is open its controls handle the D-pad.
                if (panelOpen || subDownloadOpen || syncOpen || showUpNext || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val ne = e.nativeKeyEvent
                // Holding a skip key speeds up: 10 s steps become 60 s after a moment.
                val boost = if (ne.repeatCount > 5) 6 else 1
                when (ne.keyCode) {
                    AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
                    AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKey.KEYCODE_SPACE -> if (ne.repeatCount == 0) {
                        vm.player.togglePause()
                        paused = !vm.player.player.playWhenReady
                    }
                    AndroidKey.KEYCODE_MEDIA_PLAY -> { vm.player.player.play(); paused = false }
                    AndroidKey.KEYCODE_MEDIA_PAUSE -> { vm.player.player.pause(); paused = true }
                    AndroidKey.KEYCODE_DPAD_LEFT, AndroidKey.KEYCODE_MEDIA_REWIND -> vm.player.seekBy(-10_000L * boost)
                    AndroidKey.KEYCODE_DPAD_RIGHT, AndroidKey.KEYCODE_MEDIA_FAST_FORWARD -> vm.player.seekBy(30_000L * boost)
                    AndroidKey.KEYCODE_CHANNEL_UP, AndroidKey.KEYCODE_MEDIA_NEXT -> vm.playAdjacentEpisode(+1)
                    AndroidKey.KEYCODE_CHANNEL_DOWN, AndroidKey.KEYCODE_MEDIA_PREVIOUS -> vm.playAdjacentEpisode(-1)
                    AndroidKey.KEYCODE_DPAD_DOWN, AndroidKey.KEYCODE_CAPTIONS, AndroidKey.KEYCODE_MENU -> panelOpen = true
                    AndroidKey.KEYCODE_DPAD_UP, AndroidKey.KEYCODE_INFO -> Unit
                    else -> return@onKeyEvent false
                }
                poke++
                true
            },
    ) {
        VideoSurface(vm.player.player, Modifier.fillMaxSize(), subtitleAppearance = subtitleAppearance, aspectMode = aspectMode)
        SrtSubtitleOverlay(vm.player, subtitleAppearance)

        val err = resolveError ?: playerError
        if (err != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(48.dp),
            ) {
                Text(err, color = Palette.Error, fontSize = 20.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { vm.retryVod() }) { Text("Try again") }
            }
        } else if (playState == PlayState.Loading) {
            Text("Loading…", color = Palette.Text.copy(alpha = 0.8f), fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(
            visible = !syncOpen && !showUpNext && (barVisible || paused || err != null),
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            VodBottomBar(
                vm = vm,
                item = item,
                state = state,
                subtitleTracks = subtitleTracks,
                externalSubActive = activeExternalSubId != null,
                playbackSpeed = playbackSpeed,
                onPausedChanged = { paused = it },
            )
        }

        if (showUpNext && nextEp != null) {
            UpNextCard(
                episode = nextEp,
                seasonNumber = state.vod.playingSeason?.number ?: 0,
                onPlayNow = { vm.playAdjacentEpisode(+1) },
                onCancel = { upNextDismissed = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(48.dp),
            )
        }

        if (panelOpen) {
            TrackPanel(
                player = vm.player,
                showPlaybackSpeed = true,
                onDownloadSubtitles = {
                    panelOpen = false
                    subDownloadOpen = true
                    vm.searchSubtitles(item, state.vod.playingSeason, state.vod.playingEpisode)
                },
                onOpenSync = {
                    panelOpen = false
                    syncOpen = true
                },
                onClose = { panelOpen = false },
            )
        }

        if (syncOpen) {
            SubtitleSyncOverlay(player = vm.player, onClose = { syncOpen = false })
        }

        if (subDownloadOpen) {
            SubtitleDownloadPanel(
                state = subState,
                onSelect = { sub ->
                    vm.downloadSubtitle(sub, item, state.vod.playingEpisode, applyNow = true) {
                        subDownloadOpen = false
                    }
                },
                onRetry = { vm.searchSubtitles(item, state.vod.playingSeason, state.vod.playingEpisode) },
                onCustomSearch = { q -> vm.searchSubtitles(item, state.vod.playingSeason, state.vod.playingEpisode, customQuery = q) },
                onClose = { subDownloadOpen = false },
            )
        }
    }
}

/** Isolated progress bar so 500 ms clock ticks never recompose VideoSurface. */
@Composable
private fun VodBottomBar(
    vm: AppViewModel,
    item: VodItem,
    state: UiState,
    subtitleTracks: List<tv.prism.app.player.TrackOption>,
    externalSubActive: Boolean,
    playbackSpeed: Float,
    onPausedChanged: (Boolean) -> Unit,
) {
    var position by remember { mutableLongStateOf(vm.player.player.currentPosition.coerceAtLeast(0)) }
    var buffered by remember { mutableLongStateOf(vm.player.player.bufferedPosition.coerceAtLeast(0)) }
    var duration by remember { mutableLongStateOf(vm.player.player.duration.coerceAtLeast(0)) }
    var paused by remember { mutableStateOf(!vm.player.player.playWhenReady) }

    LaunchedEffect(item.id, state.vod.playingEpisode?.id) {
        while (true) {
            val p = vm.player.player
            position = p.currentPosition.coerceAtLeast(0)
            buffered = p.bufferedPosition.coerceAtLeast(0)
            duration = p.duration.coerceAtLeast(0)
            val nowPaused = !p.playWhenReady
            if (nowPaused != paused) {
                paused = nowPaused
                onPausedChanged(nowPaused)
            }
            delay(500)
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
            .padding(start = 48.dp, end = 48.dp, top = 80.dp, bottom = 32.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.displayName + (state.vod.playingEpisode?.let { ep ->
                    listOfNotNull(state.vod.playingSeason?.number?.takeIf { it > 0 }?.let { "S$it" }, "E${ep.number}").joinToString("") +
                        (ep.name.takeIf { n -> !n.startsWith("Episode") }?.let { "  $it" } ?: "")
                }?.let { "  ·  $it" } ?: ""),
                color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (kotlin.math.abs(playbackSpeed - 1.0f) >= 0.05f) {
                Text(
                    "%.2g×".format(java.util.Locale.US, playbackSpeed),
                    color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            CcBadge(subtitleTracks, externalActive = externalSubActive)
            if (paused) Text("  Paused", color = Palette.Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        ProgressLine(
            fraction = if (duration > 0) position.toFloat() / duration else 0f,
            buffered = if (duration > 0) buffered.toFloat() / duration else 0f,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Text(formatTime(position), color = Palette.Muted, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            if (duration > 0) Text("-" + formatTime(duration - position), color = Palette.Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "OK Pause/Play    ◀ −10s    ▶ +30s (hold to go faster)    ▼ Subtitles, speed & aspect" +
                (if (state.vod.playingEpisode != null) "    CH+/CH− Next/previous episode" else "") + "    Back Close",
            color = Palette.Muted, fontSize = 13.sp,
        )
    }
}

/** Auto-play countdown card shown when a series episode finishes. */
@Composable
private fun UpNextCard(
    episode: VodEpisode,
    seasonNumber: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playFocus = remember { FocusRequester() }
    var secondsLeft by remember(episode.id) { mutableIntStateOf(10) }

    LaunchedEffect(episode.id) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { playFocus.requestFocus() }
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft--
        }
        onPlayNow()
    }

    Column(
        modifier
            .width(380.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.90f))
            .padding(22.dp),
    ) {
        Text("UP NEXT IN ${secondsLeft}S", color = Palette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(6.dp))
        val tag = listOfNotNull(seasonNumber.takeIf { it > 0 }?.let { "S$it" }, "E${episode.number}").joinToString(" · ")
        Text("$tag  ${episode.name}", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onPlayNow, modifier = Modifier.focusRequester(playFocus)) { Text("▶  Play now") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
