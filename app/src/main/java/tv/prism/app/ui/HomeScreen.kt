package tv.prism.app.ui

import android.view.KeyEvent as AndroidKey
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Text
import tv.prism.app.data.CategoryGroup
import tv.prism.app.data.Channel
import tv.prism.app.data.Programme
import tv.prism.app.player.PlayState

@Composable
fun HomeScreen(vm: AppViewModel, state: UiState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var lastBack by remember { mutableStateOf(0L) }
    // Back: Live TV / Video Club -> Home; on Home it takes two presses to leave, so a stray press doesn't exit.
    BackHandler {
        when {
            state.section != Section.Home -> vm.setSection(Section.Home)
            System.currentTimeMillis() - lastBack < 2_000 -> (context as? android.app.Activity)?.finish()
            else -> {
                lastBack = System.currentTimeMillis()
                android.widget.Toast.makeText(context, "Press Back again to exit", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (state.section == Section.Home) {
        Box(Modifier.fillMaxSize().background(Palette.Bg)) {
            HomeHub(vm, state)
            Header(vm, state, floating = true)
        }
    } else {
        Column(Modifier.fillMaxSize().appBackground()) {
            Header(vm, state, floating = false)
            when (state.section) {
                Section.Live -> LiveSection(vm, state)
                Section.Vod -> VodSection(vm, state)
                Section.Home -> Unit
            }
        }
    }
}

/** Top bar: app name, the Home / Live TV / Video Club tabs (OK switches), clock and source actions. */
@Composable
private fun Header(vm: AppViewModel, state: UiState, floating: Boolean = false) {
    val tabs = buildList {
        add(Section.Home to "Home")
        add(Section.Live to "Live TV")
        if (state.hasVod) add(Section.Vod to "Video Club")
    }
    Box(
        Modifier.fillMaxWidth().padding(start = 48.dp, end = 36.dp, top = 16.dp, bottom = 8.dp),
    ) {
        PrismLogo(Modifier.align(Alignment.CenterStart))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.align(Alignment.Center),
        ) {
            tabs.forEach { (section, title) ->
                SectionTab(title, selected = state.section == section) { vm.setSection(section) }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Clock()
            Spacer(Modifier.width(16.dp))
            IncognitoButton(active = state.incognito) {
                val on = vm.toggleIncognito()
                val msg = if (on) "Incognito ON — watch history paused" else "Incognito OFF — watch history resumed"
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
            Spacer(Modifier.width(8.dp))
            HeaderIconButton(Icons.Default.Refresh, "Reload channels", vm::reload)
            Spacer(Modifier.width(8.dp))
            HeaderIconButton(Icons.Default.Settings, "Sources", vm::showSetup)
        }
    }
}

@Composable
private fun IncognitoButton(active: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(
                BorderStroke(1.dp, if (active) Palette.AccentWarm else Palette.Hairline),
                shape = RoundedCornerShape(50),
            ),
            focusedBorder = androidx.tv.material3.Border(BorderStroke(2.dp, Palette.Text), shape = RoundedCornerShape(50)),
        ),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = if (active) Palette.AccentWarm.copy(alpha = 0.28f) else Palette.Panel,
            focusedContainerColor = if (active) Palette.AccentWarm else Palette.PanelHi,
            contentColor = if (active) Palette.Text else Palette.Muted,
            focusedContentColor = Palette.Text,
        ),
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = if (active) {
                Modifier.height(40.dp).padding(horizontal = 14.dp)
            } else {
                Modifier.size(40.dp)
            },
        ) {
            IncognitoIcon(
                color = if (active || focused) Palette.Text else Palette.Muted,
                modifier = Modifier.size(18.dp),
            )
            if (active) {
                Spacer(Modifier.width(7.dp))
                Text("Incognito", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** Crisp vector incognito hat + glasses glyph. */
@Composable
private fun IncognitoIcon(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.09f
        // Hat crown (trapezoid)
        val hat = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.33f, h * 0.14f)
            lineTo(w * 0.67f, h * 0.14f)
            lineTo(w * 0.76f, h * 0.44f)
            close()
        }
        drawPath(hat, color = color)
        // Hat brim
        drawLine(
            color = color,
            start = androidx.compose.ui.geometry.Offset(w * 0.08f, h * 0.48f),
            end = androidx.compose.ui.geometry.Offset(w * 0.92f, h * 0.48f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        // Left & right glasses
        val r = w * 0.14f
        val gy = h * 0.72f
        drawCircle(
            color = color,
            radius = r,
            center = androidx.compose.ui.geometry.Offset(w * 0.31f, gy),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
        )
        drawCircle(
            color = color,
            radius = r,
            center = androidx.compose.ui.geometry.Offset(w * 0.69f, gy),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
        )
        // Glasses bridge
        drawLine(
            color = color,
            start = androidx.compose.ui.geometry.Offset(w * 0.45f, gy),
            end = androidx.compose.ui.geometry.Offset(w * 0.55f, gy),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun HeaderIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(BorderStroke(1.dp, Palette.Hairline), shape = RoundedCornerShape(50)),
            focusedBorder = androidx.tv.material3.Border(BorderStroke(2.dp, Palette.Text), shape = RoundedCornerShape(50)),
        ),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Palette.Panel,
            focusedContainerColor = Palette.PanelHi,
            contentColor = Palette.Muted,
            focusedContentColor = Palette.Text,
        ),
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(icon, desc, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15_000); now = System.currentTimeMillis() } }
    Text(clock(now), color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Light)
}

/** One header tab: focused = white pill; current section = bold text + accent underline; otherwise muted text. */
@Composable
private fun SectionTab(title: String, selected: Boolean, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.compose.foundation.shape.RoundedCornerShape(50)),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            // Only focus ever gets a background (Netflix / Google TV style); the current section is
            // marked by bright bold text and an underline, so two pills never show at once.
            containerColor = Color.Transparent,
            contentColor = if (selected) Palette.Text else Palette.Muted,
            focusedContainerColor = Palette.Text,
            focusedContentColor = Palette.Bg,
            pressedContainerColor = Palette.Text,
            pressedContentColor = Palette.Bg,
        ),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (selected) Palette.Accent else Color.Transparent),
            )
        }
    }
}

