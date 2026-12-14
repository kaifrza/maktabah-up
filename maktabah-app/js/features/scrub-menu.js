// Sort menu with "hold and slide" (same behaviour as the Library sort).
// Tap: the menu opens, tap an option. Hold ~0.13s (or slide down): the menu opens and the finger scrubs it.
// Only the finger's height counts. Lift on an option = chosen, lift above the first option = closed, nothing chosen.
import { haptic } from "../utils/haptics.js";
import { holdNativePtr } from "./native-ptr.js";

const HOLD_MS = 130, SLOP = 8;

export function attachScrubMenu({ button, menu, onPick, optionAttr = "data-sort" }) {
  const items = () => Array.from(menu.querySelectorAll(`[${optionAttr}]`));
  let menuOpen = false, hot = null, press = null, holdTimer = 0, openedAtY = 0, ignoreClick = false;
  let rects = [], raf = 0, fingerX = 0, fingerY = 0;
  const calm = () => { try { return matchMedia("(prefers-reduced-motion: reduce)").matches; } catch { return false; } };
  const wrap = button.closest(".lb-sortwrap");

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

  function open(scrub) {
    if (menuOpen) return;
    menuOpen = true; openedAtY = window.scrollY;
    menu.hidden = false;
    menu.classList.toggle("is-scrub", Boolean(scrub));
    void menu.offsetWidth;
    menu.classList.add("is-open");
    if (scrub) measure();
    button.setAttribute("aria-expanded", "true");
    haptic("tick");
  }
  function close() {
    if (!menuOpen) return;
    menuOpen = false;
    setHot(null);
    menu.classList.remove("is-open", "is-scrub", "has-hot");
    button.setAttribute("aria-expanded", "false");
    setTimeout(() => { if (!menuOpen) menu.hidden = true; }, 140);
  }
  function choose(key) {
    close();
    if (key) onPick(key);
  }
  function optionAtY(y) {
    if (!rects.length || y < rects[0].top) return null;
    for (const r of rects) if (y < r.bottom) return r.el;
    return rects[rects.length - 1].el;
  }
  const follow = () => { raf = 0; if (press?.scrub) setHot(optionAtY(fingerY), fingerX); };
  const endPress = () => {
    clearTimeout(holdTimer); cancelAnimationFrame(raf); raf = 0;
    button.classList.remove("is-pressed");
    if (press) holdNativePtr(false);
    press = null;
  };
  const startScrub = () => { if (press && !press.scrub && !press.wasOpen) { press.scrub = true; open(true); follow(); } };

  const stop = e => { if (e.cancelable) e.preventDefault(); };
  button.addEventListener("touchstart", stop, { passive: false });
  button.addEventListener("touchmove", stop, { passive: false });
  button.addEventListener("pointerdown", e => {
    if (e.pointerType === "mouse" && e.button !== 0) return;
    endPress();
    fingerX = e.clientX; fingerY = e.clientY;
    press = { id: e.pointerId, y: e.clientY, wasOpen: menuOpen, scrub: false };
    holdNativePtr(true);
    try { button.setPointerCapture(e.pointerId); } catch { }
    button.classList.add("is-pressed");
    if (!menuOpen) holdTimer = setTimeout(startScrub, HOLD_MS);
  });
  button.addEventListener("pointermove", e => {
    if (!press || e.pointerId !== press.id || press.wasOpen) return;
    fingerX = e.clientX; fingerY = e.clientY;
    if (!press.scrub && Math.abs(e.clientY - press.y) > SLOP) { clearTimeout(holdTimer); startScrub(); }
    if (press.scrub && !raf) raf = requestAnimationFrame(follow);
  });
  button.addEventListener("pointerup", e => {
    if (!press || e.pointerId !== press.id) return;
    const p = press;
    if (p.scrub) { fingerX = e.clientX; fingerY = e.clientY; follow(); }
    const pick = hot;
    endPress();
    ignoreClick = true; setTimeout(() => { ignoreClick = false; }, 400);
    if (p.wasOpen) close();
    else if (!p.scrub) open(false);
    else if (pick) choose(pick.getAttribute(optionAttr));
    else close();
  });
  button.addEventListener("pointercancel", () => {
    const p = press; endPress();
    if (p?.scrub) close();
  });
  button.addEventListener("contextmenu", e => e.preventDefault());
  button.addEventListener("click", () => {
    if (ignoreClick) return;
    menuOpen ? close() : open(false);
  });
  menu.addEventListener("click", e => {
    const b = e.target.closest(`[${optionAttr}]`);
    if (b) choose(b.getAttribute(optionAttr));
  });

  // Global listeners remove themselves once the screen is gone
  const gone = () => !button.isConnected;
  const onDocDown = e => {
    if (gone()) return off();
    if (menuOpen && !press && !(wrap && wrap.contains(e.target))) close();
  };
  const onKey = e => { if (gone()) return off(); if (e.key === "Escape") close(); };
  const onScroll = () => {
    if (gone()) return off();
    if (press?.scrub) measure();
    else if (menuOpen && !press && Math.abs(window.scrollY - openedAtY) > 40) close();
  };
  function off() {
    document.removeEventListener("pointerdown", onDocDown, true);
    document.removeEventListener("keydown", onKey);
    window.removeEventListener("scroll", onScroll);
  }
  document.addEventListener("pointerdown", onDocDown, true);
  document.addEventListener("keydown", onKey);
  window.addEventListener("scroll", onScroll, { passive: true });

  return { close, isOpen: () => menuOpen, destroy: off };
}
