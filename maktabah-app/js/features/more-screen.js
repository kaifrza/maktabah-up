/* v1.16 Step 6a - More = a clean menu; every item opens its own screen.
   Root (route "more"): one icon + one word per row, nothing else.
   Detail screens (route "settings", ?s=appearance|feel|device|data|about): the full controls with their explanations.
   Strings are bilingual (Urdu / English) and written here, next to the markup they belong to. */
import { icon } from "../utils/icons.js";
import { escapeHTML } from "../utils/helpers.js";
import { haptic, hapticsEnabled, setHapticsEnabled, testHaptic, getHapticLevel, setHapticLevel } from "../utils/haptics.js";
import { getPerfMode, setPerfMode, effectivePerf, perfSource } from "./perf.js";
import { getScanMode, setScanMode, scanInfo, onScanChange, scanSupported, runScan, requestAccess, checkAccess } from "./device-scan.js";
import { getCoverCacheInfo, clearCoverCache } from "../utils/cover.js";
import { saveBackup, openRestoreDialog } from "./backup.js";
import { clearHistory, clearProgress } from "../utils/storage.js";

const THEMES = ["system", "light", "dark"];
export const SETTINGS_SECTIONS = ["appearance", "feel", "device", "data", "about"];

/** ctx: { lang, L, shell, detailShell, state, render, navigate, goBack, showToast, confirmDialog, changeTheme, setLanguage, BUILD_TAG } */
function kit(ctx) {
  const { lang, L } = ctx;
  const ur = lang === "ur";
  const tr = (u, e) => (ur ? u : e);
  const titles = {
    appearance: tr("ظاہری انداز", "Appearance"),
    feel: tr("کارکردگی اور وائبریشن", "Performance & vibration"),
    device: tr("فون کی PDF فائلیں", "Device PDFs"),
    data: tr("ڈیٹا اور بیک اپ", "Data & backup"),
    about: tr("ایپ کے بارے میں", "About")
  };
  const icons = { appearance: ["sun", "is-amber"], feel: ["bolt", "is-green"], device: ["folder", "is-blue"], data: ["database", "is-blue"], about: ["info", "is-violet"] };
  return { ur, tr, titles, icons };
}

/* ---------- small markup helpers ---------- */
const label = text => `<h2 class="mo-label">${escapeHTML(text)}</h2>`;
const note = text => `<p class="mx-note">${escapeHTML(text)}</p>`;
const choice = (attr, value, title, desc, on) =>
  `<button type="button" class="mx-choice" role="radio" ${attr}="${value}" aria-checked="${on}"><span class="mx-choice-copy"><strong>${escapeHTML(title)}</strong>${desc ? `<small>${escapeHTML(desc)}</small>` : ""}</span><span class="mx-radio" aria-hidden="true"></span></button>`;
const setRadios = (box, active) => box.querySelectorAll(".mx-choice").forEach(x => x.setAttribute("aria-checked", String(x === active)));

/* ================= ROOT ================= */
export function renderMoreScreen(ctx) {
  const { L, shell, navigate, BUILD_TAG } = ctx;
  const { tr, titles, icons } = kit(ctx);
  const items = (list) => list.map(s => `<button class="mo-row" type="button" data-s="${s}"><span class="mo-ico ${icons[s][1]}">${icon(icons[s][0])}</span><span class="mo-copy"><strong>${escapeHTML(titles[s])}</strong></span>${icon("chevron", "mo-chev")}</button>`).join("");
  const first = ["appearance", "feel", ...(scanSupported() ? ["device"] : [])];

  const page = shell(L.more, `<div class="mo-wrap">
    <header class="tab-head mo-in" style="--k:0"><div><h1 class="tab-title" id="moreTitle">${escapeHTML(L.more)}</h1></div></header>
    <section class="mo-section mo-in" style="--k:1"><div class="mo-group">${items(first)}</div></section>
    <section class="mo-section mo-in" style="--k:2"><div class="mo-group">${items(["data", "about"])}</div></section>
    <footer class="mo-footer mo-in" style="--k:3"><span class="mo-footer-mark" aria-hidden="true"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path fill="currentColor" d="M11.5 6.4C10.2 5.5 8.2 5.2 4.8 5.5V17.7C8.2 17.4 10.2 17.7 11.5 18.6Z"/><path fill="currentColor" d="M12.5 6.4C13.8 5.5 15.8 5.2 19.2 5.5V17.7C15.8 17.4 13.8 17.7 12.5 18.6Z"/></svg></span><small>${escapeHTML(L.brand)} · ${escapeHTML(BUILD_TAG)}</small></footer>
  </div>`, "more");
  page.classList.add("mo-page");
  page.querySelectorAll("[data-s]").forEach(b => b.onclick = () => navigate("settings", { s: b.dataset.s }));
}

