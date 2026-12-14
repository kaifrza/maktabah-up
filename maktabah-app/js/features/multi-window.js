// Multi-window reading (native): several books on one screen, started from the Library tab or the home-screen widget.
// The web layer only keeps the native side informed (book list, language, reader look) and collects the pages read.
import { getNativePlugin } from "./download-manager.js";
import { getDownloads } from "./downloads-store.js";
import { cachedFiles } from "./device-scan.js";
import { getReaderPrefs, saveReaderPrefs, getReadingPosition, saveReadingPosition, getBookmarks, setBookmarks, getHighlights, setHighlights } from "./reader-prefs.js";
import { setProgress } from "../utils/storage.js";
import { navigate, readRoute } from "../router.js";

let hooks = { lang: () => "ur", books: () => [] };
let timer = 0;

export const multiSupported = () => {
  const p = getNativePlugin();
  return Boolean(p && typeof p.openMultiReader === "function" && window.__krMuOk !== false);
};

function buildCatalog(){
  const lang = hooks.lang(), ur = lang === "ur";
  const books = hooks.books() || [];
  const byId = new Map(books.map(b => [b.id, b]));
  const items = [], seen = new Set();
  getDownloads().forEach(rec => {
    const b = byId.get(rec.bookId);
    const t = ur ? (b?.title || rec.title) : (b?.titleEn || rec.titleEn || b?.title || rec.title);
    const a = ur ? (b?.author || rec.author) : (b?.authorEn || rec.authorEn || b?.author || rec.author);
    const pos = getReadingPosition(rec.bookId);
    items.push({ t: t || "PDF", a: a || "", k: rec.bookId, id: rec.downloadId, pg: pos?.page || 1, fr: pos?.frac || 0 });
    seen.add(`${String(rec.filename || "").toLowerCase()}|${rec.size}`);
  });
  cachedFiles().slice(0, 500).forEach(f => {
    if(seen.has(`${String(f.name).toLowerCase()}|${f.size}`)) return;
    const key = `file:${f.path}`, pos = getReadingPosition(key);
    items.push({ t: String(f.name).replace(/\.pdf$/i, ""), a: "", k: key, p: f.path, pg: pos?.page || 1, fr: pos?.frac || 0 });
  });
  const prefs = getReaderPrefs();
  return { lang, theme: prefs.theme, dim: prefs.dim, keepAwake: Boolean(prefs.keepAwake), autoHide: prefs.autoHide !== false, items };
}

/** One readable book of the catalogue (what the reader's book shelf shows), or null. */
export function catalogItem(key){
  if(!key) return null;
  try{ return buildCatalog().items.find(it => it.k === key) || null; }catch{ return null; }
}

/** Opens the given books side by side in the multi window (the reader's "Together" button). Resolves true when it started. */
export async function openMultiWith(keys){
  const list = Array.from(new Set((keys || []).filter(Boolean)));
  if(list.length < 2 || !multiSupported()) return false;
  const plugin = getNativePlugin();
  try{
    await plugin.setMultiCatalog(buildCatalog());      // the native side resolves the books from this list
    await pushMultiAnnots(list);
    await plugin.openMultiReader({ start: "open", keys: list });
    return true;
  }catch(err){
    const m = String(err && (err.message || err.code) || "");
    if(/not implemented|unavailable|not included/i.test(m)) window.__krMuOk = false;
    return false;
  }
}

/** Tells the native side what can be opened (debounced; also feeds the home-screen widget). */
export function syncMultiCatalog(now = false){
  if(!multiSupported()) return;
  clearTimeout(timer);
  const run = () => { try{ getNativePlugin().setMultiCatalog(buildCatalog()).catch(() => {}); }catch{} };
  if(now) run(); else timer = setTimeout(run, 800);
}

const annotSig = new Map();     // key -> what the native side already has, so unchanged books are not sent again
let annotBusy = null;

function sigOf(marks, hl){
  const hs = JSON.stringify(hl);
  let h = 0;
  for(let i = 0; i < hs.length; i++) h = (h * 31 + hs.charCodeAt(i)) | 0;
  return `${marks.join(",")}#${hs.length}#${h}`;
}

