// Pure Library domain helpers (zero DOM dependencies — unit-tested in Node).

export const SRC_ORDER = Object.freeze(["maktabah", "whatsapp", "documents", "download", "telegram", "other"]);
export const VIEW_MODES = Object.freeze(["editorial", "grid", "list"]);

export function normalizeView(v) {
  return VIEW_MODES.includes(v) ? v : "editorial";
}

export function nextView(v) {
  const cur = normalizeView(v);
  return VIEW_MODES[(VIEW_MODES.indexOf(cur) + 1) % VIEW_MODES.length];
}

export function sourceOf(path) {
  const segs = String(path || "").toLowerCase().replace(/\\/g, "/").split("/").filter(Boolean);
  segs.pop();
  if (segs.some(x => x.includes("maktabah"))) return "maktabah";
  if (segs.some(x => x.includes("whatsapp"))) return "whatsapp";
  if (segs.some(x => x.includes("telegram"))) return "telegram";
  if (segs.some(x => x === "download" || x === "downloads")) return "download";
  if (segs.some(x => x === "documents")) return "documents";
  return "other";
}

export function sourceIcon(src) {
  switch (src) {
    case "all": return "library";
    case "maktabah": return "book";
    case "whatsapp": return "whatsapp";
    case "telegram": return "telegram";
    case "download": return "download";
    case "documents": return "doc";
    default: return "folder";
  }
}

export function formatBytes(n) {
  n = Number(n) || 0;
  if (n >= 1073741824) return (n / 1073741824).toFixed(1) + " GB";
  if (n >= 1048576) return (n / 1048576).toFixed(1) + " MB";
  if (n >= 1024) return Math.round(n / 1024) + " KB";
  return n + " B";
}

export function totalBytes(items) {
  return (items || []).reduce((sum, x) => sum + (Number(x?.size) || 0), 0);
}

/** Unique key used by storage.js progress/history for a library item. */
export function itemProgressKey(item) {
  if (!item) return "";
  return item.kind === "kr" ? String(item.id || "") : `file:${item.path || ""}`;
}

/** Extracts normalized progress metrics for an item from the progress map. */
export function progressInfo(item, progressMap = {}) {
  const key = itemProgressKey(item);
  const p = key ? progressMap?.[key] : null;
  if (!p || typeof p !== "object") return { started: false, done: false, page: 0, total: Number(item?.pages) || 0, pct: 0, updatedAt: 0 };
  const page = Math.max(0, Number(p.page) || 0);
  const total = Math.max(0, Number(p.totalPages) || Number(p.total) || Number(item?.pages) || 0);
  let rawPct = total > 0 && page > 0 ? (page / total) * 100 : (Number(p.percent) || 0);
  if (!(rawPct > 0)) return { started: false, done: false, page, total, pct: 0, updatedAt: Date.parse(p.updatedAt || "") || 0 };
  const pct = Math.min(100, rawPct < 3 ? 3 : rawPct);
  const updatedAt = Date.parse(p.updatedAt || "") || 0;
  return { started: true, done: pct >= 98, page, total, pct, updatedAt };
}

/** Builds compact source chip descriptors when at least 2 distinct sources exist. */
export function buildSources(items) {
  const counts = {};
  for (const x of (items || [])) {
    const s = x.src || "other";
    counts[s] = (counts[s] || 0) + 1;
  }
  const present = SRC_ORDER.filter(k => counts[k] > 0);
  if (present.length < 2) return [];
  return [
    { key: "all", count: items.length, icon: sourceIcon("all") },
    ...present.map(k => ({ key: k, count: counts[k], icon: sourceIcon(k) }))
  ];
}

/** Filters items by source chip and search query, then sorts by recent / date / name / size. */
export function filterAndSort(items, { src = "all", query = "", sort = "date", progressMap = {}, history = [] } = {}) {
  const q = String(query || "").trim().toLowerCase();
  const histRank = new Map();
  (history || []).forEach((id, idx) => { if (!histRank.has(id)) histRank.set(id, idx); });

  const filtered = (items || []).filter(x => {
    if (src !== "all" && x.src !== src) return false;
    if (q && !String(x.hay || "").includes(q)) return false;
    return true;
  });

  return filtered.sort((a, b) => {
    if (sort === "name") return String(a.title || "").localeCompare(String(b.title || ""));
    if (sort === "size") return (Number(b.size) || 0) - (Number(a.size) || 0);
    if (sort === "recent") {
      const pa = progressInfo(a, progressMap);
      const pb = progressInfo(b, progressMap);
      if (pa.started !== pb.started) return pb.started ? 1 : -1;
      if (pb.updatedAt !== pa.updatedAt) return pb.updatedAt - pa.updatedAt;
      const ra = histRank.has(itemProgressKey(a)) ? histRank.get(itemProgressKey(a)) : Infinity;
      const rb = histRank.has(itemProgressKey(b)) ? histRank.get(itemProgressKey(b)) : Infinity;
      if (ra !== rb) return ra - rb;
    }
    return (Number(b.date) || 0) - (Number(a.date) || 0);
  });
}

/**
 * Builds the JSON payload sent to native Android MuLibraryView (showNativeLibrary / updateNativeLibrary).
 * Pure function with zero DOM dependencies so every edge case can be unit-tested in Node.
 */