/* ================= DETAIL SCREENS ================= */
export function renderSettingsScreen(ctx, section) {
  const { detailShell, goBack } = ctx;
  const k = kit(ctx);
  const build = { appearance, feel, device, data, about }[section];
  const { html, wire } = build(ctx, k);
  const page = detailShell(k.titles[section], `<div class="mo-wrap mx-detail">${html}</div>`);
  page.classList.add("mo-page", "mx-detail-page");
  document.querySelector(".detail-top")?.classList.add("dl-top");
  document.getElementById("bookBack")?.addEventListener("click", () => goBack());
  wire(page);
}

/* ---- Appearance ---- */
function appearance(ctx, { ur, tr }) {
  const { L, state, render, changeTheme, setLanguage } = ctx;
  const theme = state.theme;
  const themeLabel = v => (v === "system" ? L.systemTheme : v === "dark" ? L.darkTheme : L.lightTheme);
  const preview = v => `<span class="mx-prev is-${v}" aria-hidden="true"><i></i><i></i><i></i></span>`;
  const tile = v => `<button type="button" class="mx-theme" data-theme-choice="${v}" role="radio" aria-checked="${theme === v}">${preview(v)}<span class="mx-theme-name">${escapeHTML(themeLabel(v))}</span><span class="mx-check" aria-hidden="true">${icon("check")}</span></button>`;
  const html = `
    <section class="mo-section">${label(L.appearanceShort)}
      <div class="mo-group"><div class="mx-themes" role="radiogroup" aria-label="${escapeHTML(L.appearanceShort)}">${THEMES.map(tile).join("")}</div></div>
      ${note(tr("سسٹم کا انتخاب آپ کے فون کی ڈارک موڈ سیٹنگ کے مطابق چلتا ہے۔", "System follows your phone's dark mode setting."))}
    </section>
    <section class="mo-section">${label(L.languageShort)}
      <div class="mo-group" id="langBox" role="radiogroup" aria-label="${escapeHTML(L.languageShort)}">${choice("data-lang", "ur", "اردو", "", ur)}${choice("data-lang", "en", "English", "", !ur)}</div>
      ${note(tr("مینو اور کتابوں کے عنوان کی زبان۔", "Language of menus and book titles."))}
    </section>`;
  const wire = page => {
    page.querySelectorAll("[data-theme-choice]").forEach(b => b.onclick = () => {
      const v = b.dataset.themeChoice; if (v === state.theme) return;
      state.theme = v; changeTheme(v);
      page.querySelectorAll("[data-theme-choice]").forEach(x => x.setAttribute("aria-checked", String(x === b)));
      haptic("tick");
    });
    const box = page.querySelector("#langBox");
    box.querySelectorAll("[data-lang]").forEach(b => b.onclick = () => {
      const code = b.dataset.lang; if (ctx.lang === code) return;
      setRadios(box, b); haptic("tick");
      setTimeout(() => { state.language = code; setLanguage(code); render(); }, 220);
    });
  };
  return { html, wire };
}

