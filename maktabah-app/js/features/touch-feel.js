/* v1.16 Step 3 - touch feel.
   1. Ripple: a soft circle grows from the touch point on every tappable control, like Android's own ripple.
      It is drawn INSIDE the pressed control (clipped to its rounded shape), so when the page or a shelf scrolls
      the ripple moves together with its control. It starts ~45 ms after touch-down (a touch that turns into a
      scroll within that time shows nothing); once drawn it is kept while scrolling and just fades out.
      Bars, the dock, menus and dialogs never scroll, so there the ripple is drawn on touch-down with no wait.
      The dock ripple is a pill around the icon, exactly where the active-tab highlight sits.
   2. Haptics on small selection controls (chips, tabs, segmented buttons, switch, header buttons).
      Uses js/utils/haptics.js, so the More > Vibration setting still applies.
   Off only when the system asks for reduced motion. */
import { haptic } from "../utils/haptics.js";

const RIPPLE_SEL = [
  ".btn", ".cta-btn", ".icon-btn", ".detail-back", ".class-header-action", ".context-back",
  ".home-chip", ".lb-chip", ".fv-chip", ".sr-chip", ".sr-tab", ".dl-pill", ".lb-sortbtn", ".setting-chip",
  ".section-link", ".shelf-more", ".home-lead", ".fv-cta", ".sr-cta", ".sync-retry",
  ".mo-row", ".mo-seg-btn", ".mo-ghost", ".mo-danger", ".mo-scanbtn", ".mo-haptic-test",
  ".lb-more-btn", ".reader-more-menu button", ".lb-menu button", ".lb-act", ".lb-viewbtn", ".lb-retry", ".file-more", ".lb-sheet-actions .btn",
  ".class-row", ".book-card", ".favorite-btn", ".file-main", ".file-card-main",
  ".dl-btn", ".dl-link", ".dl-row[data-act]", ".download-status-retry",
  ".search-pill-clear", ".nav-item", ".kr-toast-act", ".mx-theme", ".mx-main", ".mx-choice", ".mx-btn"
].join(",");

const TICK_SEL = ".mo-seg-btn,.mx-theme,.mx-choice,.lb-chip,.home-chip,.fv-chip,.sr-chip,.sr-tab,.dl-pill,.lb-viewbtn,.file-more,.lb-act,.setting-chip,.topbar .icon-btn,.detail-back";
const LIGHT_SEL = ".mo-switch";
const HEAVY_SEL = ".kr-dialog-panel .btn.danger";

const HOLD_FIXED = 0;     // bars, dock, menus, dialogs never scroll: draw on touch-down
const HOLD_PAGE = 28;     // page content: a short wait to see whether this touch is a scroll
const EARLY_SCROLL = 40;  // a scroll that starts this soon after the ripple appeared removes it at once (no lingering flash)
const MOVE_CANCEL = 10;   // px of finger travel before the ripple is released
const MIN_SHOW = 150;     // a quick tap still shows the ripple for at least this long
const OUT_MS = 300;

let cur = null;           // press in progress

function allowed() {
  try { return !window.matchMedia("(prefers-reduced-motion: reduce)").matches; } catch { return true; }
}

/** Where the ripple is drawn. A book card has square corners itself; its rounded cover is the shape people see, so it goes there. */
function hostFor(t) {
  if (t.matches(".book-card")) return t.querySelector(":scope > .card-cover") || t;
  return t;
}

/** Bars, the dock, menus and dialogs stay put while the page scrolls. */
function inFixedUi(t) {
  for (let n = t; n && n !== document.body; n = n.parentElement) {
    const p = getComputedStyle(n).position;
    if (p === "fixed" || p === "sticky") return true;
  }
  return false;
}

