/* Splash controller (classic script, runs before the app module).
   Keeps the splash up until the first real screen is on screen, but never shorter than MIN_MS
   AFTER the splash was first painted (so the whole entrance animation can play, and it feels
   intentional rather than a flicker), and never longer than MAX_MS (safety net). */
(function () {
  var MIN_MS = 1050, MAX_MS = 6000;
  var el = document.getElementById("kr-splash");
  var nativeSplash = (window.KRSplash && typeof window.KRSplash.hide === "function") ? window.KRSplash : null;

  // Sync user's saved theme & language so native splash matches immediately on this and future launches.
  if (nativeSplash && typeof nativeSplash.sync === "function") {
    try {
      var d = document.documentElement;
      nativeSplash.sync(d.dataset.theme === "dark", d.dataset.ksLang === "en");
    } catch (e) { /* ok */ }
  }

  // Inside the Android APK, native MuSplashView handles the entire splash smoothly at 60fps.
  // Remove the HTML splash immediately so WebView doesn't waste GPU/CPU painting a duplicate layer.
  if (nativeSplash) {
    if (el && el.parentNode) el.parentNode.removeChild(el);
    var doneNative = false, obsN = null;
    var appN = document.getElementById("app");
    function readyNative() { return appN && appN.children.length > 0 && !document.querySelector(".boot"); }
    function dismissNative() {
      if (doneNative) return;
      doneNative = true;
      if (obsN) obsN.disconnect();
      try { nativeSplash.hide(); } catch (e) { /* ok */ }
    }
    if (readyNative()) {
      requestAnimationFrame(function () { requestAnimationFrame(dismissNative); });
    } else if (appN && window.MutationObserver) {
      obsN = new MutationObserver(function () {
        if (readyNative()) {
          if (obsN) obsN.disconnect();
          requestAnimationFrame(function () { requestAnimationFrame(dismissNative); });
        }
      });
      obsN.observe(appN, { childList: true, subtree: true });
    }
    setTimeout(dismissNative, MAX_MS);
    return;
  }

  if (!el) return;
  var hidden = false, paintedAt = 0, scheduled = false, observer = null;

  function now() { return window.performance && performance.now ? performance.now() : 0; }

  function hide() {
    if (hidden) return;
    hidden = true;
    if (observer) observer.disconnect();
    el.classList.add("is-leaving");
    setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 420);
  }

  function schedule() { setTimeout(hide, Math.max(0, paintedAt + MIN_MS - now())); }

  // Remember when the splash actually reached the screen (two frames after this script ran).
  if (window.requestAnimationFrame) {
    requestAnimationFrame(function () {
      requestAnimationFrame(function () { paintedAt = now(); if (scheduled) schedule(); });
    });
  } else { paintedAt = now(); }

  // "Ready" = the boot skeleton is gone and the app has drawn something.
  var app = document.getElementById("app");
  function appReady() { return app && app.children.length > 0 && !document.querySelector(".boot"); }
  function check() {
    if (scheduled || !appReady()) return;
    scheduled = true;
    if (paintedAt) schedule();
  }
  if (app && window.MutationObserver) {
    observer = new MutationObserver(check);
    observer.observe(app, { childList: true, subtree: true });
  }
  check();
  setTimeout(hide, MAX_MS);
})();