/* ---- Performance & vibration ---- */
function feel(ctx, { ur, tr }) {
  const { showToast } = ctx;
  const perfName = v => tr({ auto: "خودکار", full: "مکمل", lite: "ہلکا" }[v], { auto: "Auto", full: "Full", lite: "Lite" }[v]);
  const perfDesc = v => tr(
    { auto: `اس فون کے لیے ${effectivePerf() === "lite" ? "ہلکا" : "مکمل"} موڈ منتخب${perfSource() === "measured" ? " (رفتار ناپ کر)" : ""}`, full: "تمام اثرات اور بلر، نئے فونز کے لیے", lite: "بلر اور بھاری اثرات بند، زیادہ رواں، کمزور فونز کے لیے" }[v],
    { auto: `${effectivePerf() === "lite" ? "Lite" : "Full"} chosen for this phone${perfSource() === "measured" ? " after measuring its smoothness" : " (recommended)"}`, full: "All effects and blur, best on newer phones", lite: "No blur or heavy effects, smoothest, best on older phones" }[v]);
  const hap = tr(
    { title: "وائبریشن", desc: "ٹیب، پسندیدہ اور سوئچ دبانے پر ہلکی وائبریشن", strength: "شدت", test: "وائبریشن آزمائیں", levels: ["کم", "درمیانی", "تیز", "زیادہ"], on: "وائبریشن آن", off: "وائبریشن بند" },
    { title: "Vibration", desc: "A small buzz when you tap tabs, favorites and switches", strength: "Strength", test: "Test vibration", levels: ["Low", "Medium", "High", "Max"], on: "Vibration on", off: "Vibration off" });
  const hapResult = r => {
    if (r.via === "vibrator") return tr("درست کام کر رہی ہے: موٹر چلی ہے", "Working: the vibration motor ran");
    if (r.via === "view") return r.motor === false ? tr("اس فون میں وائبریشن موٹر نہیں ملی", "This phone reports no vibration motor")
      : tr("اجازت (VIBRATE) اس APK میں نہیں ہے، صرف فون کی ٹچ فیڈبیک سیٹنگ استعمال ہو رہی ہے", "The VIBRATE permission is missing in this APK, so only the phone's own touch feedback is used");
    if (r.via === "browser") return tr("براؤزر کی وائبریشن چلائی گئی", "Browser vibration was used");
    return tr("کچھ نہیں چلا: یہ ڈیوائس وائبریشن سپورٹ نہیں کرتی", "Nothing vibrated: this device does not support it");
  };
  const lvl = getHapticLevel(), on = hapticsEnabled();
  const html = `
    <section class="mo-section">${label(tr("کارکردگی", "Performance"))}
      <div class="mo-group" id="perfBox" role="radiogroup" aria-label="${escapeHTML(tr("کارکردگی", "Performance"))}">${["auto", "full", "lite"].map(v => choice("data-perf", v, perfName(v), perfDesc(v), getPerfMode() === v)).join("")}</div>
    </section>
    <section class="mo-section">${label(hap.title)}
      <div class="mo-group">
        <div class="mo-row mx-static"><span class="mo-ico is-violet">${icon("phone")}</span><span class="mo-copy"><strong>${escapeHTML(hap.title)}</strong><small>${escapeHTML(hap.desc)}</small></span>
          <button type="button" class="mo-switch" id="hapticSwitch" role="switch" aria-checked="${on}" aria-label="${escapeHTML(hap.title)}"><span class="mo-switch-thumb" aria-hidden="true"></span></button></div>
        <div class="mx-block"><p class="mx-block-label">${escapeHTML(hap.strength)}</p>
          <div class="mo-seg" id="hapLevelSeg" style="--n:4;--i:${lvl}" role="group" aria-label="${escapeHTML(hap.strength)}"${on ? "" : ' aria-disabled="true"'}><span class="mo-seg-thumb" aria-hidden="true"></span>
            ${hap.levels.map((n, i) => `<button type="button" class="mo-seg-btn" data-hlevel="${i}" aria-pressed="${lvl === i}" ${on ? "" : "disabled"}><span>${escapeHTML(n)}</span></button>`).join("")}
          </div></div>
        <div class="mx-block"><button class="mo-ghost mo-haptic-test" id="hapticTest" type="button" ${on ? "" : "disabled"}>${icon("phone")}<span>${escapeHTML(hap.test)}</span></button><p class="mx-hint" id="hapticHint" role="status"></p></div>
      </div>
    </section>`;
  const wire = page => {
    const box = page.querySelector("#perfBox");
    box.querySelectorAll("[data-perf]").forEach(b => b.onclick = () => {
      const v = b.dataset.perf; if (v === getPerfMode()) return;
      setPerfMode(v); setRadios(box, b); haptic("tick");
      box.querySelector('[data-perf="auto"] small').textContent = perfDesc("auto");
      showToast(tr(`کارکردگی: ${perfName(v)}`, `Performance: ${perfName(v)}`));
    });
    const sw = page.querySelector("#hapticSwitch"), seg = page.querySelector("#hapLevelSeg"), test = page.querySelector("#hapticTest"), hint = page.querySelector("#hapticHint");
    const paint = () => {
      const e = hapticsEnabled();
      sw.setAttribute("aria-checked", String(e)); test.disabled = !e;
      seg.setAttribute("aria-disabled", String(!e));
      seg.querySelectorAll(".mo-seg-btn").forEach(b => { b.disabled = !e; });
    };
    sw.onclick = () => { const e = !hapticsEnabled(); setHapticsEnabled(e); paint(); if (e) haptic("confirm"); showToast(e ? hap.on : hap.off); };
    seg.querySelectorAll("[data-hlevel]").forEach(b => b.onclick = () => {
      const i = Number(b.dataset.hlevel);
      setHapticLevel(i);
      seg.style.setProperty("--i", String(i));
      seg.querySelectorAll(".mo-seg-btn").forEach(x => x.setAttribute("aria-pressed", String(x === b)));
      setTimeout(() => haptic("confirm"), 60);   // feel the new strength straight away
    });
    test.onclick = async () => {
      test.disabled = true;
      let r; try { r = await testHaptic(); } catch { r = { via: "none" }; }
      hint.textContent = hapResult(r);
      test.disabled = !hapticsEnabled();
    };
  };
  return { html, wire };
}

