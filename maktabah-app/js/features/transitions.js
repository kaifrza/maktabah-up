/* v1.16 Step 4 - screen transitions for every route change.
   - tab -> tab   : the new screen fades in (opacity only; no copy of the old screen is kept, so tab taps stay smooth)
   - forward      : shared-axis slide (old moves back and fades, new arrives from the leading edge)
   - back         : the reverse (the screen you leave slides off toward the trailing edge)
   RTL flips the direction. Only opacity/transform animate (Web Animations API, compositor friendly).

   How the old screen stays visible: just before the new screen is built, the old nodes are lifted out of #app
   (so the render code sees an empty #app exactly as before) and, right after, parked in a fixed, inert "ghost"
   layer that fades away. The ghost never takes touches and has its ids removed, so nothing can find it by mistake.
   Only forward/back keep a ghost. No ghost on perf-lite phones or very large screens; nothing animates with reduced motion.
   The header is never animated (it stays put like a native app bar), only the page below it. */

const TABS = new Set(["home", "classes", "categories", "downloads", "more"]);
const NO_TX = new Set(["reader", "local"]);          // native / full-screen readers do their own thing
const MAX_GHOST_NODES = 1600;                          // re-laying out a huge old screen would cost more than the animation is worth
const SHIFT = 28;                                      // px, M3 shared-axis distance
const EASE = "cubic-bezier(.2, 0, 0, 1)";
const EASE_IN = "cubic-bezier(.3, 0, 1, 1)";

const root = document.documentElement;
const reduced = () => { try { return window.matchMedia("(prefers-reduced-motion: reduce)").matches; } catch { return false; } };

function kindOf(from, to, dir) {
  if (!to || NO_TX.has(from) || NO_TX.has(to)) return null;
  if (TABS.has(from) && TABS.has(to)) return from === to ? null : "tab";
  if (dir > 0) return "push";
  if (dir < 0) return "pop";
  return null;
}

/** Call right before render(). Returns a token for endTransition(), or null when this change should not animate. */
export function beginTransition(app, { from, to, dir }) {
  document.querySelectorAll(".kr-ghost").forEach(g => g.remove());   // a quick second tap replaces the first ghost
  const kind = kindOf(from, to, dir);
  if (!kind || reduced()) return null;
  const tx = { app, kind, old: null, y: 0, box: null };
  const kids = Array.from(app.childNodes);
  if (kind !== "tab" && !root.classList.contains("perf-lite") && kids.length && app.getElementsByTagName("*").length <= MAX_GHOST_NODES) {
    const r = app.getBoundingClientRect();
    tx.y = window.scrollY || 0;
    tx.box = { left: r.left, width: r.width };
    tx.old = kids;
    app.replaceChildren();
  }
  return tx;
}

/** Call right after render() (also when render threw). */
export function endTransition(tx) {
  if (!tx) return;
  let ghost = null;
  try {
    const s = root.dir === "rtl" ? -1 : 1;
    const lite = root.classList.contains("perf-lite");

    if (tx.old) {
      ghost = document.createElement("div");
      ghost.className = "kr-ghost";
      ghost.setAttribute("aria-hidden", "true");
      ghost.setAttribute("inert", "");
      const inner = document.createElement("div");
      inner.className = "kr-ghost-inner app-shell";
      inner.style.cssText = `top:${-tx.y}px;left:${tx.box.left}px;width:${tx.box.width}px`;
      tx.old.forEach(n => inner.appendChild(n));
      inner.querySelectorAll("[id]").forEach(e => e.removeAttribute("id"));
      ghost.appendChild(inner);
      document.body.appendChild(ghost);
    }

    const fresh = Array.from(tx.app.children).filter(el => el.tagName !== "HEADER");
    const enter = (frames, o) => fresh.forEach(el => el.animate(frames, { easing: EASE, fill: "backwards", ...o }));
    const leave = (frames, o) => {
      if (!ghost) return;
      const a = ghost.animate(frames, { easing: EASE_IN, fill: "forwards", ...o });
      const done = () => { ghost.remove(); };
      a.addEventListener("finish", done);
      a.addEventListener("cancel", done);
      setTimeout(done, o.duration + 400);               // safety net
    };

    if (tx.kind === "tab") {
      enter([{ opacity: 0 }, { opacity: 1 }], { duration: 180 });
    } else if (tx.kind === "push") {
      leave([{ opacity: 1, transform: "none" }, { opacity: 0, transform: `translateX(${-s * SHIFT * 0.6}px)` }], { duration: 130 });
      enter([{ opacity: 0, transform: `translateX(${s * SHIFT}px)` }, { opacity: 1, transform: "none" }],
        { duration: 290, delay: ghost ? 50 : 0 });
    } else {   // pop
      leave([{ opacity: 1, transform: "none" }, { opacity: 0, transform: `translateX(${s * SHIFT}px)` }], { duration: 170 });
      enter([{ opacity: 0, transform: `translateX(${-s * SHIFT * 0.5}px)` }, { opacity: 1, transform: "none" }],
        { duration: 250, delay: ghost ? 40 : 0 });
    }
  } catch (e) {
    if (ghost) ghost.remove();
    console.warn("transition skipped", e);
  }
}