export function buildNativeLibraryPayload({
  theme = "light",
  lang = "ur",
  view = "editorial",
  sort = "date",
  src = "all",
  query = "",
  granted = false,
  known = false,
  scanning = false,
  scanError = false,
  hasScanned = false,
  finishRefresh = false,
  activeDownloads = 0,
  failedDownloads = 0,
  multiSupported = false,
  mwTitles = [],
  hapticsEnabled = true,
  hapticDur = 2.0,
  hapticAmp = 1.2,
  downloads = [],
  deviceFiles = [],
  books = [],
  progressMap = {},
  history = [],
  pagesMap = {}
} = {}) {
  const ur = lang !== "en";
  const byId = new Map();
  for (const b of (books || [])) {
    if (b && b.id != null) byId.set(String(b.id), b);
  }
  const histRank = new Map();
  (history || []).forEach((id, idx) => {
    const k = String(id || "");
    if (k && !histRank.has(k)) histRank.set(k, idx);
  });

  const getPages = key => {
    const n = Number(pagesMap && key ? pagesMap[key] : 0);
    return Number.isFinite(n) && n > 0 ? Math.round(n) : 0;
  };

  const items = [];
  const krKeys = new Set();

  for (const rec of (downloads || [])) {
    if (!rec || !rec.bookId) continue;
    const id = String(rec.bookId);
    const b = byId.get(id);
    const title = String(ur ? (b?.title || rec.title || "") : (b?.titleEn || rec.titleEn || b?.title || rec.title || ""));
    const author = String(ur ? (b?.author || rec.author || "") : (b?.authorEn || rec.authorEn || b?.author || rec.author || ""));
    const cover = String(b?.cover || rec.cover || "");
    const size = Math.max(0, Number(rec.size) || 0);
    const date = Math.max(0, Number(rec.savedAt) || 0);
    const pagesKey = `kr|${id}|${size}`;
    const pages = Math.max(0, Number(b?.pages || rec.pages) || getPages(pagesKey));
    const itemRef = { kind: "kr", id, pages };
    const pr = progressInfo(itemRef, progressMap);
    const pk = itemProgressKey(itemRef);
    const dlId = rec.downloadId !== undefined && rec.downloadId !== null && Number.isFinite(Number(rec.downloadId))
      ? Number(rec.downloadId)
      : -1;

    if (rec.filename) krKeys.add(`${String(rec.filename).toLowerCase()}|${size}`);
    items.push({
      kind: "kr",
      id,
      downloadId: dlId,
      path: "",
      name: String(rec.filename || ""),
      title,
      author,
      cover,
      size,
      date,
      src: String(rec.src || "maktabah"),
      pagesKey,
      pages,
      prStarted: Boolean(pr.started),
      prDone: Boolean(pr.done),
      prPage: Math.round(pr.page || 0),
      prTotal: Math.round(pr.total || 0),
      prPct: Number(pr.pct) || 0,
      prUpdatedAt: Math.max(0, Number(pr.updatedAt) || 0),
      histRank: histRank.has(pk) ? histRank.get(pk) : 2147483647
    });
  }

  if (granted) {
    for (const f of (deviceFiles || [])) {
      if (!f || !f.path) continue;
      const name = String(f.name || "");
      const size = Math.max(0, Number(f.size) || 0);
      if (name && krKeys.has(`${name.toLowerCase()}|${size}`)) continue;
      const path = String(f.path);
      const date = Math.max(0, Number(f.modified) || 0);
      const pagesKey = `${path}|${size}|${date}`;
      const title = name.replace(/\.pdf$/i, "");
      const pages = getPages(pagesKey);
      const itemRef = { kind: "dev", path, pages };
      const pr = progressInfo(itemRef, progressMap);
      const pk = itemProgressKey(itemRef);
      items.push({
        kind: "dev",
        id: "",
        downloadId: -1,
        path,
        name,
        title,
        author: "",
        cover: "",
        size,
        date,
        src: sourceOf(path),
        pagesKey,
        pages,
        prStarted: Boolean(pr.started),
        prDone: Boolean(pr.done),
        prPage: Math.round(pr.page || 0),
        prTotal: Math.round(pr.total || 0),
        prPct: Number(pr.pct) || 0,
        prUpdatedAt: Math.max(0, Number(pr.updatedAt) || 0),
        histRank: histRank.has(pk) ? histRank.get(pk) : 2147483647
      });
    }
  }

  const validSorts = ["date", "recent", "name", "size"];
  return {
    theme: theme === "dark" ? "dark" : "light",
    lang: ur ? "ur" : "en",
    view: normalizeView(view),
    sort: validSorts.includes(sort) ? sort : "date",
    src: String(src || "all"),
    query: String(query || ""),
    granted: Boolean(granted),
    known: Boolean(known),
    scanning: Boolean(scanning),
    scanError: Boolean(scanError),
    hasScanned: Boolean(hasScanned),
    finishRefresh: Boolean(finishRefresh),
    activeDownloads: Math.max(0, Number(activeDownloads) || 0),
    failedDownloads: Math.max(0, Number(failedDownloads) || 0),
    multiSupported: Boolean(multiSupported),
    mwTitles: Array.isArray(mwTitles) ? mwTitles.map(x => String(x || "")).filter(Boolean) : [],
    hapticsEnabled: Boolean(hapticsEnabled),
    hapticDur: Number.isFinite(Number(hapticDur)) ? Number(hapticDur) : 2.0,
    hapticAmp: Number.isFinite(Number(hapticAmp)) ? Number(hapticAmp) : 1.2,
    items
  };
}