/* ---- Device PDFs (APK only) ---- */
function device(ctx, { tr }) {
  const { showToast } = ctx;
  const modeName = v => (v === "auto" ? tr("خودکار", "Auto") : tr("دستی", "Manual"));
  const modeDesc = v => tr(
    v === "auto" ? "لائبریری کھولنے پر، اگر فہرست پرانی ہو، نئی PDF فائلیں خود تلاش ہو جاتی ہیں" : "فائلیں صرف تب تلاش ہوں گی جب آپ «ابھی تلاش کریں» دبائیں",
    v === "auto" ? "Looks for new PDFs by itself when you open Library and the list is old" : "Only scans when you tap Scan now");
  const ago = at => {
    if (!at) return tr("ابھی تک تلاش نہیں ہوئی", "Not scanned yet");
    const m = Math.floor((Date.now() - at) / 60000);
    const w = m < 1 ? tr("ابھی ابھی", "just now") : m < 60 ? tr(`${m} منٹ پہلے`, `${m} min ago`) : m < 1440 ? tr(`${Math.floor(m / 60)} گھنٹے پہلے`, `${Math.floor(m / 60)} h ago`) : tr(`${Math.floor(m / 1440)} دن پہلے`, `${Math.floor(m / 1440)} d ago`);
    return tr(`آخری تلاش: ${w}`, `Last scan: ${w}`);
  };
  const html = `
    <section class="mo-section">
      <div class="mo-group"><div class="mo-row mx-static"><span class="mo-ico is-blue">${icon("pdf")}</span><span class="mo-copy"><strong id="scanCount"></strong><small id="scanWhen"></small></span>
        <button class="mo-scanbtn" id="scanNow" type="button"></button></div></div>
      ${note(tr("آپ کے فون میں موجود PDF فائلیں لائبریری میں دکھانے کے لیے تلاش کی جاتی ہیں۔", "PDF files stored on this phone are found so they can show up in Library."))}
    </section>
    <section class="mo-section">${label(tr("تلاش کا طریقہ", "Scan mode"))}
      <div class="mo-group" id="scanBox" role="radiogroup" aria-label="${escapeHTML(tr("تلاش کا طریقہ", "Scan mode"))}">${["auto", "manual"].map(v => choice("data-scan", v, modeName(v), modeDesc(v), getScanMode() === v)).join("")}</div>
    </section>`;
  const wire = page => {
    const $ = s => page.querySelector(s);
    const paint = () => {
      const count = $("#scanCount"), when = $("#scanWhen"), btn = $("#scanNow");
      if (!count || !when || !btn) return;
      const i = scanInfo(), need = i.granted === false;
      count.textContent = need ? tr("اسٹوریج کی اجازت درکار ہے", "Storage access needed") : i.scanning ? tr("تلاش جاری ہے…", "Scanning…") : tr(`${i.count} PDF فائلیں`, `${i.count} ${i.count === 1 ? "PDF" : "PDFs"}`);
      when.textContent = need ? tr("فون کی PDF فائلیں دکھانے کے لیے اجازت دیں", "Allow access to list the PDFs on this phone") : i.failed ? tr("تلاش مکمل نہیں ہو سکی", "The scan could not finish") : ago(i.at);
      btn.innerHTML = need ? `${icon("folder")}<span>${tr("اجازت دیں", "Allow")}</span>` : `${icon("refresh")}<span>${tr("ابھی تلاش کریں", "Scan now")}</span>`;
      btn.classList.toggle("is-spinning", i.scanning);
      btn.setAttribute("aria-disabled", String(i.scanning));
    };
    paint();
    let seen = false;
    const onVis = () => { if (document.visibilityState === "visible" && page.isConnected) checkAccess(); };
    const off = onScanChange(() => {
      if (page.isConnected) seen = true;
      else { if (seen) { off(); document.removeEventListener("visibilitychange", onVis); } return; }
      paint();
    });
    document.addEventListener("visibilitychange", onVis);
    checkAccess();
    $("#scanNow").addEventListener("click", async () => {
      const i = scanInfo(); if (i.scanning) return;
      if (i.granted === false) { requestAccess(); return; }
      const ok = await runScan();
      const n = scanInfo().count;
      if (ok) showToast(tr(`${n} PDF فائلیں ملیں`, `${n} ${n === 1 ? "PDF" : "PDFs"} found`));
      else if (scanInfo().failed) showToast(tr("تلاش مکمل نہیں ہو سکی", "The scan could not finish"));
    });
    const box = $("#scanBox");
    box.querySelectorAll("[data-scan]").forEach(b => b.onclick = () => {
      const v = b.dataset.scan; if (v === getScanMode()) return;
      setScanMode(v); setRadios(box, b); haptic("tick");
      showToast(tr(`تلاش: ${modeName(v)}`, `Scan: ${modeName(v)}`));
    });
  };
  return { html, wire };
}

