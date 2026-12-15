/* v1.16 Step 5 - sheets, dialogs and snackbars in one place.
   - openSheet():  bottom sheet. Slides up, scrim fades, drag down (or fling) to dismiss, tap the scrim, Esc, Android Back.
   - openDialog() / confirmDialog(): centred dialog for yes/no questions. Scale + fade in and out.
   - showToast():  snackbar above the dock. One at a time (a new message replaces the old with a quick swap),
                   optional action button (Undo), swipe sideways to dismiss, exit animation.
   Every sheet/dialog is registered in one stack, so window.__krBack closes the top one (closeTopOverlay()).
   Only transform and opacity animate. Reduced motion: no slide/scale, just an instant switch. */
import { trapFocus } from "../utils/focus-trap.js";
import { haptic } from "../utils/haptics.js";

const stack = [];
const reduced = () => { try { return window.matchMedia("(prefers-reduced-motion: reduce)").matches; } catch { return false; } };
const isRtl = () => document.documentElement.dir === "rtl";

export const topOverlay = () => stack[stack.length - 1] || null;
export function closeTopOverlay() {
  const o = topOverlay();
  if (!o) return false;
  o.close();
  return true;
}

/** Adds el to the page, animates it in, and returns { close }. onClose runs once, right when closing starts. */
function mount(el, { onClose, focus } = {}) {
  el.setAttribute("data-kr-overlay", "");
  document.body.appendChild(el);
  const release = trapFocus(el);
  const entry = { el, closed: false, close: null };
  const onKey = e => { if (e.key === "Escape" && topOverlay() === entry) entry.close(); };
  entry.close = result => {
    if (entry.closed) return;
    entry.closed = true;
    const i = stack.indexOf(entry);
    if (i >= 0) stack.splice(i, 1);
    document.removeEventListener("keydown", onKey);
    release();
    el.classList.remove("is-open");
    el.classList.add("is-closing");
    el.setAttribute("inert", "");
    setTimeout(() => el.remove(), reduced() ? 0 : 260);
    try { onClose?.(result); } catch (e) { console.error("overlay onClose", e); }
  };
  el.__krClose = entry.close;
  stack.push(entry);
  document.addEventListener("keydown", onKey);
  void el.offsetWidth;                                   // commit the closed state so the open transition runs
  el.classList.add("is-open");
  const f = typeof focus === "string" ? el.querySelector(focus) : focus;
  if (f) { try { f.focus({ preventScroll: true }); } catch { /* gone */ } }
  return entry;
}

/* ---------- bottom sheet ---------- */

function enableDrag(panel, scrim, canDismiss, close) {
  let y0 = 0, t0 = 0, dy = 0, armed = false, drag = false;
  const settle = () => { panel.style.transition = ""; panel.style.transform = ""; scrim.style.opacity = ""; };
  panel.addEventListener("touchstart", e => {
    if (e.touches.length !== 1 || e.target.closest("textarea, input, [data-no-drag]")) { armed = false; return; }
    y0 = e.touches[0].clientY; t0 = performance.now(); dy = 0; armed = true; drag = false;
  }, { passive: true });
  panel.addEventListener("touchmove", e => {
    if (!armed) return;
    const d = e.touches[0].clientY - y0;
    if (!drag) {
      if (d < -4) { armed = false; return; }              // upward: the content scrolls
      if (d < 8) return;
      const sc = e.target.closest(".kr-sheet-body");
      if (sc && sc.scrollTop > 0) { armed = false; return; }   // scrolled content: scroll back up first
      drag = true;
      panel.style.transition = "none";
    }
    dy = Math.max(0, d);
    if (e.cancelable) e.preventDefault();
    panel.style.transform = `translateY(${dy}px)`;
    scrim.style.opacity = String(Math.max(0, 1 - dy / (panel.offsetHeight || 400)));
  }, { passive: false });
  const end = () => {
    if (!armed || !drag) { armed = false; return; }
    armed = false; drag = false;
    const v = dy / Math.max(1, performance.now() - t0);   // px per ms
    if ((dy > panel.offsetHeight * 0.3 || v > 0.7) && canDismiss()) { haptic("tick"); const s = scrim.style.opacity; settle(); scrim.style.opacity = s; close(); scrim.style.opacity = ""; }
    else settle();                                        // spring back
  };
  panel.addEventListener("touchend", end, { passive: true });
  panel.addEventListener("touchcancel", end, { passive: true });
}

