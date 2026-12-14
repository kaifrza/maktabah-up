// Downloads screen: what is downloading now (pause / resume / cancel), what failed (retry / remove),
// and the permanent record of every finished download (read / delete). Opened from the Library tab.
import { downloadManager, DOWNLOAD_STATES as S, getNativePlugin } from "./download-manager.js";
import { getDownloads, getDownloadRecord, removeDownloadRecord, getEndedDownloads } from "./downloads-store.js";
import { typesetCover } from "../components/book-card.js";
import { icon } from "../utils/icons.js";

const PAGE = 40;
const ACTIVE_STATES = [S.PREPARING, S.DOWNLOADING, S.COMPLETING, S.PAUSED, S.CANCELLING];
const remembered = { tab: "all", query: "", limit: PAGE };
let activeCleanup = null;

export function cleanupDownloadsScreen(){
  if(!activeCleanup) return;
  const fn = activeCleanup;
  activeCleanup = null;
  try{ fn(); }catch{}
}

/** Number of downloads running or paused right now (used by the Library tab card). */
export function activeDownloadCount(){
  return downloadManager.getActiveJobs().filter(j => ACTIVE_STATES.includes(j.state)).length;
}

function fmtBytes(n){
  n = Number(n) || 0;
  if(n >= 1073741824) return (n / 1073741824).toFixed(1) + " GB";
  if(n >= 1048576) return (n / 1048576).toFixed(1) + " MB";
  if(n >= 1024) return Math.round(n / 1024) + " KB";
  return n + " B";
}
function fmtEta(sec){
  if(!Number.isFinite(sec) || sec < 0) return "";
  const s = Math.ceil(sec);
  if(s < 60) return s + "s";
  const m = Math.floor(s / 60);
  if(m < 60) return m + "m " + (s % 60) + "s";
  return Math.floor(m / 60) + "h " + (m % 60) + "m";
}
const ltr = s => "\u2066" + s + "\u2069";   // keeps numbers and units in order inside Urdu text
function fmtDate(ts, ur){
  try{ return new Date(ts).toLocaleDateString(ur ? "ur-PK" : "en-GB", { day: "numeric", month: "short", year: "numeric" }); }catch{ return ""; }
}