/* ---- Data & backup ---- */
function data(ctx, { ur, tr }) {
  const { L, render, showToast, confirmDialog, goBack } = ctx;
  const row = (id, ico, tone, title, sub) => `<button class="mo-row" id="${id}" type="button"><span class="mo-ico ${tone}">${icon(ico)}</span><span class="mo-copy"><strong>${escapeHTML(title)}</strong><small>${escapeHTML(sub)}</small></span>${icon("chevron", "mo-chev")}</button>`;
  const actionRow = (ico, tone, title, sub, btnId, btnText, danger = false) =>
    `<div class="mo-row mx-static"><span class="mo-ico ${tone}">${icon(ico)}</span><span class="mo-copy"><strong>${escapeHTML(title)}</strong><small>${sub}</small></span><button class="mo-scanbtn${danger ? " is-danger" : ""}" id="${btnId}" type="button">${escapeHTML(btnText)}</button></div>`;
  const html = `
    <section class="mo-section">${note(tr("پسندیدہ، مطالعہ کی تاریخ، پیش رفت، بک مارک اور ہائی لائٹ اسی ڈیوائس پر محفوظ ہوتے ہیں۔ فون بدلنے یا ایپ کا ڈیٹا صاف کرنے سے پہلے بیک اپ بنا لیں۔", "Favorites, history, progress, bookmarks and highlights live only on this device. Make a backup before changing phones or clearing app data."))}</section>
    <section class="mo-section">${label(tr("بیک اپ", "Backup"))}
      <div class="mo-group">
        ${row("backupData", "download", "is-green", tr("بیک اپ بنائیں", "Back up my data"), tr("پسندیدہ، تاریخ اور بک مارک کی فائل محفوظ کریں", "Save a file with your favorites, history and bookmarks"))}
        ${row("restoreData", "upload", "is-blue", tr("بیک اپ سے بحال کریں", "Restore from backup"), tr("بیک اپ فائل منتخب کریں یا اس کا متن چسپاں کریں", "Choose a backup file or paste its text"))}
      </div>
    </section>
    <section class="mo-section">${label(tr("اسٹوریج", "Storage"))}
      <div class="mo-group">
        ${actionRow("grid", "is-amber", tr("محفوظ کورز", "Saved covers"), `<span id="coverCacheInfo"></span>`, "clearCovers", tr("صاف کریں", "Clear"))}
        ${actionRow("clock", "is-blue", tr("مطالعہ کی تاریخ", "Reading history"), escapeHTML(tr("کھولی گئی کتابوں کی فہرست", "The list of books you opened")), "clearHistory", tr("صاف کریں", "Clear"))}
      </div>
    </section>
    <section class="mo-section">${label(tr("خطرناک زون", "Danger zone"))}
      <div class="mo-group mx-danger-card"><p class="mx-text">${escapeHTML(tr("پسندیدہ، تاریخ اور پیش رفت اس ڈیوائس سے مٹ جائیں گی۔ یہ عمل واپس نہیں ہو سکتا۔", "Favorites, history and progress will be removed from this device. This cannot be undone."))}</p>
        <button class="mo-danger is-solid mx-btn" id="clearData" type="button">${icon("trash")}<span>${escapeHTML(L.clearDataShort)}</span></button></div>
    </section>`;
  const wire = page => {
    const $ = s => page.querySelector(s);
    const coverLine = async () => {
      try {
        const { count, bytes } = await getCoverCacheInfo();
        const mb = bytes / 1048576, size = mb >= 10 ? mb.toFixed(0) : mb.toFixed(1);
        return count ? tr(`${count} کور (${size} MB) — آف لائن بھی نظر آتے ہیں`, `${count} covers (${size} MB) — they also show offline`) : tr("ابھی کوئی کور محفوظ نہیں", "No covers saved yet");
      } catch { return ""; }
    };
    const paintCovers = async () => { $("#coverCacheInfo").textContent = await coverLine(); };
    paintCovers();
    $("#clearCovers").onclick = async () => { await clearCoverCache(); await paintCovers(); showToast(tr("کورز کی کیش صاف ہو گئی۔", "Cover cache cleared.")); };
    $("#backupData").onclick = async e => {
      const btn = e.currentTarget; btn.disabled = true;
      const r = await saveBackup(); btn.disabled = false;
      const msg = {
        saved: tr(`بیک اپ فائل ڈاؤنلوڈز فولڈر میں محفوظ ہو گئی: ${saveBackup.lastName || ""}`, `Backup saved to your Downloads folder: ${saveBackup.lastName || ""}`),
        shared: tr("بیک اپ تیار ہے۔", "Backup ready."), downloaded: tr("بیک اپ فائل ڈاؤنلوڈ ہو گئی۔", "Backup file downloaded."),
        copied: tr("بیک اپ کا متن کاپی ہو گیا۔ اسے نوٹس یا واٹس ایپ میں محفوظ کر لیں۔", "Backup copied. Paste it into Notes or WhatsApp to keep it."),
        failed: tr("بیک اپ نہیں بن سکا۔", "Could not create the backup.")
      }[r];
      if (msg) showToast(msg);
    };
    $("#restoreData").onclick = () => openRestoreDialog({ ur, onDone: message => { showToast(message); render(); } });
    $("#clearHistory").onclick = async () => {
      const ok = await confirmDialog(L.clearHistory, tr("اس ڈیوائس سے مطالعہ کی تاریخ صاف کر دی جائے؟", "Clear reading history from this device?"), tr("صاف کریں", "Clear"), true);
      if (ok) { clearHistory(); showToast(L.historyCleared); }
    };
    $("#clearData").onclick = async () => {
      const ok = await confirmDialog(L.clearData, L.confirmClear, tr("سب صاف کریں", "Clear all"), true);
      if (ok) { localStorage.removeItem("krul:v1:favorites"); clearHistory(); clearProgress(); showToast(L.dataCleared); goBack(); }
    };
  };
  return { html, wire };
}

