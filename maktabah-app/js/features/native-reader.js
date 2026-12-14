// Native MuPDF reader bridge.
// Books open in the native MuPDF reader (MuReaderActivity). If it is missing or the file cannot be opened,
// the caller shows a message and returns to the previous screen.
// All reading state still lives in localStorage: we pass it in and save what comes back.
import { getNativePlugin } from "./download-manager.js";
import { getBookProgress, setProgress } from "../utils/storage.js";
import { collectMultiProgress, pushMultiAnnots, syncMultiCatalog, catalogItem, openMultiWith } from "./multi-window.js";
import { getReaderPrefs, saveReaderPrefs, getBookmarks, setBookmarks, getHighlights, setHighlights, getReadingPosition, saveReadingPosition, migrateReaderKey } from "./reader-prefs.js";

export function nativeReaderWanted(){
  const plugin = getNativePlugin();
  return Boolean(plugin && typeof plugin.openMuReader === "function" && window.__krMuOk !== false);
}

/** Positions the reader saved while it was paused (also when it was left with Home / Recents and never returned a result). */
export async function collectReaderPositions(){
  const plugin = getNativePlugin();
  if(!plugin || typeof plugin.takeReaderPositions !== "function") return;
  try{
    const res = await plugin.takeReaderPositions();
    for(const [k, v] of Object.entries(res?.positions || {})){
      const page = Number(v?.page) || 0, total = Number(v?.total) || 0;
      if(!k || !page) continue;
      if(total) setProgress(k, { page, totalPages: total, percent: Math.round(page / total * 100) });
      saveReadingPosition(k, page, Number(v.frac) || 0);
    }
  }catch{}
}
try{
  window.addEventListener("focus", () => { collectReaderPositions(); });
  document.addEventListener("visibilitychange", () => { if(document.visibilityState === "visible") collectReaderPositions(); });
}catch{}

/**
 * The reader's book shelf closed the reader with a pick. Everything of the old book is saved by now.
 * "here": the picked book opens in the normal reader. "together": old and picked book open side by side in the multi window.
 */
async function openNext(nextKey, mode, { lang, curKey, onFallback }){
  try{
    if(mode === "together"){
      if(await openMultiWith([curKey, nextKey])) return;
      mode = "here";                       // no multi window in this build: at least open the picked book
    }
    const it = catalogItem(nextKey);
    if(!it) return;
    await openInNativeReader({ lang, title: it.t, source: it.p ? { path: it.p } : { id: it.id }, progressKey: it.k, onFallback });
  }catch(err){
    console.warn("Could not open the picked book:", err && (err.message || err));
  }
}

/** Resolves true when the native reader handled (and closed) the book, false when it could not be used. */
export async function openInNativeReader({ lang, title, source, progressKey, legacyKey, onFallback }){
  if(!nativeReaderWanted()) return false;
  const plugin = getNativePlugin();
  const key = progressKey;
  if(key && legacyKey){
    await migrateReaderKey(legacyKey, key);
    if(!getBookProgress(key)){ const old = getBookProgress(legacyKey); if(old) setProgress(key, old); }
  }
  syncMultiCatalog(true);                // the reader's book shelf lists what the catalogue holds right now
  await collectMultiProgress();          // bookmarks / drawings made in the multi window must be in before this book opens
  await collectReaderPositions();        // a book left with Home / Recents keeps the page it was left on
  const prefs = getReaderPrefs();
  const pos = key ? getReadingPosition(key) : null;
  try{
    const r = await plugin.openMuReader({
      ...source,
      title, lang, key: key || "",
      page: pos ? pos.page : 1, frac: pos ? pos.frac : 0,
      theme: prefs.theme, dim: prefs.dim, keepAwake: prefs.keepAwake, autoHide: prefs.autoHide,
      marks: key ? getBookmarks(key) : [],
      highlights: key ? await getHighlights(key) : []
    });
    if(r && r.page && key){
      const total = Number(r.total) || 0;
      if(total) setProgress(key, { page: r.page, totalPages: total, percent: Math.round(r.page / total * 100) });
      saveReadingPosition(key, r.page, Number(r.frac) || 0);
    }
    await collectReaderPositions();       // clears the copy the reader kept on pause (the result above is the same or newer)
    if(r){
      saveReaderPrefs({ theme: r.theme || prefs.theme, dim: Number.isFinite(r.dim) ? r.dim : prefs.dim, keepAwake: Boolean(r.keepAwake) });
      if(key && Array.isArray(r.marks)) setBookmarks(key, r.marks);
      if(key && Array.isArray(r.highlights)) await setHighlights(key, r.highlights);
      pushMultiAnnots(key);              // the multi window shows what was just changed here (also for books outside its list)
      if(r.backup){ try{ await plugin.dropInkBackup({ file: r.backup }); }catch{} }   // saved: the native safety copy can go
      if(r.next) await openNext(r.next, r.nextMode, { lang, curKey: key, onFallback });   // picked on the reader's book shelf
    }
    return true;
  }catch(err){
    console.warn("Native reader unavailable:", err && (err.message || err));
    // "not implemented"/"unavailable" means this APK has no MuPDF: stop trying for this session
    const m = String(err && (err.message || err.code) || "");
    if(/not implemented|unavailable|not included/i.test(m)) window.__krMuOk = false;
    try{ localStorage.setItem("krl_mu_last_error", m.slice(0, 300)); }catch{}
    try{ onFallback && onFallback(/not implemented|unavailable|not included/i.test(m) ? "not in this APK build" : m); }catch{}
    return false;
  }
}
