// Library screen (v1.36 — Native Android RecyclerView Library + Web Fallback).
// Books downloaded from this app + every PDF found on the phone.
// Files are read straight from storage; nothing is copied into app storage.
import { getDownloads, getDownloadRecord, removeDownloadRecord } from "./downloads-store.js";
import { getNativePlugin } from "./download-manager.js";
import { onScanChange, scanInfo, cachedFiles, needsAutoScan, checkAccess, accessState, runScan } from "./device-scan.js";
import { typesetCover } from "../components/book-card.js";
import { icon } from "../utils/icons.js";
import { getProgress, getHistory } from "../utils/storage.js";
import { multiSupported, openMulti, multiSessionTitles, syncMultiCatalog } from "./multi-window.js";
import { downloadManager } from "./download-manager.js";
import { getEndedDownloads } from "./downloads-store.js";
import { openSheet } from "./overlays.js";
import { haptic, hapticsEnabled, getHapticLevel, HAPTIC_LEVELS } from "../utils/haptics.js";
import { holdNativePtr, syncNativePtr } from "./native-ptr.js";
import { readRoute } from "../router.js";
import {
  sourceOf,
  normalizeView,
  nextView,
  formatBytes,
  totalBytes,
  progressInfo,
  buildSources,
  filterAndSort,
  buildNativeLibraryPayload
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

// Thumbnail queue: render up to 3 covers in parallel so scrolling stays smooth without stalling.
const thumbQueue = [];
let activeThumbs = 0;
function pumpThumbs() {
  while (activeThumbs < 3 && thumbQueue.length) {
    activeThumbs++;
    Promise.resolve().then(thumbQueue.shift()).catch(() => {}).finally(() => { activeThumbs--; pumpThumbs(); });
  }
}
function enqueueThumb(fn) { thumbQueue.push(fn); pumpThumbs(); }

let activeCleanup = null;

// Remember page counts by (file, size, modified) so opening the library shows them right away.
let pagesCache = null, pagesTimer = 0;
function loadPages() {
  if (pagesCache) return pagesCache;
  try { pagesCache = JSON.parse(localStorage.getItem(PAGES_KEY) || "{}") || {}; } catch { pagesCache = {}; }
  return pagesCache;
}
const pagesFor = key => Number(loadPages()[key]) || 0;
function rememberPages(key, n) {
  n = Number(n);
  if (!key || !(n > 0)) return;
  const map = loadPages();
  if (map[key] === n) return;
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

const VIEW_ICON = { editorial: "grid2", grid: "grid", list: "list" };

function currentThemeMode() {
  try { return document.documentElement.dataset.theme === "dark" ? "dark" : "light"; } catch { return "light"; }
}

function activeDownloadCount() {
  return downloadManager.getActiveJobs().filter(j => ["preparing", "downloading", "completing", "paused", "cancelling"].includes(j.state)).length;
}

function renderNativeLibrary(d, plugin) {
  const { lang, shell, books, navigate, downloadBookPdf } = d;
  const ur = lang === "ur";
  const T = ur ? {
    title: "لائبریری",
    deleted: "کتاب حذف ہوگئی۔",
    mwFail: "ملٹی ونڈو نہیں کھل سکی۔"
  } : {
    title: "Library",
    deleted: "Book deleted.",
    mwFail: "Could not open multi window."
  };

  // Mount minimal shell behind native view so route DOM & bottom-nav state remain consistent
  const page = shell(T.title, `<section class="lib-page"></section>`, "downloads", { actions: "" });
  page.classList.add("library-page");

  const state = {
    query: remembered.query,
    sort: ["date", "recent", "name", "size"].includes(remembered.sort) ? remembered.sort : "date",
    src: remembered.src || "all",
    view: readView(),
    granted: accessState() === true,
    known: accessState() !== null,
    scanning: scanInfo().scanning,
    scanError: scanInfo().failed,
    hasScanned: Boolean(scanInfo().at),
    files: cachedFiles(),
    mwTitles: [],
    destroyed: false
  };

  const remember = () => {
    remembered.sort = state.sort;
    remembered.query = state.query;
    remembered.src = state.src;
  };

  function makePayload(extra = {}) {
    const lv = HAPTIC_LEVELS[getHapticLevel()] || HAPTIC_LEVELS[1];
    return buildNativeLibraryPayload({
      theme: currentThemeMode(),
      lang: ur ? "ur" : "en",
      view: state.view,
      sort: state.sort,
      src: state.src,
      query: state.query,
      granted: state.granted,
      known: state.known,
      scanning: state.scanning,
      scanError: state.scanError,
      hasScanned: state.hasScanned,
      finishRefresh: Boolean(extra.finishRefresh),
      activeDownloads: activeDownloadCount(),
      failedDownloads: getEndedDownloads().length,
      multiSupported: multiSupported(),
      mwTitles: state.mwTitles,
      hapticsEnabled: hapticsEnabled(),
      hapticDur: lv.dur,
      hapticAmp: lv.amp,
      downloads: getDownloads(),
      deviceFiles: state.files,
      books: books(),
      progressMap: getProgress(),
      history: getHistory(),
      pagesMap: loadPages()
    });
  }

  let updateQueued = 0;
  function pushUpdate(extra = {}) {
    if (state.destroyed) return;
    if (extra.finishRefresh) {
      clearTimeout(updateQueued);
      updateQueued = 0;
      plugin.updateNativeLibrary(makePayload(extra)).catch(() => {});
      return;
    }
    if (updateQueued) return;
    updateQueued = setTimeout(() => {
      updateQueued = 0;
      if (state.destroyed) return;
      plugin.updateNativeLibrary(makePayload()).catch(() => {});
    }, 32);
  }

  function nativeToast(msg) {
    if (!msg) return;
    try { plugin.showNativeLibraryToast({ message: String(msg) }).catch(() => {}); } catch {}
  }

  window.__krNativeLibraryActive = true;
  window.__krNativeLibToast = nativeToast;
  syncNativePtr("downloads");

  window.__krLibEvent = (event, payload = {}) => {
    if (state.destroyed) return;
    switch (event) {
      case "openBook":
        if (payload.kind === "kr" && payload.id) {
          navigate("local", { book: String(payload.id) });
        } else if (payload.path) {
          navigate("local", { path: String(payload.path), name: String(payload.name || "") });
        }
        break;
      case "redownload": {
        const id = String(payload.id || "");
        const b = books().find(x => x.id === id);
        if (!b) {
          removeDownloadRecord(id);
          pushUpdate();
          return;
        }
        downloadBookPdf(b);
        break;
      }
      case "deleteBook": {
        const id = String(payload.id || "");
        const rec = getDownloadRecord(id);
        Promise.resolve(rec ? plugin.deleteDownload({ id: rec.downloadId }).catch(() => {}) : null).finally(() => {
          removeDownloadRecord(id);
          if (!state.destroyed) {
            nativeToast(T.deleted);
            pushUpdate();
          }
        });
        break;
      }
      case "navigate": {
        const route = String(payload.route || "");
        if (route) navigate(route);
        break;
      }
      case "openMulti": {
        const mode = payload.mode === "resume" ? "resume" : "new";
        Promise.resolve(openMulti(mode)).then(ok => {
          if (!ok && !state.destroyed) nativeToast(T.mwFail);
        }).catch(() => {
          if (!state.destroyed) nativeToast(T.mwFail);
        });
        break;
      }
      case "requestAccess":
        plugin.requestStorageAccess().catch(() => {});
        break;
      case "scan":
        runScan();
        break;
      case "refresh":
        Promise.resolve(runScan()).catch(() => {}).finally(() => {
          if (!state.destroyed) pushUpdate({ finishRefresh: true });
        });
        break;
      case "stateChanged":
        if (payload.view) { state.view = normalizeView(payload.view); saveView(state.view); }
        if (payload.sort && ["date", "recent", "name", "size"].includes(payload.sort)) state.sort = payload.sort;
        if (typeof payload.src === "string") state.src = payload.src || "all";
        if (typeof payload.query === "string") state.query = payload.query;
        remember();
        break;
      case "pagesDiscovered":
        if (payload.key && Number(payload.pages) > 0) {
          rememberPages(String(payload.key), Number(payload.pages));
        }
        break;
      case "back":
        navigate("home", {}, { replace: true });
        break;
      default:
        break;
    }
  };

  let dlTick = 0;
  const offDl = downloadManager.subscribe(() => {
    if (state.destroyed || dlTick) return;
    dlTick = setTimeout(() => {
      dlTick = 0;
      pushUpdate();
    }, 350);
  });

  const offScan = onScanChange(() => {
    if (state.destroyed) return;
    const info = scanInfo();
    state.scanning = info.scanning;
    state.scanError = info.failed;
    state.hasScanned = Boolean(info.at);
    state.files = cachedFiles();
    pushUpdate();
  });

  function refreshMulti() {
    if (!multiSupported()) return;
    syncMultiCatalog();
    Promise.resolve(multiSessionTitles()).then(titles => {
      if (state.destroyed) return;
      state.mwTitles = Array.isArray(titles) ? titles : [];
      pushUpdate();
    }).catch(() => {});
  }

  async function refreshAccess() {
    try {
      state.granted = await checkAccess();
      state.known = true;
      if (state.destroyed) return;
      pushUpdate();
      if (state.granted && needsAutoScan()) runScan();
    } catch {}
  }

  const themeMo = new MutationObserver(() => {
    if (!state.destroyed) pushUpdate();
  });
  themeMo.observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });

  const onVisible = () => {
    if (state.destroyed || document.visibilityState !== "visible") return;
    refreshAccess();
    refreshMulti();
    pushUpdate();
  };
  document.addEventListener("visibilitychange", onVisible);

  const teardownListeners = () => {
    state.destroyed = true;
    clearTimeout(updateQueued);
    clearTimeout(dlTick);
    offDl();
    offScan();
    themeMo.disconnect();
    document.removeEventListener("visibilitychange", onVisible);
    if (window.__krLibEvent) window.__krLibEvent = null;
  };

  activeCleanup = () => {
    teardownListeners();
    const nextRoute = readRoute().route;
    if (nextRoute === "local") {
      // Zero-flash reader handoff: keep native Library mounted underneath MuReaderActivity
      plugin.pauseNativeLibrary({ paused: true }).catch(() => {});
    } else {
      window.__krNativeLibraryActive = false;
      window.__krNativeLibToast = null;
      plugin.hideNativeLibrary({ animated: true }).catch(() => {});
      syncNativePtr(nextRoute);
    }
  };

  plugin.showNativeLibrary(makePayload()).then(
    () => {
      window.__krNativeLibOk = true;
      if (state.destroyed) return;
      refreshMulti();
      refreshAccess();
    },
    () => {
      // Graceful fallback for older APKs that don't expose showNativeLibrary yet
      if (state.destroyed) return;
      window.__krNativeLibOk = false;
      window.__krNativeLibraryActive = false;
      window.__krNativeLibToast = null;
      teardownListeners();
      activeCleanup = null;
      syncNativePtr("downloads");
      renderWebLibrary(d);
    }
  );
}

