import { getNativePlugin } from "../features/download-manager.js";

/* One place for every tap/confirm vibration.
   - APK: the native plugin drives the vibration motor (KRDownloader.haptic). The APK needs the VIBRATE permission for that;
     ci/optimize-web.py adds it to the manifest.
   - Old APK without that method, or a normal browser: falls back to navigator.vibrate.
   - The user can switch it off in More > Vibration (stored in localStorage "kr.haptics", default on) and pick its strength
     (Low / Medium / High / Max, stored in "kr.haptics.level", default Medium). Strength = longer buzz + harder motor amplitude.
   kinds: "tick" (tab / small control), "light", "confirm" (favorite, refresh, success), "reject", "heavy" */
const KEY = "kr.haptics";
const FALLBACK = { tick: 25, light: 32, confirm: 42, reject: [30, 50, 30], heavy: 60 };
const LEVEL_KEY = "kr.haptics.level";
/* dur multiplies the buzz length, amp multiplies the motor strength (native caps both). */
export const HAPTIC_LEVELS = [
  { dur: 1.2, amp: .85 },   // Low
  { dur: 2.0, amp: 1.2 },   // Medium (default)
  { dur: 2.8, amp: 1.5 },   // High
  { dur: 3.6, amp: 1.7 }    // Max
];
const MAX_MS = 130;
let last = 0;
let nativeBroken = false;

export function hapticsEnabled() {
  try { return localStorage.getItem(KEY) !== "0"; } catch { return true; }
}
export function setHapticsEnabled(on) {
  try { localStorage.setItem(KEY, on ? "1" : "0"); } catch {}
}

export function getHapticLevel() {
  try {
    const v = parseInt(localStorage.getItem(LEVEL_KEY), 10);
    return v >= 0 && v < HAPTIC_LEVELS.length ? v : 1;
  } catch { return 1; }
}
export function setHapticLevel(i) {
  try { localStorage.setItem(LEVEL_KEY, String(Math.min(Math.max(i | 0, 0), HAPTIC_LEVELS.length - 1))); } catch {}
}

/** Fires one vibration regardless of the setting. Resolves to what happened: { via, permission, motor, sdk }. */
function fire(kind) {
  if (!(kind in FALLBACK)) kind = "tick";
  const lv = HAPTIC_LEVELS[getHapticLevel()];
  if (!nativeBroken) {
    try {
      const plugin = getNativePlugin();
      if (plugin && typeof plugin.haptic === "function") {
        return Promise.resolve(plugin.haptic({ kind, dur: lv.dur, amp: lv.amp })).then(
          r => r || { via: "native" },
          () => {                                   // APK older than the haptic method
            nativeBroken = true;
            return browserBuzz(kind, lv.dur);
          });
      }
    } catch {}
  }
  return Promise.resolve(browserBuzz(kind, lv.dur));
}

function browserBuzz(kind, dur = 1) {
  try {
    if (typeof navigator.vibrate === "function") {
      const f = FALLBACK[kind];
      navigator.vibrate(Array.isArray(f) ? f.map(n => Math.min(MAX_MS, Math.round(n * dur))) : Math.min(MAX_MS, Math.round(f * dur)));
      return { via: "browser" };
    }
  } catch {}
  return { via: "none" };
}

export function haptic(kind = "tick") {
  if (!hapticsEnabled()) return;
  const now = Date.now();
  if (now - last < 40) return;          // never stack two buzzes from one gesture
  last = now;
  fire(kind);
}

/** For the "Test vibration" button in More. Also reports whether the native plugin was reached. */
export async function testHaptic() {
  last = Date.now();
  const r = await fire("confirm");
  let plugin = false;
  try { plugin = Boolean(getNativePlugin()); } catch {}
  return { ...r, plugin, nativeBroken };
}
