package tv.prism.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.prism.app.data.Source
import tv.prism.app.data.StbProfile
import kotlin.random.Random

private enum class SettingsTab(val label: String) {
    Sources("Sources"),
    Modes("Modes"),
}

private enum class Kind(val label: String, val hint: String) {
    Stalker("Portal (MAC)", "The portal URL and MAC address you'd type into STB Emu or a MAG box."),
    Xtream("Xtream login", "Server address, username and password from your provider."),
    M3u("M3U playlist", "A link to an .m3u or .m3u8 playlist."),
}

@Composable
fun SetupScreen(vm: AppViewModel, state: UiState) {
    // New portal sources start blank: a random MAG-style MAC, auto serial, and a current MAG model.
    val defaultPortal = ""
    val defaultSerial = ""
    val defaultModel = "MAG424"
    var tab by rememberSaveable { mutableStateOf(SettingsTab.Sources) }
    var showForm by rememberSaveable { mutableStateOf(state.sources.isEmpty()) }
    // Non-null while an existing source is being edited; saving keeps its id (and so its favorites).
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var kind by rememberSaveable { mutableStateOf(Kind.Stalker) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf(defaultPortal) }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var mac by rememberSaveable { mutableStateOf(randomMac()) }
    var serial by rememberSaveable { mutableStateOf(defaultSerial) }
    var deviceId by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf(defaultModel) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun startNew(openForm: Boolean = true) {
        editingId = null; kind = Kind.Stalker; name = ""; url = defaultPortal; user = ""; pass = ""; mac = randomMac()
        serial = defaultSerial; deviceId = ""; model = defaultModel; error = null
        showForm = openForm || state.sources.isEmpty()
    }

    fun startEdit(s: Source) {
        editingId = s.id; name = s.name; error = null; showForm = true; tab = SettingsTab.Sources
        when (s) {
            is Source.Stalker -> {
                kind = Kind.Stalker; url = s.portal; mac = s.mac
                serial = s.serial.ifBlank { defaultSerial }; deviceId = s.deviceId; model = s.model
            }
            is Source.Xtream -> { kind = Kind.Xtream; url = s.server; user = s.username; pass = s.password }
            is Source.M3u -> { kind = Kind.M3u; url = s.url }
        }
    }

    fun startDuplicate(s: Source) {
        startEdit(s)
        editingId = null
        name = ""
    }

    BackHandler(enabled = (showForm && state.sources.isNotEmpty()) || state.active != null) {
        when {
            showForm && state.sources.isNotEmpty() -> { editingId = null; showForm = false; error = null }
            else -> state.active?.let(vm::switchSource)
        }
    }

    fun save(asNewCopy: Boolean = false) {
        error = null
        val label = name.ifBlank { url.substringAfter("://").substringBefore('/').substringBefore(':').ifBlank { kind.label } }
        val id = if (asNewCopy) java.util.UUID.randomUUID().toString() else (editingId ?: java.util.UUID.randomUUID().toString())
        val source = when (kind) {
            Kind.Stalker -> {
                if (url.isBlank()) { error = "Enter the portal URL"; return }
                if (!MacAddress.isValid(mac)) { error = "A MAC address has 12 characters, 0–9 and A–F, like 00:1A:79:12:34:56"; return }
                Source.Stalker(id = id, name = label, portal = url.trim(), mac = mac, serial = serial.trim(), deviceId = deviceId.trim(), model = model)
            }
            Kind.Xtream -> {
                if (url.isBlank() || user.isBlank() || pass.isBlank()) { error = "Fill in server, username and password"; return }
                Source.Xtream(id = id, name = label, server = url.trim(), username = user.trim(), password = pass)
            }
            Kind.M3u -> {
                if (url.isBlank()) { error = "Enter the playlist URL"; return }
                Source.M3u(id = id, name = label, url = url.trim())
            }
        }
        vm.addSource(source)
    }

    Row(Modifier.fillMaxSize().appBackground()) {
        if (state.sources.isNotEmpty()) {
            Column(
                Modifier
                    .width(236.dp)
                    .fillMaxHeight()
                    .background(Color(0xFF060608))
                    .padding(horizontal = 18.dp, vertical = 32.dp),
            ) {
                Text(
                    "SETTINGS",
                    color = Palette.Muted.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(start = 12.dp, bottom = 14.dp),
                )
                SettingsTab.entries.forEach { t ->
                    SettingsNavRow(
                        label = t.label,
                        selected = tab == t,
                        onClick = {
                            tab = t
                            if (t != SettingsTab.Sources) { showForm = false; editingId = null }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.weight(1f))
                state.active?.let { active ->
                    OutlinedButton(
                        onClick = { vm.switchSource(active) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("← Back") }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Hairline))
        }

        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 52.dp, vertical = 34.dp)) {
            when {
                tab == SettingsTab.Modes && state.sources.isNotEmpty() -> {
                    ModesSettingsPage(vm, state)
                }
                showForm || state.sources.isEmpty() -> {
                    Column(Modifier.width(620.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Text(if (editingId != null) "Edit source" else "Add a source", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
                        Spacer(Modifier.height(6.dp))
                        Text("Use a service you subscribe to or one that is legally free.", color = Palette.Muted, fontSize = 15.sp)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Kind.entries.forEach { k ->
                                FilterChip(
                                    selected = kind == k,
                                    enabled = editingId == null || kind == k,
                                    onClick = {
                                        if (editingId == null) {
                                            if (k != Kind.Stalker && url == defaultPortal) url = ""
                                            if (k == Kind.Stalker && url.isBlank()) url = defaultPortal
                                        }
                                        kind = k; error = null
                                    },
                                    colors = FilterChipDefaults.colors(
                                        selectedContainerColor = Palette.Accent,
                                        selectedContentColor = Color.Black,
                                        focusedSelectedContainerColor = Palette.Accent,
                                        focusedSelectedContentColor = Color.Black,
                                    ),
                                ) { Text(k.label) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(kind.hint, color = Palette.Muted, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))

                        when (kind) {
                            Kind.Stalker -> {
                                TvTextField("Portal URL", url, { url = it }, placeholder = "http://portal.example.com:8080/c/")
                                Spacer(Modifier.height(10.dp))
                                TvTextField(
                                    label = "MAC address  ·  type the 12 characters, colons are added for you",
                                    value = mac,
                                    onValueChange = { mac = MacAddress.format(it) },
                                    placeholder = "00:1A:79:00:00:00",
                                    keyboardType = KeyboardType.Ascii,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { mac = "" }) { Text("Clear") }
                                    OutlinedButton(onClick = { mac = "00:1A:79:" }) { Text("MAG prefix 00:1A:79") }
                                    OutlinedButton(onClick = { mac = randomMac() }) { Text("New random") }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("STB model (match STB Emu → STB configuration → STB Model)", color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(StbProfile.MODELS) { m ->
                                        FilterChip(
                                            selected = model == m,
                                            onClick = { model = m },
                                            colors = FilterChipDefaults.colors(
                                                selectedContainerColor = Palette.Accent,
                                                selectedContentColor = Color.Black,
                                                focusedSelectedContainerColor = Palette.Accent,
                                                focusedSelectedContentColor = Color.Black,
                                            ),
                                        ) { Text(m) }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvTextField(
                                        "Serial number (as in STB Emu)", serial, { serial = it.uppercase() },
                                        placeholder = "Leave blank to auto-generate", keyboardType = KeyboardType.Ascii,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TvTextField(
                                        "Device ID (optional)", deviceId, { deviceId = it },
                                        placeholder = "Blank, like STB Emu", keyboardType = KeyboardType.Ascii,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Kind.Xtream -> {
                                TvTextField("Server", url, { url = it }, placeholder = "http://example.com:8080")
                                Spacer(Modifier.height(10.dp))
                                TvTextField("Username", user, { user = it }, keyboardType = KeyboardType.Text)
                                Spacer(Modifier.height(10.dp))
                                TvTextField("Password", pass, { pass = it }, password = true)
                            }
                            Kind.M3u -> TvTextField("Playlist URL", url, { url = it }, placeholder = "http://example.com/playlist.m3u")
                        }
                        Spacer(Modifier.height(10.dp))
                        TvTextField("Name (optional)", name, { name = it }, placeholder = "Living room IPTV", keyboardType = KeyboardType.Text)

                        error?.let {
                            Spacer(Modifier.height(12.dp))
                            Text(it, color = Palette.Error, fontSize = 15.sp)
                        }
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { save(asNewCopy = false) }) { Text(if (editingId != null) "Save changes" else "Save and load channels") }
                            if (editingId != null) {
                                OutlinedButton(onClick = { save(asNewCopy = true) }) { Text("Save as copy") }
                                OutlinedButton(onClick = { startNew(openForm = false) }) { Text("Cancel") }
                                val target = state.sources.firstOrNull { it.id == editingId }
                                if (target != null) {
                                    Button(
                                        onClick = { vm.removeSource(target); startNew(openForm = false) },
                                        colors = ButtonDefaults.colors(containerColor = Palette.Error.copy(alpha = 0.25f), focusedContainerColor = Palette.Error),
                                    ) { Text("Remove") }
                                }
                            } else if (state.sources.isNotEmpty()) {
                                OutlinedButton(onClick = { showForm = false; error = null }) { Text("Cancel") }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
                else -> {
                    Column(Modifier.width(640.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("Sources", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
                                Spacer(Modifier.height(4.dp))
                                Text("OK to watch · Hold OK to edit (MAC, URL, name)", color = Palette.Muted, fontSize = 14.sp)
                            }
                            Button(onClick = { startNew(openForm = true) }) { Text("+ Add source") }
                        }
                        Spacer(Modifier.height(20.dp))
                        state.sources.forEach { s ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ListItem(
                                    selected = s.id == state.active?.id,
                                    onClick = { vm.switchSource(s) },
                                    onLongClick = { startEdit(s) },
                                    headlineContent = { Text(s.name) },
                                    supportingContent = {
                                        Text(
                                            when (s) {
                                                is Source.Stalker -> "${s.model} · ${s.mac}" + if (s.serial.isNotBlank()) " · SN ${s.serial}" else ""
                                                is Source.Xtream -> "Xtream · ${s.username}"
                                                is Source.M3u -> "M3U playlist"
                                            },
                                        )
                                    },
                                    trailingContent = {
                                        if (s.id == state.active?.id) MetaPill("ACTIVE", bg = Palette.Accent.copy(alpha = 0.22f), fg = Palette.Accent)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(onClick = { startDuplicate(s) }) { Text("Copy") }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(border = Border.None),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.Accent.copy(alpha = 0.14f) else Color.Transparent,
            focusedContainerColor = Palette.Text,
            contentColor = if (selected) Palette.Accent else Palette.Muted,
            focusedContentColor = Color.Black,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            if (selected) {
                Box(Modifier.width(3.dp).height(16.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Accent))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

@Composable
private fun ModesSettingsPage(vm: AppViewModel, state: UiState) {
    Column(Modifier.width(640.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
        Text("Modes", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
        Spacer(Modifier.height(4.dp))
        Text("Privacy and browsing preferences.", color = Palette.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(22.dp))

        ListItem(
            selected = state.incognito,
            onClick = { vm.toggleIncognito() },
            leadingContent = {
                IncognitoIcon(
                    color = if (state.incognito) Palette.AccentWarm else Palette.Muted,
                    modifier = Modifier.width(20.dp).height(20.dp),
                )
            },
            headlineContent = { Text("Incognito mode") },
            supportingContent = {
                Text(
                    if (state.incognito) "Active — nothing is recorded. Click the icon in the top bar or here to disable."
                    else "Off — watched titles and resume positions are saved.",
                )
            },
            trailingContent = {
                MetaPill(
                    text = if (state.incognito) "ON" else "OFF",
                    bg = if (state.incognito) Palette.AccentWarm else Palette.PanelHi,
                    fg = if (state.incognito) Color.White else Palette.Muted,
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        ListItem(
            selected = false,
            onClick = vm::toggleVodListMode,
            headlineContent = { Text("Video Club view") },
            supportingContent = { Text("Choose between the Netflix-style poster grid or the split preview list.") },
            trailingContent = {
                MetaPill(
                    text = if (state.vodListMode) "LIST" else "GRID",
                    bg = Palette.PanelHi,
                    fg = Palette.Text,
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        ListItem(
            selected = false,
            onClick = vm::toggleLiveGridMode,
            headlineContent = { Text("Live TV view") },
            supportingContent = { Text("Choose between the channel list or channel cards.") },
            trailingContent = {
                MetaPill(
                    text = if (state.liveGridMode) "GRID" else "LIST",
                    bg = Palette.PanelHi,
                    fg = Palette.Text,
                )
            },
        )
    }
}

/** MAG boxes use the 00:1A:79 prefix; many portals only accept it. */
private fun randomMac(): String =
    "00:1A:79:" + (1..3).joinToString(":") { "%02X".format(Random.nextInt(256)) }

/** Lenient MAC entry for a remote: keep hex digits, uppercase them, insert the colons. */
object MacAddress {
    fun format(input: String): String {
        val hex = input.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(12)
        val pairs = hex.chunked(2).joinToString(":")
        // Typing "00:1A:7" should read naturally, and a trailing colon lets a just-finished pair stand alone.
        return if (hex.length in 2..10 && hex.length % 2 == 0 && input.endsWith(":")) "$pairs:" else pairs
    }

    fun isValid(mac: String): Boolean = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(mac)
}
