package tv.prism.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.prism.app.data.Category
import tv.prism.app.data.CategoryGroup
import tv.prism.app.data.CategoryGroups
import tv.prism.app.data.Channel
import tv.prism.app.data.HistoryEntry
import tv.prism.app.data.HistoryList
import tv.prism.app.data.Lineup
import tv.prism.app.data.LineupCache
import tv.prism.app.data.Programme
import tv.prism.app.data.Provider
import tv.prism.app.data.RecommendationCatalog
import tv.prism.app.data.RecommendationRow
import tv.prism.app.data.RecommendedTitle
import tv.prism.app.data.RemoteSubtitle
import tv.prism.app.data.Source
import tv.prism.app.data.SourceStore
import tv.prism.app.data.SubtitleSearch
import tv.prism.app.data.VodEpisode
import tv.prism.app.data.VodItem
import tv.prism.app.data.VodSeason
import tv.prism.app.player.PlayerManager

enum class Screen { Setup, Home, Player, VodPlayer }

enum class Section { Home, Live, Vod }

/** State for the online subtitle search & download side panel. */
data class SubtitleDownloadState(
    val queryTitle: String = "",
    val rawTitle: String = "",
    val videoInfoLine: String = "",
    val videoFps: Float = 0f,
    val searching: Boolean = false,
    val downloadingId: String? = null,
    val results: List<RemoteSubtitle> = emptyList(),
    val downloadedIds: Set<String> = emptySet(),
    val error: String? = null,
)

/** Progress state for batch-downloading subtitles for all episodes in a season. */
data class SeasonSubtitleState(
    val seasonId: String = "",
    val running: Boolean = false,
    val language: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val succeeded: Int = 0,
    val message: String? = null,
)

/** Video Club browsing state. */
data class VodState(
    val categories: List<Category> = emptyList(),
    /** Categories grouped by language for the rail, and which groups are open. */
    val groups: List<CategoryGroup> = emptyList(),
    val expanded: Set<String> = emptySet(),
    val categoryId: String? = null,
    val query: String = "",
    val items: List<VodItem> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    /** The movie/show whose detail page is open, and its seasons once known (empty = movie). */
    val selected: VodItem? = null,
    /** The last title opened, so the grid can put focus back on it after the detail page closes. */
    val lastOpenedId: String? = null,
    /** Category the open title was picked from; decides Series vs TV shows on Home. */
    val openedCategory: String? = null,
    val detailLoading: Boolean = false,
    val seasons: List<VodSeason> = emptyList(),
    val season: VodSeason? = null,
    val episodes: List<VodEpisode> = emptyList(),
    val episodesLoading: Boolean = false,
    /** What's playing in the movie player; season/episode are null for a movie. */
    val playing: VodItem? = null,
    val playingSeason: VodSeason? = null,
    val playingEpisode: VodEpisode? = null,
    /** The season's episode list at the time playback started, for next/previous. */
    val playingEpisodes: List<VodEpisode> = emptyList(),
)

