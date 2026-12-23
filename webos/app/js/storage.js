(function () {
  "use strict";

  const MAX_HISTORY = 15;

  function readJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch (_) {
      return fallback;
    }
  }

  function writeJson(key, val) {
    try {
      localStorage.setItem(key, JSON.stringify(val));
    } catch (_) {}
  }

  const PrismStorage = {
    getSources() {
      return readJson("prism_sources", []);
    },
    saveSource(src) {
      const list = this.getSources().filter((s) => s.id !== src.id);
      list.push(src);
      writeJson("prism_sources", list);
      this.setActiveSourceId(src.id);
      return list;
    },
    removeSource(id) {
      const list = this.getSources().filter((s) => s.id !== id);
      writeJson("prism_sources", list);
      if (this.getActiveSourceId() === id) {
        this.setActiveSourceId(list[0] ? list[0].id : null);
      }
      this.clearAllHistory(id);
      localStorage.removeItem("prism_fav_" + id);
      localStorage.removeItem("prism_vodfav_" + id);
      localStorage.removeItem("prism_lastch_" + id);
      return list;
    },
    getActiveSourceId() {
      return localStorage.getItem("prism_active") || null;
    },
    setActiveSourceId(id) {
      if (id) localStorage.setItem("prism_active", id);
      else localStorage.removeItem("prism_active");
    },
    getActiveSource() {
      const all = this.getSources();
      const id = this.getActiveSourceId();
      return all.find((s) => s.id === id) || all[0] || null;
    },

    getFavorites(sourceId) {
      return new Set(readJson("prism_fav_" + sourceId, []));
    },
    setFavorites(sourceId, set) {
      writeJson("prism_fav_" + sourceId, Array.from(set));
    },

    getVodFavorites(sourceId) {
      return readJson("prism_vodfav_" + sourceId, []);
    },
    setVodFavorites(sourceId, list) {
      writeJson("prism_vodfav_" + sourceId, list.slice(0, 60));
    },

    getHistory(sourceId) {
      return readJson("prism_history_" + sourceId, []);
    },
    upsertHistory(sourceId, entry) {
      const list = [entry, ...this.getHistory(sourceId).filter((e) => e.key !== entry.key)].slice(0, MAX_HISTORY);
      writeJson("prism_history_" + sourceId, list);
      return list;
    },
    removeHistory(sourceId, entry) {
      const list = this.getHistory(sourceId).filter((e) => e.key !== entry.key);
      writeJson("prism_history_" + sourceId, list);
      if (entry.vod) {
        this.setResumePosition(sourceId, this.resumeKey(entry.vod.id, entry.episode && entry.episode.id), 0);
      }
      return list;
    },
    clearAllHistory(sourceId) {
      localStorage.removeItem("prism_history_" + sourceId);
      const posPrefix = "prism_pos_" + sourceId + "_";
      const epPrefix = "prism_ep_" + sourceId + "_";
      for (let i = localStorage.length - 1; i >= 0; i--) {
        const k = localStorage.key(i);
        if (k && (k.startsWith(posPrefix) || k.startsWith(epPrefix))) {
          localStorage.removeItem(k);
        }
      }
    },

    resumeKey(vodId, epId) {
      return "vod_" + vodId + (epId ? "_e" + epId : "");
    },
    getResumePosition(sourceId, key) {
      return Number(localStorage.getItem("prism_pos_" + sourceId + "_" + key) || "0") || 0;
    },
    setResumePosition(sourceId, key, ms) {
      const k = "prism_pos_" + sourceId + "_" + key;
      if (ms > 0) localStorage.setItem(k, String(Math.floor(ms)));
      else localStorage.removeItem(k);
    },
    getLastChannel(sourceId) {
      return localStorage.getItem("prism_lastch_" + sourceId) || null;
    },
    setLastChannel(sourceId, chId) {
      localStorage.setItem("prism_lastch_" + sourceId, chId);
    },
    setLastEpisode(sourceId, vodId, seasonId, epId) {
      localStorage.setItem("prism_ep_" + sourceId + "_" + vodId, seasonId + "|" + epId);
    },

    getIncognito() {
      return localStorage.getItem("prism_incognito") === "1";
    },
    setIncognito(v) {
      localStorage.setItem("prism_incognito", v ? "1" : "0");
    },
    getVodListMode() {
      return localStorage.getItem("prism_vod_list") === "1";
    },
    setVodListMode(v) {
      localStorage.setItem("prism_vod_list", v ? "1" : "0");
    },
    getLiveGridMode() {
      return localStorage.getItem("prism_live_grid") === "1";
    },
    setLiveGridMode(v) {
      localStorage.setItem("prism_live_grid", v ? "1" : "0");
    },

    getSubSettings() {
      return Object.assign(
        { size: "normal", style: "boxed", pos: "low" },
        readJson("prism_sub_ui", {})
      );
    },
    setSubSettings(cfg) {
      writeJson("prism_sub_ui", cfg);
    },
    getSubSync(trackId) {
      return readJson("prism_sub_sync_" + trackId, { offsetMs: 0, speed: "auto" });
    },
    setSubSync(trackId, sync) {
      writeJson("prism_sub_sync_" + trackId, sync);
    },
  };

  window.PrismStorage = PrismStorage;
})();
