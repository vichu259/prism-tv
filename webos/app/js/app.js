(function () {
  "use strict";

  const S = window.PrismStorage;
  const P = window.PrismProviders;

  const INCOGNITO_SVG =
    '<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' +
    '<path d="M5 11L7.5 4h9L19 11" fill="currentColor" stroke="none"/>' +
    '<line x1="2" y1="12" x2="22" y2="12"/>' +
    '<circle cx="7.5" cy="17.5" r="3"/>' +
    '<circle cx="16.5" cy="17.5" r="3"/>' +
    '<line x1="10.5" y1="17.5" x2="13.5" y2="17.5"/>' +
    '</svg>';

  function esc(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  function randomMac() {
    const hex = () => Math.floor(Math.random() * 256).toString(16).toUpperCase().padStart(2, "0");
    return "00:1A:79:" + hex() + ":" + hex() + ":" + hex();
  }

  function fmtClock() {
    return new Date().toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  }

  const state = {
    screen: "home", // home | settings
    section: "home", // home | live | vod
    sources: S.getSources(),
    active: S.getActiveSource(),
    providers: new Map(),
    provider: null,

    loading: false,
    loadError: null,
    lineup: { categories: [], channels: [] },
    groups: [],
    expanded: new Set(),
    categoryId: "__all",
    query: "",
    channels: [],
    favorites: new Set(),
    focusedChannel: null,
    epg: new Map(),
    epgBackoffUntil: 0,
    previewTimer: null,
    previewVideoUrl: null,
    previewStatus: "",

    history: [],
    vodFavorites: [],
    recommendations: [],
    incognito: S.getIncognito(),
    vodListMode: S.getVodListMode(),
    liveGridMode: S.getLiveGridMode(),

    vod: {
      categories: [],
      groups: [],
      expanded: new Set(),
      categoryId: "*",
      query: "",
      items: [],
      page: 1,
      totalPages: 1,
      loading: false,
      error: null,
      focusedItem: null,
      selected: null,
      seasons: [],
      season: null,
      episodes: [],
      detailLoading: false,
    },

    settingsTab: "sources", // sources | modes
    settingsFormOpen: false,
    editingSource: null,
    homeHeroEntry: null,
    homeHeroChannel: null,
    homeHeroRec: null,
  };

  let toastTimer = null;
  function toast(msg) {
    const el = document.getElementById("toast");
    if (!el) return;
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.add("hidden"), 2600);
  }

  function activeCategoryTitle(id, fixed, groups, fallback) {
    const f = fixed.find((x) => x[0] === id);
    if (f) return f[1];
    for (const g of groups) {
      if (g.id === id) return "All " + g.title;
      const m = g.items.find((it) => it.category.id === id);
      if (m) return g.single ? g.title : g.title + " · " + m.label;
    }
    return fallback;
  }

  function refilterChannels() {
    let base;
    if (state.categoryId === "__fav") {
      base = state.lineup.channels.filter((c) => state.favorites.has(c.id));
    } else if (state.categoryId === "__all") {
      base = state.lineup.channels;
    } else {
      const grp = state.groups.find((g) => g.id === state.categoryId);
      if (grp) {
        const ids = new Set(grp.items.map((i) => i.category.id));
        base = state.lineup.channels.filter((c) => ids.has(c.categoryId));
      } else {
        base = state.lineup.channels.filter((c) => c.categoryId === state.categoryId);
      }
    }
    const q = state.query.trim().toLowerCase();
    state.channels = q ? base.filter((c) => c.name.toLowerCase().includes(q)) : base;
  }

  async function loadSource(src, force) {
    if (!src) {
      state.screen = "settings";
      state.settingsFormOpen = true;
      render();
      return;
    }
    if (force) state.providers.delete(src.id);
    if (!state.providers.has(src.id)) state.providers.set(src.id, P.create(src));
    state.provider = state.providers.get(src.id);
    state.active = src;
    state.screen = "home";
    state.section = "home";
    state.loading = true;
    state.loadError = null;
    state.favorites = S.getFavorites(src.id);
    state.history = S.getHistory(src.id);
    state.vodFavorites = S.getVodFavorites(src.id);
    state.query = "";
    state.vod = {
      categories: [], groups: [], expanded: new Set(), categoryId: "*", query: "",
      items: [], page: 1, totalPages: 1, loading: false, error: null, focusedItem: null,
      selected: null, seasons: [], season: null, episodes: [], detailLoading: false,
    };
    render();

    try {
      const lineup = await state.provider.load();
      const used = new Set(lineup.channels.map((c) => c.categoryId));
      const cats = lineup.categories.filter((c) => used.has(c.id));
      state.lineup = { categories: cats, channels: lineup.channels };
      state.groups = P.groupCategories(cats);
      state.categoryId = state.favorites.size ? "__fav" : "__all";
      state.loading = false;
      refilterChannels();
      render();
    } catch (e) {
      state.loading = false;
      state.loadError = e.message || "Couldn't load channels";
      render();
    }
  }

  async function loadVodCategoriesIfNeeded() {
    if (!state.provider || !state.provider.hasVod || state.vod.categories.length) return;
    state.vod.loading = true;
    render();
    try {
      const cats = await state.provider.vodCategories();
      state.vod.categories = cats;
      state.vod.groups = P.groupCategories(cats.filter((c) => c.id !== "*"));
      state.vod.categoryId = cats[0] ? cats[0].id : "*";
      await loadVodPage(1, false);
    } catch (e) {
      state.vod.loading = false;
      state.vod.error = e.message || "Couldn't load Video Club";
      render();
    }
  }

  async function loadVodPage(page, append) {
    if (!state.provider) return;
    state.vod.loading = true;
    state.vod.error = null;
    if (!append) state.vod.items = [];
    render();
    try {
      const res = await state.provider.vodPage(state.vod.categoryId, page, state.vod.query);
      state.vod.page = res.page;
      state.vod.totalPages = res.totalPages;
      state.vod.items = append ? state.vod.items.concat(res.items) : res.items;
      state.vod.focusedItem = state.vod.items[0] || null;
      state.vod.loading = false;
      render();
    } catch (e) {
      state.vod.loading = false;
      state.vod.error = e.message || "Couldn't load titles";
      render();
    }
  }

  async function openRecommendation(rec) {
    if (!state.provider || !state.provider.hasVod) return;
    stopPreviewVideo();
    state.section = "vod";
    state.vod.selected = null;
    state.vod.query = rec.title;
    if (!state.vod.categories.length) {
      state.vod.loading = true;
      render();
      try {
        const cats = await state.provider.vodCategories();
        state.vod.categories = cats;
        state.vod.groups = P.groupCategories(cats.filter((c) => c.id !== "*"));
        const allCat = cats.find((c) => c.id === "*" || c.id === "__all") || cats[0];
        state.vod.categoryId = allCat ? allCat.id : "*";
      } catch (e) {
        state.vod.loading = false;
        state.vod.error = e.message || "Couldn't load Video Club";
        render();
        return;
      }
    } else {
      const allCat = state.vod.categories.find((c) => c.id === "*" || c.id === "__all");
      state.vod.categoryId = allCat ? allCat.id : "*";
    }
    await loadVodPage(1, false);
  }

  async function openVodDetail(item) {
    state.section = "vod";
    state.vod.selected = item;
    state.vod.seasons = [];
    state.vod.season = null;
    state.vod.episodes = [];
    state.vod.detailLoading = true;
    render();
    try {
      const seasons = await state.provider.vodSeasons(item);
      state.vod.seasons = seasons;
      state.vod.detailLoading = false;
      if (seasons.length) {
        await selectVodSeason(seasons[0]);
      } else {
        render();
      }
    } catch (_) {
      state.vod.detailLoading = false;
      render();
    }
  }

  async function selectVodSeason(season) {
    state.vod.season = season;
    state.vod.episodes = [];
    render();
    try {
      state.vod.episodes = await state.provider.vodEpisodes(state.vod.selected, season);
      render();
    } catch (_) {}
  }

  async function playLiveChannel(ch) {
    clearTimeout(state.previewTimer);
    stopPreviewVideo();
    toast("Tuning " + ch.name + "…");
    try {
      const stream = await state.provider.resolve(ch);
      if (!state.incognito && state.active) {
        S.setLastChannel(state.active.id, ch.id);
        state.history = S.upsertHistory(state.active.id, {
          key: "live:" + ch.id,
          updatedAt: Date.now(),
          channelId: ch.id,
        });
      }
      window.PrismPlayer.show({
        mode: "live",
        title: ch.name,
        subtitle: "CH " + ch.number,
        stream,
        onZap: (step) => {
          const list = state.channels.length ? state.channels : state.lineup.channels;
          if (!list.length) return;
          const idx = Math.max(0, list.findIndex((x) => x.id === ch.id));
          const next = list[(idx + step + list.length) % list.length];
          playLiveChannel(next);
        },
        onClose: () => render(),
      });
    } catch (e) {
      toast(e.message || "Couldn't open channel");
    }
  }

  async function playVod(item, season, episode, fromStart) {
    toast("Loading " + item.displayName + "…");
    try {
      const stream = await state.provider.resolveVod(item, episode);
      const rKey = S.resumeKey(item.id, episode && episode.id);
      const startMs = fromStart || !state.active ? 0 : S.getResumePosition(state.active.id, rKey);

      if (!state.incognito && state.active) {
        if (season && episode) S.setLastEpisode(state.active.id, item.id, season.id, episode.id);
        state.history = S.upsertHistory(state.active.id, {
          key: "vod:" + item.id,
          updatedAt: Date.now(),
          vod: item,
          season: season || null,
          episode: episode || null,
          positionMs: startMs,
          durationMs: 0,
          finished: false,
        });
      }

      let nextEp = null;
      if (season && episode && state.vod.episodes.length) {
        const idx = state.vod.episodes.findIndex((e) => e.id === episode.id);
        if (idx >= 0) nextEp = state.vod.episodes[idx + 1] || null;
      }

      window.PrismPlayer.show({
        mode: "vod",
        title: item.displayName,
        subtitle: episode ? (season ? season.name + " · " : "") + episode.name : item.year || "",
        stream,
        startMs,
        vodMeta: { item, season, episode, nextEpisode: nextEp },
        onNextEpisode: nextEp ? () => playVod(item, season, nextEp, true) : null,
        onProgress: (posMs, durMs) => {
          if (state.incognito || !state.active) return;
          const finished = durMs > 0 && posMs > durMs - 180000;
          S.setResumePosition(state.active.id, rKey, finished || posMs < 30000 ? 0 : posMs);
          state.history = S.upsertHistory(state.active.id, {
            key: "vod:" + item.id,
            updatedAt: Date.now(),
            vod: item,
            season: season || null,
            episode: episode || null,
            positionMs: finished ? durMs : posMs,
            durationMs: durMs,
            finished,
          });
        },
        onClose: () => render(),
      });
    } catch (e) {
      toast(e.message || "Couldn't play title");
    }
  }

  function stopPreviewVideo() {
    const v = document.getElementById("live-preview-video");
    if (v) {
      try { v.pause(); v.removeAttribute("src"); v.load(); } catch (_) {}
    }
  }

  function scheduleLivePreview(ch) {
    state.focusedChannel = ch;
    clearTimeout(state.previewTimer);
    state.previewTimer = setTimeout(async () => {
      if (state.section !== "live" || state.screen !== "home" || window.PrismPlayer.open) return;
      // Debounced EPG fetch with 2-minute 429 backoff
      if (Date.now() >= state.epgBackoffUntil && state.provider) {
        try {
          const epg = await state.provider.nowNext(ch);
          state.epg.set(ch.id, epg);
          updatePreviewMeta(ch);
        } catch (e) {
          if (e.isRateLimited) state.epgBackoffUntil = Date.now() + 120000;
        }
      }
      // Live preview stream
      const stEl = document.getElementById("preview-status");
      if (stEl) { stEl.textContent = "Loading preview…"; stEl.classList.remove("hidden"); }
      try {
        const stream = await state.provider.resolve(ch);
        if (state.focusedChannel && state.focusedChannel.id !== ch.id) return;
        const url = await window.PrismTransport.proxyStreamUrl(stream.url, stream.userAgent);
        const v = document.getElementById("live-preview-video");
        if (v) {
          v.src = url;
          v.play().catch(() => {});
          if (stEl) stEl.classList.add("hidden");
        }
      } catch (e) {
        if (stEl) { stEl.textContent = e.message || "Preview unavailable"; stEl.classList.remove("hidden"); }
      }
    }, 650);
  }

  function updatePreviewMeta(ch) {
    const titleEl = document.getElementById("preview-ch-name");
    const epgEl = document.getElementById("preview-ch-epg");
    if (titleEl) titleEl.textContent = ch.name;
    const nowList = state.epg.get(ch.id) || [];
    if (epgEl) epgEl.textContent = nowList[0] ? "Now: " + nowList[0].title : "CH " + ch.number + " · OK for fullscreen";
  }

  // --- Modals (History Action + Clear All) --------------------------------------------------

  function closeModal() {
    const m = document.getElementById("modal-root");
    m.innerHTML = "";
    m.classList.add("hidden");
    window.PrismSpatial.focusFirst(document.getElementById("app"));
  }

  function openHistoryActionModal(entry) {
    const m = document.getElementById("modal-root");
    m.classList.remove("hidden");
    const title = entry.vod ? entry.vod.displayName : "History item";
    m.innerHTML =
      '<div class="modal-box">' +
      '  <div style="font-size:26px;font-weight:800;">' + esc(title) + '</div>' +
      '  <div style="font-size:17px;color:var(--muted);">Choose an action</div>' +
      '  <button class="pill-btn primary focusable" id="m-play">' + (entry.finished ? "▶ Play again" : "▶ Resume") + '</button>' +
      '  <button class="pill-btn focusable" id="m-info">More info & episodes</button>' +
      '  <button class="pill-btn danger focusable" id="m-remove">✕ Remove from history</button>' +
      '  <button class="pill-btn focusable" id="m-cancel">Cancel</button>' +
      '</div>';
    m.querySelector("#m-play").onclick = () => { closeModal(); if (entry.vod) playVod(entry.vod, entry.season, entry.episode, entry.finished); };
    m.querySelector("#m-info").onclick = () => { closeModal(); if (entry.vod) openVodDetail(entry.vod); };
    m.querySelector("#m-remove").onclick = () => {
      if (state.active) state.history = S.removeHistory(state.active.id, entry);
      closeModal();
      render();
      toast("Removed from history");
    };
    m.querySelector("#m-cancel").onclick = closeModal;
    window.PrismSpatial.focusFirst(m);
  }

  function openClearAllModal(count) {
    const m = document.getElementById("modal-root");
    m.classList.remove("hidden");
    m.innerHTML =
      '<div class="modal-box">' +
      '  <div style="font-size:26px;font-weight:800;">Clear all watch history?</div>' +
      '  <div style="font-size:18px;color:var(--muted);line-height:1.45;">This removes all ' + count + ' watched item' + (count === 1 ? "" : "s") + ' and saved resume positions for this source.</div>' +
      '  <div style="display:flex;gap:14px;margin-top:10px;">' +
      '    <button class="pill-btn focusable" style="flex:1;" id="m-cancel">Cancel</button>' +
      '    <button class="pill-btn danger focusable" style="flex:1;" id="m-clear">Clear all</button>' +
      '  </div>' +
      '</div>';
    m.querySelector("#m-cancel").onclick = closeModal;
    m.querySelector("#m-clear").onclick = () => {
      if (state.active) {
        S.clearAllHistory(state.active.id);
        state.history = [];
      }
      closeModal();
      render();
      toast("Watch history cleared");
    };
    window.PrismSpatial.focusFirst(m);
  }

  // --- Renderers ----------------------------------------------------------------------------

  function renderHeader(floating) {
    const hasVod = state.provider && state.provider.hasVod;
    return (
      '<header class="header' + (floating ? " floating" : "") + '">' +
      '  <div class="brand"><img src="assets/prism_icon.png" alt="Prism"/><span class="brand-name">PRISM</span></div>' +
      '  <nav class="nav-center">' +
      '    <button class="nav-tab focusable' + (state.section === "home" ? " active" : "") + '" data-nav="home"><span>Home</span><span class="tab-bar"></span></button>' +
      '    <button class="nav-tab focusable' + (state.section === "live" ? " active" : "") + '" data-nav="live"><span>Live TV</span><span class="tab-bar"></span></button>' +
      (hasVod ? '<button class="nav-tab focusable' + (state.section === "vod" ? " active" : "") + '" data-nav="vod"><span>Video Club</span><span class="tab-bar"></span></button>' : '') +
      '  </nav>' +
      '  <div class="header-right">' +
      '    <span class="clock" id="hdr-clock">' + fmtClock() + '</span>' +
      (state.incognito ? '<button class="icon-btn incognito-on focusable" id="hdr-incognito" title="Disable Incognito">' + INCOGNITO_SVG + '</button>' : '') +
      '    <button class="icon-btn focusable" id="hdr-reload" title="Reload">⟳</button>' +
      '    <button class="icon-btn focusable" id="hdr-settings" title="Settings">⚙</button>' +
      '  </div>' +
      '</header>'
    );
  }

  function bindHeaderEvents(root) {
    root.querySelectorAll("[data-nav]").forEach((btn) => {
      btn.onclick = () => {
        stopPreviewVideo();
        state.section = btn.dataset.nav;
        state.vod.selected = null;
        if (state.section === "vod") loadVodCategoriesIfNeeded();
        render();
      };
    });
    const inc = root.querySelector("#hdr-incognito");
    if (inc) inc.onclick = () => {
      state.incognito = false;
      S.setIncognito(false);
      toast("Incognito OFF — watch history resumed");
      render();
    };
    const rel = root.querySelector("#hdr-reload");
    if (rel) rel.onclick = () => loadSource(state.active, true);
    const set = root.querySelector("#hdr-settings");
    if (set) set.onclick = () => {
      stopPreviewVideo();
      state.screen = "settings";
      state.settingsTab = "sources";
      state.settingsFormOpen = state.sources.length === 0;
      render();
    };
  }

  function renderHome(root) {
    const validHist = state.history.filter((e) => e.vod || (e.channelId && state.lineup.channels.some((c) => c.id === e.channelId)));
    const continueRow = validHist.filter((e) => e.vod && !e.finished && e.positionMs > 0);
    const seenRow = validHist.filter((e) => e.vod && (e.finished || !e.positionMs));
    const favVods = state.vodFavorites;
    const favChs = state.lineup.channels.filter((c) => state.favorites.has(c.id));
    const recRows = state.provider && state.provider.hasVod ? state.recommendations : [];

    if (!state.homeHeroEntry && !state.homeHeroChannel && !state.homeHeroRec) {
      state.homeHeroEntry = continueRow[0] || seenRow[0] || favVods[0] || null;
      if (!state.homeHeroEntry) state.homeHeroChannel = favChs[0] || null;
      if (!state.homeHeroEntry && !state.homeHeroChannel && recRows.length) {
        state.homeHeroRec = recRows[0].items[0] || null;
      }
    }

    const hasRows = continueRow.length || seenRow.length || favVods.length || favChs.length || recRows.length;
    if (!hasRows) {
      root.innerHTML =
        renderHeader(true) +
        '<div class="center-msg" style="height:100%;align-items:flex-start;text-align:left;padding:120px 80px;">' +
        '  <div style="background:var(--panel);border:1px solid var(--hairline);border-radius:20px;padding:44px;max-width:780px;">' +
        '    <div class="brand" style="margin-bottom:20px;"><img src="assets/prism_icon.png"/><span class="brand-name">PRISM</span></div>' +
        '    <h1 style="font-size:44px;color:var(--text);">Welcome to Prism</h1>' +
        '    <p style="margin:12px 0 28px;line-height:1.45;">Movies, shows, and live channels you watch will appear here so you can jump right back in.</p>' +
        '    <div style="display:flex;gap:14px;">' +
        '      <button class="pill-btn primary focusable" id="w-live">Browse Live TV</button>' +
        (state.provider && state.provider.hasVod ? '<button class="pill-btn focusable" id="w-vod">Open Video Club</button>' : '') +
        '    </div>' +
        '  </div>' +
        '</div>';
      bindHeaderEvents(root);
      root.querySelector("#w-live").onclick = () => { state.section = "live"; render(); };
      const wv = root.querySelector("#w-vod");
      if (wv) wv.onclick = () => { state.section = "vod"; loadVodCategoriesIfNeeded(); render(); };
      return;
    }

    const heroArt = (state.homeHeroRec && state.homeHeroRec.backdropUrl) ||
      (state.homeHeroEntry && state.homeHeroEntry.vod && state.homeHeroEntry.vod.poster) ||
      (state.homeHeroChannel && state.homeHeroChannel.logo) || "";

    let heroHtml = "";
    if (state.homeHeroRec) {
      const r = state.homeHeroRec;
      heroHtml =
        '<div class="hero-eyebrow"><img src="assets/prism_icon.png"/><span>' + (r.isSeries ? "SERIES" : "FILM") + '</span><span class="meta-pill" style="background:' + esc(r.color) + '44;color:#fff;">' + esc(r.platformBadge) + '</span></div>' +
        '<div class="hero-title">' + esc(r.title) + '</div>' +
        '<div class="hero-meta">' + esc([r.year, r.rating ? "★ " + r.rating : ""].filter(Boolean).join("   ·   ")) + '</div>' +
        (r.description ? '<div class="hero-desc">' + esc(r.description) + '</div>' : '') +
        '<div class="hero-hint" style="color:var(--accent);font-weight:700;">OK  Search in Video Club</div>';
    } else if (state.homeHeroEntry && state.homeHeroEntry.vod) {
      const v = state.homeHeroEntry.vod;
      const pct = state.homeHeroEntry.durationMs > 0 ? Math.min(100, (state.homeHeroEntry.positionMs / state.homeHeroEntry.durationMs) * 100) : 0;
      heroHtml =
        '<div class="hero-eyebrow"><img src="assets/prism_icon.png"/><span>' + (v.isSeries ? "SERIES" : "FILM") + '</span></div>' +
        '<div class="hero-title">' + esc(v.displayName) + '</div>' +
        '<div class="hero-meta">' + esc([v.year, v.rating ? "★ " + v.rating : ""].filter(Boolean).join("   ·   ")) + '</div>' +
        (v.description ? '<div class="hero-desc">' + esc(v.description) + '</div>' : '') +
        (pct > 0 && !state.homeHeroEntry.finished ? '<div class="progress-track"><div class="progress-fill" style="width:' + pct + '%;"></div></div>' : '') +
        '<div class="hero-hint">OK  Play    ·    Hold OK  Options / Remove</div>';
    } else if (state.homeHeroChannel) {
      const c = state.homeHeroChannel;
      heroHtml =
        '<div class="hero-eyebrow"><img src="assets/prism_icon.png"/><span>LIVE TV</span><span class="meta-pill" style="color:var(--live);">● LIVE</span></div>' +
        '<div class="hero-title">' + esc(c.name) + '</div>' +
        '<div class="hero-hint">OK  Watch live    ·    Hold OK  Favorite</div>';
    }

    const posterRowHtml = (id, title, list, showClear) => {
      if (!list.length) return "";
      let h = '<section class="rail-section"><div class="rail-header"><span class="rail-title">' + esc(title) + '</span>' +
        (showClear ? '<button class="pill-btn sm focusable" id="btn-clear-history">Clear all</button>' : '') +
        '</div><div class="rail-row">';
      list.forEach((e, i) => {
        const v = e.vod;
        if (!v) return;
        const pct = e.durationMs > 0 && !e.finished ? Math.min(100, (e.positionMs / e.durationMs) * 100) : 0;
        h += '<button class="poster-card focusable" data-rail="' + id + '" data-idx="' + i + '">' +
          (v.poster ? '<img src="' + esc(v.poster) + '" alt=""/>' : '<div class="poster-fallback">' + esc(v.displayName) + '</div>') +
          (pct > 0 ? '<div class="card-progress"><div class="progress-track"><div class="progress-fill" style="width:' + pct + '%;"></div></div></div>' : '') +
          '</button>';
      });
      h += '</div></section>';
      return h;
    };

    let chRowHtml = "";
    if (favChs.length) {
      chRowHtml = '<section class="rail-section"><div class="rail-header"><span class="rail-title">Favorite Channels</span></div><div class="rail-row">';
      favChs.forEach((c, i) => {
        chRowHtml += '<button class="channel-card focusable" data-favch="' + i + '">' +
          '<span class="meta-pill" style="align-self:flex-start;color:var(--live);">● LIVE</span>' +
          (c.logo ? '<img src="' + esc(c.logo) + '"/>' : '') +
          '<div class="ch-name">' + esc(c.name) + '</div></button>';
      });
      chRowHtml += '</div></section>';
    }

    let recHtml = "";
    recRows.forEach((row, rIdx) => {
      if (!row.items.length) return;
      recHtml += '<section class="rail-section"><div class="rail-header">' +
        '<span style="width:5px;height:22px;border-radius:3px;background:' + esc(row.color) + ';display:inline-block;"></span>' +
        '<span class="rail-title">' + esc(row.title) + '</span></div><div class="rail-row">';
      row.items.forEach((rec, iIdx) => {
        recHtml += '<button class="poster-card focusable" data-rec-row="' + rIdx + '" data-rec-idx="' + iIdx + '">' +
          (rec.posterUrl ? '<img src="' + esc(rec.posterUrl) + '" alt=""/>' : '<div class="poster-fallback">' + esc(rec.title) + '</div>') +
          '</button>';
      });
      recHtml += '</div></section>';
    });

    root.innerHTML =
      '<div class="home-hub">' +
      (heroArt ? '<img class="hero-bg" src="' + esc(heroArt) + '"/><div class="hero-grad-h"></div><div class="hero-grad-v"></div>' : '') +
      renderHeader(true) +
      '<div class="home-content">' +
      '  <div class="hero-details" id="hero-details">' + heroHtml + '</div>' +
      '  <div class="rows-scroll">' +
      posterRowHtml("cont", "Continue Watching", continueRow, validHist.length > 0) +
      posterRowHtml("seen", "Recently Watched", seenRow, !continueRow.length && validHist.length > 0) +
      posterRowHtml("fav", "My List", favVods, false) +
      chRowHtml +
      recHtml +
      '  </div>' +
      '</div></div>';

    bindHeaderEvents(root);
    const clearBtn = root.querySelector("#btn-clear-history");
    if (clearBtn) clearBtn.onclick = () => openClearAllModal(validHist.length);

    const railMap = { cont: continueRow, seen: seenRow, fav: favVods };
    root.querySelectorAll("[data-rail]").forEach((el) => {
      const entry = railMap[el.dataset.rail][Number(el.dataset.idx)];
      el.onfocus = () => {
        state.homeHeroEntry = entry;
        state.homeHeroChannel = null;
        const bg = root.querySelector(".hero-bg");
        if (bg && entry.vod && entry.vod.poster) bg.src = entry.vod.poster;
        const hd = root.querySelector("#hero-details");
        if (hd && entry.vod) {
          const v = entry.vod;
          const pct = entry.durationMs > 0 ? Math.min(100, (entry.positionMs / entry.durationMs) * 100) : 0;
          hd.innerHTML =
            '<div class="hero-eyebrow"><img src="assets/prism_icon.png"/><span>' + (v.isSeries ? "SERIES" : "FILM") + '</span></div>' +
            '<div class="hero-title">' + esc(v.displayName) + '</div>' +
            '<div class="hero-meta">' + esc([v.year, v.rating ? "★ " + v.rating : ""].filter(Boolean).join("   ·   ")) + '</div>' +
            (v.description ? '<div class="hero-desc">' + esc(v.description) + '</div>' : '') +
            (pct > 0 && !entry.finished ? '<div class="progress-track"><div class="progress-fill" style="width:' + pct + '%;"></div></div>' : '') +
            '<div class="hero-hint">OK  Play    ·    Hold OK  Options / Remove</div>';
        }
      };
      el.onclick = () => {
        if (el.dataset.rail === "fav") openVodDetail(entry.vod);
        else playVod(entry.vod, entry.season, entry.episode, entry.finished);
      };
      if (el.dataset.rail === "cont" || el.dataset.rail === "seen") {
        window.PrismSpatial.bindLongClick(el, () => openHistoryActionModal(entry));
      }
    });

    root.querySelectorAll("[data-favch]").forEach((el) => {
      const ch = favChs[Number(el.dataset.favch)];
      el.onclick = () => playLiveChannel(ch);
      window.PrismSpatial.bindLongClick(el, () => toggleChannelFav(ch));
    });

    root.querySelectorAll("[data-rec-row]").forEach((el) => {
      const rec = recRows[Number(el.dataset.recRow)].items[Number(el.dataset.recIdx)];
      el.onfocus = () => {
        state.homeHeroRec = rec;
        state.homeHeroEntry = null;
        state.homeHeroChannel = null;
        const bg = root.querySelector(".hero-bg");
        if (bg && rec.backdropUrl) bg.src = rec.backdropUrl;
        const hd = root.querySelector("#hero-details");
        if (hd) {
          hd.innerHTML =
            '<div class="hero-eyebrow"><img src="assets/prism_icon.png"/><span>' + (rec.isSeries ? "SERIES" : "FILM") + '</span><span class="meta-pill" style="background:' + esc(rec.color) + '44;color:#fff;">' + esc(rec.platformBadge) + '</span></div>' +
            '<div class="hero-title">' + esc(rec.title) + '</div>' +
            '<div class="hero-meta">' + esc([rec.year, rec.rating ? "★ " + rec.rating : ""].filter(Boolean).join("   ·   ")) + '</div>' +
            (rec.description ? '<div class="hero-desc">' + esc(rec.description) + '</div>' : '') +
            '<div class="hero-hint" style="color:var(--accent);font-weight:700;">OK  Search in Video Club</div>';
        }
      };
      el.onclick = () => openRecommendation(rec);
    });
  }

  function toggleChannelFav(ch) {
    if (!state.active) return;
    if (state.favorites.has(ch.id)) state.favorites.delete(ch.id);
    else state.favorites.add(ch.id);
    S.setFavorites(state.active.id, state.favorites);
    if (state.categoryId === "__fav") refilterChannels();
    toast(state.favorites.has(ch.id) ? "Added to Favorites" : "Removed from Favorites");
    render();
  }

  function renderSidebarHtml(fixed, groups, expanded, selectedId, allEntry) {
    let h = '<aside class="sidebar"><div class="sidebar-label">CATEGORIES</div>';
    for (const [id, label] of fixed) {
      h += '<button class="sidebar-item focusable' + (selectedId === id ? " selected" : "") + '" data-cat="' + esc(id) + '"><span class="label">' + esc(label) + '</span></button>';
    }
    for (const g of groups) {
      if (g.single) {
        const c = g.items[0].category;
        h += '<button class="sidebar-item focusable' + (selectedId === c.id ? " selected" : "") + '" data-cat="' + esc(c.id) + '"><span class="label">' + esc(g.title) + '</span></button>';
        continue;
      }
      const open = expanded.has(g.id);
      const inside = selectedId === g.id || g.items.some((i) => i.category.id === selectedId);
      h += '<button class="sidebar-item focusable' + (!open && inside ? " selected" : "") + '" data-grp="' + esc(g.id) + '"><span class="label" style="font-weight:700;">' + esc(g.title) + '</span><span class="trail">' + (open ? "▾" : g.items.length + " ▸") + '</span></button>';
      if (open) {
        if (allEntry) {
          h += '<button class="sidebar-item indent focusable' + (selectedId === g.id ? " selected" : "") + '" data-cat="' + esc(g.id) + '"><span class="label">All ' + esc(g.title) + '</span></button>';
        }
        for (const it of g.items) {
          h += '<button class="sidebar-item indent focusable' + (selectedId === it.category.id ? " selected" : "") + '" data-cat="' + esc(it.category.id) + '"><span class="label">' + esc(it.label) + '</span></button>';
        }
      }
    }
    h += '</aside>';
    return h;
  }

  function renderLive(root) {
    const fixed = [["__fav", "★ Favorites"], ["__all", "All channels"]];
    const catTitle = activeCategoryTitle(state.categoryId, fixed, state.groups, "All channels");

    let listHtml = "";
    if (state.loading) {
      listHtml = '<div class="center-msg">Loading channels…</div>';
    } else if (state.loadError) {
      listHtml = '<div class="center-msg"><div>' + esc(state.loadError) + '</div><button class="pill-btn primary focusable" id="live-retry">Try again</button></div>';
    } else if (!state.channels.length) {
      listHtml = '<div class="center-msg">' + (state.query ? 'No channels match "' + esc(state.query) + '"' : "No channels here") + '</div>';
    } else {
      let col = "";
      if (state.liveGridMode) {
        col = '<div class="channel-col"><div class="channel-grid">';
        state.channels.slice(0, 300).forEach((ch, i) => {
          col += '<button class="channel-tile focusable" data-ch="' + i + '">' +
            (ch.logo ? '<img src="' + esc(ch.logo) + '"/>' : '<div style="font-size:24px;color:var(--muted);">' + ch.number + '</div>') +
            '<div class="ch-title">' + esc(ch.name) + '</div></button>';
        });
        col += '</div></div>';
      } else {
        col = '<div class="channel-col">';
        state.channels.slice(0, 300).forEach((ch, i) => {
          const fav = state.favorites.has(ch.id) ? "★ " : "";
          col += '<button class="channel-row focusable" data-ch="' + i + '">' +
            '<span class="ch-num">' + ch.number + '</span>' +
            (ch.logo ? '<img src="' + esc(ch.logo) + '"/>' : '') +
            '<div class="ch-info"><div class="ch-title">' + fav + esc(ch.name) + '</div></div></button>';
        });
        col += '</div>';
      }
      const fc = state.focusedChannel || state.channels[0];
      listHtml =
        '<div class="live-split">' + col +
        '<div class="preview-pane">' +
        '  <div class="preview-video-box"><video id="live-preview-video" autoplay playsinline></video><div id="preview-status" class="preview-status">Select a channel to preview</div></div>' +
        '  <div id="preview-ch-name" style="font-size:26px;font-weight:800;">' + esc(fc ? fc.name : "") + '</div>' +
        '  <div id="preview-ch-epg" style="font-size:18px;color:var(--muted);">OK for fullscreen · Hold OK to favorite</div>' +
        '</div></div>';
    }

    root.innerHTML =
      renderHeader(false) +
      '<div class="section-body">' +
      renderSidebarHtml(fixed, state.groups, state.expanded, state.categoryId, true) +
      '<div class="content-pane">' +
      '  <div class="toolbar">' +
      '    <input class="search-input" id="live-search" type="text" placeholder="⌕  Search in ' + esc(catTitle) + '" value="' + esc(state.query) + '"/>' +
      (state.query ? '<button class="pill-btn focusable" id="live-clear">✕</button>' : '') +
      '    <button class="pill-btn focusable" id="live-view">' + (state.liveGridMode ? "☰ List" : "▦ Grid") + '</button>' +
      '  </div>' +
      listHtml +
      '</div></div>';

    bindHeaderEvents(root);
    const retry = root.querySelector("#live-retry");
    if (retry) retry.onclick = () => loadSource(state.active, true);
    const sInput = root.querySelector("#live-search");
    sInput.oninput = () => { state.query = sInput.value; refilterChannels(); render(); const inp = document.getElementById("live-search"); if (inp) { inp.focus(); inp.setSelectionRange(inp.value.length, inp.value.length); } };
    const clr = root.querySelector("#live-clear");
    if (clr) clr.onclick = () => { state.query = ""; refilterChannels(); render(); };
    root.querySelector("#live-view").onclick = () => { state.liveGridMode = !state.liveGridMode; S.setLiveGridMode(state.liveGridMode); render(); };

    root.querySelectorAll("[data-cat]").forEach((el) => {
      el.onclick = () => { state.categoryId = el.dataset.cat; refilterChannels(); render(); };
    });
    root.querySelectorAll("[data-grp]").forEach((el) => {
      el.onclick = () => {
        const id = el.dataset.grp;
        if (state.expanded.has(id)) state.expanded.delete(id);
        else { state.expanded.add(id); state.categoryId = id; refilterChannels(); }
        render();
      };
    });
    root.querySelectorAll("[data-ch]").forEach((el) => {
      const ch = state.channels[Number(el.dataset.ch)];
      el.onfocus = () => { updatePreviewMeta(ch); scheduleLivePreview(ch); };
      el.onclick = () => playLiveChannel(ch);
      window.PrismSpatial.bindLongClick(el, () => toggleChannelFav(ch));
    });
  }

  function renderVod(root) {
    const v = state.vod;
    if (v.selected) {
      const item = v.selected;
      const isFav = state.vodFavorites.some((f) => f.key === "vod:" + item.id);
      let epHtml = "";
      if (v.detailLoading) {
        epHtml = '<div style="color:var(--muted);margin-top:20px;">Loading seasons…</div>';
      } else if (v.seasons.length) {
        epHtml += '<div class="season-row">';
        v.seasons.forEach((s, i) => {
          epHtml += '<button class="pill-btn focusable' + (v.season && v.season.id === s.id ? " primary" : "") + '" data-season="' + i + '">' + esc(s.name) + '</button>';
        });
        epHtml += '</div><div class="episode-list">';
        v.episodes.forEach((ep, i) => {
          epHtml += '<button class="episode-row focusable" data-ep="' + i + '"><span>' + esc(ep.name) + '</span><span style="color:var(--accent);">▶ Play</span></button>';
        });
        epHtml += '</div>';
      }
      root.innerHTML =
        renderHeader(false) +
        '<div class="vod-detail">' +
        (item.poster ? '<img class="vod-detail-poster" src="' + esc(item.poster) + '"/>' : '<div class="vod-detail-poster"></div>') +
        '<div class="vod-detail-info">' +
        '  <h1 style="font-size:44px;font-weight:800;">' + esc(item.displayName) + '</h1>' +
        '  <div style="font-size:19px;color:var(--muted);margin:10px 0 18px;">' + esc([item.year, item.rating ? "★ " + item.rating : "", item.durationMin ? item.durationMin + "m" : ""].filter(Boolean).join("   ·   ")) + '</div>' +
        (item.description ? '<p style="font-size:20px;line-height:1.5;color:rgba(255,255,255,0.82);margin-bottom:24px;">' + esc(item.description) + '</p>' : '') +
        '  <div style="display:flex;gap:14px;margin-bottom:22px;">' +
        (!v.seasons.length ? '<button class="pill-btn primary focusable" id="vd-play">▶ Play</button><button class="pill-btn focusable" id="vd-start">Start from beginning</button>' : '') +
        '    <button class="pill-btn focusable" id="vd-fav">' + (isFav ? "♥ In My List" : "♡ Add to My List") + '</button>' +
        '    <button class="pill-btn focusable" id="vd-back">← Back</button>' +
        '  </div>' +
        epHtml +
        '</div></div>';
      bindHeaderEvents(root);
      const pl = root.querySelector("#vd-play");
      if (pl) pl.onclick = () => playVod(item, null, null, false);
      const st = root.querySelector("#vd-start");
      if (st) st.onclick = () => playVod(item, null, null, true);
      root.querySelector("#vd-fav").onclick = () => {
        if (!state.active) return;
        const key = "vod:" + item.id;
        if (isFav) state.vodFavorites = state.vodFavorites.filter((x) => x.key !== key);
        else state.vodFavorites = [{ key, updatedAt: Date.now(), vod: item }, ...state.vodFavorites];
        S.setVodFavorites(state.active.id, state.vodFavorites);
        render();
      };
      root.querySelector("#vd-back").onclick = () => { v.selected = null; render(); };
      root.querySelectorAll("[data-season]").forEach((b) => {
        b.onclick = () => selectVodSeason(v.seasons[Number(b.dataset.season)]);
      });
      root.querySelectorAll("[data-ep]").forEach((b) => {
        b.onclick = () => playVod(item, v.season, v.episodes[Number(b.dataset.ep)], false);
      });
      return;
    }

    const fixed = v.categories.filter((c) => c.id === "*").map((c) => [c.id, c.title]);
    const catTitle = activeCategoryTitle(v.categoryId, fixed, v.groups, "All titles");

    let bodyHtml = "";
    if (v.loading && !v.items.length) {
      bodyHtml = '<div class="center-msg">Loading titles…</div>';
    } else if (v.error && !v.items.length) {
      bodyHtml = '<div class="center-msg">' + esc(v.error) + '</div>';
    } else if (!v.items.length) {
      bodyHtml = '<div class="center-msg">' + (v.query ? 'Nothing matches "' + esc(v.query) + '"' : "Nothing in this category") + '</div>';
    } else if (state.vodListMode) {
      const fi = v.focusedItem || v.items[0];
      let rows = '<div class="vod-list-col">';
      v.items.forEach((it, i) => {
        rows += '<button class="vod-list-row focusable" data-vod="' + i + '">' +
          (it.poster ? '<img class="vod-thumb" src="' + esc(it.poster) + '"/>' : '<div class="vod-thumb"></div>') +
          '<span class="vod-list-name">' + esc(it.displayName) + '</span>' +
          (it.year ? '<span class="vod-list-year">' + esc(it.year) + '</span>' : '') +
          (it.rating ? '<span class="vod-list-rating">★ ' + esc(it.rating) + '</span>' : '') +
          '</button>';
      });
      if (v.page < v.totalPages) rows += '<button class="pill-btn focusable" style="margin:14px auto;display:block;" id="vod-more">Load more…</button>';
      rows += '</div>';
      bodyHtml =
        '<div class="vod-list-split">' + rows +
        '<div class="vod-preview-pane" id="vod-preview-pane">' +
        (fi && fi.poster ? '<img class="vod-preview-bg" id="vp-bg" src="' + esc(fi.poster) + '"/>' : '') +
        '<div class="vod-preview-scrim"></div>' +
        '<div class="vod-preview-body" id="vp-body">' +
        '  <div style="font-size:34px;font-weight:800;">' + esc(fi ? fi.displayName : "") + '</div>' +
        '  <div style="font-size:18px;color:var(--muted);margin:8px 0 12px;">' + esc(fi ? [fi.year, fi.rating ? "★ " + fi.rating : ""].filter(Boolean).join("  ·  ") : "") + '</div>' +
        '  <div style="font-size:18px;color:rgba(255,255,255,0.82);line-height:1.45;">' + esc(fi ? fi.description : "") + '</div>' +
        '</div></div></div>';
    } else {
      const fi = v.focusedItem || v.items[0];
      bodyHtml =
        '<div class="vod-focus-bar"><span class="vod-focus-title" id="vf-title">' + esc(fi ? fi.displayName : "") + '</span>' +
        '<span class="vod-focus-meta" id="vf-meta">' + esc(fi ? [fi.year, fi.rating ? "★ " + fi.rating : ""].filter(Boolean).join("  ·  ") : "") + '</span></div>' +
        '<div class="vod-grid">';
      v.items.forEach((it, i) => {
        bodyHtml += '<button class="poster-card focusable" data-vod="' + i + '">' +
          (it.poster ? '<img src="' + esc(it.poster) + '" alt=""/>' : '<div class="poster-fallback">' + esc(it.displayName) + '</div>') +
          '</button>';
      });
      if (v.page < v.totalPages) bodyHtml += '<button class="pill-btn focusable" id="vod-more" style="grid-column:1/-1;justify-self:center;margin-top:10px;">Load more…</button>';
      bodyHtml += '</div>';
    }

    root.innerHTML =
      renderHeader(false) +
      '<div class="section-body">' +
      renderSidebarHtml(fixed, v.groups, v.expanded, v.categoryId, false) +
      '<div class="content-pane">' +
      '  <div class="toolbar">' +
      '    <input class="search-input" id="vod-search" type="text" placeholder="⌕  Search in ' + esc(catTitle) + '" value="' + esc(v.query) + '"/>' +
      (v.query ? '<button class="pill-btn focusable" id="vod-clear">✕</button>' : '') +
      '    <button class="pill-btn focusable" id="vod-view">' + (state.vodListMode ? "▦ Grid" : "☰ List") + '</button>' +
      '  </div>' +
      bodyHtml +
      '</div></div>';

    bindHeaderEvents(root);
    const sInp = root.querySelector("#vod-search");
    let vodSearchTimer = null;
    sInp.oninput = () => {
      v.query = sInp.value;
      clearTimeout(vodSearchTimer);
      vodSearchTimer = setTimeout(() => loadVodPage(1, false), 420);
    };
    const clr = root.querySelector("#vod-clear");
    if (clr) clr.onclick = () => { v.query = ""; loadVodPage(1, false); };
    root.querySelector("#vod-view").onclick = () => { state.vodListMode = !state.vodListMode; S.setVodListMode(state.vodListMode); render(); };

    root.querySelectorAll("[data-cat]").forEach((el) => {
      el.onclick = () => { v.categoryId = el.dataset.cat; v.query = ""; loadVodPage(1, false); };
    });
    root.querySelectorAll("[data-grp]").forEach((el) => {
      el.onclick = () => {
        const id = el.dataset.grp;
        if (v.expanded.has(id)) v.expanded.delete(id);
        else v.expanded.add(id);
        render();
      };
    });
    root.querySelectorAll("[data-vod]").forEach((el) => {
      const it = v.items[Number(el.dataset.vod)];
      el.onfocus = () => {
        v.focusedItem = it;
        const vt = root.querySelector("#vf-title");
        const vm = root.querySelector("#vf-meta");
        if (vt) vt.textContent = it.displayName;
        if (vm) vm.textContent = [it.year, it.rating ? "★ " + it.rating : ""].filter(Boolean).join("  ·  ");
        const vpBg = root.querySelector("#vp-bg");
        if (vpBg && it.poster) vpBg.src = it.poster;
        const vpBody = root.querySelector("#vp-body");
        if (vpBody) {
          vpBody.innerHTML =
            '<div style="font-size:34px;font-weight:800;">' + esc(it.displayName) + '</div>' +
            '<div style="font-size:18px;color:var(--muted);margin:8px 0 12px;">' + esc([it.year, it.rating ? "★ " + it.rating : ""].filter(Boolean).join("  ·  ")) + '</div>' +
            '<div style="font-size:18px;color:rgba(255,255,255,0.82);line-height:1.45;">' + esc(it.description) + '</div>';
        }
      };
      el.onclick = () => openVodDetail(it);
    });
    const more = root.querySelector("#vod-more");
    if (more) more.onclick = () => loadVodPage(v.page + 1, true);
  }

  function renderSettings(root) {
    const hasSources = state.sources.length > 0;
    let mainHtml = "";

    if (state.settingsTab === "modes" && hasSources) {
      mainHtml =
        '<h1 style="font-size:38px;font-weight:800;">Modes</h1>' +
        '<p style="color:var(--muted);font-size:19px;margin-top:6px;">Privacy and browsing preferences.</p>' +
        '<div class="settings-card-list">' +
        '  <button class="settings-row focusable' + (state.incognito ? " selected" : "") + '" id="set-incognito">' +
        '    <div style="display:flex;align-items:center;gap:16px;">' +
        '      <span style="color:' + (state.incognito ? "var(--accent-warm)" : "var(--muted)") + ';">' + INCOGNITO_SVG + '</span>' +
        '      <div><div style="font-size:22px;font-weight:700;">Incognito mode</div>' +
        '      <div style="font-size:16px;color:var(--muted);margin-top:4px;">' + (state.incognito ? "Active — nothing is recorded. Click the top-bar icon or here to disable." : "Off — watched titles and resume positions are saved.") + '</div></div>' +
        '    </div>' +
        '    <span class="meta-pill" style="background:' + (state.incognito ? "var(--accent-warm)" : "var(--panel-hi)") + ';color:' + (state.incognito ? "#fff" : "var(--muted)") + ';">' + (state.incognito ? "ON" : "OFF") + '</span>' +
        '  </button>' +
        '  <button class="settings-row focusable" id="set-vodmode">' +
        '    <div><div style="font-size:22px;font-weight:700;">Video Club view</div><div style="font-size:16px;color:var(--muted);margin-top:4px;">Poster grid or split cinema showcase list.</div></div>' +
        '    <span class="meta-pill">' + (state.vodListMode ? "LIST" : "GRID") + '</span>' +
        '  </button>' +
        '  <button class="settings-row focusable" id="set-livemode">' +
        '    <div><div style="font-size:22px;font-weight:700;">Live TV view</div><div style="font-size:16px;color:var(--muted);margin-top:4px;">Channel list or channel cards.</div></div>' +
        '    <span class="meta-pill">' + (state.liveGridMode ? "GRID" : "LIST") + '</span>' +
        '  </button>' +
        '</div>';
    } else if (state.settingsFormOpen || !hasSources) {
      const ed = state.editingSource || { kind: "stalker", portal: "", mac: randomMac(), model: "MAG424", serial: "", deviceId: "", server: "", username: "", password: "", url: "", name: "" };
      const isEdit = Boolean(ed.id);
      const kind = ed.kind || "stalker";
      mainHtml =
        '<h1 style="font-size:38px;font-weight:800;">' + (isEdit ? "Edit source" : "Add a source") + '</h1>' +
        '<div style="display:flex;gap:10px;margin:16px 0;">' +
        '  <button class="pill-btn focusable' + (kind === "stalker" ? " primary" : "") + '" data-kind="stalker">Portal (MAC)</button>' +
        '  <button class="pill-btn focusable' + (kind === "xtream" ? " primary" : "") + '" data-kind="xtream">Xtream login</button>' +
        '  <button class="pill-btn focusable' + (kind === "m3u" ? " primary" : "") + '" data-kind="m3u">M3U playlist</button>' +
        '</div>' +
        '<div class="form-box">' +
        (kind === "stalker"
          ? '<div><label class="field-label">Portal URL</label><input class="text-field" id="f-url" placeholder="http://portal.example.com/c/" value="' + esc(ed.portal || "") + '"/></div>' +
            '<div><label class="field-label">MAC Address</label><input class="text-field" id="f-mac" placeholder="00:1A:79:00:00:00" value="' + esc(ed.mac || "") + '"/></div>' +
            '<div style="display:flex;gap:14px;">' +
            '  <div style="flex:1;"><label class="field-label">STB Model</label><input class="text-field" id="f-model" value="' + esc(ed.model || "MAG424") + '"/></div>' +
            '  <div style="flex:1;"><label class="field-label">Serial Number</label><input class="text-field" id="f-serial" value="' + esc(ed.serial || "") + '"/></div>' +
            '</div>' +
            '<div><label class="field-label">Device ID (optional)</label><input class="text-field" id="f-devid" value="' + esc(ed.deviceId || "") + '"/></div>'
          : kind === "xtream"
          ? '<div><label class="field-label">Server URL</label><input class="text-field" id="f-url" placeholder="http://example.com:8080" value="' + esc(ed.server || "") + '"/></div>' +
            '<div><label class="field-label">Username</label><input class="text-field" id="f-user" value="' + esc(ed.username || "") + '"/></div>' +
            '<div><label class="field-label">Password</label><input class="text-field" id="f-pass" type="password" value="' + esc(ed.password || "") + '"/></div>'
          : '<div><label class="field-label">M3U Playlist URL</label><input class="text-field" id="f-url" placeholder="http://example.com/playlist.m3u" value="' + esc(ed.url || "") + '"/></div>') +
        '  <div><label class="field-label">Name (optional)</label><input class="text-field" id="f-name" placeholder="Living room IPTV" value="' + esc(ed.name || "") + '"/></div>' +
        '  <div style="display:flex;gap:12px;margin-top:10px;">' +
        '    <button class="pill-btn primary focusable" id="f-save">' + (isEdit ? "Save changes" : "Save and load channels") + '</button>' +
        (isEdit ? '<button class="pill-btn focusable" id="f-copy">Save as copy</button>' : '') +
        (isEdit ? '<button class="pill-btn danger focusable" id="f-remove">Remove</button>' : '') +
        (hasSources ? '<button class="pill-btn focusable" id="f-cancel">Cancel</button>' : '') +
        '  </div>' +
        '</div>';
    } else {
      mainHtml =
        '<div style="display:flex;justify-content:space-between;align-items:center;max-width:860px;">' +
        '  <div><h1 style="font-size:38px;font-weight:800;">Sources</h1><p style="color:var(--muted);font-size:18px;margin-top:4px;">OK to watch · Hold OK to edit</p></div>' +
        '  <button class="pill-btn primary focusable" id="s-add">+ Add source</button>' +
        '</div>' +
        '<div class="settings-card-list">';
      state.sources.forEach((src, i) => {
        const sub = src.kind === "stalker" ? src.model + " · " + src.mac + (src.serial ? " · SN " + src.serial : "") : src.kind === "xtream" ? "Xtream · " + src.username : "M3U playlist";
        const isAct = state.active && state.active.id === src.id;
        mainHtml +=
          '<div style="display:flex;gap:12px;align-items:center;">' +
          '  <button class="settings-row focusable' + (isAct ? " selected" : "") + '" data-src="' + i + '">' +
          '    <div><div style="font-size:22px;font-weight:700;">' + esc(src.name) + '</div><div style="font-size:16px;color:var(--muted);margin-top:4px;">' + esc(sub) + '</div></div>' +
          (isAct ? '<span class="meta-pill" style="background:rgba(0,229,255,0.2);color:var(--accent);">ACTIVE</span>' : '') +
          '  </button>' +
          '  <button class="pill-btn focusable" data-copy="' + i + '">Copy</button>' +
          '</div>';
      });
      mainHtml += '</div>';
    }

    root.innerHTML =
      '<div class="settings-wrap">' +
      (hasSources
        ? '<aside class="sidebar" style="padding-top:38px;display:flex;flex-direction:column;">' +
          '  <div class="sidebar-label">SETTINGS</div>' +
          '  <button class="sidebar-item focusable' + (state.settingsTab === "sources" ? " selected" : "") + '" id="tab-sources"><span class="label">Sources</span></button>' +
          '  <button class="sidebar-item focusable' + (state.settingsTab === "modes" ? " selected" : "") + '" id="tab-modes"><span class="label">Modes</span></button>' +
          '  <div style="flex:1;"></div>' +
          '  <button class="pill-btn focusable" id="tab-back">← Back</button>' +
          '</aside>'
        : '') +
      '<main class="settings-main">' + mainHtml + '</main></div>';

    if (hasSources) {
      root.querySelector("#tab-sources").onclick = () => { state.settingsTab = "sources"; state.settingsFormOpen = false; render(); };
      root.querySelector("#tab-modes").onclick = () => { state.settingsTab = "modes"; state.settingsFormOpen = false; render(); };
      root.querySelector("#tab-back").onclick = () => { state.screen = "home"; render(); };
    }

    const incBtn = root.querySelector("#set-incognito");
    if (incBtn) incBtn.onclick = () => {
      state.incognito = !state.incognito;
      S.setIncognito(state.incognito);
      toast(state.incognito ? "Incognito ON — watch history paused" : "Incognito OFF — watch history resumed");
      render();
    };
    const vmBtn = root.querySelector("#set-vodmode");
    if (vmBtn) vmBtn.onclick = () => { state.vodListMode = !state.vodListMode; S.setVodListMode(state.vodListMode); render(); };
    const lmBtn = root.querySelector("#set-livemode");
    if (lmBtn) lmBtn.onclick = () => { state.liveGridMode = !state.liveGridMode; S.setLiveGridMode(state.liveGridMode); render(); };

    const addBtn = root.querySelector("#s-add");
    if (addBtn) addBtn.onclick = () => { state.editingSource = null; state.settingsFormOpen = true; render(); };
    root.querySelectorAll("[data-src]").forEach((el) => {
      const src = state.sources[Number(el.dataset.src)];
      el.onclick = () => {
        if (state.active && state.active.id === src.id && state.lineup.channels.length) {
          state.screen = "home";
          render();
        } else {
          S.setActiveSourceId(src.id);
          loadSource(src, false);
        }
      };
      window.PrismSpatial.bindLongClick(el, () => { state.editingSource = Object.assign({}, src); state.settingsFormOpen = true; render(); });
    });
    root.querySelectorAll("[data-copy]").forEach((el) => {
      const src = state.sources[Number(el.dataset.copy)];
      el.onclick = () => {
        const dup = Object.assign({}, src, { id: undefined, name: "" });
        state.editingSource = dup;
        state.settingsFormOpen = true;
        render();
      };
    });

    root.querySelectorAll("[data-kind]").forEach((b) => {
      b.onclick = () => {
        state.editingSource = Object.assign({}, state.editingSource || {}, { kind: b.dataset.kind });
        render();
      };
    });

    const saveForm = (asCopy) => {
      const ed = state.editingSource || { kind: "stalker" };
      const kind = ed.kind || "stalker";
      const rawUrl = (root.querySelector("#f-url") || {}).value || "";
      const rawName = (root.querySelector("#f-name") || {}).value || "";
      if (!rawUrl.trim()) { toast("Enter a URL"); return; }
      const hostName = rawUrl.replace(/^https?:\/\//i, "").split("/")[0].split(":")[0] || kind;
      const id = asCopy || !ed.id ? "src_" + Date.now() : ed.id;
      let src;
      if (kind === "stalker") {
        const mac = ((root.querySelector("#f-mac") || {}).value || "").trim().toUpperCase();
        if (!/^([0-9A-F]{2}:){5}[0-9A-F]{2}$/.test(mac)) { toast("Enter a valid 12-character MAC address"); return; }
        src = {
          id, kind: "stalker", name: rawName.trim() || hostName, portal: rawUrl.trim(), mac,
          model: ((root.querySelector("#f-model") || {}).value || "MAG424").trim(),
          serial: ((root.querySelector("#f-serial") || {}).value || "").trim().toUpperCase(),
          deviceId: ((root.querySelector("#f-devid") || {}).value || "").trim(),
        };
      } else if (kind === "xtream") {
        src = {
          id, kind: "xtream", name: rawName.trim() || hostName, server: rawUrl.trim(),
          username: ((root.querySelector("#f-user") || {}).value || "").trim(),
          password: ((root.querySelector("#f-pass") || {}).value || ""),
        };
      } else {
        src = { id, kind: "m3u", name: rawName.trim() || hostName, url: rawUrl.trim() };
      }
      state.sources = S.saveSource(src);
      state.providers.delete(src.id);
      state.settingsFormOpen = false;
      state.editingSource = null;
      loadSource(src, false);
    };

    const fSave = root.querySelector("#f-save");
    if (fSave) fSave.onclick = () => saveForm(false);
    const fCopy = root.querySelector("#f-copy");
    if (fCopy) fCopy.onclick = () => saveForm(true);
    const fRem = root.querySelector("#f-remove");
    if (fRem) fRem.onclick = () => {
      if (state.editingSource && state.editingSource.id) {
        state.providers.delete(state.editingSource.id);
        state.sources = S.removeSource(state.editingSource.id);
        state.active = S.getActiveSource();
        state.editingSource = null;
        state.settingsFormOpen = state.sources.length === 0;
        render();
      }
    };
    const fCan = root.querySelector("#f-cancel");
    if (fCan) fCan.onclick = () => { state.editingSource = null; state.settingsFormOpen = false; render(); };
  }

  function render() {
    const root = document.getElementById("app");
    if (state.screen === "settings") renderSettings(root);
    else if (state.section === "live") renderLive(root);
    else if (state.section === "vod") renderVod(root);
    else renderHome(root);

    if (!window.PrismPlayer.open && document.getElementById("modal-root").classList.contains("hidden")) {
      window.PrismSpatial.focusFirst(root);
    }
  }

  // Global Back & Media key routing
  window.PrismSpatial.setBackHandler(() => {
    const modal = document.getElementById("modal-root");
    if (!modal.classList.contains("hidden")) { closeModal(); return; }
    if (window.PrismPlayer.open) { window.PrismPlayer.handleBack(); return; }
    if (state.screen === "settings") {
      if (state.settingsFormOpen && state.sources.length) {
        state.settingsFormOpen = false;
        state.editingSource = null;
        render();
      } else if (state.active) {
        state.screen = "home";
        render();
      }
      return;
    }
    if (state.section === "vod" && state.vod.selected) {
      state.vod.selected = null;
      render();
      return;
    }
    if (state.section !== "home") {
      stopPreviewVideo();
      state.section = "home";
      render();
      return;
    }
    if (typeof window.webOS !== "undefined" && window.webOS.platformBack) {
      window.webOS.platformBack();
    }
  });

  window.PrismSpatial.setMediaHandler((code) => window.PrismPlayer.handleMediaKey(code));

  setInterval(() => {
    const el = document.getElementById("hdr-clock");
    if (el) el.textContent = fmtClock();
  }, 15000);

  window.PrismApp = { toast };

  // Signature Prism cinema launch chime via Web Audio API + dismiss splash after 1.55s
  function playLaunchChime() {
    try {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      const ctx = new AC();
      const now = ctx.currentTime + 0.02;
      // Beat 1 & Beat 2 warm sub-bass pulses
      [[0, 65.41, 0.35], [0.26, 65.41, 0.65], [0.26, 130.81, 0.45]].forEach(([off, freq, dur]) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, now + off);
        gain.gain.setValueAtTime(0.001, now + off);
        gain.gain.exponentialRampToValueAtTime(0.28, now + off + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + off + dur);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + off);
        osc.stop(now + off + dur + 0.05);
      });
      // Glass-prism Cadd9 shimmer chord
      [261.63, 392.0, 587.33, 659.25, 783.99].forEach((freq, i) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, now + 0.25);
        gain.gain.setValueAtTime(0.001, now + 0.25);
        gain.gain.exponentialRampToValueAtTime(0.09 / (1 + i * 0.25), now + 0.45);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 1.6);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + 0.25);
        osc.stop(now + 1.65);
      });
      setTimeout(() => { try { ctx.close(); } catch (_) {} }, 1900);
    } catch (_) {}
  }

  playLaunchChime();
  setTimeout(() => {
    const sp = document.getElementById("launch-splash");
    if (sp) {
      sp.classList.add("fade-out");
      setTimeout(() => sp.remove(), 420);
    }
  }, 1450);

  // Boot
  if (window.PrismRecommendations) {
    window.PrismRecommendations.load(false).then((rows) => {
      if (rows && rows.length) {
        state.recommendations = rows;
        if (state.screen === "home" && state.section === "home") render();
      }
    }).catch(() => {});
  }
  if (state.active) loadSource(state.active, false);
  else {
    state.screen = "settings";
    state.settingsFormOpen = true;
    render();
  }
})();