/** Bottom sheet (no close button: drag down / tap outside / Back). Give either html (already escaped) or node as the body. Returns { el, body, close }. */
export function openSheet({ title = "", html = "", node = null, closeLabel = "Close", dismissible = () => true, onClose, className = "", focus } = {}) {
  const el = document.createElement("div");
  el.className = `kr-ov kr-sheet ${className}`.trim();
  el.innerHTML = `<div class="kr-scrim"></div><section class="kr-sheet-panel" role="dialog" aria-modal="true"><div class="kr-grab" aria-hidden="true"><i></i></div><div class="kr-sheet-head"><h2></h2></div><div class="kr-sheet-body"></div></section>`;
  const panel = el.querySelector(".kr-sheet-panel"), scrim = el.querySelector(".kr-scrim"), body = el.querySelector(".kr-sheet-body");
  const h2 = el.querySelector("h2");
  h2.textContent = title;
  h2.id = "krSheetTitle" + stack.length;
  panel.setAttribute("aria-labelledby", h2.id);
  if (!title) el.querySelector(".kr-sheet-head").classList.add("no-title");
  if (node) body.appendChild(node); else body.innerHTML = html;
  // No × button: a sheet closes by dragging it down, tapping outside it, Esc or Android Back.
  panel.tabIndex = -1;
  const entry = mount(el, { onClose, focus: focus ?? panel });
  scrim.addEventListener("click", () => { if (dismissible()) entry.close(); });
  enableDrag(panel, scrim, dismissible, entry.close);
  return { el, body, close: entry.close };
}

/* ---------- centred dialog ---------- */

/** actions: [{ label, value, variant: "primary" | "danger" | "" }]. Resolves with the tapped action's value, or dismissValue. */
export function openDialog({ title = "", message = "", actions = [], dismissValue = false, focusIndex = actions.length - 1 } = {}) {
  return new Promise(resolve => {
    const el = document.createElement("div");
    el.className = "kr-ov kr-dialog";
    el.innerHTML = `<div class="kr-scrim"></div><section class="kr-dialog-panel" role="alertdialog" aria-modal="true"><h2></h2><p></p><div class="modal-actions"></div></section>`;
    const panel = el.querySelector(".kr-dialog-panel"), box = el.querySelector(".modal-actions");
    const h2 = el.querySelector("h2"), p = el.querySelector("p");
    h2.textContent = title; h2.id = "krDlgTitle" + stack.length; p.textContent = message; p.id = h2.id + "d";
    panel.setAttribute("aria-labelledby", h2.id); panel.setAttribute("aria-describedby", p.id);
    if (!message) p.remove();
    let result = dismissValue;
    const btns = actions.map(a => {
      const b = document.createElement("button");
      b.type = "button"; b.className = `btn ${a.variant || ""}`.trim(); b.textContent = a.label;
      b.addEventListener("click", () => { result = a.value; entry.close(); });
      box.appendChild(b);
      return b;
    });
    box.style.gridTemplateColumns = `repeat(${Math.min(2, Math.max(1, actions.length))}, 1fr)`;
    const entry = mount(el, { onClose: () => resolve(result), focus: btns[focusIndex] });
    el.querySelector(".kr-scrim").addEventListener("click", () => entry.close());
  });
}

/** Same signature the app already used (+ optional cancel label): resolves true on confirm, false on cancel / scrim / Back / Esc. */
export function confirmDialog(title, message, confirmLabel, danger = false, cancelLabel = "Cancel") {
  return openDialog({
    title, message,
    actions: [{ label: cancelLabel, value: false }, { label: confirmLabel, value: true, variant: danger ? "danger" : "primary" }]
  });
}

/* ---------- snackbar ---------- */

let region = null;
let cur = null;                 // { el, timer }
let lastMsg = "", lastAt = 0;

function ensureRegion() {
  if (region && region.isConnected) return region;
  region = document.createElement("div");
  region.className = "kr-toast-region";
  region.setAttribute("aria-live", "polite");
  region.setAttribute("aria-atomic", "false");
  document.body.appendChild(region);
  return region;
}