export function renderDownloadsScreen(d){
  cleanupDownloadsScreen();
  const { lang, detailShell, books, navigate, showToast, confirmDialog, downloadBookPdf, coverMarkup, wireCover, escapeHTML, goBack } = d;
  const ur = lang === "ur";
  const T = ur ? {
    title: "ڈاؤنلوڈز", all: "سب", active: "جاری", done: "مکمل", failed: "ناکام",
    secActive: "جاری ڈاؤنلوڈز", secFailed: "ناکام یا منسوخ", secDone: "مکمل ڈاؤنلوڈز",
    sub: (a, n, f) => [a ? `${a} جاری` : "", `${n} مکمل`, f ? `${f} ناکام` : ""].filter(Boolean).join(" · "),
    preparing: "تیار ہو رہا ہے…", downloading: "ڈاؤنلوڈ ہو رہی ہے", paused: "رکا ہوا", pausedNet: "کنکشن ٹوٹ گیا", completing: "مکمل ہو رہا ہے…", cancelling: "منسوخ ہو رہا ہے…",
    failedS: "ناکام", cancelledS: "منسوخ", sizeUnknown: "سائز معلوم نہیں", checking: "سائز معلوم ہو رہا ہے…", left: "باقی",
    pause: "روکیں", resume: "جاری رکھیں", cancel: "منسوخ کریں", retry: "دوبارہ کوشش", remove: "فہرست سے ہٹائیں", read: "پڑھیں", del: "حذف کریں",
    clearFailed: "سب ہٹائیں", missing: "فائل نہیں ملی", again: "دوبارہ ڈاؤنلوڈ", againMsg: "یہ فائل فون میں موجود نہیں۔ کیا دوبارہ ڈاؤنلوڈ کریں؟",
    delTitle: "فائل حذف کریں؟", delMsg: "یہ کتاب آپ کے فون کے ڈاؤنلوڈز فولڈر سے بھی حذف ہو جائے گی۔", deleted: "کتاب حذف ہوگئی۔",
    removeTitle: "فہرست سے ہٹائیں؟", removeMsg: "یہ ڈاؤنلوڈ فہرست سے ہٹ جائے گا۔", clearTitle: "سب ناکام ڈاؤنلوڈ ہٹائیں؟", clearMsg: "ناکام اور منسوخ ڈاؤنلوڈ فہرست سے ہٹ جائیں گے۔",
    search: "ڈاؤنلوڈ کی ہوئی کتابیں تلاش کریں…", more: "مزید دکھائیں", noMatch: "کوئی نتیجہ نہیں ملا۔",
    emptyTitle: "ابھی کوئی ڈاؤنلوڈ نہیں", emptyText: "کسی بھی کتاب کا ڈاؤنلوڈ بٹن دبائیں، وہ یہاں نظر آئے گی اور ہمیشہ محفوظ رہے گی۔", browse: "کتابیں دیکھیں",
    emptyActive: "اس وقت کوئی ڈاؤنلوڈ جاری نہیں۔", emptyFailed: "کوئی ناکام ڈاؤنلوڈ نہیں۔", emptyDone: "ابھی کوئی ڈاؤنلوڈ مکمل نہیں ہوا۔",
    offline: "انٹرنیٹ نہیں ہے۔", retryFail: "دوبارہ کوشش شروع نہیں ہو سکی۔", back: "واپس", today: "آج", yesterday: "کل", of: "از"
  } : {
    title: "Downloads", all: "All", active: "Active", done: "Done", failed: "Failed",
    secActive: "Downloading now", secFailed: "Failed or cancelled", secDone: "Finished downloads",
    sub: (a, n, f) => [a ? `${a} active` : "", `${n} finished`, f ? `${f} failed` : ""].filter(Boolean).join(" · "),
    preparing: "Preparing…", downloading: "Downloading", paused: "Paused", pausedNet: "Connection lost", completing: "Finishing…", cancelling: "Cancelling…",
    failedS: "Failed", cancelledS: "Cancelled", sizeUnknown: "size unknown", checking: "Checking size…", left: "left",
    pause: "Pause", resume: "Resume", cancel: "Cancel", retry: "Retry", remove: "Remove from list", read: "Read", del: "Delete",
    clearFailed: "Clear all", missing: "File not found", again: "Download again", againMsg: "This file is no longer on your phone. Download it again?",
    delTitle: "Delete this file?", delMsg: "The book will also be removed from your phone's Downloads folder.", deleted: "Book deleted.",
    removeTitle: "Remove from list?", removeMsg: "This download will be removed from the list.", clearTitle: "Clear all failed downloads?", clearMsg: "Failed and cancelled downloads will be removed from the list.",
    search: "Search your downloads…", more: "Show more", noMatch: "No results found.",
    emptyTitle: "No downloads yet", emptyText: "Tap Download on any book. It will show up here and stay here until you delete it.", browse: "Browse books",
    emptyActive: "Nothing is downloading right now.", emptyFailed: "No failed downloads.", emptyDone: "No finished downloads yet.",
    offline: "You are offline.", retryFail: "Could not start the retry.", back: "Back", today: "Today", yesterday: "Yesterday", of: "of"
  };

  const plugin = getNativePlugin();
  const state = { tab: remembered.tab, query: remembered.query, limit: remembered.limit, missing: new Set(), destroyed: false };
  const TABS = ["all", "active", "done", "failed"];

  const page = detailShell(T.title, `<section class="dl-page">
    <div class="mo-seg dl-seg" id="dlSeg" style="--n:4;--i:${TABS.indexOf(state.tab)}" role="group" aria-label="${T.title}"><span class="mo-seg-thumb" aria-hidden="true"></span>
      ${TABS.map(k => `<button type="button" class="mo-seg-btn" data-tab="${k}" aria-pressed="${k === state.tab}"><span>${T[k]}</span><b class="dl-count" data-count="${k}"></b></button>`).join("")}
    </div>
    <div id="dlBody" class="dl-body"></div>
  </section>`);
  page.classList.add("downloads-page");
  // The heading lives in the header, right next to the back arrow (always visible, not only after scrolling).
  const topBar = document.querySelector(".detail-top");
  if(topBar){
    topBar.classList.add("dl-top");
    const tt = topBar.querySelector(".detail-top-title");
    if(tt){ tt.removeAttribute("aria-hidden"); tt.setAttribute("role", "heading"); tt.setAttribute("aria-level", "1"); }
  }

  const $ = s => page.querySelector(s);
  const body = $("#dlBody");
  const remember = () => { remembered.tab = state.tab; remembered.query = state.query; remembered.limit = state.limit; };

  const info = (id, entry) => {
    const b = books().find(x => x.id === id);
    const name = ur ? (b?.title || entry?.title) : (b?.titleEn || entry?.titleEn || b?.title || entry?.title);
    const author = ur ? (b?.author || entry?.author) : (b?.authorEn || entry?.authorEn || b?.author || entry?.author);
    return { b, name: name || String(entry?.filename || "").replace(/\.pdf$/i, "") || (ur ? "کتاب" : "Book"), author: author || "", cover: b?.cover || entry?.cover || "" };
  };
  const thumb = (id, x) => `<span class="cover is-mini dl-thumb">${typesetCover(x.name, x.author, id)}${x.cover ? coverMarkup(escapeHTML(x.cover)) : ""}</span>`;
  const btn = (act, ic, label, cls = "") => `<button type="button" class="dl-btn ${cls}" data-act="${act}" aria-label="${escapeHTML(label)}" title="${escapeHTML(label)}">${icon(ic)}</button>`;

  function lists(){
    const jobs = downloadManager.getActiveJobs().filter(j => ACTIVE_STATES.includes(j.state));
    const live = new Set(jobs.map(j => j.bookId));
    const ended = getEndedDownloads().filter(e => !live.has(e.bookId));
    const done = getDownloads().slice().sort((a, b) => (b.savedAt || 0) - (a.savedAt || 0));
    return { jobs, ended, done };
  }

  function progressMarkup(pct){
    return Number.isFinite(pct)
      ? `<div class="dl-track" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${pct.toFixed(0)}"><span style="width:${Math.max(0, Math.min(100, pct)).toFixed(1)}%"></span></div>`
      : `<div class="dl-track is-indeterminate"><span></span></div>`;
  }
  function metaLine(p){
    const total = Number(p.totalBytes) > 0 ? Number(p.totalBytes) : 0;
    const down = Number(p.downloadedBytes) || 0;
    if(total) return `${ltr(fmtBytes(down))} ${T.of} ${ltr(fmtBytes(total))}`;
    return down ? `${ltr(fmtBytes(down))} · ${T.sizeUnknown}` : T.checking;
  }
  function speedLine(p){
    const parts = [];
    if(Number(p.speedBytesPerSecond) > 0) parts.push(ltr(fmtBytes(p.speedBytesPerSecond) + "/s"));
    const eta = fmtEta(p.etaSeconds);
    if(eta) parts.push(`${T.left} ${ltr(eta)}`);
    return parts.join(" · ");
  }
  const pctText = pct => Number.isFinite(pct) ? pct.toFixed(pct >= 10 ? 0 : 1) + "%" : "";

  // Every row is a { key, sig, html } item. paint() only replaces rows whose sig changed, so the other rows
  // (and their cover images) are never touched and cannot blink.
  function activeItem(j){
    const p = j.progress || {};
    const x = info(j.bookId, { filename: j.filename });
    const paused = j.state === S.PAUSED;
    const cancelling = j.state === S.CANCELLING;
    const status = j.state === S.PREPARING ? T.preparing : paused ? (p.pauseReason === 1 ? T.pausedNet : T.paused) : cancelling ? T.cancelling : j.state === S.COMPLETING ? T.completing : T.downloading;
    const pct = Number.isFinite(p.percentage) ? p.percentage : NaN;
    const canToggle = (j.state === S.DOWNLOADING && p.mode === "native") || paused;
    const canCancel = !cancelling;
    return {
      key: "a:" + j.bookId,
      sig: [j.state, paused, canToggle, canCancel, p.pauseReason, x.name, x.cover].join("|"),
      update: el => patchRow(el, p),
      html: `<article class="dl-row ${paused ? "is-paused" : ""} ${cancelling ? "is-cancelling" : ""}" data-id="${escapeHTML(j.bookId)}" data-kind="active">
        ${thumb(j.bookId, x)}
        <div class="dl-main">
          <strong class="dl-title">${escapeHTML(x.name)}</strong>
          <span class="dl-sub dl-status" data-f="status">${escapeHTML(status)}</span>
          <div data-f="bar">${progressMarkup(pct)}</div>
          <div class="dl-meta"><span data-f="bytes">${escapeHTML(metaLine(p))}</span><strong data-f="pct">${pctText(pct)}</strong></div>
          <span class="dl-sub dl-speed" data-f="speed">${escapeHTML(paused ? "" : speedLine(p))}</span>
        </div>
        <div class="dl-actions">
          ${canToggle ? btn(paused ? "resume" : "pause", paused ? "play" : "pause", paused ? T.resume : T.pause) : ""}
          ${canCancel ? btn("cancel", "close", T.cancel) : ""}
        </div>
      </article>`
    };
  }

  function endedItem(e){
    const x = info(e.bookId, e);
    const cancelled = e.state === S.CANCELLED;
    const note = cancelled ? "" : (e.error || "");
    const partial = Number(e.downloadedBytes) > 0 ? ltr(fmtBytes(e.downloadedBytes) + (Number(e.totalBytes) > 0 ? " / " + fmtBytes(e.totalBytes) : "")) : "";
    const line = [note, partial].filter(Boolean).join(" · ");
    return {
      key: "e:" + e.bookId,
      sig: [e.state, e.error, e.downloadedBytes, e.totalBytes, x.name, x.cover].join("|"),
      html: `<article class="dl-row is-failed" data-id="${escapeHTML(e.bookId)}" data-kind="ended">
        ${thumb(e.bookId, x)}
        <div class="dl-main">
          <strong class="dl-title">${escapeHTML(x.name)}</strong>
          <span class="dl-sub is-bad">${icon("alert")}<span>${escapeHTML(cancelled ? T.cancelledS : T.failedS)}</span></span>
          ${line ? `<span class="dl-sub is-note" dir="auto">${escapeHTML(line)}</span>` : ""}
        </div>
        <div class="dl-actions">${btn("retry", "refresh", T.retry)}${btn("discard", "close", T.remove)}</div>
      </article>`
    };
  }

  function doneItem(rec){
    const x = info(rec.bookId, rec);
    const missing = state.missing.has(rec.bookId);
    const sub = [ltr(fmtBytes(rec.size)), x.author].filter(Boolean).join(" · ");
    return {
      key: "d:" + rec.bookId,
      sig: [rec.size, rec.savedAt, rec.downloadId, missing, x.name, x.author, x.cover].join("|"),
      html: `<article class="dl-row is-done ${missing ? "is-missing" : ""}" data-id="${escapeHTML(rec.bookId)}" data-kind="done" data-act="${missing ? "again" : "read"}" role="button" tabindex="0">
        ${thumb(rec.bookId, x)}
        <div class="dl-main">
          <strong class="dl-title">${escapeHTML(x.name)}</strong>
          ${missing ? `<span class="dl-sub is-bad">${icon("alert")}<span>${T.missing}</span></span>` : `<span class="dl-sub">${escapeHTML(sub)}</span>`}
        </div>
        <div class="dl-actions">${btn("delete", missing ? "close" : "trash", missing ? T.remove : T.del)}</div>
      </article>`
    };
  }

  const headItem = (key, title, extra = "") => ({ key, sig: title + "|" + extra, html: `<div class="dl-sec-head"><h2>${title}</h2>${extra}</div>` });
  const emptyItem = (msg, withBrowse) => ({ key: "empty", sig: msg + "|" + withBrowse, html: `<div class="dl-empty"><span class="dl-empty-ico">${icon("download")}</span><strong>${msg}</strong>${withBrowse ? `<p>${T.emptyText}</p><button type="button" class="dl-pill is-primary" data-act="browse">${T.browse}${icon("arrow")}</button>` : ""}</div>` });

  function dayKey(ts){ const d = new Date(ts || 0); return d.getFullYear() + "-" + d.getMonth() + "-" + d.getDate(); }
  function dayLabel(ts){
    const now = new Date();
    if(dayKey(ts) === dayKey(now.getTime())) return T.today;
    if(dayKey(ts) === dayKey(new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1).getTime())) return T.yesterday;
    return fmtDate(ts, ur);
  }

  function doneFiltered(done){
    const q = state.query;
    return q ? done.filter(r => { const x = info(r.bookId, r); return `${x.name} ${x.author} ${r.title || ""} ${r.titleEn || ""} ${r.filename || ""}`.toLowerCase().includes(q); }) : done;
  }

  const makeEl = html => { const t = document.createElement("template"); t.innerHTML = html.trim(); return t.content.firstElementChild; };

  function sync(items){
    const old = new Map();
    for(const el of Array.from(body.children)) old.set(el.dataset.key, el);
    const nodes = [], keep = new Set();
    for(const it of items){
      keep.add(it.key);
      let el = old.get(it.key);
      if(el && el._sig === it.sig){ it.update?.(el); }
      else{
        const n = makeEl(it.html);
        n.dataset.key = it.key; n._sig = it.sig;
        if(el) el.replaceWith(n);
        const t = n.matches(".dl-thumb") ? n : null;
        (t ? [t] : Array.from(n.querySelectorAll(".dl-thumb"))).forEach(wireCover);
        el = n;
      }
      nodes.push(el);
    }
    old.forEach((el, k) => { if(!keep.has(k)) el.remove(); });
    let prev = null;
    for(const n of nodes){
      const want = prev ? prev.nextElementSibling : body.firstElementChild;
      if(want !== n) body.insertBefore(n, want);
      prev = n;
    }
  }

  function paint(){
    if(state.destroyed) return;
    const { jobs, ended, done } = lists();
    const counts = { all: jobs.length + ended.length + done.length, active: jobs.length, done: done.length, failed: ended.length };
    page.querySelectorAll("[data-count]").forEach(el => { const n = counts[el.dataset.count]; const v = n ? String(n) : ""; if(el.textContent !== v) el.textContent = v; });
    const items = [];
    const showActive = state.tab === "all" || state.tab === "active";
    const showFailed = state.tab === "all" || state.tab === "failed";
    const showDone = state.tab === "all" || state.tab === "done";
    if(counts.all === 0){ sync([emptyItem(T.emptyTitle, true)]); return; }
    if(showActive && jobs.length){ items.push(headItem("h:active", T.secActive)); jobs.forEach(j => items.push(activeItem(j))); }
    if(showFailed && ended.length){
      items.push(headItem("h:failed", T.secFailed, `<button type="button" class="dl-link" data-act="clearFailed">${T.clearFailed}</button>`));
      ended.forEach(e => items.push(endedItem(e)));
    }
    if(showDone && done.length){
      if(done.length > 6) items.push({ key: "search", sig: "search|" + T.search, html: `<form class="search-pill dl-search" id="dlSearchForm" role="search"><span class="search-pill-icon" aria-hidden="true">${icon("search")}</span><input id="dlSearch" type="search" value="${escapeHTML(state.query)}" placeholder="${T.search}" aria-label="${T.search}" autocomplete="off" enterkeyhint="search"></form>` });
      const list = doneFiltered(done);
      const shown = list.slice(0, state.limit);
      if(!shown.length) items.push({ key: "none", sig: T.noMatch, html: `<p class="dl-none">${T.noMatch}</p>` });
      let lastDay = "";
      shown.forEach(rec => {
        const dk = dayKey(rec.savedAt);
        if(dk !== lastDay){ lastDay = dk; items.push(headItem("h:day:" + dk, dayLabel(rec.savedAt))); }
        items.push(doneItem(rec));
      });
      if(list.length > shown.length) items.push({ key: "more", sig: T.more, html: `<button type="button" class="dl-more" data-act="more">${T.more}</button>` });
    }
    if(!items.length) items.push(emptyItem(state.tab === "active" ? T.emptyActive : state.tab === "failed" ? T.emptyFailed : T.emptyDone, false));
    sync(items);
  }

  // Progress ticks every half second: patch the numbers in place so nothing is rebuilt under the finger.
  function patchRow(row, payload){
    const set = (f, v) => { const el = row.querySelector(`[data-f="${f}"]`); if(el && el.textContent !== v) el.textContent = v; };
    const pct = Number.isFinite(payload.percentage) ? payload.percentage : NaN;
    set("bytes", metaLine(payload));
    set("pct", pctText(pct));
    if(!row.classList.contains("is-paused")) set("speed", speedLine(payload));
    const bar = row.querySelector('[data-f="bar"]');
    const track = bar?.firstElementChild;
    if(track && Number.isFinite(pct)){
      if(track.classList.contains("is-indeterminate")) bar.innerHTML = progressMarkup(pct);
      else { const sp = track.firstElementChild; if(sp) sp.style.width = Math.max(0, Math.min(100, pct)).toFixed(1) + "%"; track.setAttribute("aria-valuenow", pct.toFixed(0)); }
    }
  }
  function patch(payload){
    const row = body.querySelector(`.dl-row[data-kind="active"][data-id="${CSS.escape(String(payload.bookId))}"]`);
    if(!row) return false;
    patchRow(row, payload);
    return true;
  }

  let lastState = new Map();
  let timer = 0;
  const schedule = () => { if(timer) return; timer = setTimeout(() => { timer = 0; paint(); }, 120); };
  const off = downloadManager.subscribe(payload => {
    if(state.destroyed || !payload?.bookId) return;
    const prev = lastState.get(payload.bookId);
    lastState.set(payload.bookId, payload.state);
    if(payload.state === S.DOWNLOADING && prev === S.DOWNLOADING && patch(payload)) return;
    schedule();
  });
  downloadManager.getActiveJobs().forEach(j => lastState.set(j.bookId, j.state));

  // Does each finished file still exist on the phone?
  if(plugin && typeof plugin.fileInfo === "function"){
    getDownloads().forEach(async rec => {
      try{
        const r = await plugin.fileInfo({ id: rec.downloadId, pages: false });
        if(state.destroyed || r?.exists) return;
        state.missing.add(rec.bookId);
        schedule();
      }catch{}
    });
  }

  body.addEventListener("click", async e => {
    const actEl = e.target.closest("[data-act]");
    if(!actEl) return;
    const act = actEl.dataset.act;
    const row = actEl.closest(".dl-row");
    if(actEl.disabled) return;
    const id = row?.dataset.id;
    if(act === "browse"){ navigate("catalogue"); return; }
    if(act === "more"){ state.limit += PAGE; remember(); paint(); return; }
    if(act === "clearFailed"){
      if(!(await confirmDialog(T.clearTitle, T.clearMsg, T.clearFailed, true))) return;
      getEndedDownloads().forEach(x => downloadManager.discard(x.bookId));
      paint();
      return;
    }
    if(!id) return;
    if(act === "pause"){ downloadManager.pause(id); return; }
    if(act === "resume"){ actEl.disabled = true; downloadManager.resume(id); return; }
    if(act === "cancel"){ downloadManager.cancel(id); return; }
    if(act === "retry"){
      actEl.disabled = true;
      try{
        const p = downloadManager.retry(id);
        schedule();
        await p;
      }catch(err){
        actEl.disabled = false;
        if(err?.code === "OFFLINE") showToast(T.offline);
        else if(/No retryable/i.test(String(err?.message || ""))) showToast(T.retryFail);   // other errors are already shown in the list
      }
      schedule();
      return;
    }
    if(act === "discard"){
      if(!(await confirmDialog(T.removeTitle, T.removeMsg, T.remove, true))) return;
      downloadManager.discard(id);
      paint();
      return;
    }
    if(act === "read"){ navigate("local", { book: id }); return; }
    if(act === "again"){
      const b = books().find(x => x.id === id);
      if(!b){ removeDownloadRecord(id); state.missing.delete(id); paint(); return; }
      if(await confirmDialog(T.missing, T.againMsg, T.again, false)){ state.missing.delete(id); removeDownloadRecord(id); downloadBookPdf(b); schedule(); }
      return;
    }
    if(act === "delete"){
      const rec = getDownloadRecord(id);
      if(!rec) return;
      const missing = state.missing.has(id);
      if(!missing && !(await confirmDialog(T.delTitle, T.delMsg, T.del, true))) return;
      if(!missing){ try{ await plugin?.deleteDownload({ id: rec.downloadId }); }catch{} }
      removeDownloadRecord(id);
      state.missing.delete(id);
      if(!missing) showToast(T.deleted);
      paint();
    }
  });

  body.addEventListener("keydown", e => {
    if((e.key !== "Enter" && e.key !== " ") || !e.target.matches?.(".dl-row[data-act]")) return;
    e.preventDefault();
    e.target.click();
  });

  body.addEventListener("input", e => {
    if(e.target.id !== "dlSearch") return;
    clearTimeout(body._t);
    const v = e.target.value.trim().toLowerCase();
    body._t = setTimeout(() => { state.query = v; state.limit = PAGE; remember(); paint(); }, 160);
  });
  body.addEventListener("submit", e => { e.preventDefault(); body.querySelector("#dlSearch")?.blur(); });

  $("#dlSeg").addEventListener("click", e => {
    const b = e.target.closest("[data-tab]");
    if(!b || b.dataset.tab === state.tab) return;
    state.tab = b.dataset.tab; state.limit = PAGE; remember();
    const seg = $("#dlSeg");
    seg.style.setProperty("--i", String(TABS.indexOf(state.tab)));
    seg.querySelectorAll("[data-tab]").forEach(x => x.setAttribute("aria-pressed", String(x === b)));
    paint();
  });

  document.getElementById("bookBack")?.addEventListener("click", () => goBack());
  const onVisible = () => { if(document.visibilityState === "visible") schedule(); };
  document.addEventListener("visibilitychange", onVisible);
  activeCleanup = () => {
    state.destroyed = true;
    clearTimeout(timer); clearTimeout(body._t);
    off();
    document.removeEventListener("visibilitychange", onVisible);
  };

  paint();
}