@Composable
private fun LiveSection(vm: AppViewModel, state: UiState) {
    val railFocused = remember { mutableStateOf(false) }
    val searchFocused = remember { mutableStateOf(false) }
    val fixed = listOf(UiState.FAVORITES to "★ Favorites", UiState.ALL to "All channels")
    val activeCategoryTitle = remember(state.categoryId, state.groups) {
        resolveCategoryTitle(state.categoryId, fixed, state.groups, "All channels")
    }

    Row(Modifier.fillMaxSize().padding(top = 4.dp, bottom = 14.dp)) {
        CategorySidebar(
            title = "CATEGORIES",
            fixed = fixed,
            groups = state.groups,
            expanded = state.expanded,
            selectedId = state.categoryId,
            allEntry = true,
            selectOnFocus = true,
            onSelect = vm::selectCategory,
            onToggle = vm::toggleLiveGroup,
            modifier = Modifier
                .width(236.dp)
                .fillMaxHeight()
                .onFocusChanged { railFocused.value = it.hasFocus },
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Hairline))
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 36.dp)) {
            ContentToolbar(
                searchQuery = state.query,
                searchPlaceholder = "⌕  Search in $activeCategoryTitle",
                onSearchChange = vm::search,
                onSearchFocusChanged = { searchFocused.value = it },
                viewToggleLabel = if (state.liveGridMode) "☰ List" else "▦ Grid",
                onToggleView = vm::toggleLiveGridMode,
            )
            Spacer(Modifier.height(10.dp))
            when {
                state.loading -> CenterMessage("Loading channels…", Modifier.fillMaxWidth().weight(1f))
                state.loadError != null -> ErrorPane(state.loadError, vm, Modifier.fillMaxWidth().weight(1f))
                else -> Row(Modifier.fillMaxWidth().weight(1f)) {
                    ChannelColumn(vm, state, { railFocused.value || searchFocused.value }, Modifier.weight(0.54f).fillMaxHeight())
                    Spacer(Modifier.width(20.dp))
                    PreviewPane(vm, state, Modifier.weight(0.46f).fillMaxHeight())
                }
            }
        }
    }
}