function spawn(c) {
  c.timer = 0;
  const t = hostFor(c.target);
  if (!t.isConnected) return;
  const tr = t.getBoundingClientRect();
  if (tr.width < 8 || tr.height < 8) return;

  // The control must be a positioning parent for the ripple; undo that afterwards.
  if (getComputedStyle(t).position === "static") { c.restorePos = true; t.style.position = "relative"; }

  const host = document.createElement("span");
  host.className = "kr-ripple";
  host.setAttribute("aria-hidden", "true");
  const dot = document.createElement("span");
  dot.className = "kr-ripple-dot";
  host.appendChild(dot);
  t.appendChild(host);

  // Measure the real ripple area (the dock's is a small pill around the icon, not the whole button).
  const r = host.getBoundingClientRect();
  const centred = c.target.matches(".nav-item");
  const x = centred ? r.width / 2 : Math.min(Math.max(c.x - r.left, 0), r.width);
  const y = centred ? r.height / 2 : Math.min(Math.max(c.y - r.top, 0), r.height);
  const rad = Math.hypot(Math.max(x, r.width - x), Math.max(y, r.height - y));
  dot.style.cssText = `--x:${x}px;--y:${y}px;--r:${rad}px`;

  c.host = host;
  c.holder = t;
  c.at = performance.now();
  void dot.offsetWidth;                 // commit the start state, so the grow begins this frame
  host.classList.add("go");
}

function fade(c) {
  const host = c.host;
  if (!host) return;
  c.host = null;
  const wait = Math.max(0, MIN_SHOW - (performance.now() - c.at));
  setTimeout(() => {
    host.classList.add("out");
    setTimeout(() => {
      host.remove();
      const h = c.holder;
      if (c.restorePos && h && h.isConnected && !h.querySelector(":scope > .kr-ripple")) h.style.position = "";
    }, OUT_MS + 40);
  }, wait);
}

/** The finger lifted: a not-yet-drawn ripple is drawn now (quick tap), then everything fades. */
function release() {
  const c = cur;
  if (!c) return;
  cur = null;
  if (c.timer) { clearTimeout(c.timer); spawn(c); }
  fade(c);
}

/** The touch became a scroll: before the ripple was drawn = no ripple; after = keep it (it scrolls with its control) and fade. */
function turnedIntoScroll() {
  const c = cur;
  if (!c) return;
  cur = null;
  if (c.timer) { clearTimeout(c.timer); c.timer = 0; return; }
  if (c.host && performance.now() - c.at < EARLY_SCROLL) { dropNow(c); return; }
  fade(c);
}

function dropNow(c) {
  const host = c.host;
  c.host = null;
  if (!host) return;
  host.remove();
  const h = c.holder;
  if (c.restorePos && h && h.isConnected && !h.querySelector(":scope > .kr-ripple")) h.style.position = "";
}

function onDown(e) {
  if (e.isPrimary === false) return;
  if (e.pointerType === "mouse" && e.button !== 0) return;
  if (!allowed()) return;
  const t = e.target instanceof Element ? e.target.closest(RIPPLE_SEL) : null;
  if (!t || t.disabled || t.getAttribute("aria-disabled") === "true" || t.closest("[data-no-ripple]")) return;
  if (cur) release();
  const c = { target: t, x: e.clientX, y: e.clientY, sx: e.clientX, sy: e.clientY, id: e.pointerId, timer: 0, host: null, holder: null, at: 0, restorePos: false };
  cur = c;
  const wait = inFixedUi(t) ? HOLD_FIXED : HOLD_PAGE;
  if (wait === 0) spawn(c);
  else c.timer = setTimeout(() => { if (cur === c) spawn(c); }, wait);
}

function onMove(e) {
  const c = cur;
  if (!c || e.pointerId !== c.id) return;
  if (Math.hypot(e.clientX - c.sx, e.clientY - c.sy) > MOVE_CANCEL) turnedIntoScroll();
}

function onClick(e) {
  const t = e.target instanceof Element ? e.target : null;
  if (!t) return;
  if (t.closest("#hapLevelSeg")) return;           // More > Vibration strength plays its own buzz at the new level
  if (t.closest(HEAVY_SEL)) return haptic("heavy");
  if (t.closest(LIGHT_SEL)) return haptic("light");
  if (t.closest(TICK_SEL)) haptic("tick");
}

let started = false;
export function initTouchFeel() {
  if (started) return;
  started = true;
  const o = { passive: true, capture: true };
  document.addEventListener("pointerdown", onDown, o);
  document.addEventListener("pointermove", onMove, o);
  document.addEventListener("pointerup", release, o);
  document.addEventListener("pointercancel", turnedIntoScroll, o);
  window.addEventListener("blur", turnedIntoScroll);
  document.addEventListener("click", onClick, true);
}
