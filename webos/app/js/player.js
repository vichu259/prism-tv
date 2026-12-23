(function () {
  "use strict";

  const ASPECTS = ["fit", "zoom", "fill"];
  const SPEEDS = [0.75, 1.0, 1.25, 1.5];

  function fmtTime(sec) {
    if (!isFinite(sec) || sec < 0) return "0:00";
    const s = Math.floor(sec);
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const r = s % 60;
    const pad = (n) => String(n).padStart(2, "0");
    return h > 0 ? h + ":" + pad(m) + ":" + pad(r) : m + ":" + pad(r);
  }

  class PrismPlayer {
    constructor() {
      this.root = document.getElementById("player-root");
      this.open = false;
      this.mode = "live"; // live | vod
      this.title = "";
      this.subtitle = "";
      this.stream = null;
      this.vodMeta = null;
      this.onClose = null;
      this.onZap = null;
      this.onNextEpisode = null;
      this.onProgress = null;

      this.video = null;
      this.hudVisible = true;
      this.hudTimer = null;
      this.tickTimer = null;
      this.aspectIdx = 0;
      this.speedIdx = 1;
      this.sheet = null; // null | "subs" | "sync"

      // Subtitles state
      this.subTrack = null; // { id, label, cues }
      this.subOffsetMs = 0;
      this.subSpeed = "auto";
      this.subUi = window.PrismStorage.getSubSettings();
      this.subResults = [];
      this.subLoading = false;
      this.subError = "";
      this.upNextCountdown = 0;
      this.upNextTimer = null;
    }

    async show(opts) {
      this.open = true;
      this.mode = opts.mode || "live";
      this.title = opts.title || "";
      this.subtitle = opts.subtitle || "";
      this.stream = opts.stream;
      this.vodMeta = opts.vodMeta || null;
      this.onClose = opts.onClose || null;
      this.onZap = opts.onZap || null;
      this.onNextEpisode = opts.onNextEpisode || null;
      this.onProgress = opts.onProgress || null;
      this.sheet = null;
      this.subTrack = null;
      this.subResults = [];
      this.subError = "";
      this.aspectIdx = 0;
      this.speedIdx = 1;
      this.hudVisible = true;
      clearInterval(this.upNextTimer);
      this.upNextCountdown = 0;

      this.root.classList.remove("hidden");
      this.render();

      const playUrl = await window.PrismTransport.proxyStreamUrl(this.stream.url, this.stream.userAgent);
      this.video = this.root.querySelector("#main-video");
      this.video.src = playUrl;
      this.video.playbackRate = SPEEDS[this.speedIdx];

      if (opts.startMs && opts.startMs > 5000) {
        this.video.addEventListener(
          "loadedmetadata",
          () => {
            try { this.video.currentTime = opts.startMs / 1000; } catch (_) {}
          },
          { once: true }
        );
      }

      this.video.addEventListener("ended", () => this.handleEnded());
      this.video.addEventListener("error", () => {
        const st = this.root.querySelector("#player-error");
        if (st) {
          st.textContent = "Playback error — press Try again or Back.";
          st.classList.remove("hidden");
        }
      });

      this.video.play().catch(() => {});
      this.startTicks();
      this.pokeHud();
      window.PrismSpatial.focusFirst(this.root);
    }

    close() {
      if (!this.open) return;
      this.saveProgress();
      this.open = false;
      clearInterval(this.tickTimer);
      clearTimeout(this.hudTimer);
      clearInterval(this.upNextTimer);
      if (this.video) {
        try {
          this.video.pause();
          this.video.removeAttribute("src");
          this.video.load();
        } catch (_) {}
      }
      this.root.innerHTML = "";
      this.root.classList.add("hidden");
      if (this.onClose) this.onClose();
    }

    handleBack() {
      if (this.sheet) {
        this.sheet = null;
        this.renderSheet();
        window.PrismSpatial.focusFirst(this.root);
        return;
      }
      this.close();
    }

    handleMediaKey(code) {
      if (!this.open || !this.video) return false;
      if (code === 415) { this.video.play().catch(() => {}); this.pokeHud(); return true; }
      if (code === 19) { this.video.pause(); this.pokeHud(); return true; }
      if (code === 413) { this.close(); return true; }
      if (code === 412 && this.mode === "vod") { this.seekBy(-15); return true; }
      if (code === 417 && this.mode === "vod") { this.seekBy(15); return true; }
      if ((code === 427 || code === 33) && this.mode === "live" && this.onZap) { this.onZap(1); return true; }
      if ((code === 428 || code === 34) && this.mode === "live" && this.onZap) { this.onZap(-1); return true; }
      return false;
    }

    seekBy(sec) {
      if (!this.video || !isFinite(this.video.duration)) return;
      this.video.currentTime = Math.max(0, Math.min(this.video.duration, this.video.currentTime + sec));
      this.pokeHud();
    }

    pokeHud() {
      this.hudVisible = true;
      const hud = this.root.querySelector("#player-hud");
      if (hud) hud.classList.remove("hidden");
      clearTimeout(this.hudTimer);
      if (!this.sheet) {
        this.hudTimer = setTimeout(() => {
          if (this.open && !this.sheet && this.video && !this.video.paused) {
            const h = this.root.querySelector("#player-hud");
            if (h) h.classList.add("hidden");
            this.hudVisible = false;
          }
        }, 5500);
      }
    }

    saveProgress() {
      if (this.mode !== "vod" || !this.video || !this.onProgress) return;
      const posMs = Math.floor((this.video.currentTime || 0) * 1000);
      const durMs = isFinite(this.video.duration) ? Math.floor(this.video.duration * 1000) : 0;
      if (posMs > 0 || durMs > 0) this.onProgress(posMs, durMs);
    }

    handleEnded() {
      this.saveProgress();
      if (this.mode === "vod" && this.onNextEpisode && this.vodMeta && this.vodMeta.nextEpisode) {
        this.upNextCountdown = 10;
        this.renderUpNext();
        clearInterval(this.upNextTimer);
        this.upNextTimer = setInterval(() => {
          this.upNextCountdown--;
          if (this.upNextCountdown <= 0) {
            clearInterval(this.upNextTimer);
            this.onNextEpisode();
          } else {
            this.renderUpNext();
          }
        }, 1000);
      }
    }

    startTicks() {
      clearInterval(this.tickTimer);
      let tickCount = 0;
      this.tickTimer = setInterval(() => {
        if (!this.open || !this.video) return;
        const pos = this.video.currentTime || 0;
        const dur = isFinite(this.video.duration) ? this.video.duration : 0;
        const posEl = this.root.querySelector("#bar-pos");
        const bufEl = this.root.querySelector("#bar-buf");
        const timeEl = this.root.querySelector("#time-label");
        if (posEl && dur > 0) posEl.style.width = Math.min(100, (pos / dur) * 100) + "%";
        if (bufEl && dur > 0 && this.video.buffered && this.video.buffered.length > 0) {
          const bEnd = this.video.buffered.end(this.video.buffered.length - 1);
          bufEl.style.width = Math.min(100, (bEnd / dur) * 100) + "%";
        }
        if (timeEl) {
          timeEl.textContent = this.mode === "live" ? "● LIVE" : fmtTime(pos) + " / " + fmtTime(dur);
        }

        // Update pure-DOM SRT subtitle cue (zero video reload)
        const cueEl = this.root.querySelector("#srt-cue");
        if (cueEl) {
          if (this.subTrack && this.subTrack.cues.length) {
            const scale = window.PrismSubtitles.speedScale(this.subSpeed);
            const lookupMs = (pos * 1000 - this.subOffsetMs) / scale;
            const text = window.PrismSubtitles.findCue(this.subTrack.cues, lookupMs);
            if (text) {
              cueEl.textContent = text;
              cueEl.classList.remove("hidden");
            } else {
              cueEl.classList.add("hidden");
            }
          } else {
            cueEl.classList.add("hidden");
          }
        }

        tickCount++;
        if (tickCount % 40 === 0) this.saveProgress(); // every 10s
      }, 250);
    }

    applySubtitleAppearance() {
      const wrap = this.root.querySelector("#srt-overlay");
      const cue = this.root.querySelector("#srt-cue");
      if (!wrap || !cue) return;
      const posMap = { low: "64px", medium: "120px", high: "210px" };
      const sizeMap = { small: "28px", normal: "38px", large: "48px", xl: "58px" };
      wrap.style.bottom = posMap[this.subUi.pos] || "64px";
      cue.style.fontSize = sizeMap[this.subUi.size] || "38px";
      cue.className = "srt-cue" + (this.subUi.style !== "boxed" ? " style-" + this.subUi.style : "");
      if (!cue.textContent) cue.classList.add("hidden");
    }

    async openSubtitlesSheet() {
      this.sheet = "subs";
      this.renderSheet();
      if (!this.subResults.length && this.vodMeta) {
        this.subLoading = true;
        this.subError = "";
        this.renderSheet();
        try {
          this.subResults = await window.PrismSubtitles.search(
            this.vodMeta.item.displayName,
            Boolean(this.vodMeta.season),
            this.vodMeta.season && this.vodMeta.season.number,
            this.vodMeta.episode && this.vodMeta.episode.number
          );
          if (!this.subResults.length) this.subError = "No online subtitles found for this title.";
        } catch (e) {
          this.subError = e.message || "Subtitle search failed";
        }
        this.subLoading = false;
        this.renderSheet();
      }
      window.PrismSpatial.focusFirst(this.root.querySelector("#side-sheet"));
    }

    async selectOnlineSubtitle(sub) {
      window.PrismApp.toast("Downloading " + sub.langName + " subtitles…");
      try {
        const track = await window.PrismSubtitles.download(sub);
        this.subTrack = track;
        const saved = window.PrismStorage.getSubSync(track.id);
        this.subOffsetMs = saved.offsetMs || 0;
        this.subSpeed = saved.speed || "auto";
        this.sheet = null;
        this.renderSheet();
        this.applySubtitleAppearance();
        window.PrismApp.toast("Subtitles loaded: " + sub.langName);
      } catch (e) {
        window.PrismApp.toast("Subtitle download failed: " + (e.message || ""));
      }
    }

    renderUpNext() {
      let box = this.root.querySelector("#up-next");
      if (!this.upNextCountdown || !this.vodMeta || !this.vodMeta.nextEpisode) {
        if (box) box.remove();
        return;
      }
      if (!box) {
        box = document.createElement("div");
        box.id = "up-next";
        box.className = "up-next-card";
        this.root.appendChild(box);
      }
      const next = this.vodMeta.nextEpisode;
      box.innerHTML =
        '<div style="font-size:15px;color:var(--accent);font-weight:700;letter-spacing:1.5px;">UP NEXT IN ' + this.upNextCountdown + 's</div>' +
        '<div style="font-size:24px;font-weight:800;margin:8px 0 16px;">' + escapeHtml(next.name) + '</div>' +
        '<div style="display:flex;gap:10px;">' +
        '<button class="pill-btn primary focusable" id="upnext-play">▶ Play now</button>' +
        '<button class="pill-btn focusable" id="upnext-cancel">Cancel</button>' +
        '</div>';
      box.querySelector("#upnext-play").onclick = () => { clearInterval(this.upNextTimer); this.onNextEpisode(); };
      box.querySelector("#upnext-cancel").onclick = () => { clearInterval(this.upNextTimer); this.upNextCountdown = 0; box.remove(); };
    }

    renderSheet() {
      let sheetEl = this.root.querySelector("#side-sheet");
      if (!this.sheet) {
        if (sheetEl) sheetEl.remove();
        return;
      }
      if (!sheetEl) {
        sheetEl = document.createElement("div");
        sheetEl.id = "side-sheet";
        sheetEl.className = "side-sheet";
        this.root.appendChild(sheetEl);
      }

      if (this.sheet === "subs") {
        let html = '<div style="display:flex;justify-content:space-between;align-items:center;">' +
          '<h2 style="font-size:26px;">Subtitles</h2>' +
          '<button class="pill-btn focusable" id="sheet-close">Close</button></div>';

        html += '<div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:6px;">' +
          '<button class="pill-btn focusable" id="sub-off">Off</button>' +
          '<button class="pill-btn focusable" id="sub-size">Size: ' + this.subUi.size.toUpperCase() + '</button>' +
          '<button class="pill-btn focusable" id="sub-style">Style: ' + this.subUi.style.toUpperCase() + '</button>' +
          '<button class="pill-btn focusable" id="sub-pos">Pos: ' + this.subUi.pos.toUpperCase() + '</button>' +
          (this.subTrack ? '<button class="pill-btn primary focusable" id="sub-sync-btn">Sync (' + (this.subOffsetMs / 1000).toFixed(1) + 's)</button>' : '') +
          '</div>';

        html += '<div style="font-size:15px;color:var(--muted);margin-top:10px;">ONLINE SUBTITLES (OPENSUBTITLES)</div>';
        if (this.subLoading) {
          html += '<div style="padding:20px;color:var(--muted);">Searching subtitles…</div>';
        } else if (this.subError) {
          html += '<div style="padding:14px;color:var(--error);">' + escapeHtml(this.subError) + '</div>';
        } else {
          this.subResults.forEach((s, i) => {
            html += '<button class="episode-row focusable" data-sub-idx="' + i + '"><span>' + escapeHtml(s.langName) + '</span><span style="color:var(--muted);font-size:15px;">Download</span></button>';
          });
        }
        sheetEl.innerHTML = html;
        sheetEl.querySelector("#sheet-close").onclick = () => { this.sheet = null; this.renderSheet(); window.PrismSpatial.focusFirst(this.root); };
        sheetEl.querySelector("#sub-off").onclick = () => { this.subTrack = null; this.sheet = null; this.renderSheet(); };
        sheetEl.querySelector("#sub-size").onclick = () => {
          const order = ["small", "normal", "large", "xl"];
          this.subUi.size = order[(order.indexOf(this.subUi.size) + 1) % order.length];
          window.PrismStorage.setSubSettings(this.subUi);
          this.applySubtitleAppearance();
          this.renderSheet();
        };
        sheetEl.querySelector("#sub-style").onclick = () => {
          const order = ["boxed", "outline", "yellow", "high"];
          this.subUi.style = order[(order.indexOf(this.subUi.style) + 1) % order.length];
          window.PrismStorage.setSubSettings(this.subUi);
          this.applySubtitleAppearance();
          this.renderSheet();
        };
        sheetEl.querySelector("#sub-pos").onclick = () => {
          const order = ["low", "medium", "high"];
          this.subUi.pos = order[(order.indexOf(this.subUi.pos) + 1) % order.length];
          window.PrismStorage.setSubSettings(this.subUi);
          this.applySubtitleAppearance();
          this.renderSheet();
        };
        const syncBtn = sheetEl.querySelector("#sub-sync-btn");
        if (syncBtn) syncBtn.onclick = () => { this.sheet = "sync"; this.renderSheet(); window.PrismSpatial.focusFirst(sheetEl); };
        sheetEl.querySelectorAll("[data-sub-idx]").forEach((b) => {
          b.onclick = () => this.selectOnlineSubtitle(this.subResults[Number(b.dataset.subIdx)]);
        });
      } else if (this.sheet === "sync") {
        const speedLabels = { auto: "Auto (1:1)", pal2film: "25 → 23.98 fps", film2pal: "23.98 → 25 fps" };
        sheetEl.innerHTML =
          '<div style="display:flex;justify-content:space-between;align-items:center;">' +
          '<h2 style="font-size:26px;">Subtitle Sync</h2>' +
          '<button class="pill-btn focusable" id="sync-done">Done</button></div>' +
          '<div style="font-size:32px;font-weight:800;color:var(--accent);margin:8px 0;">Offset: ' + (this.subOffsetMs >= 0 ? "+" : "") + (this.subOffsetMs / 1000).toFixed(1) + 's</div>' +
          '<div style="display:flex;gap:10px;flex-wrap:wrap;">' +
          '<button class="pill-btn focusable" id="sync-m2">−2.0s</button>' +
          '<button class="pill-btn focusable" id="sync-m05">−0.5s</button>' +
          '<button class="pill-btn focusable" id="sync-p05">+0.5s</button>' +
          '<button class="pill-btn focusable" id="sync-p2">+2.0s</button>' +
          '<button class="pill-btn focusable" id="sync-reset">Reset 0s</button>' +
          '</div>' +
          '<div style="margin-top:16px;"><button class="pill-btn focusable" id="sync-fps">FPS Speed: ' + (speedLabels[this.subSpeed] || "Auto") + '</button></div>';

        const saveSync = () => {
          if (this.subTrack) window.PrismStorage.setSubSync(this.subTrack.id, { offsetMs: this.subOffsetMs, speed: this.subSpeed });
          this.renderSheet();
        };
        sheetEl.querySelector("#sync-done").onclick = () => { this.sheet = null; this.renderSheet(); window.PrismSpatial.focusFirst(this.root); };
        sheetEl.querySelector("#sync-m2").onclick = () => { this.subOffsetMs -= 2000; saveSync(); };
        sheetEl.querySelector("#sync-m05").onclick = () => { this.subOffsetMs -= 500; saveSync(); };
        sheetEl.querySelector("#sync-p05").onclick = () => { this.subOffsetMs += 500; saveSync(); };
        sheetEl.querySelector("#sync-p2").onclick = () => { this.subOffsetMs += 2000; saveSync(); };
        sheetEl.querySelector("#sync-reset").onclick = () => { this.subOffsetMs = 0; this.subSpeed = "auto"; saveSync(); };
        sheetEl.querySelector("#sync-fps").onclick = () => {
          const order = ["auto", "pal2film", "film2pal"];
          this.subSpeed = order[(order.indexOf(this.subSpeed) + 1) % order.length];
          saveSync();
        };
      }
    }

    render() {
      this.root.innerHTML =
        '<video id="main-video" class="player-video" autoplay playsinline></video>' +
        '<div id="srt-overlay" class="srt-overlay"><span id="srt-cue" class="srt-cue hidden"></span></div>' +
        '<div id="player-error" class="preview-status hidden" style="z-index:115;"></div>' +
        '<div id="player-hud" class="player-hud">' +
        '  <div>' +
        '    <div style="font-size:34px;font-weight:800;">' + escapeHtml(this.title) + '</div>' +
        (this.subtitle ? '<div style="font-size:19px;color:var(--muted);margin-top:4px;">' + escapeHtml(this.subtitle) + '</div>' : '') +
        '  </div>' +
        '  <div>' +
        '    <div style="display:flex;justify-content:space-between;align-items:center;">' +
        '      <span id="time-label" style="font-size:19px;font-weight:700;color:var(--accent);"></span>' +
        '      <span id="aspect-label" style="font-size:16px;color:var(--muted);">Aspect: Fit · 1.0×</span>' +
        '    </div>' +
        '    <div class="player-bar-track"><div id="bar-buf" class="player-bar-buf"></div><div id="bar-pos" class="player-bar-pos"></div></div>' +
        '    <div class="player-controls">' +
        '      <button class="pill-btn primary focusable" id="p-playpause">⏯ Play / Pause</button>' +
        (this.mode === "vod"
          ? '<button class="pill-btn focusable" id="p-rw">−15s</button>' +
            '<button class="pill-btn focusable" id="p-ff">+15s</button>' +
            '<button class="pill-btn focusable" id="p-subs">CC Subtitles</button>' +
            '<button class="pill-btn focusable" id="p-speed">Speed 1.0×</button>'
          : '<button class="pill-btn focusable" id="p-prevch">CH −</button>' +
            '<button class="pill-btn focusable" id="p-nextch">CH +</button>') +
        '      <button class="pill-btn focusable" id="p-aspect">Aspect: Fit</button>' +
        '      <button class="pill-btn focusable" id="p-retry">Try again</button>' +
        '      <button class="pill-btn focusable" id="p-back">← Back</button>' +
        '    </div>' +
        '  </div>' +
        '</div>';

      this.applySubtitleAppearance();

      this.root.onclick = () => this.pokeHud();
      this.root.querySelector("#p-playpause").onclick = () => {
        if (!this.video) return;
        if (this.video.paused) this.video.play().catch(() => {});
        else this.video.pause();
        this.pokeHud();
      };
      const rw = this.root.querySelector("#p-rw");
      if (rw) rw.onclick = () => this.seekBy(-15);
      const ff = this.root.querySelector("#p-ff");
      if (ff) ff.onclick = () => this.seekBy(15);
      const subs = this.root.querySelector("#p-subs");
      if (subs) subs.onclick = () => this.openSubtitlesSheet();
      const spd = this.root.querySelector("#p-speed");
      if (spd) spd.onclick = () => {
        this.speedIdx = (this.speedIdx + 1) % SPEEDS.length;
        if (this.video) this.video.playbackRate = SPEEDS[this.speedIdx];
        spd.textContent = "Speed " + SPEEDS[this.speedIdx] + "×";
        this.updateAspectLabel();
      };
      const prevCh = this.root.querySelector("#p-prevch");
      if (prevCh) prevCh.onclick = () => this.onZap && this.onZap(-1);
      const nextCh = this.root.querySelector("#p-nextch");
      if (nextCh) nextCh.onclick = () => this.onZap && this.onZap(1);

      const asp = this.root.querySelector("#p-aspect");
      asp.onclick = () => {
        this.aspectIdx = (this.aspectIdx + 1) % ASPECTS.length;
        const m = ASPECTS[this.aspectIdx];
        if (this.video) this.video.className = "player-video" + (m !== "fit" ? " " + m : "");
        asp.textContent = "Aspect: " + m.charAt(0).toUpperCase() + m.slice(1);
        this.updateAspectLabel();
      };
      this.root.querySelector("#p-retry").onclick = () => {
        if (!this.video) return;
        const errEl = this.root.querySelector("#player-error");
        if (errEl) errEl.classList.add("hidden");
        this.video.load();
        this.video.play().catch(() => {});
      };
      this.root.querySelector("#p-back").onclick = () => this.close();
    }

    updateAspectLabel() {
      const el = this.root.querySelector("#aspect-label");
      if (el) {
        const m = ASPECTS[this.aspectIdx];
        el.textContent = "Aspect: " + m.charAt(0).toUpperCase() + m.slice(1) + " · " + SPEEDS[this.speedIdx] + "×";
      }
    }
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  window.PrismPlayer = new PrismPlayer();
})();