fun resolveCategoryTitle(
    selectedId: String?,
    fixed: List<Pair<String, String>>,
    groups: List<CategoryGroup>,
    fallback: String,
): String {
    if (selectedId == null) return fallback
    fixed.firstOrNull { it.first == selectedId }?.let { return it.second }
    for (g in groups) {
        if (g.id == selectedId) return "All ${g.title}"
        val match = g.items.firstOrNull { it.category.id == selectedId }
        if (match != null) return if (g.single) g.title else "${g.title} · ${match.label}"
    }
    return fallback
}

/** Always-visible Search bar + voice mic button + inline clear + List/Grid toggle at the top of the content pane. */
@Composable
fun ContentToolbar(
    searchQuery: String,
    searchPlaceholder: String,
    onSearchChange: (String) -> Unit,
    onSearchFocusChanged: (Boolean) -> Unit = {},
    viewToggleLabel: String,
    onToggleView: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) onSearchChange(spoken)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    ) {
        TvTextField(
            label = "",
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = searchPlaceholder,
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onSearchFocusChanged(it.hasFocus) },
        )
        VoiceSearchButton(
            onFocusChanged = onSearchFocusChanged,
            onClick = {
                val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, searchPlaceholder.removePrefix("⌕").trim())
                }
                runCatching { voiceLauncher.launch(intent) }.onFailure {
                    android.widget.Toast.makeText(context, "Voice search isn't available on this TV", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        if (searchQuery.isNotEmpty()) {
            ChipAction("✕") { onSearchChange("") }
        }
        ChipAction(viewToggleLabel, onToggleView)
    }
}

@Composable
private fun VoiceSearchButton(onFocusChanged: (Boolean) -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(BorderStroke(1.dp, Palette.Accent.copy(alpha = 0.45f)), shape = RoundedCornerShape(50)),
            focusedBorder = androidx.tv.material3.Border(BorderStroke(2.dp, Palette.Text), shape = RoundedCornerShape(50)),
        ),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Palette.PanelHi,
            focusedContainerColor = Palette.Text,
            contentColor = Palette.Accent,
            focusedContentColor = Color.Black,
        ),
        modifier = Modifier.onFocusChanged {
            focused = it.isFocused
            onFocusChanged(it.hasFocus)
        },
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            MicIcon(color = if (focused) Color.Black else Palette.Accent, modifier = Modifier.size(18.dp))
        }
    }
}