/** Keeps the snackbar clear of the dock and of the download status cards. */
function liftPx() {
  let lift = 0;
  const dock = document.querySelector(".bottom-nav:not([hidden])");
  if (dock) { const r = dock.getBoundingClientRect(); if (r.height) lift = Math.max(lift, window.innerHeight - r.top); }
  const ds = document.querySelector(".download-status-region");
  if (ds && ds.firstElementChild) { const r = ds.getBoundingClientRect(); if (r.height) lift = Math.max(lift, window.innerHeight - r.top); }
  return Math.round(lift);
}

function dismissToast(t, how = "out") {
  if (!t || t.gone) return;
  t.gone = true;
  clearTimeout(t.timer);
  if (cur === t) cur = null;
  t.el.classList.add("is-leaving");
  if (how === "swipe") t.el.classList.add("is-swiped");
  setTimeout(() => t.el.remove(), reduced() ? 0 : 220);
}

/** An Undo is only valid on the screen it was shown on; call when the route changes. */
export function clearActionToast() { if (cur && cur.action) dismissToast(cur); }

function swipeable(t) {
  let x0 = 0, y0 = 0, dx = 0, on = false;
  const el = t.el;
  el.addEventListener("touchstart", e => { if (e.touches.length !== 1) return; x0 = e.touches[0].clientX; y0 = e.touches[0].clientY; dx = 0; on = false; el.style.transition = "none"; clearTimeout(t.timer); }, { passive: true });
  el.addEventListener("touchmove", e => {
    const mx = e.touches[0].clientX - x0, my = e.touches[0].clientY - y0;
    if (!on && Math.abs(mx) > 8 && Math.abs(mx) > Math.abs(my)) on = true;
    if (on) { dx = mx; el.style.transform = `translateX(${dx}px)`; el.style.opacity = String(Math.max(0, 1 - Math.abs(dx) / 220)); }
  }, { passive: true });
  const end = () => {
    el.style.transition = "";
    if (on && Math.abs(dx) > 70) { el.style.setProperty("--kr-sx", (dx > 0 ? 1 : -1) * 120 + "%"); dismissToast(t, "swipe"); return; }
    el.style.transform = ""; el.style.opacity = "";
    if (!t.gone) t.timer = setTimeout(() => dismissToast(t), 1800);   // resume after a cancelled touch
  };
  el.addEventListener("touchend", end, { passive: true });
  el.addEventListener("touchcancel", end, { passive: true });
}

/** showToast("Saved") or showToast("Removed", { action: { label: "Undo", onClick }, duration }). Returns { dismiss }. */
export function showToast(message, opts = {}) {
  const text = String(message ?? "");
  const action = opts.action && opts.action.label ? opts.action : null;
  if (!action && window.__krNativeLibraryActive && typeof window.__krNativeLibToast === "function") {
    try { window.__krNativeLibToast(text); } catch {}
    return { dismiss: () => {} };
  }
  const now = Date.now();
  // The same message repeated quickly just restarts the timer.
  if (cur && !cur.gone && !action && !cur.action && text === lastMsg && now - lastAt < 1500) {
    clearTimeout(cur.timer);
    cur.timer = setTimeout(() => dismissToast(cur), opts.duration || 2600);
    lastAt = now;
    return { dismiss: () => dismissToast(cur) };
  }
  lastMsg = text; lastAt = now;
  const reg = ensureRegion();
  reg.style.setProperty("--kr-lift", liftPx() + "px");
  if (cur) dismissToast(cur);

  const t = { el: document.createElement("div"), timer: 0, gone: false, action };
  t.el.className = "kr-toast";
  t.el.setAttribute("role", action ? "alert" : "status");
  const span = document.createElement("span");
  span.className = "kr-toast-msg";
  span.textContent = text;
  t.el.appendChild(span);
  if (action) {
    const b = document.createElement("button");
    b.type = "button"; b.className = "kr-toast-act"; b.textContent = action.label;
    b.addEventListener("click", () => { dismissToast(t); try { action.onClick?.(); } catch (e) { console.error("toast action", e); } });
    t.el.appendChild(b);
  }
  reg.appendChild(t.el);
  swipeable(t);
  cur = t;
  t.timer = setTimeout(() => dismissToast(t), opts.duration || (action ? 5000 : 2600));
  return { dismiss: () => dismissToast(t) };
}