/** Copies bookmarks + highlights of the listed books to the native side (the multi window opens them from there). */
const extraKeys = new Set();     // books outside the catalogue (e.g. just read from a file) that must be copied too
export function pushMultiAnnots(extra){
  if(!multiSupported()) return Promise.resolve();
  if(extra) [].concat(extra).forEach(k => { if(k) extraKeys.add(k); });
  if(annotBusy) return annotBusy.then(() => pushMultiAnnots());
  annotBusy = (async () => {
    try{
      const keys = Array.from(new Set([...buildCatalog().items.map(it => it.k).filter(Boolean), ...extraKeys]));
      extraKeys.clear();
      const batch = [];
      for(let i = 0; i < keys.length; i += 20){
        const part = await Promise.all(keys.slice(i, i + 20).map(async k => {
          try{
            const m = getBookmarks(k) || [];
            const h = await getHighlights(k);
            const sig = sigOf(m, h);
            if(annotSig.get(k) === sig || (!m.length && !h.length && !annotSig.has(k))) return null;
            annotSig.set(k, sig);
            return { k, m, h };
          }catch{ return null; }
        }));
        part.forEach(x => { if(x) batch.push(x); });
        while(batch.length >= 12){
          await getNativePlugin().setMultiAnnots({ items: batch.splice(0, 12) }).catch(() => {});
        }
      }
      if(batch.length) await getNativePlugin().setMultiAnnots({ items: batch }).catch(() => {});
    }catch{}
    annotBusy = null;
  })();
  return annotBusy;
}

/** Pages read in the multi-window reader go into the normal reading progress. */
let collecting = null;
export function collectMultiProgress(){
  if(!multiSupported()) return Promise.resolve();
  if(!collecting) collecting = collectNow().finally(() => { collecting = null; });
  return collecting;
}

async function collectNow(){
  try{
    const res = await getNativePlugin().takeMultiProgress();
    Object.entries(res?.progress || {}).forEach(([key, v]) => {
      const page = Number(v.page) || 0, total = Number(v.total) || 0;
      if(!page) return;
      if(total) setProgress(key, { page, totalPages: total, percent: Math.round(page / total * 100) });
      saveReadingPosition(key, page, Number(v.frac) || 0);
    });
    for(const [key, v] of Object.entries(res?.annots || {})){
      if(!v) continue;
      const m = Array.isArray(v.m) ? v.m.map(Number).filter(n => Number.isInteger(n) && n > 0) : [];
      const h = Array.isArray(v.h) ? v.h : [];
      try{
        setBookmarks(key, m);
        await setHighlights(key, h);
        annotSig.set(key, sigOf(getBookmarks(key) || [], await getHighlights(key)));
      }catch{}
    }
    if(res?.goLibrary){
      try{ if(readRoute().route !== "downloads") navigate("downloads"); }catch{}
    }
    const ui = res?.ui;
    if(ui && ui.theme){
      saveReaderPrefs({ theme: ui.theme, dim: Number.isFinite(ui.dim) ? ui.dim : getReaderPrefs().dim, keepAwake: Boolean(ui.keepAwake) });
    }
  }catch{}
}

/** start: "new" (pick books) | "resume" (last session). */
export async function openMulti(start = "new"){
  if(!multiSupported()) return false;
  syncMultiCatalog(true);
  try{
    await pushMultiAnnots();
    await getNativePlugin().openMultiReader({ start });
    return true;
  }catch(err){
    const m = String(err && (err.message || err.code) || "");
    if(/not implemented|unavailable|not included/i.test(m)) window.__krMuOk = false;
    return false;
  }
}

export async function multiSessionTitles(){
  if(!multiSupported()) return [];
  try{ return (await getNativePlugin().getMultiSession())?.titles || []; }catch{ return []; }
}

export function initMultiWindow(h){
  hooks = { ...hooks, ...h };
  if(!multiSupported()) return;
  collectMultiProgress();
  syncMultiCatalog();
  window.addEventListener("focus", () => { collectMultiProgress(); });
  window.addEventListener("pageshow", () => { collectMultiProgress(); });
  document.addEventListener("visibilitychange", () => {
    if(document.visibilityState === "visible") collectMultiProgress();
    else { syncMultiCatalog(true); pushMultiAnnots(); }
  });
}
