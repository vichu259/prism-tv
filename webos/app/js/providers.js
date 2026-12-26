(function () {
  "use strict";

  const STB_MODELS = ["MAG250", "MAG254", "MAG256", "MAG322", "MAG324", "MAG349", "MAG351", "MAG352", "MAG420", "MAG424", "MAG520", "MAG524"];

  function stbProfile(model) {
    const m = (model || "MAG424").trim().toUpperCase();
    if (m === "MAG250") {
      return {
        model: m,
        userAgent: "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3",
        ver: "ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.6.2; API Version: JS API version: 343",
        imageVersion: "218",
        hwVersion: "1.7-BD-00",
      };
    }
    return {
      model: m,
      userAgent: "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 4 rev: 2116 Mobile Safari/533.3",
      ver: "ImageDescription: 2.20.02-pub-" + m.replace(/^MAG/, "") + "; ImageDate: Mon Jun 21 12:00:00 UTC 2021; PORTAL version: 5.6.2; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x58c",
      imageVersion: "220",
      hwVersion: "1.7-BD-00",
    };
  }

  function normalizeBase(raw) {
    let s = (raw || "").trim().replace(/\/+$/, "");
    if (!/^https?:\/\//i.test(s)) s = "http://" + s;
    return s;
  }

  function stalkerCandidates(portal) {
    const base = normalizeBase(portal).replace(/\/index\.html$/i, "").replace(/\/+$/, "");
    const set = new Set();
    if (base.endsWith("/c")) {
      const root = base.slice(0, -2);
      set.add(root + "/server/load.php");
      set.add(root + "/portal.php");
      set.add(root + "/stalker_portal/server/load.php");
    }
    if (base.endsWith(".php")) set.add(base);
    set.add(base + "/portal.php");
    set.add(base + "/server/load.php");
    set.add(base + "/stalker_portal/server/load.php");
    return Array.from(set);
  }

  function stripCmd(cmd) {
    const t = (cmd || "").trim();
    const sp = t.indexOf(" ");
    return sp > 0 && !t.startsWith("http") ? t.slice(sp + 1).trim() : t;
  }

  function cleanDisplayName(name) {
    return (name || "")
      .replace(/^\s*(?:[A-Z]{2,4}\s*[-:|]\s*)+/i, "")
      .replace(/\s*\(\d{4}\)\s*$/, "")
      .trim() || name || "Untitled";
  }

  function groupCategories(cats) {
    const map = new Map();
    for (const c of cats) {
      const m = c.title.match(/^([A-Za-z0-9 &+]{2,20})\s*[|:\-–—\/]\s*(.+)$/);
      const groupTitle = m ? m[1].trim() : c.title;
      const label = m ? m[2].trim() : c.title;
      const key = "grp_" + groupTitle.toUpperCase();
      if (!map.has(key)) map.set(key, { id: key, title: groupTitle, items: [] });
      map.get(key).items.push({ category: c, label });
    }
    return Array.from(map.values()).map((g) => ({
      id: g.id,
      title: g.title,
      items: g.items,
      single: g.items.length === 1,
    }));
  }

  class StalkerProvider {
    constructor(source) {
      this.source = source;
      this.hasVod = true;
      this.mac = (source.mac || "").trim().toUpperCase();
      this.profile = stbProfile(source.model);
      this.portalUrl = normalizeBase(source.portal) + "/";
      this.endpoint = null;
      this.token = null;
      this.lastReqAt = 0;
    }

    async pace() {
      const wait = 250 - (Date.now() - this.lastReqAt);
      if (wait > 0) await new Promise((r) => setTimeout(r, wait));
      this.lastReqAt = Date.now();
    }

    headers() {
      const tz = (Intl.DateTimeFormat().resolvedOptions().timeZone) || "UTC";
      const h = {
        "User-Agent": this.profile.userAgent,
        "X-User-Agent": "Model: " + this.profile.model + "; Link: WiFi",
        Referer: this.portalUrl,
        Cookie: "mac=" + this.mac + "; stb_lang=en; timezone=" + tz,
      };
      if (this.token) h.Authorization = "Bearer " + this.token;
      return h;
    }

    async requestWithFinalUrl(url, params) {
      await this.pace();
      const qs = new URLSearchParams(params);
      qs.set("JsHttpRequest", "1-xml");
      const full = url + "?" + qs.toString();
      const { body, finalUrl } = await window.PrismTransport.getWithFinalUrl(full, this.headers());
      if (/Authorization failed/i.test(body)) {
        const err = new Error("Session expired");
        err.authExpired = true;
        throw err;
      }
      const parsed = JSON.parse(body);
      return { js: parsed.js, finalUrl };
    }

    async ensureSession() {
      if (this.token && this.endpoint) return;
      let lastErr = null;
      const savedEp = localStorage.getItem("prism_ep_" + this.source.id);
      const list = stalkerCandidates(this.source.portal);
      if (savedEp && /^https?:\/\//i.test(savedEp) && !list.includes(savedEp)) list.unshift(savedEp);
      for (const candidate of list) {
        try {
          const { js, finalUrl } = await this.requestWithFinalUrl(candidate, {
            type: "stb",
            action: "handshake",
            token: "",
          });
          const tok = js && js.token;
          if (tok) {
            this.endpoint = finalUrl;
            try { localStorage.setItem("prism_ep_" + this.source.id, finalUrl); } catch (_) {}
            try {
              const u = new URL(finalUrl);
              this.portalUrl = u.origin + "/c/";
            } catch (_) {}
            this.token = tok;
            const prof = (await this.requestWithFinalUrl(this.endpoint, {
              type: "stb",
              action: "get_profile",
              hd: "1",
              ver: this.profile.ver,
              num_banks: "2",
              sn: (this.source.serial || "").trim() || this.mac.replace(/:/g, "").slice(0, 13),
              stb_type: this.profile.model,
              client_type: "STB",
              image_version: this.profile.imageVersion,
              video_out: "hdmi",
              device_id: (this.source.deviceId || "").trim(),
              device_id2: (this.source.deviceId || "").trim(),
              signature: "",
              auth_second_step: "1",
              hw_version: this.profile.hwVersion,
              not_valid_token: "0",
            })).js;
            if (prof && prof.block_msg) {
              this.token = null;
              throw new Error("Portal says: " + String(prof.block_msg).replace(/<[^>]+>/g, " ").trim());
            }
            return;
          }
        } catch (e) {
          if (e.isRateLimited) throw e;
          lastErr = e;
        }
      }
      throw new Error("Couldn't reach the portal" + (lastErr ? " (" + lastErr.message + ")" : ""));
    }

    async call(params) {
      await this.ensureSession();
      try {
        return (await this.requestWithFinalUrl(this.endpoint, params)).js;
      } catch (e) {
        if (e.authExpired) {
          this.token = null;
          await this.ensureSession();
          return (await this.requestWithFinalUrl(this.endpoint, params)).js;
        }
        throw e;
      }
    }

    absUrl(u) {
      if (!u) return null;
      if (/^https?:\/\//i.test(u)) return u;
      try { return new URL(u, this.portalUrl).toString(); } catch (_) { return u; }
    }

    async load() {
      const genres = (await this.call({ type: "itv", action: "get_genres" })) || [];
      const categories = (Array.isArray(genres) ? genres : [])
        .filter((g) => String(g.id) !== "*")
        .map((g) => ({ id: String(g.id), title: (g.title || "Genre").trim() }));
      const raw = await this.call({ type: "itv", action: "get_all_channels" });
      const data = Array.isArray(raw) ? raw : (raw && raw.data) || [];
      const channels = data.map((c, idx) => ({
        id: String(c.id || idx),
        number: Number(c.number) || idx + 1,
        name: (c.name || "").trim() || "Channel " + (idx + 1),
        logo: this.absUrl(c.logo),
        categoryId: String(c.tv_genre_id || ""),
        ref: c.cmd || "",
      }));
      return { categories, channels };
    }

    async resolve(channel) {
      const direct = stripCmd(channel.ref);
      let linked = null;
      let err = null;
      try {
        const js = await this.call({
          type: "itv",
          action: "create_link",
          cmd: channel.ref,
          forced_storage: "undefined",
          disable_ad: "0",
        });
        const cand = stripCmd(js && js.cmd);
        if (/^(https?|rtmp|udp):\/\//i.test(cand)) linked = cand;
      } catch (e) {
        if (e.isRateLimited) throw e;
        err = e;
      }
      const usableDirect = direct && !/:\/\/(localhost|127\.0\.0\.1)/i.test(direct) ? direct : null;
      const url = linked || usableDirect;
      if (!url) throw err || new Error("Portal returned no stream for " + channel.name);
      return { url, userAgent: this.profile.userAgent };
    }

    async nowNext(channel) {
      const js = await this.call({ type: "itv", action: "get_short_epg", ch_id: channel.id, size: "2" });
      const arr = Array.isArray(js) ? js : (js && js.data) || [];
      return arr.map((p) => ({
        title: (p.name || "").trim(),
        startMs: Number(p.start_timestamp || 0) * 1000,
        endMs: Number(p.stop_timestamp || 0) * 1000,
      }));
    }

    async vodCategories() {
      const arr = (await this.call({ type: "vod", action: "get_categories" })) || [];
      return (Array.isArray(arr) ? arr : []).map((c) => ({
        id: String(c.id),
        title: String(c.id) === "*" ? "All" : (c.title || "Category").trim(),
      }));
    }

    async vodPage(categoryId, page, query) {
      const params = {
        type: "vod",
        action: "get_ordered_list",
        p: String(page || 1),
        genre: "*",
        sortby: "added",
        fav: "0",
        category: categoryId || "*",
      };
      if (query && query.trim()) params.search = query.trim();
      const js = await this.call(params);
      const data = (js && js.data) || [];
      const total = Number((js && js.total_items) || data.length);
      const perPage = Math.max(1, Number((js && js.max_page_items) || data.length || 1));
      const items = data.map((v) => ({
        id: String(v.id),
        name: (v.name || "").trim(),
        displayName: cleanDisplayName(v.name),
        poster: this.absUrl(v.screenshot_uri),
        year: v.year && v.year !== "N/A" && v.year !== "0" ? String(v.year) : "",
        rating: v.rating_imdb && v.rating_imdb !== "N/A" && v.rating_imdb !== "0" ? String(v.rating_imdb) : "",
        description: (v.description || "").trim(),
        durationMin: Number(v.time) || 0,
        ref: v.cmd || "",
        isSeries: Boolean((Array.isArray(v.series) && v.series.length > 0) || Number(v.is_series) === 1),
        episodes: Array.isArray(v.series) ? v.series.map(Number) : [],
      }));
      return { items, page: page || 1, totalPages: Math.max(1, Math.ceil(total / perPage)) };
    }

    async vodSeasons(item) {
      const js = await this.call({
        type: "vod",
        action: "get_ordered_list",
        movie_id: item.id,
        p: "1",
        genre: "*",
        category: "*",
        sortby: "added",
        fav: "0",
      });
      const data = (js && js.data) || [];
      const seasons = data
        .filter((d) => d.is_season)
        .map((s, i) => ({ id: String(s.id), name: s.name || "Season " + (i + 1), number: Number(s.season_number) || i + 1 }));
      if (seasons.length > 0) return seasons;
      if (item.episodes && item.episodes.length > 0) {
        return [{ id: "__legacy", name: "Episodes", number: 1 }];
      }
      return [];
    }

    async vodEpisodes(item, season) {
      if (season.id === "__legacy") {
        return (item.episodes || []).map((n) => ({ id: String(n), name: "Episode " + n, number: n, cmd: item.ref }));
      }
      const js = await this.call({
        type: "vod",
        action: "get_ordered_list",
        movie_id: item.id,
        season_id: season.id,
        p: "1",
        genre: "*",
        category: "*",
        sortby: "added",
        fav: "0",
      });
      const data = (js && js.data) || [];
      return data.map((e, i) => ({
        id: String(e.id),
        name: e.name || "Episode " + (i + 1),
        number: Number(e.series_number) || i + 1,
        cmd: e.cmd || "",
      }));
    }

    async resolveVod(item, episode) {
      const cmd = (episode && episode.cmd) || item.ref;
      const params = { type: "vod", action: "create_link", cmd };
      if (episode && episode.id && episode.cmd === item.ref) params.series = String(episode.number);
      let js = await this.call(params);
      let url = stripCmd(js && js.cmd);
      if (!url || /nothing_to_play/i.test(url)) {
        const filesJs = await this.call({
          type: "vod",
          action: "get_ordered_list",
          movie_id: item.id,
          season_id: "0",
          episode_id: episode ? String(episode.id) : "0",
          p: "1",
          genre: "*",
          category: "*",
          sortby: "added",
          fav: "0",
        });
        const file = ((filesJs && filesJs.data) || []).find((f) => f.is_file || f.cmd);
        if (file) {
          const fcmd = file.cmd || "/media/file_" + file.id + ".mpg";
          js = await this.call({ type: "vod", action: "create_link", cmd: fcmd });
          url = stripCmd(js && js.cmd);
        }
      }
      if (!url || !/^https?:\/\//i.test(url)) throw new Error("Portal returned no playable link");
      return { url, userAgent: this.profile.userAgent };
    }
  }

  class XtreamProvider {
    constructor(source) {
      this.source = source;
      this.hasVod = true;
      this.base = normalizeBase(source.server);
      this.vodCache = new Map();
    }
    api(action, extra) {
      const qs = new URLSearchParams({
        username: this.source.username,
        password: this.source.password,
        action,
        ...(extra || {}),
      });
      return this.base + "/player_api.php?" + qs.toString();
    }
    async load() {
      const cats = JSON.parse(await window.PrismTransport.get(this.api("get_live_categories")));
      const streams = JSON.parse(await window.PrismTransport.get(this.api("get_live_streams")));
      return {
        categories: cats.map((c) => ({ id: String(c.category_id), title: c.category_name || "Category" })),
        channels: streams.map((s, i) => ({
          id: String(s.stream_id),
          number: Number(s.num) || i + 1,
          name: (s.name || "").trim(),
          logo: s.stream_icon && /^https?:/.test(s.stream_icon) ? s.stream_icon : null,
          categoryId: String(s.category_id || ""),
          ref: String(s.stream_id),
        })),
      };
    }
    async resolve(channel) {
      return { url: this.base + "/live/" + this.source.username + "/" + this.source.password + "/" + channel.ref + ".m3u8" };
    }
    async nowNext() { return []; }
    async vodCategories() {
      const cats = JSON.parse(await window.PrismTransport.get(this.api("get_vod_categories")));
      return [{ id: "*", title: "All" }, ...cats.map((c) => ({ id: String(c.category_id), title: c.category_name || "Category" }))];
    }
    async vodPage(categoryId, page, query) {
      const key = categoryId || "*";
      if (!this.vodCache.has(key)) {
        const extra = key === "*" ? {} : { category_id: key };
        const arr = JSON.parse(await window.PrismTransport.get(this.api("get_vod_streams", extra)));
        this.vodCache.set(
          key,
          arr.map((v) => ({
            id: String(v.stream_id),
            name: (v.name || "").trim(),
            displayName: cleanDisplayName(v.name),
            poster: v.stream_icon && /^https?:/.test(v.stream_icon) ? v.stream_icon : null,
            year: "",
            rating: v.rating && v.rating !== "0" ? String(v.rating) : "",
            description: "",
            durationMin: 0,
            ref: String(v.stream_id) + "." + (v.container_extension || "mp4"),
            isSeries: false,
            episodes: [],
          }))
        );
      }
      const all = this.vodCache.get(key) || [];
      const q = (query || "").trim().toLowerCase();
      const list = q ? all.filter((x) => x.name.toLowerCase().includes(q)) : all;
      const PAGE = 60;
      const p = page || 1;
      return { items: list.slice((p - 1) * PAGE, p * PAGE), page: p, totalPages: Math.max(1, Math.ceil(list.length / PAGE)) };
    }
    async vodSeasons() { return []; }
    async vodEpisodes() { return []; }
    async resolveVod(item) {
      return { url: this.base + "/movie/" + this.source.username + "/" + this.source.password + "/" + item.ref };
    }
  }

  class M3uProvider {
    constructor(source) {
      this.source = source;
      this.hasVod = false;
    }
    async load() {
      const text = await window.PrismTransport.get(this.source.url);
      const lines = text.split(/\r?\n/);
      const cats = new Map();
      const channels = [];
      let meta = null;
      for (const raw of lines) {
        const line = raw.trim();
        if (!line) continue;
        if (line.startsWith("#EXTINF")) {
          const group = (line.match(/group-title="([^"]*)"/i) || [])[1] || "Channels";
          const logo = (line.match(/tvg-logo="([^"]*)"/i) || [])[1] || null;
          const name = line.slice(line.lastIndexOf(",") + 1).trim() || "Channel";
          meta = { group, logo, name };
        } else if (!line.startsWith("#") && meta) {
          const cid = "m3u_" + meta.group;
          if (!cats.has(cid)) cats.set(cid, { id: cid, title: meta.group });
          channels.push({
            id: "ch_" + channels.length,
            number: channels.length + 1,
            name: meta.name,
            logo: meta.logo,
            categoryId: cid,
            ref: line,
          });
          meta = null;
        }
      }
      return { categories: Array.from(cats.values()), channels };
    }
    async resolve(channel) { return { url: channel.ref }; }
    async nowNext() { return []; }
  }

  window.PrismProviders = {
    STB_MODELS,
    groupCategories,
    create(source) {
      if (source.kind === "xtream") return new XtreamProvider(source);
      if (source.kind === "m3u") return new M3uProvider(source);
      return new StalkerProvider(source);
    },
  };
})();