data class UiState(
    val screen: Screen = Screen.Setup,
    val sources: List<Source> = emptyList(),
    val active: Source? = null,
    val loading: Boolean = false,
    val loadError: String? = null,
    val lineup: Lineup = Lineup(emptyList(), emptyList()),
    val categories: List<Category> = emptyList(),
    /** Live categories grouped by language, and which groups are open in the rail. */
    val groups: List<CategoryGroup> = emptyList(),
    val expanded: Set<String> = emptySet(),
    val categoryId: String = ALL,
    val query: String = "",
    val channels: List<Channel> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val focused: Channel? = null,
    val playing: Channel? = null,
    val epg: Map<String, List<Programme>> = emptyMap(),
    /** Digits typed on the remote while in the player, before the jump fires. */
    val numberEntry: String = "",
    val section: Section = Section.Home,
    /** Watch history for the Home page, most recent first. */
    val history: List<HistoryEntry> = emptyList(),
    /** Video Club as a list instead of a poster grid; Live TV as a channel grid instead of a list. */
    val vodListMode: Boolean = false,
    val liveGridMode: Boolean = false,
    /** Private session: nothing is saved to watch history or resume positions. */
    val incognito: Boolean = false,
    /** Favorite movies/shows ("My list"). */
    val vodFavorites: List<HistoryEntry> = emptyList(),
    /** Streaming platform trending rows shown on Home (Netflix, Prime, Apple TV+, Max, Disney+). */
    val recommendations: List<RecommendationRow> = emptyList(),
    val hasVod: Boolean = false,
    val vod: VodState = VodState(),
) {
    companion object {
        const val ALL = "__all"
        const val FAVORITES = "__fav"
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SourceStore(app)
    private val cache = LineupCache(app)
    val player = PlayerManager(app)

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /** Resolve-stage errors (portal refused the link); player errors come from [PlayerManager.error]. */
    val playError = MutableStateFlow<String?>(null)

    private val _subtitleDownload = MutableStateFlow(SubtitleDownloadState())
    val subtitleDownload: StateFlow<SubtitleDownloadState> = _subtitleDownload.asStateFlow()
    private var subtitleJob: Job? = null

    private val _seasonSubtitles = MutableStateFlow(SeasonSubtitleState())
    val seasonSubtitles: StateFlow<SeasonSubtitleState> = _seasonSubtitles.asStateFlow()
    private var seasonSubJob: Job? = null

    private val providers = HashMap<String, Provider>()
    private var provider: Provider? = null
    private var previewJob: Job? = null
    private var numberJob: Job? = null
    private var vodJob: Job? = null
    private val epgFetchedAt = HashMap<String, Long>()

    init {
        val sources = store.sources()
        val active = store.activeSource()
        _ui.update {
            it.copy(
                sources = sources, active = active, screen = if (active == null) Screen.Setup else Screen.Home,
                vodListMode = store.vodListMode, liveGridMode = store.liveGridMode, incognito = store.incognito,
            )
        }
        active?.let(::loadSource)
        loadRecommendations()
    }

    private fun loadRecommendations() {
        viewModelScope.launch {
            val rows = runCatching { RecommendationCatalog.load() }.getOrDefault(emptyList())
            if (rows.isNotEmpty()) _ui.update { it.copy(recommendations = rows) }
        }
    }

    // --- sources -------------------------------------------------------------------------

    fun addSource(source: Source) {
        store.saveSource(source)
        store.setStalkerEndpoint(source.id, null)
        providers.remove(source.id)
        _ui.update { it.copy(sources = store.sources(), active = source, screen = Screen.Home) }
        loadSource(source)
    }

    fun switchSource(source: Source) {
        if (source.id == _ui.value.active?.id && _ui.value.lineup.channels.isNotEmpty() && _ui.value.loadError == null) {
            _ui.update { it.copy(screen = Screen.Home) }
            return
        }
        store.activeSourceId = source.id
        _ui.update { it.copy(active = source, screen = Screen.Home) }
        loadSource(source)
    }

    fun removeSource(source: Source) {
        store.removeSource(source.id)
        providers.remove(source.id)
        val next = store.activeSource()
        _ui.update { it.copy(sources = store.sources(), active = next) }
        if (next == null) {
            player.stop()
            _ui.update { UiState(screen = Screen.Setup) }
        } else loadSource(next)
    }

    fun showSetup() = _ui.update { it.copy(screen = Screen.Setup) }

    /** The ⟳ button: always go back to the portal for a fresh channel list. */
    fun reload() = _ui.value.active?.let { loadSource(it, force = true) }

    private fun loadSource(source: Source, force: Boolean = false) {
        player.stop()
        if (force) {
            providers.remove(source.id)
            store.setStalkerEndpoint(source.id, null)
        }
        provider = providers.getOrPut(source.id) {
            Provider.of(
                source = source,
                cachedEndpoint = store.stalkerEndpoint(source.id),
                onEndpointResolved = { ep -> store.setStalkerEndpoint(source.id, ep) },
            )
        }
        epgFetchedAt.clear()
        _ui.update {
            it.copy(
                loading = true, loadError = null, lineup = Lineup(emptyList(), emptyList()),
                channels = emptyList(), focused = null, playing = null, epg = emptyMap(),
                favorites = store.favorites(source.id), query = "",
                section = Section.Home, hasVod = provider!!.hasVod, vod = VodState(),
                history = store.history(source.id),
                vodFavorites = store.vodFavorites(source.id),
            )
        }
        // Start from the copy on disk; only go to the portal when it's missing, stale or forced.
        val cached = if (force) null else cache.load(source.id)
        cached?.let { applyLineup(source, it.lineup, resume = true) }
        if (cached != null && cached.isFresh()) return

        val p = provider!!
        viewModelScope.launch {
            runCatching { p.load() }
                .onSuccess { lineup ->
                    cache.save(source.id, lineup)
                    if (provider === p) applyLineup(source, lineup, resume = cached == null)
                }
                .onFailure { e ->
                    // A failed background refresh keeps the cached list; only an empty screen shows the error.
                    if (provider === p && cached == null) _ui.update { it.copy(loading = false, loadError = e.message ?: "Couldn't load channels") }
                }
        }
    }

    private fun applyLineup(source: Source, lineup: Lineup, resume: Boolean) {
        val favs = store.favorites(source.id)
        // Drop empty categories: many portals list dozens with nothing in them.
        val used = lineup.channels.mapTo(HashSet()) { it.categoryId }
        val cats = lineup.categories.filter { it.id in used }
        _ui.update {
            val groups = CategoryGroups.group(cats)
            val keep = !resume && (it.categoryId == UiState.ALL || it.categoryId == UiState.FAVORITES ||
                cats.any { c -> c.id == it.categoryId } || groups.any { g -> g.id == it.categoryId })
            val start = if (keep) it.categoryId else if (favs.isNotEmpty()) UiState.FAVORITES else UiState.ALL
            it.copy(loading = false, loadError = null, lineup = lineup, categories = cats, groups = groups, categoryId = start)
        }
        refilter()
        if (resume) {
            // Resume where the viewer left off.
            store.lastChannel(source.id)
                ?.let { id -> lineup.channels.firstOrNull { it.id == id } }
                ?.let(::focus)
        }
    }

    // --- browsing ------------------------------------------------------------------------

    fun selectCategory(id: String) {
        if (_ui.value.categoryId == id) return
        _ui.update { it.copy(categoryId = id) }
        refilter()
    }

    /** OK on a language in the Live rail: open/close it; opening also shows all its channels. */
    fun toggleLiveGroup(group: CategoryGroup) {
        val open = group.id in _ui.value.expanded
        _ui.update { it.copy(expanded = if (open) it.expanded - group.id else it.expanded + group.id) }
        if (!open) selectCategory(if (group.single) group.items.first().category.id else group.id)
    }

    fun toggleVodListMode() {
        store.vodListMode = !_ui.value.vodListMode
        _ui.update { it.copy(vodListMode = !it.vodListMode) }
    }

    fun toggleLiveGridMode() {
        store.liveGridMode = !_ui.value.liveGridMode
        _ui.update { it.copy(liveGridMode = !it.liveGridMode) }
    }

    fun search(query: String) {
        _ui.update { it.copy(query = query) }
        refilter()
    }

    private fun refilter() = _ui.update { s ->
        val q = s.query.trim()
        val base = when (s.categoryId) {
            UiState.ALL -> s.lineup.channels
            UiState.FAVORITES -> s.lineup.channels.filter { it.id in s.favorites }
            else -> s.groups.firstOrNull { it.id == s.categoryId }
                // "All English": every channel in the language's categories.
                ?.let { g -> g.items.mapTo(HashSet()) { it.category.id } }
                ?.let { ids -> s.lineup.channels.filter { it.categoryId in ids } }
                ?: s.lineup.channels.filter { it.categoryId == s.categoryId }
        }
        s.copy(channels = if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) })
    }

    /** Focus moves preview & EPG after a short pause, so scrolling fast doesn't trip portal rate limits (429). */
    fun focus(channel: Channel) {
        _ui.update { it.copy(focused = channel) }
        previewJob?.cancel()
        // Previews only belong on Live TV; elsewhere (Home on startup, say) just remember the channel.
        if (_ui.value.section != Section.Live || _ui.value.screen != Screen.Home) return
        previewJob = viewModelScope.launch {
            delay(PREVIEW_DELAY_MS)
            loadEpg(channel)
            if (_ui.value.playing?.id != channel.id) tune(channel)
        }
    }

    fun toggleFavorite(channel: Channel) {
        val source = _ui.value.active ?: return
        val favs = _ui.value.favorites.toMutableSet().apply { if (!add(channel.id)) remove(channel.id) }
        store.setFavorites(source.id, favs)
        _ui.update { it.copy(favorites = favs) }
        if (_ui.value.categoryId == UiState.FAVORITES) refilter()
    }

    // --- playback ------------------------------------------------------------------------

    fun openPlayer(channel: Channel) {
        previewJob?.cancel()
        _ui.update { it.copy(focused = channel, screen = Screen.Player) }
        if (_ui.value.playing?.id != channel.id) viewModelScope.launch { tune(channel) }
        loadEpg(channel)
    }

    fun closePlayer() {
        // Only Live TV has a preview to keep showing the channel in; elsewhere, stop streaming.
        if (_ui.value.section != Section.Live) {
            player.stop()
            _ui.update { it.copy(playing = null) }
        }
        _ui.update { it.copy(screen = Screen.Home, numberEntry = "") }
    }

    /** Channel up/down within whatever list the viewer is browsing. */
    fun zap(step: Int) {
        val s = _ui.value
        val list = s.channels.ifEmpty { s.lineup.channels }
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == s.playing?.id }.coerceAtLeast(0)
        val next = list[(idx + step).mod(list.size)]
        _ui.update { it.copy(focused = next) }
        viewModelScope.launch { tune(next) }
        loadEpg(next)
    }

    fun typeDigit(d: Int) {
        val entry = (_ui.value.numberEntry + d).takeLast(4)
        _ui.update { it.copy(numberEntry = entry) }
        numberJob?.cancel()
        numberJob = viewModelScope.launch {
            delay(1_500)
            val ch = _ui.value.lineup.channels.firstOrNull { it.number == entry.toInt() }
            _ui.update { it.copy(numberEntry = "") }
            if (ch != null) {
                _ui.update { it.copy(focused = ch) }
                tune(ch)
                loadEpg(ch)
            }
        }
    }

    private suspend fun tune(channel: Channel) {
        val p = provider ?: return
        player.resetPlaybackSpeed()
        _ui.update { it.copy(playing = channel) }
        // Only fullscreen viewing counts as "watched"; browsing previews doesn't.
        if (_ui.value.screen == Screen.Player && !_ui.value.incognito) {
            recordHistory(HistoryEntry(HistoryEntry.liveKey(channel.id), System.currentTimeMillis(), channelId = channel.id))
        }
        playError.value = null
        if (!_ui.value.incognito) _ui.value.active?.let { store.setLastChannel(it.id, channel.id) }
        runCatching { p.resolve(channel) }
            .onSuccess {
                if (_ui.value.playing?.id != channel.id) return@onSuccess
                // A dead link gets one fresh retry before showing an error.
                player.onLinkRejected = {
                    viewModelScope.launch {
                        val fresh = runCatching { p.resolve(channel) }.getOrNull()
                        if (fresh != null && _ui.value.playing?.id == channel.id) player.play(fresh, retry = true)
                        else if (_ui.value.playing?.id == channel.id) playError.value = "This channel isn't available right now"
                    }
                }
                player.play(it)
            }
            .onFailure { e ->
                if (_ui.value.playing?.id == channel.id) {
                    player.stop()
                    playError.value = e.message ?: "Couldn't open channel"
                }
            }
    }

    private var epgBackoffUntilMs = 0L

    private fun loadEpg(channel: Channel) {
        val now = System.currentTimeMillis()
        if (now < epgBackoffUntilMs) return
        val cached = _ui.value.epg[channel.id]
        val stale = cached == null || cached.firstOrNull()?.let { now > it.endMs } == true
        if (!stale && now - (epgFetchedAt[channel.id] ?: 0) < 10 * 60_000) return
        epgFetchedAt[channel.id] = now
        val p = provider ?: return
        viewModelScope.launch {
            val result = runCatching { p.nowNext(channel) }
            if (result.exceptionOrNull() is tv.prism.app.data.RateLimited) {
                epgBackoffUntilMs = System.currentTimeMillis() + 120_000L
                return@launch
            }
            val list = result.getOrDefault(emptyList()).filter { it.endMs > now }
            _ui.update { state ->
                val updated = LinkedHashMap(state.epg).apply {
                    remove(channel.id)
                    put(channel.id, list)
                    while (size > 60) remove(keys.first())
                }
                state.copy(epg = updated)
            }
        }
    }

    // --- sections ------------------------------------------------------------------------

    /** Keep a title's kind once known; otherwise derive it from where it was opened. */
    private fun kindOf(item: VodItem, hasEpisodes: Boolean): String {
        val known = (_ui.value.history + _ui.value.vodFavorites).firstOrNull { it.key == HistoryEntry.vodKey(item.id) }?.kind
        val v = _ui.value.vod
        val fromDetail = if (v.selected?.id == item.id || v.lastOpenedId == item.id) v.openedCategory else null
        return if (fromDetail == null && !known.isNullOrEmpty()) known
        else HistoryEntry.kindFor(fromDetail, hasEpisodes || item.isSeries || v.seasons.isNotEmpty() && v.selected?.id == item.id)
    }

    fun isVodFavorite(item: VodItem) = _ui.value.vodFavorites.any { it.key == HistoryEntry.vodKey(item.id) }

    /** Hold OK on a poster, or the ♥ button on a detail page. */
    fun toggleVodFavorite(item: VodItem) {
        val source = _ui.value.active ?: return
        val key = HistoryEntry.vodKey(item.id)
        val list = if (isVodFavorite(item)) _ui.value.vodFavorites.filterNot { it.key == key }
        else HistoryList.upsert(_ui.value.vodFavorites, HistoryEntry(key, System.currentTimeMillis(), item, kind = kindOf(item, false)))
        store.setVodFavorites(source.id, list)
        _ui.update { it.copy(vodFavorites = list) }
    }

    fun toggleIncognito(): Boolean {
        val next = !_ui.value.incognito
        store.incognito = next
        _ui.update { it.copy(incognito = next) }
        return next
    }

    private fun recordHistory(entry: HistoryEntry) {
        if (_ui.value.incognito) return
        val source = _ui.value.active ?: return
        val list = HistoryList.upsert(_ui.value.history, entry)
        store.setHistory(source.id, list)
        _ui.update { it.copy(history = list) }
    }

    fun removeFromHistory(entry: HistoryEntry) {
        val source = _ui.value.active ?: return
        val list = _ui.value.history.filterNot { it.key == entry.key }
        store.setHistory(source.id, list)
        entry.vod?.let { vod ->
            store.setResumePosition(source.id, resumeKey(vod, entry.episode), 0)
        }
        _ui.update { it.copy(history = list) }
    }

    fun clearHistory() {
        val source = _ui.value.active ?: return
        store.clearAllHistory(source.id)
        _ui.update { it.copy(history = emptyList()) }
    }

    fun channelFor(entry: HistoryEntry): Channel? = entry.channelId?.let { id -> _ui.value.lineup.channels.firstOrNull { it.id == id } }

    /** OK on a Home card: resume the episode/movie, or tune the channel fullscreen. */
    fun playFromHistory(entry: HistoryEntry) {
        channelFor(entry)?.let { openPlayer(it); return }
        val item = entry.vod ?: return
        val season = entry.season
        val episode = entry.episode
        if (season != null && episode != null) {
            // Finished episode: the natural next thing is the following one, which the episode list will give us.
            startVod(item, season, episode, emptyList(), fromStart = entry.finished) { it.resolveEpisode(item, season, episode) }
        } else {
            startVod(item, null, null, emptyList(), fromStart = entry.finished) { it.resolveVod(item) }
        }
    }

    /** Hold OK on a Home card: open the title's detail page in Video Club. */
    fun openFromHistory(entry: HistoryEntry) {
        val item = entry.vod ?: return
        setSection(Section.Vod)
        openVod(item)
    }

    /** OK on a Home recommendation: jump straight to Video Club searching for that title across All categories. */
    fun openRecommendation(rec: RecommendedTitle) {
        if (!_ui.value.hasVod) return
        previewJob?.cancel()
        player.stop()
        val existingCats = _ui.value.vod.categories
        val allId = existingCats.firstOrNull { it.id == "*" || it.id == "__all" }?.id ?: "*"
        _ui.update {
            it.copy(
                section = Section.Vod,
                playing = null,
                vod = it.vod.copy(
                    selected = null,
                    categoryId = allId,
                    query = rec.title,
                    items = emptyList(),
                    page = 0,
                    hasMore = true,
                    error = null,
                ),
            )
        }
        vodJob?.cancel()
        if (existingCats.isEmpty()) {
            val p = provider ?: return
            updateVod { it.copy(loading = true, error = null) }
            vodJob = viewModelScope.launch {
                runCatching { p.vodCategories() }
                    .onSuccess { cats ->
                        val groups = CategoryGroups.group(cats.filter { it.id != "*" })
                        val catId = cats.firstOrNull { it.id == "*" || it.id == "__all" }?.id ?: cats.firstOrNull()?.id ?: "*"
                        updateVod { it.copy(categories = cats, groups = groups, categoryId = catId, loading = false) }
                        fetchVodPage()
                    }
                    .onFailure { e -> updateVod { it.copy(loading = false, error = e.message ?: "Couldn't load the video library") } }
            }
        } else {
            vodJob = viewModelScope.launch { fetchVodPage() }
        }
    }

    fun setSection(section: Section) {
        if (_ui.value.section == section) return
        previewJob?.cancel()
        // Each section owns the player: don't keep a live preview streaming behind the movie grid.
        player.stop()
        _ui.update { it.copy(section = section, playing = null) }
        if (section == Section.Vod && _ui.value.vod.categories.isEmpty()) loadVodCategories()
        // Arriving on Live TV: start the preview for the channel the list is on.
        if (section == Section.Live) _ui.value.focused?.let(::focus)
    }

    // --- Video Club ----------------------------------------------------------------------

    private fun updateVod(f: (VodState) -> VodState) = _ui.update { it.copy(vod = f(it.vod)) }

    private fun loadVodCategories() {
        val p = provider ?: return
        updateVod { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching { p.vodCategories() }
                .onSuccess { cats ->
                    // "All" (id "*") stays a plain entry on top; everything else is grouped by language.
                    val groups = CategoryGroups.group(cats.filter { it.id != "*" })
                    updateVod { it.copy(categories = cats, groups = groups, loading = false) }
                    cats.firstOrNull()?.let { selectVodCategory(it.id) }
                }
                .onFailure { e -> updateVod { it.copy(loading = false, error = e.message ?: "Couldn't load the video library") } }
        }
    }

    fun selectVodCategory(id: String) {
        if (_ui.value.vod.categoryId == id && _ui.value.vod.query.isBlank() && _ui.value.vod.items.isNotEmpty()) return
        updateVod { it.copy(categoryId = id, query = "", items = emptyList(), page = 0, hasMore = true) }
        loadMoreVod()
    }

    /** OK on a language in the Video Club rail: open/close it, loading its first category on open. */
    fun toggleVodGroup(group: CategoryGroup) {
        val open = group.id in _ui.value.vod.expanded
        updateVod { it.copy(expanded = if (open) it.expanded - group.id else it.expanded + group.id) }
        if (!open) selectVodCategory(group.items.first().category.id)
    }

    fun searchVod(query: String) {
        updateVod { it.copy(query = query, items = emptyList(), page = 0, hasMore = true) }
        vodJob?.cancel()
        // Debounce: wait until typing pauses before asking the portal.
        vodJob = viewModelScope.launch { delay(600); fetchVodPage() }
    }

    /** Called as the grid nears its end. */
    fun loadMoreVod() {
        val v = _ui.value.vod
        if (v.loading || !v.hasMore) return
        vodJob?.cancel()
        vodJob = viewModelScope.launch { fetchVodPage() }
    }

    private suspend fun fetchVodPage() {
        val p = provider ?: return
        val v = _ui.value.vod
        val cat = v.categoryId ?: return
        val next = v.page + 1
        updateVod { it.copy(loading = true, error = null) }
        runCatching { p.vodPage(cat, next, v.query.takeIf { it.isNotBlank() }) }
            .onSuccess { page ->
                updateVod {
                    // Ignore a page that belongs to a category/search the viewer already left.
                    if (it.categoryId != cat || it.query != v.query) it.copy(loading = false)
                    else it.copy(items = it.items + page.items, page = next, hasMore = page.hasMore && page.items.isNotEmpty(), loading = false)
                }
            }
            .onFailure { e -> updateVod { it.copy(loading = false, hasMore = false, error = e.message ?: "Couldn't load titles") } }
    }

    private var detailJob: Job? = null

    /** Open a title's detail page; for shows, fetch the seasons and the first season's episodes. */
    fun openVod(item: VodItem) {
        val p = provider ?: return
        updateVod {
            val cat = if (it.query.isBlank()) it.categories.firstOrNull { c -> c.id == it.categoryId }?.title else null
            it.copy(selected = item, lastOpenedId = item.id, openedCategory = cat, detailLoading = true, seasons = emptyList(), season = null, episodes = emptyList())
        }
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            val seasons = runCatching { p.vodSeasons(item) }.getOrDefault(emptyList())
            updateVod { if (it.selected?.id != item.id) it else it.copy(detailLoading = false, seasons = seasons) }
            // Reopen on the season the viewer was last watching.
            val lastSeason = lastEpisodeOf(item)?.first
            (seasons.firstOrNull { it.id == lastSeason } ?: seasons.firstOrNull())?.let { selectSeason(it) }
        }
    }

    fun selectSeason(season: VodSeason) {
        val p = provider ?: return
        val item = _ui.value.vod.selected ?: return
        if (_ui.value.vod.season?.id == season.id && _ui.value.vod.episodes.isNotEmpty()) return
        updateVod { it.copy(season = season, episodes = emptyList(), episodesLoading = true) }
        viewModelScope.launch {
            val eps = runCatching { p.vodEpisodes(item, season) }.getOrDefault(emptyList())
            updateVod { if (it.season?.id != season.id) it else it.copy(episodes = eps, episodesLoading = false) }
        }
    }

    fun closeVod() {
        detailJob?.cancel()
        seasonSubJob?.cancel()
        _seasonSubtitles.value = SeasonSubtitleState()
        updateVod { it.copy(selected = null, seasons = emptyList(), season = null, episodes = emptyList()) }
    }

    /** (seasonId, episodeId) last played for a show. */
    fun lastEpisodeOf(item: VodItem): Pair<String, String>? = _ui.value.active?.let { store.lastEpisode(it.id, item.id) }

    fun resumeMs(item: VodItem, episode: VodEpisode? = null): Long =
        _ui.value.active?.let { store.resumePosition(it.id, resumeKey(item, episode)) } ?: 0

    /** Play a movie. */
    fun playVod(item: VodItem, fromStart: Boolean = false) =
        startVod(item, null, null, emptyList(), fromStart) { it.resolveVod(item) }

    /** Play an episode of the season currently shown on the detail page. */
    fun playEpisode(item: VodItem, season: VodSeason, episode: VodEpisode, fromStart: Boolean = false) {
        val list = _ui.value.vod.episodes.takeIf { _ui.value.vod.season?.id == season.id } ?: _ui.value.vod.playingEpisodes
        startVod(item, season, episode, list, fromStart) { it.resolveEpisode(item, season, episode) }
    }

    fun retryLive() {
        val ch = _ui.value.playing ?: return
        viewModelScope.launch { tune(ch) }
    }

    fun retryVod() {
        val v = _ui.value.vod
        val item = v.playing ?: return
        val season = v.playingSeason
        val episode = v.playingEpisode
        if (season != null && episode != null) {
            startVod(item, season, episode, v.playingEpisodes, fromStart = false) { it.resolveEpisode(item, season, episode) }
        } else {
            startVod(item, null, null, emptyList(), fromStart = false) { it.resolveVod(item) }
        }
    }

    fun nextEpisodeOfPlaying(): VodEpisode? {
        val v = _ui.value.vod
        val ep = v.playingEpisode ?: return null
        val idx = v.playingEpisodes.indexOfFirst { it.id == ep.id }
        return if (idx >= 0) v.playingEpisodes.getOrNull(idx + 1) else null
    }

    private fun startVod(
        item: VodItem, season: VodSeason?, episode: VodEpisode?, episodes: List<VodEpisode>, fromStart: Boolean,
        resolve: suspend (Provider) -> tv.prism.app.data.Stream,
    ) {
        val p = provider ?: return
        val start = if (fromStart) 0 else resumeMs(item, episode)
        val source = _ui.value.active
        if (!_ui.value.incognito && source != null && season != null && episode != null) {
            store.setLastEpisode(source.id, item.id, season.id, episode.id)
        }
        updateVod { it.copy(playing = item, playingSeason = season, playingEpisode = episode, playingEpisodes = episodes) }
        val previous = _ui.value.history.firstOrNull { it.key == HistoryEntry.vodKey(item.id) }
        if (!_ui.value.incognito) recordHistory(
            HistoryEntry(
                HistoryEntry.vodKey(item.id), System.currentTimeMillis(), item, season, episode, start,
                // Same episode/movie as before: keep its known duration so the progress bar stays right.
                durationMs = previous?.takeIf { it.episode?.id == episode?.id }?.durationMs ?: 0,
                kind = kindOf(item, season != null),
            ),
        )
        // Started from Home there's no episode list yet; fetch it so CH+/CH− work.
        if (season != null && episodes.isEmpty()) viewModelScope.launch {
            val eps = runCatching { provider?.vodEpisodes(item, season) }.getOrNull().orEmpty()
            updateVod { if (it.playing?.id == item.id && it.playingSeason?.id == season.id) it.copy(playingEpisodes = eps) else it }
        }
        val subKey = resumeKey(item, episode)
        playError.value = null
        _ui.update { it.copy(screen = Screen.VodPlayer) }
        viewModelScope.launch {
            val cachedTracks = SubtitleSearch.loadCachedTracks(getApplication(), subKey)
            player.setExternalSubtitles(cachedTracks)
            runCatching { resolve(p) }
                .onSuccess { stream ->
                    if (_ui.value.vod.playing?.id != item.id || _ui.value.vod.playingEpisode?.id != episode?.id) return@onSuccess
                    // Expired VOD token (403/404/410) after a long pause gets one silent fresh link at the same spot.
                    player.onLinkRejected = {
                        viewModelScope.launch {
                            val resumeAt = player.player.currentPosition.coerceAtLeast(start)
                            val fresh = runCatching { resolve(p) }.getOrNull()
                            if (fresh != null && _ui.value.vod.playing?.id == item.id && _ui.value.vod.playingEpisode?.id == episode?.id) {
                                player.play(fresh, startMs = resumeAt, retry = true)
                            } else if (_ui.value.vod.playing?.id == item.id) {
                                playError.value = "This video isn't available right now"
                            }
                        }
                    }
                    player.play(stream, start)
                }
                .onFailure { e -> playError.value = e.message ?: "Couldn't open ${item.name}" }
        }
    }

    fun downloadedSubtitleCount(item: VodItem, episode: VodEpisode? = null): Int =
        SubtitleSearch.cachedAll(getApplication(), resumeKey(item, episode)).size

    fun searchSubtitles(
        item: VodItem,
        season: VodSeason? = null,
        episode: VodEpisode? = null,
        customQuery: String? = null,
    ) {
        val rawInput = customQuery?.trim()?.takeIf { it.isNotEmpty() } ?: item.displayName
        // Allow overriding Season/Episode right inside the custom search box (e.g. "Jujutsu Kaisen S01E05" or "S2E1").
        val seMatch = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})\b""").find(rawInput)
        val effSeason = seMatch?.groupValues?.get(1)?.toIntOrNull() ?: season?.number
        val effEpisode = seMatch?.groupValues?.get(2)?.toIntOrNull() ?: episode?.number
        val rawSearch = if (seMatch != null) rawInput.replace(seMatch.value, " ").replace(Regex("""\s+"""), " ").trim() else rawInput
        val (clean, _) = SubtitleSearch.cleanTitle(rawSearch, if (customQuery == null) item.year else "")
        val label = clean + if (effSeason != null && effEpisode != null && effSeason > 0 && effEpisode > 0) {
            " S%02dE%02d".format(java.util.Locale.US, effSeason, effEpisode)
        } else ""
        val key = resumeKey(item, episode)
        val alreadyIds = SubtitleSearch.cachedIds(getApplication(), key)
        val info = player.currentVideoInfo()
        val infoLine = buildString {
            val parts = mutableListOf<String>()
            info?.summary()?.takeIf { it.isNotBlank() }?.let { parts += it }
            if (info == null && item.durationMin > 0) {
                parts += if (item.durationMin >= 60) "${item.durationMin / 60}h ${item.durationMin % 60}m" else "${item.durationMin}m"
            }
            if (item.year.isNotBlank() && item.year !in item.name) parts += item.year
            append(parts.joinToString("  ·  "))
        }
        val fps = info?.fps ?: 0f
        subtitleJob?.cancel()
        _subtitleDownload.value = SubtitleDownloadState(
            queryTitle = label,
            rawTitle = item.name,
            videoInfoLine = infoLine,
            videoFps = fps,
            searching = true,
            downloadedIds = alreadyIds,
        )
        subtitleJob = viewModelScope.launch {
            runCatching {
                SubtitleSearch.search(
                    title = rawSearch,
                    year = if (customQuery == null) item.year else "",
                    season = effSeason,
                    episode = effEpisode,
                    videoFps = fps,
                )
            }
                .onSuccess { list ->
                    _subtitleDownload.value = SubtitleDownloadState(
                        queryTitle = label,
                        rawTitle = item.name,
                        videoInfoLine = infoLine,
                        videoFps = fps,
                        results = list,
                        downloadedIds = SubtitleSearch.cachedIds(getApplication(), key),
                        error = if (list.isEmpty()) "No subtitles found for \"$clean\"" else null,
                    )
                }
                .onFailure { e ->
                    _subtitleDownload.value = SubtitleDownloadState(
                        queryTitle = label,
                        rawTitle = item.name,
                        videoInfoLine = infoLine,
                        videoFps = fps,
                        downloadedIds = alreadyIds,
                        error = e.message ?: "Couldn't search subtitles",
                    )
                }
        }
    }

    fun downloadSubtitle(
        sub: RemoteSubtitle,
        item: VodItem,
        episode: VodEpisode? = null,
        applyNow: Boolean,
        onDone: () -> Unit,
    ) {
        val key = resumeKey(item, episode)
        _subtitleDownload.update { it.copy(downloadingId = sub.id, error = null) }
        viewModelScope.launch {
            runCatching { SubtitleSearch.download(getApplication(), sub, key) }
                .onSuccess { track ->
                    _subtitleDownload.update { it.copy(downloadingId = null, downloadedIds = SubtitleSearch.cachedIds(getApplication(), key)) }
                    if (applyNow) player.addAndSelectExternalSubtitle(track) else player.preferSubtitles(track.language)
                    onDone()
                }
                .onFailure { e ->
                    _subtitleDownload.update { it.copy(downloadingId = null, error = e.message ?: "Download failed") }
                }
        }
    }

    /** Batch-download the best matching subtitle in [langCode] for every episode in [season]. */
    fun downloadSeasonSubtitles(
        item: VodItem,
        season: VodSeason,
        episodes: List<VodEpisode>,
        langCode: String,
        langName: String,
    ) {
        if (episodes.isEmpty()) return
        seasonSubJob?.cancel()
        val seasonNum = season.number.takeIf { it > 0 } ?: 1
        _seasonSubtitles.value = SeasonSubtitleState(
            seasonId = season.id,
            running = true,
            language = langName,
            done = 0,
            total = episodes.size,
            succeeded = 0,
            message = "Looking up ${item.displayName}…",
        )
        seasonSubJob = viewModelScope.launch {
            val imdbId = runCatching { SubtitleSearch.lookupImdbId(item.displayName, item.year, isSeries = true) }.getOrNull()
            if (imdbId == null) {
                _seasonSubtitles.update { it.copy(running = false, message = "Couldn't match show on OpenSubtitles") }
                return@launch
            }
            var ok = 0
            for ((idx, ep) in episodes.withIndex()) {
                val epNum = ep.number.takeIf { it > 0 } ?: (idx + 1)
                _seasonSubtitles.update {
                    it.copy(done = idx, succeeded = ok, message = "Downloading $langName · E$epNum (${idx + 1}/${episodes.size})…")
                }
                val key = resumeKey(item, ep)
                val alreadyHasLang = SubtitleSearch.cachedAll(getApplication(), key).any { it.language == langCode }
                if (alreadyHasLang) {
                    ok++
                    continue
                }
                val match = runCatching { SubtitleSearch.searchByImdbId(imdbId, seasonNum, epNum) }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.langCode == langCode }
                if (match != null) {
                    val saved = runCatching { SubtitleSearch.download(getApplication(), match, key) }.isSuccess
                    if (saved) ok++
                }
                delay(250)
            }
            if (ok > 0) player.preferSubtitles(langCode)
            _seasonSubtitles.update {
                it.copy(
                    running = false,
                    done = episodes.size,
                    succeeded = ok,
                    message = if (ok > 0) "Downloaded $langName subtitles for $ok/${episodes.size} episodes" else "No $langName subtitles found for this season",
                )
            }
        }
    }

    /** Next/previous episode of the show that's playing; no-op for a movie or at either end. */
    fun playAdjacentEpisode(step: Int) {
        val v = _ui.value.vod
        val item = v.playing ?: return
        val season = v.playingSeason ?: return
        val idx = v.playingEpisodes.indexOfFirst { it.id == v.playingEpisode?.id }
        val next = v.playingEpisodes.getOrNull(idx + step) ?: return
        saveVodPosition()
        startVod(item, season, next, v.playingEpisodes, fromStart = false) { it.resolveEpisode(item, season, next) }
    }

    /** Remember where the viewer stopped; near the end counts as finished. */
    fun saveVodPosition() {
        if (_ui.value.incognito) return
        val source = _ui.value.active ?: return
        val v = _ui.value.vod
        val item = v.playing ?: return
        val pos = player.player.currentPosition
        val dur = player.player.duration
        val finished = dur > 0 && pos > dur - 3 * 60_000
        store.setResumePosition(source.id, resumeKey(item, v.playingEpisode), if (finished || pos < 30_000) 0 else pos)
        if (dur > 0 || pos > 0) recordHistory(
            HistoryEntry(
                HistoryEntry.vodKey(item.id), System.currentTimeMillis(), item, v.playingSeason, v.playingEpisode,
                positionMs = if (finished) dur else pos, durationMs = dur.coerceAtLeast(0), finished = finished,
                kind = kindOf(item, v.playingSeason != null),
            ),
        )
    }

    fun closeVodPlayer() {
        saveVodPosition()
        player.stop()
        updateVod { it.copy(playing = null, playingEpisode = null, playingSeason = null) }
        _ui.update { it.copy(screen = Screen.Home) }
    }

    private fun resumeKey(item: VodItem, episode: VodEpisode?) = "vod_${item.id}" + (episode?.let { "_e${it.id}" } ?: "")

    override fun onCleared() {
        player.release()
    }

    private companion object {
        const val PREVIEW_DELAY_MS = 650L
    }
}
