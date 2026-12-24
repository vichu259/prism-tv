(function () {
  "use strict";

  const JW_URL = "https://apis.justwatch.com/graphql";
  const JW_IMG = "https://images.justwatch.com";
  const TTL_MS = 6 * 60 * 60 * 1000;

  const PLATFORMS = [
    { code: "nfx", type: "MOVIE", title: "Netflix · Top Movies", badge: "NETFLIX", color: "#E50914" },
    { code: "nfx", type: "SHOW", title: "Netflix · Top Series", badge: "NETFLIX", color: "#E50914" },
    { code: "amp", type: "MOVIE", title: "Prime Video · Top Movies", badge: "PRIME VIDEO", color: "#00A8E1" },
    { code: "amp", type: "SHOW", title: "Prime Video · Top Series", badge: "PRIME VIDEO", color: "#00A8E1" },
    { code: "atp", type: "MOVIE", title: "Apple TV+ · Top Movies", badge: "APPLE TV+", color: "#E5E5EA" },
    { code: "atp", type: "SHOW", title: "Apple TV+ · Top Series", badge: "APPLE TV+", color: "#E5E5EA" },
    { code: "mxx", type: "MOVIE", title: "Max · Top Movies", badge: "MAX", color: "#7C5CFF" },
    { code: "mxx", type: "SHOW", title: "Max · Top Series", badge: "MAX", color: "#7C5CFF" },
    { code: "dnp", type: "MOVIE", title: "Disney+ · Top Movies", badge: "DISNEY+", color: "#00E5FF" },
    { code: "dnp", type: "SHOW", title: "Disney+ · Top Series", badge: "DISNEY+", color: "#00E5FF" },
  ];

  const JW_QUERY =
    'query($pkg: [String!]!, $types: [ObjectType!]) { popularTitles(country: "US", first: 14, filter: {packages: $pkg, objectTypes: $types}) { edges { node { id objectType content(country: "US", language: "en") { title originalReleaseYear shortDescription posterUrl backdrops { backdropUrl } scoring { imdbScore } } } } } }';

  let cached = [];
  let fetchedAt = 0;

  function fmtImg(tpl, profile) {
    if (!tpl) return null;
    const p = tpl.replace("{profile}", profile).replace("{format}", "jpg");
    return /^https?:/.test(p) ? p : JW_IMG + p;
  }

  async function fetchPlatform(spec) {
    const rowId = spec.code + "_" + spec.type.toLowerCase();
    const raw = await window.PrismTransport.postJson(
      JW_URL,
      { query: JW_QUERY, variables: { pkg: [spec.code], types: [spec.type] } },
      { "User-Agent": "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36" },
      12000
    );
    const data = JSON.parse(raw);
    const edges = (data && data.data && data.data.popularTitles && data.data.popularTitles.edges) || [];
    const seen = new Set();
    const items = [];
    for (let i = 0; i < edges.length; i++) {
      const node = edges[i] && edges[i].node;
      const c = node && node.content;
      const title = c && c.title ? String(c.title).trim() : "";
      if (!title || seen.has(title.toLowerCase())) continue;
      seen.add(title.toLowerCase());
      const posterUrl = fmtImg(c.posterUrl, "s332");
      const bd = c.backdrops && c.backdrops[0] && c.backdrops[0].backdropUrl;
      const imdb = c.scoring && c.scoring.imdbScore;
      items.push({
        id: rowId + ":" + (node.id || i),
        title,
        year: c.originalReleaseYear ? String(c.originalReleaseYear) : "",
        rating: imdb ? Number(imdb).toFixed(1) : "",
        description: (c.shortDescription || "").trim(),
        posterUrl,
        backdropUrl: fmtImg(bd, "s1440") || posterUrl,
        isSeries: String(node.objectType || "").toUpperCase() === "SHOW",
        platformBadge: spec.badge,
        color: spec.color,
      });
    }
    return { id: rowId, title: spec.title, badge: spec.badge, color: spec.color, items };
  }

  async function fetchCinemetaFallback() {
    const specs = [
      { type: "movie", id: "cm_movies", title: "Trending Movies", color: "#00E5FF" },
      { type: "series", id: "cm_series", title: "Trending Series", color: "#7C5CFF" },
    ];
    const rows = [];
    for (const sp of specs) {
      try {
        const raw = await window.PrismTransport.get("https://v3-cinemeta.strem.io/catalog/" + sp.type + "/top.json");
        const metas = (JSON.parse(raw).metas || []).slice(0, 16);
        const items = metas
          .filter((m) => m && m.name)
          .map((m, i) => ({
            id: sp.id + ":" + (m.id || i),
            title: String(m.name).trim(),
            year: String(m.releaseInfo || "").slice(0, 4),
            rating: m.imdbRating && m.imdbRating !== "0" ? String(m.imdbRating) : "",
            description: (m.description || "").trim(),
            posterUrl: m.poster || null,
            backdropUrl: m.background || m.poster || null,
            isSeries: sp.type === "series",
            platformBadge: "TRENDING",
            color: sp.color,
          }));
        if (items.length) rows.push({ id: sp.id, title: sp.title, badge: "TRENDING", color: sp.color, items });
      } catch (_) {}
    }
    return rows;
  }

  window.PrismRecommendations = {
    async load(force) {
      if (!force && cached.length && Date.now() - fetchedAt < TTL_MS) return cached;
      const settled = await Promise.all(PLATFORMS.map((sp) => fetchPlatform(sp).catch(() => null)));
      let rows = settled.filter((r) => r && r.items && r.items.length > 0);
      if (!rows.length) rows = await fetchCinemetaFallback();
      if (rows.length) {
        cached = rows;
        fetchedAt = Date.now();
      }
      return rows;
    },
  };
})();
