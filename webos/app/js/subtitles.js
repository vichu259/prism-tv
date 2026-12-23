(function () {
  "use strict";

  const LANG_NAMES = {
    eng: "English", spa: "Spanish", fre: "French", fra: "French", ger: "German", deu: "German",
    hin: "Hindi", tel: "Telugu", tam: "Tamil", mal: "Malayalam", kan: "Kannada",
    ara: "Arabic", por: "Portuguese", ita: "Italian", rus: "Russian", jpn: "Japanese", kor: "Korean",
  };

  function parseSrtTime(ts) {
    const m = ts.trim().match(/(\d+):(\d+):(\d+)[,.](\d+)/);
    if (!m) return 0;
    return ((Number(m[1]) * 3600 + Number(m[2]) * 60 + Number(m[3])) * 1000) + Number(m[4].padEnd(3, "0").slice(0, 3));
  }

  function parseSrt(text) {
    const blocks = (text || "").replace(/^\uFEFF/, "").replace(/\r\n/g, "\n").split(/\n\s*\n/);
    const cues = [];
    for (const b of blocks) {
      const lines = b.split("\n").map((l) => l.trim()).filter(Boolean);
      const timeIdx = lines.findIndex((l) => l.includes("-->"));
      if (timeIdx < 0) continue;
      const parts = lines[timeIdx].split("-->");
      const startMs = parseSrtTime(parts[0]);
      const endMs = parseSrtTime(parts[1] || "");
      const body = lines
        .slice(timeIdx + 1)
        .join("\n")
        .replace(/<[^>]+>/g, "")
        .replace(/\{\\[^}]+\}/g, "")
        .trim();
      if (body && endMs > startMs) cues.push({ startMs, endMs, text: body });
    }
    return cues.sort((a, b) => a.startMs - b.startMs);
  }

  function findCue(cues, timeMs) {
    if (!cues || !cues.length) return null;
    let lo = 0;
    let hi = cues.length - 1;
    while (lo <= hi) {
      const mid = (lo + hi) >> 1;
      const c = cues[mid];
      if (timeMs < c.startMs) hi = mid - 1;
      else if (timeMs > c.endMs) lo = mid + 1;
      else return c.text;
    }
    return null;
  }

  async function lookupImdb(title, isSeries) {
    const type = isSeries ? "series" : "movie";
    const url = "https://v3-cinemeta.strem.io/catalog/" + type + "/top/search=" + encodeURIComponent(title) + ".json";
    const raw = await window.PrismTransport.get(url);
    const data = JSON.parse(raw);
    const metas = (data && data.metas) || [];
    const hit = metas.find((m) => m.imdb_id || (m.id && String(m.id).startsWith("tt")));
    return hit ? hit.imdb_id || hit.id : null;
  }

  async function search(title, isSeries, season, episode) {
    const clean = (title || "").replace(/\s*\(\d{4}\)\s*$/, "").trim();
    const imdb = await lookupImdb(clean, isSeries);
    if (!imdb) return [];
    const idPart = isSeries && season && episode ? imdb + ":" + season + ":" + episode : imdb;
    const type = isSeries ? "series" : "movie";
    const url = "https://opensubtitles-v3.strem.io/subtitles/" + type + "/" + encodeURIComponent(idPart) + ".json";
    const raw = await window.PrismTransport.get(url);
    const data = JSON.parse(raw);
    const subs = (data && data.subtitles) || [];
    return subs.slice(0, 35).map((s, idx) => ({
      id: String(s.id || idx),
      lang: s.lang || "eng",
      langName: LANG_NAMES[s.lang] || (s.lang || "Unknown").toUpperCase(),
      url: s.url,
    }));
  }

  async function download(sub) {
    const srt = await window.PrismTransport.get(sub.url);
    return {
      id: sub.id,
      lang: sub.lang,
      label: sub.langName + " · #" + sub.id.slice(-4),
      cues: parseSrt(srt),
    };
  }

  function speedScale(speed) {
    if (speed === "pal2film") return 25.0 / 23.976;
    if (speed === "film2pal") return 23.976 / 25.0;
    return 1.0;
  }

  window.PrismSubtitles = { parseSrt, findCue, search, download, speedScale };
})();