/** Crisp vector microphone glyph drawn with Canvas so we avoid pulling in material-icons-extended. */
@Composable
private fun MicIcon(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.11f
        // Capsule mic head
        val capW = w * 0.34f
        val capH = h * 0.48f
        drawRoundRect(
            color = color,
            topLeft = androidx.compose.ui.geometry.Offset((w - capW) / 2f, h * 0.08f),
            size = androidx.compose.ui.geometry.Size(capW, capH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(capW / 2f, capW / 2f),
        )
        // Cradle U-arc
        val arcW = w * 0.62f
        val arcH = h * 0.52f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset((w - arcW) / 2f, h * 0.22f),
            size = androidx.compose.ui.geometry.Size(arcW, arcH),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            ),
        )
        // Stem
        drawLine(
            color = color,
            start = androidx.compose.ui.geometry.Offset(w / 2f, h * 0.74f),
            end = androidx.compose.ui.geometry.Offset(w / 2f, h * 0.90f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        // Base
        drawLine(
            color = color,
            start = androidx.compose.ui.geometry.Offset(w * 0.30f, h * 0.90f),
            end = androidx.compose.ui.geometry.Offset(w * 0.70f, h * 0.90f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
}

/** Always-visible left category sidebar styled in pure-black + electric cyan; auto-scrolls to the active category. */
@Composable
fun CategorySidebar(
    title: String,
    fixed: List<Pair<String, String>>,
    groups: List<CategoryGroup>,
    expanded: Set<String>,
    selectedId: String?,
    allEntry: Boolean,
    selectOnFocus: Boolean,
    onSelect: (String) -> Unit,
    onToggle: (CategoryGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val selectedIndex = remember(fixed, groups, expanded, selectedId, allEntry) {
        var idx = 1 // 0 is the header label
        for ((id, _) in fixed) {
            if (selectedId == id) return@remember idx
            idx++
        }
        for (g in groups) {
            if (g.single) {
                if (selectedId == g.items.first().category.id) return@remember idx
                idx++
            } else {
                val open = g.id in expanded
                val inside = selectedId == g.id || g.items.any { it.category.id == selectedId }
                if (!open && inside) return@remember idx
                idx++
                if (open) {
                    if (allEntry) {
                        if (selectedId == g.id) return@remember idx
                        idx++
                    }
                    for (gc in g.items) {
                        if (selectedId == gc.category.id) return@remember idx
                        idx++
                    }
                }
            }
        }
        0
    }
    LaunchedEffect(Unit) {
        if (selectedIndex > 2) listState.scrollToItem((selectedIndex - 2).coerceAtLeast(0))
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(start = 18.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
        modifier = modifier.background(Color(0xFF060608)),
    ) {
        item(key = "__header") {
            Text(
                title,
                color = Palette.Muted.copy(alpha = 0.75f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.8.sp,
                modifier = Modifier.padding(start = 10.dp, bottom = 8.dp),
            )
        }
        items(fixed, key = { it.first }) { (id, label) ->
            SidebarRow(
                label = label,
                selected = selectedId == id,
                selectOnFocus = selectOnFocus,
                onClick = { onSelect(id) },
            )
        }
        groups.forEach { g ->
            if (g.single) {
                val c = g.items.first().category
                item(key = g.id) {
                    SidebarRow(
                        label = g.title,
                        selected = selectedId == c.id,
                        selectOnFocus = selectOnFocus,
                        onClick = { onSelect(c.id) },
                    )
                }
                return@forEach
            }
            val open = g.id in expanded
            val inside = selectedId == g.id || g.items.any { it.category.id == selectedId }
            item(key = g.id) {
                SidebarRow(
                    label = g.title,
                    selected = !open && inside,
                    trailing = if (open) "▾" else "${g.items.size} ▸",
                    bold = true,
                    selectOnFocus = false,
                    onClick = { onToggle(g) },
                )
            }
            if (open) {
                if (allEntry) {
                    item(key = "${g.id}#all") {
                        SidebarRow(
                            label = "All ${g.title}",
                            selected = selectedId == g.id,
                            indent = true,
                            selectOnFocus = selectOnFocus,
                            onClick = { onSelect(g.id) },
                        )
                    }
                }
                items(g.items, key = { "${g.id}#${it.category.id}" }) { gc ->
                    SidebarRow(
                        label = gc.label,
                        selected = selectedId == gc.category.id,
                        indent = true,
                        selectOnFocus = selectOnFocus,
                        onClick = { onSelect(gc.category.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SidebarRow(
    label: String,
    selected: Boolean,
    trailing: String? = null,
    indent: Boolean = false,
    bold: Boolean = false,
    selectOnFocus: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(border = androidx.tv.material3.Border.None),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.Accent.copy(alpha = 0.14f) else Color.Transparent,
            focusedContainerColor = Palette.Text,
            contentColor = if (selected) Palette.Accent else Palette.Muted,
            focusedContentColor = Color.Black,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (selectOnFocus && it.isFocused) onClick()
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = if (indent) 20.dp else 10.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        ) {
            if (selected && !focused) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Palette.Accent),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                fontSize = if (indent) 13.5.sp else 14.5.sp,
                fontWeight = if (selected || bold || focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                Text(trailing, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun ChipAction(label: String, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(BorderStroke(1.dp, Palette.Hairline), shape = RoundedCornerShape(50)),
            focusedBorder = androidx.tv.material3.Border(BorderStroke(2.dp, Palette.Text), shape = RoundedCornerShape(50)),
        ),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Palette.PanelHi,
            focusedContainerColor = Palette.Text,
            contentColor = Palette.Text,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ChannelColumn(
    vm: AppViewModel,
    state: UiState,
    blockAutoFocus: () -> Boolean,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val focusTarget = remember { FocusRequester() }
    val now = System.currentTimeMillis()

    val targetId = state.focused?.id?.takeIf { id -> state.channels.any { it.id == id } } ?: state.channels.firstOrNull()?.id

    // Land on the current channel (not the search box or rail) when the list appears or we return from fullscreen.
    LaunchedEffect(state.channels.size, state.categoryId, state.liveGridMode) {
        val idx = state.channels.indexOfFirst { it.id == targetId }
        if (idx > 0) {
            if (state.liveGridMode) gridState.scrollToItem(idx) else listState.scrollToItem((idx - 3).coerceAtLeast(0))
        }
        withFrameNanos { }
        if (!blockAutoFocus()) runCatching { focusTarget.requestFocus() }
    }

    Column(modifier) {
        if (state.channels.isEmpty()) {
            val msg = when {
                state.query.isNotBlank() -> "No channels match \"${state.query}\""
                state.categoryId == UiState.FAVORITES -> "No favorites yet.\nHold OK on a channel to add it."
                else -> "No channels here"
            }
            CenterMessage(msg, Modifier.fillMaxWidth().weight(1f))
            return@Column
        }
        if (state.liveGridMode) {
            // Card mode: channel tiles; same focus/preview/fullscreen/favorite behaviour as the list.
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(148.dp),
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(state.channels.size, key = { state.channels[it].id }) { i ->
                    val ch = state.channels[i]
                    ChannelTile(
                        ch = ch,
                        favorite = ch.id in state.favorites,
                        playing = ch.id == state.playing?.id,
                        nowTitle = state.epg[ch.id]?.firstOrNull { it.startMs <= now }?.title,
                        onFocus = { vm.focus(ch) },
                        onClick = { vm.openPlayer(ch) },
                        onLongClick = { vm.toggleFavorite(ch) },
                        modifier = if (ch.id == targetId) Modifier.focusRequester(focusTarget) else Modifier,
                    )
                }
            }
            return@Column
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.channels, key = { it.id }) { ch ->
                val isFocusedTarget = ch.id == targetId
                ChannelRow(
                    ch = ch,
                    favorite = ch.id in state.favorites,
                    playing = ch.id == state.playing?.id,
                    now = state.epg[ch.id]?.firstOrNull { it.startMs <= now },
                    nowMs = now,
                    onFocus = { vm.focus(ch) },
                    onClick = { vm.openPlayer(ch) },
                    onLongClick = { vm.toggleFavorite(ch) },
                    modifier = if (isFocusedTarget) Modifier.focusRequester(focusTarget) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ChannelTile(
    ch: Channel,
    favorite: Boolean,
    playing: Boolean,
    nowTitle: String?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = if (playing) androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Palette.Accent), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) else androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Palette.Text), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
        ),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Palette.Panel, focusedContainerColor = Palette.PanelHi, contentColor = Palette.Text, focusedContentColor = Palette.Text),
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() },
    ) {
        Column(Modifier.padding(10.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
                Logo(ch.logo, ch.name, 52.dp)
                Text("${ch.number}", color = Palette.Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopStart))
                if (favorite) Icon(Icons.Default.Star, "Favorite", tint = Palette.Fav, modifier = Modifier.align(Alignment.TopEnd).size(14.dp))
            }
            Text(ch.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(nowTitle ?: " ", color = Palette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelRow(
    ch: Channel,
    favorite: Boolean,
    playing: Boolean,
    now: Programme?,
    nowMs: Long,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        androidx.tv.material3.Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
            border = androidx.tv.material3.ClickableSurfaceDefaults.border(
                border = androidx.tv.material3.Border.None,
                focusedBorder = androidx.tv.material3.Border(BorderStroke(1.5.dp, Palette.Text), shape = RoundedCornerShape(12.dp)),
            ),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                containerColor = if (playing) Palette.Accent.copy(alpha = 0.14f) else Color.Transparent,
                focusedContainerColor = Color.White.copy(alpha = 0.13f),
                contentColor = Palette.Text,
                focusedContentColor = Palette.Text,
            ),
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() },
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(26.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (playing) Palette.Accent else Color.Transparent),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${ch.number}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.Muted,
                    modifier = Modifier.width(38.dp),
                )
                Logo(ch.logo, ch.name, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (now != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Palette.Muted)
                        Spacer(Modifier.height(4.dp))
                        ProgressLine(now.progress(nowMs))
                    }
                }
                if (favorite) {
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Default.Star, "Favorite", tint = Palette.Fav, modifier = Modifier.size(16.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.5.dp).background(Color.White.copy(alpha = 0.06f)))
    }
}

@Composable
private fun PreviewPane(vm: AppViewModel, state: UiState, modifier: Modifier) {
    val playState by vm.player.state.collectAsState()
    val playerError by vm.player.error.collectAsState()
    val resolveError by vm.playError.collectAsState()
    val ch = state.focused
    val now = System.currentTimeMillis()

    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .border(1.dp, Palette.Hairline, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (state.playing != null) VideoSurface(vm.player.player, Modifier.fillMaxSize(), showSubtitles = false)
            val err = resolveError ?: playerError
            when {
                ch == null -> Text("Pick a channel", color = Palette.Muted)
                err != null && state.playing?.id == ch.id -> Text(err, color = Palette.Error, modifier = Modifier.padding(24.dp))
                playState == PlayState.Loading || state.playing?.id != ch.id -> Text("Tuning…", color = Palette.Muted)
                else -> MetaPill(
                    "● LIVE",
                    bg = Color.Black.copy(alpha = 0.65f),
                    fg = Palette.Live,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                )
            }
        }
        if (ch != null) {
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Palette.Panel.copy(alpha = 0.72f))
                    .border(1.dp, Palette.Hairline, RoundedCornerShape(16.dp))
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(ch.logo, ch.name, 50.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(ch.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Channel ${ch.number}", color = Palette.Muted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                NowNext(state.epg[ch.id].orEmpty(), now)
                Spacer(Modifier.weight(1f))
                Text("OK  Fullscreen    ·    Hold OK  Favorite", color = Palette.Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun NowNext(epg: List<Programme>, nowMs: Long) {
    if (epg.isEmpty()) {
        Text("No guide information", color = Palette.Muted, fontSize = 15.sp)
        return
    }
    epg.take(2).forEachIndexed { i, p ->
        val live = p.startMs <= nowMs
        Column(Modifier.padding(bottom = 12.dp)) {
            Text(
                (if (live) "NOW  " else "NEXT  ") + "${clock(p.startMs)} – ${clock(p.endMs)}",
                color = if (live) Palette.Accent else Palette.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(p.title, color = Palette.Text, fontSize = if (i == 0) 19.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (live) { Spacer(Modifier.height(6.dp)); ProgressLine(p.progress(nowMs)) }
        }
    }
}

@Composable
private fun ErrorPane(message: String, vm: AppViewModel, modifier: Modifier) {
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Couldn't load channels", fontSize = 24.sp, color = Palette.Text)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Palette.Error, fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = vm::reload) { Text("Try again") }
            Button(onClick = vm::showSetup) { Text("Edit sources") }
        }
    }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.Muted, fontSize = 18.sp)
    }
}
