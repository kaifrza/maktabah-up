// Library screen (v1.34 — Maktabah Reading Desk + Smart Folder Cabinet).
// Books downloaded from this app + every PDF found on the phone.
// Files are read straight from storage; nothing is copied into app storage.
import { getDownloads, getDownloadRecord, removeDownloadRecord } from "./downloads-store.js";
import { getNativePlugin } from "./download-manager.js";
import { onScanChange, scanInfo, cachedFiles, needsAutoScan, checkAccess, accessState, runScan } from "./device-scan.js";
import { typesetCover } from "../components/book-card.js";
import { icon } from "../utils/icons.js";
import { readLine } from "../utils/read-line.js";
import { getProgress, getHistory } from "../utils/storage.js";
import { multiSupported, openMulti, multiSessionTitles, syncMultiCatalog } from "./multi-window.js";
import { downloadManager } from "./download-manager.js";
import { getEndedDownloads } from "./downloads-store.js";
import { openSheet } from "./overlays.js";
import { haptic } from "../utils/haptics.js";
import { holdNativePtr } from "./native-ptr.js";
import {
  sourceOf,
  normalizeView,
  formatBytes,
  totalBytes,
  progressInfo,
  buildFolders,
  pickSpotlight,
  filterAndSort
} from "./library-model.js";

const PAGE = 60;
const VIEW_KEY = "krl_library_view_v2";
const LEGACY_VIEW_KEY = "krl_library_view_v1";
const PAGES_KEY = "krl_pages_v1";

const readView = () => {
  try {
    const v2 = localStorage.getItem(VIEW_KEY);
    if (v2) return normalizeView(v2);
    const v1 = localStorage.getItem(LEGACY_VIEW_KEY);
    if (v1 === "list") return "list";
    return "editorial";
  } catch {
    return "editorial";
  }
};
const saveView = v => { try { localStorage.setItem(VIEW_KEY, normalizeView(v)); } catch {} };

// Survives re-renders (e.g. coming back from the reader) so the list looks exactly as it was left.
const remembered = { sort: "date", query: "", limit: PAGE, src: "all" };
let activeCleanup = null;

// Bounded queue for thumbnail generation so detached DOM nodes never stay in a long promise chain.
const thumbQueue = [];
let thumbRunning = false;

function enqueueThumb(task) {
  thumbQueue.push(task);
  if (thumbRunning) return;
  thumbRunning = true;
  (async () => {
    while (thumbQueue.length) {
      const next = thumbQueue.shift();
      try { await next(); } catch {}
    }
    thumbRunning = false;
  })();
}

// Page counts: found by the native side while it makes the thumbnail, remembered so every later visit shows them at once.
let pagesMap = null;
let pagesTimer = 0;
function loadPages() {
  if (pagesMap) return pagesMap;
  try { pagesMap = JSON.parse(localStorage.getItem(PAGES_KEY) || "{}") || {}; } catch { pagesMap = {}; }
  return pagesMap;
}
const pagesFor = key => Number(loadPages()[key]) || 0;
function rememberPages(key, n) {
  n = Number(n) || 0;
  const map = loadPages();
  if (!n || map[key] === n) return;
  map[key] = n;
  clearTimeout(pagesTimer);
  pagesTimer = setTimeout(() => {
    try {
      const keys = Object.keys(map);
      if (keys.length > 4000) keys.slice(0, keys.length - 3000).forEach(k => delete map[k]);
      localStorage.setItem(PAGES_KEY, JSON.stringify(map));
    } catch {}
  }, 600);
}

export function cleanupLibrary() {
  thumbQueue.length = 0;
  if (!activeCleanup) return;
  const fn = activeCleanup;
  activeCleanup = null;
  try { fn(); } catch {}
}

function formatDate(ts, ur) {
  try { return new Date(ts).toLocaleDateString(ur ? "ur-PK" : "en-GB", { day: "numeric", month: "short", year: "numeric" }); } catch { return ""; }
}