/* ---- About ---- */
function about(ctx, { tr }) {
  const { L, BUILD_TAG } = ctx;
  const html = `
    <section class="mo-section mx-brand"><span class="mo-footer-mark" aria-hidden="true"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path fill="currentColor" d="M11.5 6.4C10.2 5.5 8.2 5.2 4.8 5.5V17.7C8.2 17.4 10.2 17.7 11.5 18.6Z"/><path fill="currentColor" d="M12.5 6.4C13.8 5.5 15.8 5.2 19.2 5.5V17.7C15.8 17.4 13.8 17.7 12.5 18.6Z"/></svg></span>
      <strong>${escapeHTML(L.brand)}</strong><span>${escapeHTML(L.tagline)}</span><small>${escapeHTML(BUILD_TAG)}</small></section>
    <section class="mo-section">${label(tr("ذرائع اور حقوق", "Sources & rights"))}
      <div class="mo-group"><p class="mx-text">${escapeHTML(tr("ہر کتاب کے اصل ماخذ کو جہاں ممکن ہو نمایاں کیا جاتا ہے۔ مواد کو خودکار طور پر دوبارہ ہوسٹ نہیں کیا جاتا۔", "Each listing identifies its original source where available. Content is linked from external sources rather than automatically re-hosted."))}</p></div>
    </section>
    <section class="mo-section">${label(tr("رازداری", "Privacy"))}
      <div class="mo-group"><p class="mx-text">${escapeHTML(tr("کوئی لاگ اِن نہیں اور کوئی ٹریکنگ نہیں۔ پسندیدہ، تاریخ، بک مارک اور ترتیبات صرف آپ کے فون پر محفوظ رہتی ہیں۔ بیک اپ آپ خود محفوظ اور بحال کرتے ہیں۔", "No login and no tracking. Favorites, history, bookmarks and settings stay on your phone only. Backups are saved and restored by you."))}</p></div>
    </section>`;
  return { html, wire: () => {} };
}