export function renderLibrary(d) {
  cleanupLibrary();
  const plugin = getNativePlugin();
  if (plugin && typeof plugin.showNativeLibrary === "function" && window.__krNativeLibOk !== false) {
    renderNativeLibrary(d, plugin);
    return;
  }
  renderWebLibrary(d);
}

function renderWebLibrary(d) {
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
    title: "لائبریری", clear: "صاف کریں", close: "بند کریں", cancel: "بند",
    searchBtn: "تلاش کریں", search: "آف لائن کتابیں، مصنف یا PDF تلاش کریں…",
    sortDate: "تازہ ترین", sortRecent: "حال ہی میں پڑھی گئی", sortName: "نام", sortSize: "سائز", sortBy: "ترتیب",
    viewEditorial: "2 کالم", viewGrid: "3 کالم", viewList: "فہرست", viewSwitch: "منظر بدلیں",
    filterBy: "ذریعہ",
    pageShort: (p, tot) => tot ? `صفحہ ${p} / ${tot}` : `صفحہ ${p}`,
    pctRead: n => `${n}% پڑھا گیا`,
    src: { all: "سب", maktabah: "مکتبہ", whatsapp: "واٹس ایپ", documents: "دستاویزات", download: "ڈاؤنلوڈ", telegram: "ٹیلیگرام", other: "دیگر" },
    pages: n => `${n} صفحات`, found: n => `${n} کتب`, scanning: "PDF فائلیں تلاش کی جا رہی ہیں…",
    scanFailed: "تلاش مکمل نہیں ہو سکی۔", rescan: "دوبارہ تلاش کریں", more: "مزید دکھائیں", androidOnly: "فون کی PDF اسکیننگ اینڈرائیڈ ایپ میں کام کرتی ہے۔",
    accessTitle: "فون کی PDF فائلیں دیکھنے کی اجازت دیں",
    accessText: "اجازت دینے کے بعد ایپ آپ کے فون کی تمام PDF فائلیں یہاں دکھا سکے گی۔ فائلیں کہیں کاپی یا اپلوڈ نہیں ہوتیں۔", accessBtn: "اجازت دیں",
    krEmptyT: "ابھی کوئی کتاب نہیں", krEmpty: "کسی بھی کتاب کا ڈاؤنلوڈ بٹن دبائیں، وہ یہاں آف لائن مل جائے گی۔", browse: "کتابیں دیکھیں",
    devEmptyT: "کوئی PDF نہیں ملی", devEmpty: "فون میں PDF فائلیں نہیں ملیں۔",
    scanNeverT: "فون کی PDF فائلیں", scanNever: "ابھی تلاش نہیں ہوئیں۔", scanNow: "ابھی تلاش کریں",
    noMatchT: "کوئی نتیجہ نہیں ملا", noMatch: "کوئی اور لفظ یا ذریعہ آزما کر دیکھیں۔", clearAll: "فلٹر ہٹائیں",
    missing: "فائل نہیں ملی", del: "حذف کریں", delPhone: "فون سے حذف کریں", delTitle: "فائل حذف کریں؟",
    delMsg: "یہ کتاب آپ کے فون کے ڈاؤنلوڈز فولڈر سے بھی حذف ہو جائے گی۔", deleted: "کتاب حذف ہوگئی۔",
    again: "دوبارہ ڈاؤنلوڈ کریں", againMsg: "یہ فائل فون میں موجود نہیں۔ کیا دوبارہ ڈاؤنلوڈ کریں؟",
    details: "تفصیل", infoSize: "سائز", infoPages: "صفحات", infoAdded: "ڈاؤنلوڈ کی تاریخ", openBook: "کتاب کھولیں", moreFor: "مزید اختیارات",
    dlTitle: "ڈاؤنلوڈز", dlActive: n => `${n} ڈاؤنلوڈ جاری`, dlFailed: n => `${n} ناکام`,
    mwTitle: "ملٹی ونڈو", mwSub: "ایک ساتھ 4 کتابیں، اسپلٹ اسکرین میں", mwNew: "نئی ونڈو", mwResume: "جاری رکھیں", mwLast: "پچھلی بار", mwFail: "ملٹی ونڈو نہیں کھل سکی۔"
  } : {
    title: "Library", clear: "Clear", close: "Close", cancel: "Cancel",
    searchBtn: "Search library", search: "Search books, authors, PDFs…",
    sortDate: "Newest", sortRecent: "Recently Read", sortName: "Name", sortSize: "Size", sortBy: "Sort by",
    viewEditorial: "2-column showcase", viewGrid: "3-column shelf", viewList: "Scholarly index", viewSwitch: "Switch view",
    filterBy: "Source",
    pageShort: (p, tot) => tot ? `p. ${p} / ${tot}` : `p. ${p}`,
    pctRead: n => `${n}% read`,
    src: { all: "All", maktabah: "Maktabah", whatsapp: "WhatsApp", documents: "Documents", download: "Downloads", telegram: "Telegram", other: "Other" },
    pages: n => n === 1 ? "1 page" : `${n} pages`, found: n => n === 1 ? "1 book" : `${n} books`, scanning: "Looking for PDFs…",
    scanFailed: "The scan could not finish.", rescan: "Scan again", more: "Show more", androidOnly: "Phone PDF scanning works in the Android app.",
    accessTitle: "Allow access to PDFs on your phone",
    accessText: "Once allowed, the app can list every PDF on your phone here. Files are never copied or uploaded.", accessBtn: "Allow access",
    krEmptyT: "No books yet", krEmpty: "Tap Download on any book and it will be here to read offline.", browse: "Browse books",
    devEmptyT: "No PDFs found", devEmpty: "There are no PDF files on this phone.",
    scanNeverT: "PDFs on this phone", scanNever: "Not scanned yet.", scanNow: "Scan now",
    noMatchT: "No results found", noMatch: "Try another word or source.", clearAll: "Clear filters",
    missing: "File not found", del: "Delete", delPhone: "Delete from phone", delTitle: "Delete this file?",
    delMsg: "The book will also be removed from your phone's Downloads folder.", deleted: "Book deleted.",
    again: "Download again", againMsg: "This file is no longer on your phone. Download it again?",
    details: "Details", infoSize: "Size", infoPages: "Pages", infoAdded: "Downloaded", openBook: "Open book", moreFor: "More options",
    dlTitle: "Downloads", dlActive: n => `${n} downloading`, dlFailed: n => `${n} failed`,
    mwTitle: "Multi window", mwSub: "Read up to 4 books together, split screen", mwNew: "New window", mwResume: "Resume", mwLast: "Last time", mwFail: "Could not open multi window."
  };

  const viewLabel = { editorial: T.viewEditorial, grid: T.viewGrid, list: T.viewList };
  const plugin = getNativePlugin();
  const state = {
    query: remembered.query,
    searchOpen: Boolean(remembered.query),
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
    destroyed: false
  };
  const sortLabel = { date: T.sortDate, recent: T.sortRecent, name: T.sortName, size: T.sortSize };
  if (!sortLabel[state.sort]) state.sort = "date";

  // Header Actions: Collapsible Search + Multi-Window + Downloads
  const headActions = `<button type="button" class="icon-btn hdr-act${state.searchOpen ? " is-active" : ""}" id="lbSearchBtn" aria-label="${T.searchBtn}" title="${T.searchBtn}" aria-expanded="${state.searchOpen}">${icon("search")}</button>${multiSupported() ? `<button type="button" class="icon-btn hdr-act" id="mwBtn" aria-label="${T.mwTitle}" title="${T.mwTitle}">${icon("layers")}<i class="lb-badge is-dot" id="mwDot" hidden></i></button>` : ""}<button type="button" class="icon-btn hdr-act" id="dlBtn" aria-label="${T.dlTitle}" title="${T.dlTitle}">${icon("download")}<i class="lb-badge" id="dlBadge" hidden></i></button>`;

  const page = shell(T.title, `<section class="lib-page">
    <div id="lbAccess"></div>
    <div class="lb-search-wrap" id="lbSearchWrap" ${state.searchOpen ? "" : "hidden"}>
      <form class="search-pill lb-search" id="lbSearchForm" role="search">
        <span class="search-pill-icon" aria-hidden="true">${icon("search")}</span>
        <input id="lbSearch" type="search" placeholder="${T.search}" aria-label="${T.search}" autocomplete="off" enterkeyhint="search">
        <button class="search-pill-clear" id="lbSearchClear" type="button" hidden aria-label="${T.clear}">
          <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M6 6l12 12M18 6 6 18"/></svg>
        </button>
      </form>
      <button type="button" class="lb-search-cancel" id="lbSearchCancel">${T.cancel}</button>
    </div>
    <div class="lb-sticky" id="lbSticky">
      <div class="lb-chips" id="lbChips" role="radiogroup" aria-label="${T.filterBy}" hidden></div>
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
          <button type="button" class="lb-vcycle" id="lbViewBtn" aria-label="${T.viewSwitch}: ${viewLabel[state.view]}" title="${viewLabel[state.view]}">
            <span class="lb-vcycle-ico" id="lbViewIco">${icon(VIEW_ICON[state.view])}</span>
          </button>
        </div>
      </div>
    </div>
    <section class="lb-section" id="lbList"></section>
  </section>`, "downloads", { actions: headActions });
  page.classList.add("library-page");

  const headEl = page.previousElementSibling;
  const $ = s => page.querySelector(s) || headEl?.querySelector(s);
  const accessBox = $("#lbAccess");
  const chipsBox = $("#lbChips");
  const listBox = $("#lbList");
  const statusEl = $("#lbStatus");
  const viewBtn = $("#lbViewBtn");
  const viewIco = $("#lbViewIco");
  const searchBtn = $("#lbSearchBtn");
  const searchWrap = $("#lbSearchWrap");
  const searchInput = $("#lbSearch");
  const searchClear = $("#lbSearchClear");
  const searchCancel = $("#lbSearchCancel");

  searchInput.value = state.query;
  searchClear.hidden = !state.query;

  const remember = () => {
    remembered.sort = state.sort;
    remembered.query = state.query;
    remembered.limit = state.limit;
    remembered.src = state.src;
  };

  function setSearchOpen(open, { focus = true, clear = false } = {}) {
    state.searchOpen = Boolean(open);
    searchWrap.hidden = !state.searchOpen;
    searchBtn?.classList.toggle("is-active", state.searchOpen || Boolean(state.query));
    searchBtn?.setAttribute("aria-expanded", String(state.searchOpen));
    if (clear && state.query) {
      clearTimeout(searchTimer);
      searchInput.value = "";
      searchClear.hidden = true;
      state.query = "";
      state.limit = PAGE;
      remember();
      paintList();
    }
    if (state.searchOpen && focus) {
      requestAnimationFrame(() => searchInput.focus());
    } else if (!state.searchOpen) {
      searchInput.blur();
    }
  }

  // Downloads header badge
  function paintDl() {
    if (state.destroyed) return;
    const n = downloadManager.getActiveJobs().filter(j => ["preparing", "downloading", "completing", "paused", "cancelling"].includes(j.state)).length;
    const failed = getEndedDownloads().length;
    const btn = $("#dlBtn"), badge = $("#dlBadge");
    btn.classList.toggle("is-busy", n > 0);
    if (n) { badge.hidden = false; badge.className = "lb-badge"; badge.textContent = String(n); }
    else if (failed) { badge.hidden = false; badge.className = "lb-badge is-dot is-danger"; badge.textContent = ""; }
    else badge.hidden = true;
    btn.setAttribute("aria-label", n ? `${T.dlTitle} (${T.dlActive(n)})` : failed ? `${T.dlTitle} (${T.dlFailed(failed)})` : T.dlTitle);
  }
  $("#dlBtn").addEventListener("click", () => navigate("transfers"));
  let dlTick = 0;
  const offDl = downloadManager.subscribe(() => { if (!dlTick) dlTick = setTimeout(() => { dlTick = 0; paintDl(); }, 400); });
  paintDl();

  function paintViewButton(animate = false) {
    const label = viewLabel[state.view] || T.viewEditorial;
    viewIco.innerHTML = icon(VIEW_ICON[state.view] || "grid2");
    viewBtn.setAttribute("aria-label", `${T.viewSwitch}: ${label}`);
    viewBtn.setAttribute("title", label);
    if (animate) {
      viewBtn.classList.remove("is-pop");
      void viewBtn.offsetWidth;
      viewBtn.classList.add("is-pop");
    }
  }
  paintViewButton(false);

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
  const metaRow = (x, cls, withSize, extraTail = "") => {
    const fb = ltr(formatBytes(x.size));
    const tailParts = [];
    if (withSize && fb) tailParts.push(fb);
    if (extraTail) tailParts.push(extraTail);
    const tail = tailParts.join(" · ");
    const fallback = extraTail ? `${fb} · ${extraTail}` : fb;
    return `<span class="${cls}" data-pg="${escapeHTML(x.pagesKey)}" data-fb="${escapeHTML(fallback)}" data-tail="${escapeHTML(tail)}"><span>${escapeHTML(pgText(x.pages, fallback, tail))}</span></span>`;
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

  // Telegram-Inspired Source Filter Chips (no count numbers — clean icon + label only)
  function paintChips(pool) {
    const sources = buildSources(pool);
    const keys = sources.map(c => c.key);
    if (keys.length && !keys.includes(state.src)) {
      state.src = "all";
      remember();
    }
    if (!sources.length) {
      if (state.src !== "all") { state.src = "all"; remember(); }
      chipsBox.hidden = true;
      chipsBox.innerHTML = "";
      return;
    }
    chipsBox.hidden = false;
    chipsBox.innerHTML = sources.map(c => {
      const on = c.key === state.src;
      const ico = c.key === "all" ? "" : `<span class="lb-chip-ico" aria-hidden="true">${icon(c.icon)}</span>`;
      return `<button type="button" class="lb-chip${on ? " active" : ""}" role="radio" aria-checked="${on}" data-src="${c.key}">${ico}<span class="lb-chip-txt">${escapeHTML(T.src[c.key] || c.key)}</span></button>`;
    }).join("");
  }

  // Per-cover skeleton shimmer helpers
  const activeCoverObservers = [];
  function disconnectCoverObservers() {
    while (activeCoverObservers.length) {
      try { activeCoverObservers.pop().disconnect(); } catch {}
    }
  }
  function finishCoverLoad(box) {
    if (!box || !box.classList.contains("is-cov-loading")) return;
    box.classList.remove("is-cov-loading");
    const sk = box.querySelector(".lb-cov-skel");
    if (sk) setTimeout(() => { if (!box.classList.contains("is-cov-loading")) sk.remove(); }, 300);
  }
  function needsCoverLoad(x) {
    if (x.cover) return true;
    if (!plugin) return false;
    if (x.kind === "dev") return true;
    return Boolean(x.rec && x.rec.downloadId !== undefined && x.rec.downloadId !== null);
  }
  function coverSkeletonHTML(isMini) {
    return `<span class="lb-cov-skel${isMini ? " is-mini" : ""}" aria-hidden="true"><i class="lb-sk-spine"></i>${isMini ? "" : `<i class="lb-sk-line w68"></i><i class="lb-sk-rule"></i><i class="lb-sk-line w44"></i>`}</span>`;
  }
  function settleWiredCover(box) {
    if (!box.classList.contains("is-cov-loading")) return;
    const img = box.querySelector("img");
    if (!img) {
      // No remote cover img; if native PDF thumb will populate it, keep skeleton until observer finishes.
      if (!(plugin && box.dataset.did)) finishCoverLoad(box);
      return;
    }
    if (img.classList.contains("is-loaded") || (img.complete && img.naturalWidth > 0)) {
      finishCoverLoad(box);
      return;
    }
    const done = () => finishCoverLoad(box);
    img.addEventListener("load", done, { once: true });
    img.addEventListener("error", done, { once: true });
    if (typeof MutationObserver !== "undefined") {
      const mo = new MutationObserver(() => {
        if (!img.isConnected || img.classList.contains("is-loaded")) {
          mo.disconnect();
          done();
        }
      });
      mo.observe(box, { childList: true, subtree: true, attributes: true, attributeFilter: ["class"] });
      activeCoverObservers.push(mo);
    }
  }

  const hasPendingRemoteCover = box => Boolean(box?.querySelector("img[data-cover-src]:not(.is-loaded)"));
  const observer = ("IntersectionObserver" in window && plugin) ? new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      observer.unobserve(entry.target);
      const box = entry.target;
      const file = { path: box.dataset.path, did: box.dataset.did, key: box.dataset.key, size: Number(box.dataset.size), modified: Number(box.dataset.mod) };
      enqueueThumb(async () => {
        if (state.destroyed || !box.isConnected) return;
        try {
          const key = file.did ? file.key : `${file.path}|${file.size}|${file.modified}`;
          const res = await plugin.thumbnail(file.did ? { id: file.did, key, width: 240 } : { path: file.path, key, width: 240 });
          if (res?.pages) { rememberPages(key, res.pages); applyPages(key, Number(res.pages)); }
          if (res?.data && box.isConnected) {
            const img = new Image();
            img.alt = "";
            img.addEventListener("load", () => { img.classList.add("is-loaded"); finishCoverLoad(box); }, { once: true });
            img.addEventListener("error", () => { img.remove(); if (!hasPendingRemoteCover(box)) finishCoverLoad(box); }, { once: true });
            img.src = res.data;
            box.appendChild(img);
          } else if (!hasPendingRemoteCover(box)) {
            finishCoverLoad(box);
          }
        } catch {
          if (!hasPendingRemoteCover(box)) finishCoverLoad(box);
        }
      });
    });
  }, { rootMargin: "600px 0px" }) : null;

  const krThumb = x => (x.rec && x.rec.downloadId !== undefined && x.rec.downloadId !== null)
    ? `data-did="${escapeHTML(String(x.rec.downloadId))}" data-key="${escapeHTML(x.pagesKey)}"`
    : "";

  // 2-Col Editorial: inline bottom scrim + brushed antique-gold progress bar
  function coverScrimProgress(pr) {
    if (!pr.started) return "";
    const pct = Math.round(pr.pct);
    const label = escapeHTML(T.pctRead(pct));
    return `<span class="lb-cov-prog${pr.done ? " is-done" : ""}" role="img" aria-label="${label}" title="${label}">
      <span class="lb-cov-track"><i style="width:${pr.pct.toFixed(1)}%"></i></span>
      <span class="lb-cov-pct">${ltr(pct + "%")}</span>
    </span>`;
  }

  // 3-Col Shelf: whisper-thin brushed-gold progress line right beneath cover
  function shelfUnderProgress(pr) {
    if (!pr.started) return "";
    const pct = Math.round(pr.pct);
    const label = escapeHTML(T.pctRead(pct));
    return `<span class="lb-under-prog${pr.done ? " is-done" : ""}" role="img" aria-label="${label}" title="${label}"><i style="width:${pr.pct.toFixed(1)}%"></i></span>`;
  }

  // Scholarly Index List: brushed-gold hairline progress track + exact tabular page marker
  function indexProgressRow(pr) {
    if (!pr.started) return "";
    const pct = Math.round(pr.pct);
    const label = escapeHTML(T.pctRead(pct));
    const pageTxt = pr.page > 0 ? T.pageShort(pr.page, pr.total) : `${pct}%`;
    return `<span class="lb-idx-prog${pr.done ? " is-done" : ""}" role="img" aria-label="${label}" title="${label}">
      <span class="lb-idx-track"><i style="width:${pr.pct.toFixed(1)}%"></i></span>
      <span class="lb-idx-page">${escapeHTML(ltr(pageTxt))}</span>
    </span>`;
  }

  function cardHTML(x, i, view, progressMap) {
    const title = escapeHTML(x.title);
    const pr = progressInfo(x, progressMap);
    const srcName = T.src[x.src] || "";
    const subText = x.author || srcName;
    const listSrcTail = (state.src === "all" && srcName && x.author) ? srcName : "";
    const loading = needsCoverLoad(x);
    const loadCls = loading ? " is-cov-loading" : "";

    if (x.kind === "kr") {
      const missing = state.missing.has(x.id);
      const id = escapeHTML(x.id);
      const art = `${typesetCover(x.title, x.author, x.id)}${x.cover ? coverMarkup(escapeHTML(x.cover)) : ""}`;
      const more = `<button class="file-more" type="button" data-more="${id}" aria-label="${T.moreFor}" title="${T.moreFor}">${icon("more")}</button>`;

      if (view === "editorial") {
        return `
        <article class="file-card is-editorial${missing ? " is-missing" : ""}" data-book="${id}">
          <button class="file-card-main" type="button" data-read="${id}">
            <span class="cover lb-spine file-card-cover file-thumb${loadCls}" ${krThumb(x)}>${art}${loading ? coverSkeletonHTML(false) : ""}${coverScrimProgress(pr)}${missing ? `<span class="file-card-flag">${icon("alert")}</span>` : ""}</span>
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
        <article class="file-card is-shelf${missing ? " is-missing" : ""}" data-book="${id}">
          <button class="file-card-main" type="button" data-read="${id}">
            <span class="cover lb-spine file-card-cover file-thumb${loadCls}" ${krThumb(x)}>${art}${loading ? coverSkeletonHTML(false) : ""}${missing ? `<span class="file-card-flag">${icon("alert")}</span>` : ""}</span>
            ${shelfUnderProgress(pr)}
            <strong class="file-card-title">${title}</strong>
            ${subText ? `<span class="file-card-sub">${escapeHTML(subText)}</span>` : metaRow(x, "file-card-meta", false)}
            ${missing ? `<span class="file-sr">${T.missing}</span>` : ""}
          </button>
          ${more}
        </article>`;
      }
      return `
      <article class="file-row${missing ? " is-missing" : ""}" data-book="${id}">
        <button class="file-main" type="button" data-read="${id}">
          <span class="cover is-mini lb-spine file-thumb${loadCls}" ${krThumb(x)}>${art}${loading ? coverSkeletonHTML(true) : ""}</span>
          <span class="file-info">
            <strong class="file-title">${title}</strong>
            ${subText ? `<span class="file-sub">${escapeHTML(subText)}</span>` : ""}
            ${metaRow(x, "file-meta", true, listSrcTail)}
            ${missing ? `<span class="file-flag">${icon("alert")}${T.missing}</span>` : ""}
            ${indexProgressRow(pr)}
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
          <span class="cover lb-spine file-card-cover file-thumb is-pdf${loadCls}" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b>${loading ? coverSkeletonHTML(false) : ""}${coverScrimProgress(pr)}</span>
          <strong class="file-card-title">${title}</strong>
          ${srcName ? `<span class="file-card-sub">${escapeHTML(srcName)}</span>` : ""}
          ${metaRow(x, "file-card-meta", true)}
        </button>
      </article>`;
    }
    if (view === "grid") {
      return `
      <article class="file-card is-shelf">
        <button class="file-card-main" type="button" data-open="${i}">
          <span class="cover lb-spine file-card-cover file-thumb is-pdf${loadCls}" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b>${loading ? coverSkeletonHTML(false) : ""}</span>
          ${shelfUnderProgress(pr)}
          <strong class="file-card-title">${title}</strong>
          ${srcName ? `<span class="file-card-sub">${escapeHTML(srcName)}</span>` : metaRow(x, "file-card-meta", false)}
        </button>
      </article>`;
    }
    return `
      <article class="file-row">
        <button class="file-main" type="button" data-open="${i}">
          <span class="cover is-mini lb-spine file-thumb is-pdf${loadCls}" ${thumb}>${icon("pdf", "file-glyph")}<b class="file-ext">PDF</b>${loading ? coverSkeletonHTML(true) : ""}</span>
          <span class="file-info">
            <strong class="file-title">${title}</strong>
            <span class="file-sub">${escapeHTML(srcName)}</span>
            ${metaRow(x, "file-meta", true)}
            ${indexProgressRow(pr)}
          </span>
        </button>
      </article>`;
  }

  function paintList(prePool) {
    thumbQueue.length = 0;
    disconnectCoverObservers();
    if (observer) observer.disconnect();
    const pool = prePool || allItems();
    const progressMap = getProgress();
    const history = getHistory();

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
    if (searchBtn) searchBtn.hidden = !pool.length && !state.query;

    const view = state.view;
    if (!list.length) {
      if (!pool.length && state.granted && state.scanning && !state.query) {
        const sk = view === "list"
          ? `<div class="file-row is-skeleton"><span class="cover is-mini file-thumb is-cov-loading">${coverSkeletonHTML(true)}</span><span class="file-info"><i class="sk w70"></i><i class="sk w40"></i><i class="sk w55"></i></span></div>`.repeat(5)
          : `<div class="file-card is-skeleton"><span class="cover file-card-cover file-thumb is-cov-loading">${coverSkeletonHTML(false)}</span><i class="sk w70"></i><i class="sk w40"></i></div>`.repeat(view === "editorial" ? 4 : 6);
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
    listBox.querySelectorAll(".file-thumb:not(.is-pdf)").forEach(el => {
      wireCover(el);
      settleWiredCover(el);
    });
    $("#lbMore")?.addEventListener("click", () => { state.limit += PAGE; remember(); paintList(); });
    if (observer && plugin) listBox.querySelectorAll(".is-pdf, .file-thumb[data-did]").forEach(el => observer.observe(el));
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
  const onKey = e => {
    if (e.key === "Escape") {
      if (menuOpen) closeMenu();
      else if (state.searchOpen) setSearchOpen(false, { clear: !state.query });
    }
  };
  const onScrollMenu = () => {
    if (press?.scrub) measure();
    else if (menuOpen && !press && Math.abs(window.scrollY - openedAtY) > 40) closeMenu();
  };
  document.addEventListener("pointerdown", onDocDown, true);
  document.addEventListener("keydown", onKey);
  window.addEventListener("scroll", onScrollMenu, { passive: true });

  // ---------- Single-Button Cycling View Switcher ----------
  viewBtn.addEventListener("click", () => {
    state.view = nextView(state.view);
    saveView(state.view);
    haptic("tick");
    paintViewButton(true);
    paintList();
  });

  // ---------- Collapsible Header Search ----------
  searchBtn?.addEventListener("click", () => {
    haptic("tick");
    if (state.searchOpen) {
      setSearchOpen(false, { clear: true });
    } else {
      setSearchOpen(true, { focus: true });
    }
  });
  searchCancel.addEventListener("click", () => {
    haptic("tick");
    setSearchOpen(false, { clear: true });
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
    body.innerHTML = `<div class="lb-sum"><span class="cover is-mini lb-spine file-thumb">${art}</span><div><strong>${escapeHTML(x.title)}</strong>${x.author ? `<span>${escapeHTML(x.author)}</span>` : ""}</div></div>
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
    searchInput.value = "";
    searchClear.hidden = true;
    state.query = ""; state.src = "all"; state.limit = PAGE; remember();
    setSearchOpen(false, { focus: false });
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
  searchInput.addEventListener("input", e => {
    searchClear.hidden = !e.target.value;
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      state.query = e.target.value.trim().toLowerCase();
      state.limit = PAGE;
      remember();
      searchBtn?.classList.toggle("is-active", state.searchOpen || Boolean(state.query));
      paintList();
    }, 150);
  });
  searchClear.addEventListener("click", () => {
    clearTimeout(searchTimer);
    searchInput.value = "";
    searchClear.hidden = true;
    state.query = ""; state.limit = PAGE; remember(); paintList();
    searchInput.focus();
  });
  $("#lbSearchForm").addEventListener("submit", e => { e.preventDefault(); searchInput.blur(); });

  chipsBox.addEventListener("click", e => {
    const btn = e.target.closest("[data-src]");
    if (!btn || btn.dataset.src === state.src) return;
    state.src = btn.dataset.src; state.limit = PAGE; remember();
    haptic("tick");
    chipsBox.querySelectorAll("[data-src]").forEach(b => {
      const on = b === btn;
      b.setAttribute("aria-checked", String(on));
      b.classList.toggle("active", on);
    });
    btn.scrollIntoView({ inline: "center", block: "nearest", behavior: "smooth" });
    paintList();
  });

  function paintAll() {
    const pool = allItems();
    paintAccess(pool.length);
    paintChips(pool);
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
    disconnectCoverObservers();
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