export function renderLibrary(d) {
  cleanupLibrary();
  const { lang, shell, books, navigate, showToast, confirmDialog, downloadBookPdf, coverMarkup, wireCover, escapeHTML } = d;
  const ur = lang === "ur";

  // Coming back from a book: re-apply saved scroll while async permission/scan settles.
  const wantY = Math.max(0, Number(history.state?.scrollY) || 0);
  let restoreDone = wantY <= 0;
  const stopRestore = () => { restoreDone = true; };
  if (!restoreDone) {
    window.addEventListener("touchstart", stopRestore, { once: true, passive: true });
    window.addEventListener("wheel", stopRestore, { once: true, passive: true });
    setTimeout(stopRestore, 3000);
  }
  function restoreScroll() {
    if (restoreDone) return;
    requestAnimationFrame(() => {
      if (restoreDone) return;
      const max = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      const y = Math.min(wantY, max);
      if (Math.abs(window.scrollY - y) > 2) window.scrollTo({ top: y, left: 0, behavior: "auto" });
      if (max >= wantY) restoreDone = true;
    });
  }

  const T = ur ? {
    title: "لائبریری", clear: "صاف کریں", close: "بند کریں", search: "آف لائن کتابیں تلاش کریں…",
    sortDate: "تازہ ترین", sortRecent: "حال ہی میں پڑھی گئی", sortName: "نام", sortSize: "سائز", sortBy: "ترتیب",
    viewEditorial: "2 کالم منظر", viewGrid: "مختصر گرڈ", viewList: "تفصیلی فہرست", viewSwitch: "منظر بدلیں",
    filterBy: "فولڈرز", foldersHeading: "فولڈرز", showAll: "سب دکھائیں",
    continueReading: "ابھی پڑھ رہے ہیں", resumeBtn: "جاری رکھیں",
    pageOf: (p, tot) => tot ? `صفحہ ${p} / ${tot}` : `صفحہ ${p}`,
    pctRead: n => `${n}% پڑھا گیا`,
    folderCount: (n, isKr) => isKr ? `${n} کتب` : `${n} PDF`,
    src: { all: "سب", maktabah: "مکتبہ", whatsapp: "واٹس ایپ", documents: "دستاویزات", download: "ڈاؤنلوڈ", telegram: "ٹیلیگرام", other: "دیگر" },
    pages: n => `${n} صفحات`, found: n => `${n} کتب`, scanning: "PDF فائلیں تلاش کی جا رہی ہیں…",
    scanFailed: "تلاش مکمل نہیں ہو سکی۔", rescan: "دوبارہ تلاش کریں", more: "مزید دکھائیں", androidOnly: "فون کی PDF اسکیننگ اینڈرائیڈ ایپ میں کام کرتی ہے۔",
    accessTitle: "فون کی PDF فائلیں دیکھنے کی اجازت دیں",
    accessText: "اجازت دینے کے بعد ایپ آپ کے فون کی تمام PDF فائلیں یہاں دکھا سکے گی۔ فائلیں کہیں کاپی یا اپلوڈ نہیں ہوتیں۔", accessBtn: "اجازت دیں",
    krEmptyT: "ابھی کوئی کتاب نہیں", krEmpty: "کسی بھی کتاب کا ڈاؤنلوڈ بٹن دبائیں، وہ یہاں آف لائن مل جائے گی۔", browse: "کتابیں دیکھیں",
    devEmptyT: "کوئی PDF نہیں ملی", devEmpty: "فون میں PDF فائلیں نہیں ملیں۔",
    scanNeverT: "فون کی PDF فائلیں", scanNever: "ابھی تلاش نہیں ہوئیں۔", scanNow: "ابھی تلاش کریں",
    noMatchT: "کوئی نتیجہ نہیں ملا", noMatch: "کوئی اور لفظ یا فولڈر آزما کر دیکھیں۔", clearAll: "فلٹر ہٹائیں",
    missing: "فائل نہیں ملی", del: "حذف کریں", delPhone: "فون سے حذف کریں", delTitle: "فائل حذف کریں؟",
    delMsg: "یہ کتاب آپ کے فون کے ڈاؤنلوڈز فولڈر سے بھی حذف ہو جائے گی۔", deleted: "کتاب حذف ہوگئی۔",
    again: "دوبارہ ڈاؤنلوڈ کریں", againMsg: "یہ فائل فون میں موجود نہیں۔ کیا دوبارہ ڈاؤنلوڈ کریں؟",
    details: "تفصیل", infoSize: "سائز", infoPages: "صفحات", infoAdded: "ڈاؤنلوڈ کی تاریخ", openBook: "کتاب کھولیں", moreFor: "مزید اختیارات",
    dlTitle: "ڈاؤنلوڈز", dlActive: n => `${n} ڈاؤنلوڈ جاری`, dlFailed: n => `${n} ناکام`,
    mwTitle: "ملٹی ونڈو", mwSub: "ایک ساتھ 4 کتابیں، اسپلٹ اسکرین میں", mwNew: "نئی ونڈو", mwResume: "جاری رکھیں", mwLast: "پچھلی بار", mwFail: "ملٹی ونڈو نہیں کھل سکی۔"
  } : {
    title: "Library", clear: "Clear", close: "Close", search: "Search your offline books…",
    sortDate: "Newest", sortRecent: "Recently Read", sortName: "Name", sortSize: "Size", sortBy: "Sort by",
    viewEditorial: "2-column showcase", viewGrid: "Compact grid", viewList: "Scholarly list", viewSwitch: "Switch view",
    filterBy: "Folders", foldersHeading: "Folders", showAll: "Show all",
    continueReading: "Continue Reading", resumeBtn: "Resume",
    pageOf: (p, tot) => tot ? `Page ${p} of ${tot}` : `Page ${p}`,
    pctRead: n => `${n}% read`,
    folderCount: (n, isKr) => isKr ? (n === 1 ? "1 book" : `${n} books`) : (n === 1 ? "1 PDF" : `${n} PDFs`),
    src: { all: "All", maktabah: "Maktabah", whatsapp: "WhatsApp", documents: "Documents", download: "Downloads", telegram: "Telegram", other: "Other" },
    pages: n => n === 1 ? "1 page" : `${n} pages`, found: n => n === 1 ? "1 book" : `${n} books`, scanning: "Looking for PDFs…",
    scanFailed: "The scan could not finish.", rescan: "Scan again", more: "Show more", androidOnly: "Phone PDF scanning works in the Android app.",
    accessTitle: "Allow access to PDFs on your phone",
    accessText: "Once allowed, the app can list every PDF on your phone here. Files are never copied or uploaded.", accessBtn: "Allow access",
    krEmptyT: "No books yet", krEmpty: "Tap Download on any book and it will be here to read offline.", browse: "Browse books",
    devEmptyT: "No PDFs found", devEmpty: "There are no PDF files on this phone.",
    scanNeverT: "PDFs on this phone", scanNever: "Not scanned yet.", scanNow: "Scan now",
    noMatchT: "No results found", noMatch: "Try another word or folder.", clearAll: "Clear filters",
    missing: "File not found", del: "Delete", delPhone: "Delete from phone", delTitle: "Delete this file?",
    delMsg: "The book will also be removed from your phone's Downloads folder.", deleted: "Book deleted.",
    again: "Download again", againMsg: "This file is no longer on your phone. Download it again?",
    details: "Details", infoSize: "Size", infoPages: "Pages", infoAdded: "Downloaded", openBook: "Open book", moreFor: "More options",
    dlTitle: "Downloads", dlActive: n => `${n} downloading`, dlFailed: n => `${n} failed`,
    mwTitle: "Multi window", mwSub: "Read up to 4 books together, split screen", mwNew: "New window", mwResume: "Resume", mwLast: "Last time", mwFail: "Could not open multi window."
  };

  const plugin = getNativePlugin();
  const state = {
    query: remembered.query,
    sort: remembered.sort,
    src: remembered.src,
    view: readView(),
    limit: remembered.limit,
    granted: accessState() === true,
    known: accessState() !== null,
    scanning: scanInfo().scanning,
    scanError: false,
    files: cachedFiles(),
    missing: new Set(),
    shown: [],
    spotlightItem: null,
    destroyed: false
  };
  const sortLabel = { date: T.sortDate, recent: T.sortRecent, name: T.sortName, size: T.sortSize };
  if (!sortLabel[state.sort]) state.sort = "date";

  // Header actions: Multi window + Downloads (replace Favourites / Search on Library screen).
  const headActions = `${multiSupported() ? `<button type="button" class="icon-btn hdr-act" id="mwBtn" aria-label="${T.mwTitle}" title="${T.mwTitle}">${icon("layers")}<i class="lb-badge is-dot" id="mwDot" hidden></i></button>` : ""}<button type="button" class="icon-btn hdr-act" id="dlBtn" aria-label="${T.dlTitle}" title="${T.dlTitle}">${icon("download")}<i class="lb-badge" id="dlBadge" hidden></i></button>`;

  const page = shell(T.title, `<section class="lib-page">
    <div id="lbAccess"></div>
    <form class="search-pill lb-search" id="lbSearchForm" role="search">
      <span class="search-pill-icon" aria-hidden="true">${icon("search")}</span>
      <input id="lbSearch" type="search" placeholder="${T.search}" aria-label="${T.search}" autocomplete="off" enterkeyhint="search">
      <button class="search-pill-clear" id="lbSearchClear" type="button" hidden aria-label="${T.clear}">
        <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M6 6l12 12M18 6 6 18"/></svg>
      </button>
    </form>
    <section class="lb-desk-wrap" id="lbDesk" hidden></section>
    <section class="lb-folders-wrap" id="lbFoldersWrap" hidden>
      <div class="lb-folders-head">
        <h2 class="lb-folders-title">${T.foldersHeading}</h2>
        <button type="button" class="lb-folders-reset" id="lbFolderReset" hidden>${T.showAll}</button>
      </div>
      <div class="lb-folders" id="lbFolders" role="radiogroup" aria-label="${T.filterBy}"></div>
    </section>
    <div class="lb-sticky" id="lbSticky">
      <div class="lb-bar">
        <p class="lb-status" id="lbStatus" role="status"></p>
        <div class="lb-controls">
          <div class="lb-sortwrap">
            <button type="button" class="lb-sortbtn" id="lbSortBtn" aria-haspopup="menu" aria-expanded="false" aria-label="${T.sortBy}">
              <span id="lbSortLabel">${sortLabel[state.sort]}</span>${icon("chevdown")}
            </button>
            <div class="lb-menu" id="lbMenu" role="menu" aria-label="${T.sortBy}" hidden>
              ${["date", "recent", "name", "size"].map(k => `<button type="button" role="menuitemradio" aria-checked="${k === state.sort}" data-sort="${k}"><span>${sortLabel[k]}</span>${icon("check")}</button>`).join("")}
            </div>
          </div>
          <div class="lb-views" id="lbViews" role="group" aria-label="${T.viewSwitch}">
            <button type="button" class="lb-vbtn" data-view="editorial" aria-label="${T.viewEditorial}" title="${T.viewEditorial}" aria-pressed="${state.view === "editorial"}">${icon("grid2")}</button>
            <button type="button" class="lb-vbtn" data-view="grid" aria-label="${T.viewGrid}" title="${T.viewGrid}" aria-pressed="${state.view === "grid"}">${icon("grid")}</button>
            <button type="button" class="lb-vbtn" data-view="list" aria-label="${T.viewList}" title="${T.viewList}" aria-pressed="${state.view === "list"}">${icon("list")}</button>
          </div>
        </div>
      </div>
    </div>
    <section class="lb-section" id="lbList"></section>
  </section>`, "downloads", { actions: headActions });
  page.classList.add("library-page");

  const headEl = page.previousElementSibling;
  const $ = s => page.querySelector(s) || headEl?.querySelector(s);
  const accessBox = $("#lbAccess");
  const deskBox = $("#lbDesk");
  const foldersWrap = $("#lbFoldersWrap");
  const foldersBox = $("#lbFolders");
  const folderResetBtn = $("#lbFolderReset");
  const listBox = $("#lbList");
  const statusEl = $("#lbStatus");
  const viewsEl = $("#lbViews");

  $("#lbSearch").value = state.query;
  $("#lbSearchClear").hidden = !state.query;
  const remember = () => {
    remembered.sort = state.sort;
    remembered.query = state.query;
    remembered.limit = state.limit;
    remembered.src = state.src;
  };

  // Downloads header button badge
  function paintDl() {
    if (state.destroyed) return;
    const n = downloadManager.getActiveJobs().filter(j => ["preparing", "downloading", "completing", "paused", "cancelling"].includes(j.state)).length;
    const failed = getEndedDownloads().length;
    const btn = $("#dlBtn"), badge = $("#dlBadge");
    btn.classList.toggle("is-busy", n > 0);
    if (n) { badge.hidden = false; badge.className = "lb-badge"; badge.textContent = String(n); }
    else if (failed) { badge.hidden = false; badge.className = "lb-badge is-dot is-danger"; badge.textContent = ""; }
    else badge.hidden = true;
    btn.setAttribute("aria-label", [T.dlTitle, n ? T.dlActive(n) : "", !n && failed ? T.dlFailed(failed) : ""].filter(Boolean).join(", "));
  }
  $("#dlBtn").addEventListener("click", () => navigate("transfers"));
  let dlTick = 0;
  const offDl = downloadManager.subscribe(() => { if (!dlTick) dlTick = setTimeout(() => { dlTick = 0; paintDl(); }, 400); });
  paintDl();

  function paintViewButtons() {
    viewsEl.querySelectorAll("[data-view]").forEach(b => {
      const on = b.dataset.view === state.view;
      b.setAttribute("aria-pressed", String(on));
      b.classList.toggle("is-on", on);
    });
  }
  paintViewButtons();

  function recordInfo(rec) {
    const b = books().find(x => x.id === rec.bookId);
    return {
      rec, b,
      name: ur ? (b?.title || rec.title) : (b?.titleEn || rec.titleEn || b?.title || rec.title),
      author: ur ? (b?.author || rec.author) : (b?.authorEn || rec.authorEn || b?.author || rec.author),
      cover: b?.cover || rec.cover || ""
    };
  }

  function allItems() {
    const recs = getDownloads();
    const out = recs.map(rec => {
      const x = recordInfo(rec);
      const key = `kr|${rec.bookId}|${rec.size}`;
      return {
        kind: "kr", id: rec.bookId, title: x.name || "", author: x.author || "", cover: x.cover, size: rec.size, date: rec.savedAt,
        src: rec.src || "maktabah", pagesKey: key, pages: Number(x.b?.pages || rec.pages) || pagesFor(key), rec,
        hay: `${x.name || ""} ${x.author || ""}`.toLowerCase()
      };
    });
    if (plugin && state.granted) {
      const krKeys = new Set(recs.map(r => `${String(r.filename).toLowerCase()}|${r.size}`));
      state.files.forEach(f => {
        if (krKeys.has(`${String(f.name).toLowerCase()}|${f.size}`)) return;
        const key = `${f.path}|${f.size}|${f.modified}`;
        const title = String(f.name).replace(/\.pdf$/i, "");
        out.push({
          kind: "dev", path: f.path, name: f.name, title, author: "", size: f.size, date: f.modified,
          src: sourceOf(f.path), pagesKey: key, pages: pagesFor(key), hay: title.toLowerCase()
        });
      });
    }
    return out;
  }

  const empty = (ico, title, text, cta = "") => `<div class="lb-empty"><span class="lb-empty-ico">${icon(ico)}</span><h2>${title}</h2><p>${text}</p>${cta}</div>`;
  const ltr = text => `\u2066${text}\u2069`;
  const pgText = (n, fallback, tail) => n ? T.pages(n) + (tail ? ` · ${tail}` : "") : (fallback || "");
  const metaRow = (x, cls, withSize) => {
    const fb = ltr(formatBytes(x.size));
    const tail = withSize ? fb : "";
    return `<span class="${cls}" data-pg="${escapeHTML(x.pagesKey)}" data-fb="${escapeHTML(fb)}" data-tail="${escapeHTML(tail)}"><span>${escapeHTML(pgText(x.pages, fb, tail))}</span></span>`;
  };
  function applyPages(key, n) {
    if (!n) return;
    page.querySelectorAll("[data-pg]").forEach(el => {
      if (el.dataset.pg !== key) return;
      const t = el.lastElementChild;
      if (t) t.textContent = pgText(n, "", el.dataset.tail);
    });
  }

  function paintAccess(poolCount) {
    if (!plugin) {
      accessBox.innerHTML = poolCount ? "" : `<div class="lb-note">${icon("phone")}<span>${T.androidOnly}</span></div>`;
      return;
    }
    if (!state.known) { accessBox.innerHTML = ""; return; }
    if (!state.granted) {
      accessBox.innerHTML = `<div class="lb-card"><span class="lb-medal">${icon("folder")}</span><div><strong>${T.accessTitle}</strong><p>${T.accessText}</p>
        <button class="cta-btn" id="lbAllow" type="button">${T.accessBtn}${icon("arrow")}</button></div></div>`;
      $("#lbAllow").onclick = () => { plugin.requestStorageAccess().catch(() => {}); };
      return;
    }
    accessBox.innerHTML = "";
  }

  function paintStatus(list) {
    const count = list.length;
    const busy = state.granted && state.scanning;
    const err = state.granted && state.scanError && !busy;
    statusEl.className = `lb-status${busy ? " is-busy" : ""}${err ? " is-error" : ""}`;
    if (busy) {
      statusEl.innerHTML = `<i class="lb-spin"></i><span>${escapeHTML(T.scanning)}</span>`;
      return;
    }
    if (err) {
      statusEl.innerHTML = `<span>${escapeHTML(T.scanFailed)}</span><button type="button" class="lb-retry" data-lbact="scan">${T.rescan}</button>`;
      return;
    }
    if (!count) {
      statusEl.innerHTML = "";
      return;
    }
    const bytes = totalBytes(list);
    const sizePart = bytes > 0 ? ` · ${ltr(formatBytes(bytes))}` : "";
    statusEl.innerHTML = `<span>${escapeHTML(T.found(count) + sizePart)}</span>`;
  }

  const observer = "IntersectionObserver" in window ? new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      observer.unobserve(entry.target);
      const box = entry.target;
      const file = { path: box.dataset.path, did: box.dataset.did, key: box.dataset.key, size: Number(box.dataset.size), modified: Number(box.dataset.mod) };
      enqueueThumb(async () => {
        if (state.destroyed || !box.isConnected || !plugin) return;
        try {
          const key = file.did ? file.key : `${file.path}|${file.size}|${file.modified}`;
          const res = await plugin.thumbnail(file.did ? { id: file.did, key, width: 240 } : { path: file.path, key, width: 240 });
          if (res?.pages) { rememberPages(key, res.pages); applyPages(key, Number(res.pages)); }
          if (res?.data && box.isConnected) {
            const img = new Image();
            img.alt = "";
            img.addEventListener("load", () => img.classList.add("is-loaded"), { once: true });
            img.src = res.data;
            box.appendChild(img);
          }
        } catch {}
      });
    });
  }, { rootMargin: "300px" }) : null;

  const krThumb = x => (x.rec && x.rec.downloadId !== undefined && x.rec.downloadId !== null)
    ? `data-did="${escapeHTML(String(x.rec.downloadId))}" data-key="${escapeHTML(x.pagesKey)}"`
    : "";

  // Continue Reading Spotlight Card (Option 1 hero)
  function paintSpotlight(pool, progressMap, history) {
    if (state.query || state.src !== "all") {
      state.spotlightItem = null;
      deskBox.hidden = true;
      deskBox.innerHTML = "";
      return;
    }
    const spot = pickSpotlight(pool, progressMap, history, state.missing);
    if (!spot) {
      state.spotlightItem = null;
      deskBox.hidden = true;
      deskBox.innerHTML = "";
      return;
    }
    const { item: x, progress: pr } = spot;
    state.spotlightItem = x;
    const pct = Math.round(pr.pct);
    const title = escapeHTML(x.title);
    const sub = x.author ? escapeHTML(x.author) : escapeHTML(T.src[x.src] || "");
    const pageLine = pr.page > 0 ? T.pageOf(pr.page, pr.total) : T.pctRead(pct);
    const cover = x.kind === "kr"
      ? `<span class="cover is-mini lb-desk-cover file-thumb" ${krThumb(x)}>${typesetCover(x.title, x.author, x.id)}${x.cover ? coverMarkup(escapeHTML(x.cover)) : ""}</span>`
      : `<span class="cover is-mini lb-desk-cover file-thumb is-pdf" data-path="${escapeHTML(x.path)}" data-size="${Number(x.size) || 0}" data-mod="${Number(x.date) || 0}">${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b></span>`;

    deskBox.hidden = false;
    deskBox.innerHTML = `
      <article class="lb-desk" data-desk-open="1">
        <div class="lb-desk-body">
          ${cover}
          <div class="lb-desk-info">
            <div class="lb-desk-kicker">
              <span>${T.continueReading}</span>
              <span class="lb-desk-pct">${ltr(pct + "%")}</span>
            </div>
            <strong class="lb-desk-title">${title}</strong>
            ${sub ? `<span class="lb-desk-sub">${sub}</span>` : ""}
            <span class="lb-desk-meta">${escapeHTML(pageLine)}</span>
            <span class="lb-desk-bar" role="progressbar" aria-valuenow="${pct}" aria-valuemin="0" aria-valuemax="100" aria-label="${escapeHTML(T.pctRead(pct))}"><i style="width:${pr.pct.toFixed(1)}%"></i></span>
            <div class="lb-desk-actions">
              <button type="button" class="lb-desk-cta" id="lbDeskResume">${T.resumeBtn}${icon("arrow")}</button>
              ${x.kind === "kr" ? `<button type="button" class="lb-desk-more" data-more="${escapeHTML(x.id)}" aria-label="${T.moreFor}" title="${T.moreFor}">${icon("more")}</button>` : ""}
            </div>
          </div>
        </div>
      </article>`;
    deskBox.querySelectorAll(".file-thumb:not(.is-pdf)").forEach(wireCover);
    if (observer) deskBox.querySelectorAll(".is-pdf, .file-thumb[data-did]").forEach(el => observer.observe(el));
  }

  // Smart Folder Cabinet (Option 3 folders)
  function paintFolders(pool) {
    const folders = buildFolders(pool);
    const keys = folders.map(f => f.key);
    if (keys.length && !keys.includes(state.src)) {
      state.src = "all";
      remember();
    }
    if (!folders.length) {
      if (state.src !== "all") { state.src = "all"; remember(); }
      foldersWrap.hidden = true;
      foldersBox.innerHTML = "";
      return;
    }
    foldersWrap.hidden = false;
    folderResetBtn.hidden = state.src === "all";
    foldersBox.innerHTML = folders.map(f => {
      const active = f.key === state.src;
      const isKr = f.key === "all" || f.key === "maktabah";
      const label = T.src[f.key] || f.key;
      const countText = T.folderCount(f.count, isKr);
      const miniSpines = f.key === "maktabah" && f.samples.length
        ? `<span class="lb-fspines" aria-hidden="true">${f.samples.slice(0, 3).map((_, idx) => `<i class="s${idx}"></i>`).join("")}</span>`
        : "";
      return `<button type="button" class="lb-fcard${active ? " is-active" : ""}" role="radio" aria-checked="${active}" data-src="${f.key}">
        <span class="lb-fcard-top">
          <span class="lb-fcard-ico">${icon(f.icon)}</span>
          ${miniSpines}
        </span>
        <strong class="lb-fcard-name">${escapeHTML(label)}</strong>
        <span class="lb-fcard-meta">${escapeHTML(countText)}</span>
      </button>`;
    }).join("");
  }

  // Book cards for all 3 modes: editorial (2-col), grid (3-col), list (scholarly list)
  function cardHTML(x, i, view, progressMap) {
    const title = escapeHTML(x.title);
    const pr = progressInfo(x, progressMap);
    const pct = Math.round(pr.pct);
    const ribbon = pr.started ? `<span class="lb-ribbon" aria-hidden="true">${ltr(pct + "%")}</span>` : "";
    const srcName = T.src[x.src] || "";
    const subText = x.author || srcName;

    if (x.kind === "kr") {
      const missing = state.missing.has(x.id);
      const id = escapeHTML(x.id);
      const art = `${typesetCover(x.title, x.author, x.id)}${x.cover ? coverMarkup(escapeHTML(x.cover)) : ""}`;
      const more = `<button class="file-more" type="button" data-more="${id}" aria-label="${T.moreFor}" title="${T.moreFor}">${icon("more")}</button>`;

      if (view === "editorial") {
        return `
        <article class="file-card is-editorial${missing ? " is-missing" : ""}" data-book="${id}">
          <button class="file-card-main" type="button" data-read="${id}">
            <span class="cover file-card-cover file-thumb" ${krThumb(x)}>${art}${ribbon}${missing ? `<span class="file-card-flag">${icon("alert")}</span>` : ""}</span>
            ${readLine(x.id, lang)}
            <strong class="file-card-title">${title}</strong>
            ${subText ? `<span class="file-card-sub">${escapeHTML(subText)}</span>` : ""}
            ${metaRow(x, "file-card-meta", true)}
            ${missing ? `<span class="file-sr">${T.missing}</span>` : ""}
          </button>
          ${more}
        </article>`;
      }
      if (view === "grid") {
        return `
        <article class="file-card${missing ? " is-missing" : ""}" data-book="${id}">
          <button class="file-card-main" type="button" data-read="${id}">
            <span class="cover file-card-cover file-thumb" ${krThumb(x)}>${art}${ribbon}${missing ? `<span class="file-card-flag">${icon("alert")}</span>` : ""}</span>
            ${readLine(x.id, lang)}
            <strong class="file-card-title">${title}</strong>
            ${metaRow(x, "file-card-meta", false)}
            ${missing ? `<span class="file-sr">${T.missing}</span>` : ""}
          </button>
          ${more}
        </article>`;
      }
      const listProgress = pr.started && pr.page > 0
        ? `<span class="file-prog-txt">${escapeHTML(T.pageOf(pr.page, pr.total))} · ${ltr(formatBytes(x.size))}</span>`
        : metaRow(x, "file-meta", true);
      return `
      <article class="file-row${missing ? " is-missing" : ""}" data-book="${id}">
        <button class="file-main" type="button" data-read="${id}">
          <span class="cover is-mini file-thumb" ${krThumb(x)}>${art}</span>
          <span class="file-info">
            <strong class="file-title">${title}</strong>
            ${subText ? `<span class="file-sub">${escapeHTML(subText)}</span>` : ""}
            ${listProgress}
            ${missing ? `<span class="file-flag">${icon("alert")}${T.missing}</span>` : ""}
            ${readLine(x.id, lang, false)}
          </span>
        </button>
        ${more}
      </article>`;
    }

    const thumb = `data-path="${escapeHTML(x.path)}" data-size="${Number(x.size) || 0}" data-mod="${Number(x.date) || 0}"`;
    if (view === "editorial") {
      return `
      <article class="file-card is-editorial">
        <button class="file-card-main" type="button" data-open="${i}">
          <span class="cover file-card-cover file-thumb is-pdf" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b>${ribbon}</span>
          ${readLine("file:" + x.path, lang)}
          <strong class="file-card-title">${title}</strong>
          ${srcName ? `<span class="file-card-sub">${escapeHTML(srcName)}</span>` : ""}
          ${metaRow(x, "file-card-meta", true)}
        </button>
      </article>`;
    }
    if (view === "grid") {
      return `
      <article class="file-card">
        <button class="file-card-main" type="button" data-open="${i}">
          <span class="cover file-card-cover file-thumb is-pdf" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b>${ribbon}</span>
          ${readLine("file:" + x.path, lang)}
          <strong class="file-card-title">${title}</strong>
          ${metaRow(x, "file-card-meta", false)}
        </button>
      </article>`;
    }
    const devMeta = pr.started && pr.page > 0
      ? `<span class="file-prog-txt">${escapeHTML(T.pageOf(pr.page, pr.total))} · ${ltr(formatBytes(x.size))}</span>`
      : metaRow(x, "file-meta", true);
    return `
      <article class="file-row">
        <button class="file-main" type="button" data-open="${i}">
          <span class="cover is-mini file-thumb is-pdf" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b></span>
          <span class="file-info">
            <strong class="file-title">${title}</strong>
            <span class="file-sub">${escapeHTML(srcName)}</span>
            ${devMeta}
            ${readLine("file:" + x.path, lang, false)}
          </span>
        </button>
      </article>`;
  }

  function paintList(prePool) {
    thumbQueue.length = 0;
    if (observer) observer.disconnect();
    const pool = prePool || allItems();
    const progressMap = getProgress();
    const history = getHistory();
    paintSpotlight(pool, progressMap, history);

    const list = filterAndSort(pool, {
      src: state.src,
      query: state.query,
      sort: state.sort,
      progressMap,
      history
    });
    state.shown = list.slice(0, state.limit);
    paintStatus(list);
    $(".lb-bar").classList.toggle("is-bare", !pool.length);

    const view = state.view;
    if (!list.length) {
      if (!pool.length && state.granted && state.scanning && !state.query) {
        const sk = view === "list"
          ? `<div class="file-row is-skeleton"><span class="cover is-mini file-thumb"></span><span class="file-info"><i class="sk w70"></i><i class="sk w40"></i><i class="sk w55"></i></span></div>`.repeat(4)
          : `<div class="file-card is-skeleton"><span class="cover file-card-cover file-thumb"></span><i class="sk w70"></i><i class="sk w40"></i></div>`.repeat(view === "editorial" ? 4 : 6);
        const cls = view === "list" ? "file-list" : view === "editorial" ? "file-editorial" : "file-grid";
        listBox.innerHTML = `<div class="${cls}" aria-hidden="true">${sk}</div>`;
      } else if (pool.length) {
        listBox.innerHTML = empty("search", T.noMatchT, T.noMatch, `<button class="cta-btn" type="button" data-lbact="clear">${T.clearAll}</button>`);
      } else if (plugin && state.granted && !scanInfo().at && !state.scanning) {
        listBox.innerHTML = empty("pdf", T.scanNeverT, T.scanNever, `<button class="cta-btn" type="button" data-lbact="scan">${icon("refresh")}${T.scanNow}</button>`);
      } else if (plugin && state.granted && scanInfo().at) {
        listBox.innerHTML = empty("pdf", T.devEmptyT, T.devEmpty, `<button class="cta-btn" type="button" data-lbact="scan">${icon("refresh")}${T.rescan}</button>`);
      } else if (plugin && !state.known) {
        listBox.innerHTML = "";
      } else {
        listBox.innerHTML = empty("book", T.krEmptyT, T.krEmpty, `<a class="cta-btn" href="#catalogue">${T.browse}${icon("arrow")}</a>`);
      }
      return;
    }

    const wrapClass = view === "list" ? "file-list" : view === "editorial" ? "file-editorial" : "file-grid";
    listBox.innerHTML = `<div class="${wrapClass}">${state.shown.map((x, i) => cardHTML(x, i, view, progressMap)).join("")}</div>
      ${list.length > state.shown.length ? `<div class="lb-more"><button class="lb-more-btn" id="lbMore" type="button">${T.more}<span>${list.length - state.shown.length}</span></button></div>` : ""}`;
    listBox.querySelectorAll(".file-thumb:not(.is-pdf)").forEach(wireCover);
    $("#lbMore")?.addEventListener("click", () => { state.limit += PAGE; remember(); paintList(); });
    if (observer) listBox.querySelectorAll(".is-pdf, .file-thumb[data-did]").forEach(el => observer.observe(el));
  }

  // ---------- Multi window sheet ----------
  let mwTitles = [];
  const mwBtn = $("#mwBtn");
  if (mwBtn) {
    syncMultiCatalog();
    Promise.resolve(multiSessionTitles()).then(titles => {
      if (state.destroyed) return;
      mwTitles = Array.isArray(titles) ? titles : [];
      $("#mwDot").hidden = !mwTitles.length;
    }).catch(() => {});
    mwBtn.addEventListener("click", () => {
      const body = document.createElement("div");
      body.className = "lb-mw";
      body.innerHTML = `<p class="lb-mw-sub">${T.mwSub}</p>
        ${mwTitles.length ? `<p class="lb-mw-last"><b>${T.mwLast}</b>${mwTitles.map(escapeHTML).join(" · ")}</p>` : ""}
        <div class="lb-sheet-actions"><button type="button" class="btn primary" data-go="new">${T.mwNew}</button>${mwTitles.length ? `<button type="button" class="btn" data-go="resume">${T.mwResume} (${mwTitles.length})</button>` : ""}</div>`;
      const sh = openSheet({ title: T.mwTitle, node: body, closeLabel: T.close });
      body.addEventListener("click", async e => {
        const b = e.target.closest("[data-go]");
        if (!b) return;
        sh.close();
        if (!(await openMulti(b.dataset.go))) showToast(T.mwFail);
      });
    });
  }

  // ---------- Sort menu (tap or touch-scrub) ----------
  const menu = $("#lbMenu"), sortBtn = $("#lbSortBtn");
  const items = () => Array.from(menu.querySelectorAll("[data-sort]"));
  const HOLD_MS = 130, SLOP = 8;
  let menuOpen = false, hot = null, press = null, holdTimer = 0, openedAtY = 0, ignoreClick = false;
  let rects = [], raf = 0, fingerX = 0, fingerY = 0;
  const calm = () => { try { return matchMedia("(prefers-reduced-motion: reduce)").matches; } catch { return false; } };

  function hotRipple(el, x) {
    if (calm()) return;
    const b = el.getBoundingClientRect();
    const px = Math.min(Math.max(x - b.left, 0), b.width);
    const r = Math.hypot(Math.max(px, b.width - px), b.height / 2);
    const s = document.createElement("i");
    s.className = "lb-hotrip";
    s.style.cssText = `--x:${px}px;--r:${r}px`;
    el.appendChild(s);
    setTimeout(() => s.remove(), 520);
  }
  const setHot = (el, x) => {
    if (el === hot) return;
    hot?.classList.remove("is-hot");
    hot = el;
    menu.classList.toggle("has-hot", Boolean(el));
    if (el) { el.classList.add("is-hot"); hotRipple(el, x ?? fingerX); haptic("tick"); }
  };
  const measure = () => { rects = items().map(el => { const b = el.getBoundingClientRect(); return { el, top: b.top, bottom: b.bottom }; }); };
  function openMenu(scrub) {
    if (menuOpen) return;
    menuOpen = true; openedAtY = window.scrollY;
    menu.hidden = false;
    menu.classList.toggle("is-scrub", Boolean(scrub));
    void menu.offsetWidth;
    menu.classList.add("is-open");
    if (scrub) measure();
    sortBtn.setAttribute("aria-expanded", "true");
    haptic("tick");
  }
  function closeMenu() {
    if (!menuOpen) return;
    menuOpen = false;
    setHot(null);
    menu.classList.remove("is-open", "is-scrub", "has-hot");
    sortBtn.setAttribute("aria-expanded", "false");
    setTimeout(() => { if (!menuOpen) menu.hidden = true; }, 140);
  }
  function chooseSort(key) {
    closeMenu();
    if (!key || key === state.sort) return;
    state.sort = key;
    items().forEach(b => b.setAttribute("aria-checked", String(b.dataset.sort === key)));
    $("#lbSortLabel").textContent = sortLabel[key];
    remember(); paintList();
  }
  function optionAtY(y) {
    if (!rects.length || y < rects[0].top) return null;
    for (const r of rects) if (y < r.bottom) return r.el;
    return rects[rects.length - 1].el;
  }
  const follow = () => { raf = 0; if (press?.scrub) setHot(optionAtY(fingerY), fingerX); };
  const endPress = () => {
    clearTimeout(holdTimer); cancelAnimationFrame(raf); raf = 0;
    sortBtn.classList.remove("is-pressed");
    if (press) holdNativePtr(false);
    press = null;
  };
  const startScrub = () => { if (press && !press.scrub && !press.wasOpen) { press.scrub = true; openMenu(true); follow(); } };

  const stop = e => { if (e.cancelable) e.preventDefault(); };
  sortBtn.addEventListener("touchstart", stop, { passive: false });
  sortBtn.addEventListener("touchmove", stop, { passive: false });
  sortBtn.addEventListener("pointerdown", e => {
    if (e.pointerType === "mouse" && e.button !== 0) return;
    endPress();
    fingerX = e.clientX; fingerY = e.clientY;
    press = { id: e.pointerId, y: e.clientY, wasOpen: menuOpen, scrub: false };
    holdNativePtr(true);
    try { sortBtn.setPointerCapture(e.pointerId); } catch {}
    sortBtn.classList.add("is-pressed");
    if (!menuOpen) holdTimer = setTimeout(startScrub, HOLD_MS);
  });
  sortBtn.addEventListener("pointermove", e => {
    if (!press || e.pointerId !== press.id || press.wasOpen) return;
    fingerX = e.clientX; fingerY = e.clientY;
    if (!press.scrub && Math.abs(e.clientY - press.y) > SLOP) { clearTimeout(holdTimer); startScrub(); }
    if (press.scrub && !raf) raf = requestAnimationFrame(follow);
  });
  sortBtn.addEventListener("pointerup", e => {
    if (!press || e.pointerId !== press.id) return;
    const p = press;
    if (p.scrub) { fingerX = e.clientX; fingerY = e.clientY; follow(); }
    const pick = hot;
    endPress();
    ignoreClick = true; setTimeout(() => { ignoreClick = false; }, 400);
    if (p.wasOpen) closeMenu();
    else if (!p.scrub) openMenu(false);
    else if (pick) chooseSort(pick.dataset.sort);
    else closeMenu();
  });
  sortBtn.addEventListener("pointercancel", () => {
    const p = press; endPress();
    if (p?.scrub) closeMenu();
  });
  sortBtn.addEventListener("contextmenu", e => e.preventDefault());
  sortBtn.addEventListener("click", () => {
    if (ignoreClick) return;
    menuOpen ? closeMenu() : openMenu(false);
  });
  menu.addEventListener("click", e => {
    const b = e.target.closest("[data-sort]");
    if (b) chooseSort(b.dataset.sort);
  });
  const onDocDown = e => { if (menuOpen && !press && !e.target.closest(".lb-sortwrap")) closeMenu(); };
  const onKey = e => { if (e.key === "Escape") closeMenu(); };
  const onScrollMenu = () => {
    if (press?.scrub) measure();
    else if (menuOpen && !press && Math.abs(window.scrollY - openedAtY) > 40) closeMenu();
  };
  document.addEventListener("pointerdown", onDocDown, true);
  document.addEventListener("keydown", onKey);
  window.addEventListener("scroll", onScrollMenu, { passive: true });

  // ---------- 3-Way Segmented View Switcher ----------
  viewsEl.addEventListener("click", e => {
    const btn = e.target.closest("[data-view]");
    if (!btn) return;
    const next = normalizeView(btn.dataset.view);
    if (next === state.view) return;
    state.view = next;
    saveView(next);
    haptic("tick");
    paintViewButtons();
    paintList();
  });

  // ---------- Book actions ----------
  async function openKr(id) {
    if (state.missing.has(id)) {
      const b = books().find(x => x.id === id);
      if (!b) { removeDownloadRecord(id); paintAll(); return; }
      if (await confirmDialog(T.missing, T.againMsg, T.again, false)) downloadBookPdf(b);
      return;
    }
    navigate("local", { book: id });
  }
  async function askDelete(id) {
    const rec = getDownloadRecord(id);
    if (!rec) return;
    if (!(await confirmDialog(T.delTitle, T.delMsg, T.del, true))) return;
    try { await plugin?.deleteDownload({ id: rec.downloadId }); } catch {}
    removeDownloadRecord(id);
    showToast(T.deleted);
    paintAll();
  }
  function openInfo(id) {
    const x = allItems().find(i => i.kind === "kr" && i.id === id);
    if (!x) return;
    const body = document.createElement("div");
    const art = `${typesetCover(x.title, x.author, x.id)}${x.cover ? coverMarkup(escapeHTML(x.cover)) : ""}`;
    const rows = [[T.infoSize, ltr(formatBytes(x.size))]];
    if (x.pages) rows.push([T.infoPages, String(x.pages)]);
    rows.push([T.infoAdded, formatDate(x.date, ur)]);
    body.innerHTML = `<div class="lb-sum"><span class="cover is-mini file-thumb">${art}</span><div><strong>${escapeHTML(x.title)}</strong>${x.author ? `<span>${escapeHTML(x.author)}</span>` : ""}</div></div>
      <div class="mo-group lb-info">${rows.map(([k, v]) => `<div class="lb-irow"><span>${escapeHTML(k)}</span><b>${escapeHTML(v)}</b></div>`).join("")}</div>
      <div class="lb-sheet-actions"><button type="button" class="btn primary" data-act="open">${T.openBook}</button><button type="button" class="btn lb-del" data-act="del">${icon("trash")}${T.delPhone}</button></div>`;
    body.querySelectorAll(".file-thumb").forEach(wireCover);
    const sh = openSheet({ title: T.details, node: body, closeLabel: T.close });
    body.addEventListener("click", e => {
      const b = e.target.closest("[data-act]");
      if (!b) return;
      sh.close();
      if (b.dataset.act === "open") openKr(id); else askDelete(id);
    });
  }

  // Spotlight card clicks
  deskBox.addEventListener("click", e => {
    const moreBtn = e.target.closest("[data-more]");
    if (moreBtn) { openInfo(moreBtn.dataset.more); return; }
    const x = state.spotlightItem;
    if (!x) return;
    if (x.kind === "kr") openKr(x.id);
    else navigate("local", { path: x.path, name: x.name });
  });

  if (plugin) {
    getDownloads().forEach(async rec => {
      try {
        const key = `kr|${rec.bookId}|${rec.size}`;
        const info = await plugin.fileInfo({ id: rec.downloadId, pages: !pagesFor(key) });
        if (state.destroyed) return;
        if (info?.pages) { rememberPages(key, info.pages); applyPages(key, Number(info.pages)); }
        if (info?.exists) return;
        state.missing.add(rec.bookId);
        paintList();
      } catch {}
    });
  }

  function clearFilters() {
    clearTimeout(searchTimer);
    $("#lbSearch").value = "";
    $("#lbSearchClear").hidden = true;
    state.query = ""; state.src = "all"; state.limit = PAGE; remember();
    paintAll();
  }
  const onAction = e => {
    const a = e.target.closest("[data-lbact]");
    if (!a) return false;
    if (a.dataset.lbact === "scan") runScan();
    else if (a.dataset.lbact === "clear") clearFilters();
    return true;
  };
  statusEl.addEventListener("click", onAction);

  listBox.addEventListener("click", e => {
    if (onAction(e)) return;
    const moreBtn = e.target.closest("[data-more]");
    const readBtn = e.target.closest("[data-read]");
    const openBtn = e.target.closest("[data-open]");
    if (moreBtn) openInfo(moreBtn.dataset.more);
    else if (openBtn) {
      const f = state.shown[Number(openBtn.dataset.open)];
      if (f) navigate("local", { path: f.path, name: f.name });
    } else if (readBtn) openKr(readBtn.dataset.read);
  });

  let searchTimer = null;
  $("#lbSearch").addEventListener("input", e => {
    $("#lbSearchClear").hidden = !e.target.value;
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => { state.query = e.target.value.trim().toLowerCase(); state.limit = PAGE; remember(); paintList(); }, 160);
  });
  $("#lbSearchClear").addEventListener("click", () => {
    clearTimeout(searchTimer);
    const box = $("#lbSearch");
    box.value = "";
    $("#lbSearchClear").hidden = true;
    state.query = ""; state.limit = PAGE; remember(); paintList();
    box.focus();
  });
  $("#lbSearchForm").addEventListener("submit", e => { e.preventDefault(); $("#lbSearch").blur(); });

  foldersBox.addEventListener("click", e => {
    const btn = e.target.closest("[data-src]");
    if (!btn || btn.dataset.src === state.src) return;
    state.src = btn.dataset.src; state.limit = PAGE; remember();
    haptic("tick");
    folderResetBtn.hidden = state.src === "all";
    foldersBox.querySelectorAll("[data-src]").forEach(b => {
      const on = b === btn;
      b.setAttribute("aria-checked", String(on));
      b.classList.toggle("is-active", on);
    });
    btn.scrollIntoView({ inline: "nearest", block: "nearest", behavior: "smooth" });
    paintList();
  });

  folderResetBtn.addEventListener("click", () => {
    if (state.src === "all") return;
    state.src = "all"; state.limit = PAGE; remember();
    paintAll();
  });

  function paintAll() {
    const pool = allItems();
    paintAccess(pool.length);
    paintFolders(pool);
    paintList(pool);
    restoreScroll();
  }

  const offScan = onScanChange(() => {
    if (state.destroyed) return;
    const info = scanInfo();
    state.scanning = info.scanning; state.scanError = info.failed;
    state.files = cachedFiles();
    paintAll();
  });

  async function refreshAccess() {
    if (!plugin) return;
    try {
      state.granted = await checkAccess();
      state.known = true;
      remember();
      if (state.destroyed) return;
      paintAll();
      if (state.granted && needsAutoScan()) runScan();
    } catch {}
  }

  const onVisible = () => { if (document.visibilityState === "visible") refreshAccess(); };
  document.addEventListener("visibilitychange", onVisible);
  activeCleanup = () => {
    state.destroyed = true;
    thumbQueue.length = 0;
    clearTimeout(searchTimer); clearTimeout(dlTick);
    offDl();
    document.removeEventListener("visibilitychange", onVisible);
    offScan();
    observer?.disconnect();
    document.removeEventListener("pointerdown", onDocDown, true);
    document.removeEventListener("keydown", onKey);
    window.removeEventListener("scroll", onScrollMenu);
    clearTimeout(holdTimer); cancelAnimationFrame(raf); holdNativePtr(false);
  };

  paintAll();
  refreshAccess();
}
