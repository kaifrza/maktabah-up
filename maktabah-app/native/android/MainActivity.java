package ak.maktabah.com;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.core.view.WindowInsetsControllerCompat;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    // Native pull-to-refresh (SwipeRefreshLayout around the WebView). The web layer decides
    // whether it may be used on the current screen via KRDownloaderPlugin.setPullRefresh().
    static volatile boolean ptrEnabled = false;
    static SwipeRefreshLayout ptr;

    private static final String SPLASH_PREFS = "kr_splash_prefs";
    private static final long SPLASH_MIN_MS = 920L;
    private static final long SPLASH_MAX_MS = 5500L;

    private MuSplashView splashView;
    private boolean splashDismissed = false;
    private final Runnable splashMaxRun = this::dismissSplash;
    private MuLibraryView libraryView;
    private int lastTopInset = 0;
    private int lastBottomInset = 0;
    private boolean lastKbOpen = false;
    private final Rect kbFrame = new Rect();
    private ViewTreeObserver.OnGlobalLayoutListener kbLayoutListener;

    /** SwipeRefreshLayout that ignores mostly-horizontal drags (carousels, chips). */
    static class HLayout extends SwipeRefreshLayout {
        private float dx0, dy0;
        HLayout(android.content.Context c) { super(c); }
        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: dx0 = e.getX(); dy0 = e.getY(); break;
                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(e.getX() - dx0), dy = e.getY() - dy0;
                    if (dx > Math.abs(dy) * 0.7f || dy < 0) return false;
                    break;
                default: break;
            }
            return super.onInterceptTouchEvent(e);
        }
    }

    private void installNativePullRefresh() {
        try {
            if (getBridge() == null || getBridge().getWebView() == null) return;
            final WebView wv = getBridge().getWebView();
            final ViewGroup parent = (ViewGroup) wv.getParent();
            if (parent == null || parent instanceof SwipeRefreshLayout) return;
            final int idx = parent.indexOfChild(wv);
            final ViewGroup.LayoutParams lp = wv.getLayoutParams();
            parent.removeView(wv);
            final HLayout srl = new HLayout(this);
            srl.addView(wv, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            parent.addView(srl, idx, lp);
            srl.setDistanceToTriggerSync((int) (110 * getResources().getDisplayMetrics().density));
            srl.setOnChildScrollUpCallback((p, child) -> !ptrEnabled || wv.getScrollY() > 0 || wv.canScrollVertically(-1));
            srl.setOnRefreshListener(() -> {
                wv.evaluateJavascript(
                    "(function(){try{return window.__krNativeRefresh?(window.__krNativeRefresh(),'ok'):'none'}catch(e){return 'none'}})()",
                    v -> { if (v == null || !v.contains("ok")) srl.setRefreshing(false); });
                // safety net: never spin forever
                srl.postDelayed(() -> srl.setRefreshing(false), 20000);
            });
            // Start with colours matching the current theme; the web layer re-syncs on every theme change.
            boolean night = resolveSavedDark();
            srl.setProgressBackgroundColorSchemeColor(night ? Color.parseColor("#151b23") : Color.WHITE);
            srl.setColorSchemeColors(night ? Color.parseColor("#7cc4fa") : Color.parseColor("#0d4f45"));
            ptr = srl;
        } catch (Throwable ignored) { }
    }

    static void configurePtr(final boolean enabled, final Integer bg, final Integer fg) {
        ptrEnabled = enabled;
        final SwipeRefreshLayout p = ptr;
        if (p == null) return;
        p.post(() -> {
            if (bg != null) p.setProgressBackgroundColorSchemeColor(bg);
            if (fg != null) p.setColorSchemeColors(fg);
            if (!enabled) p.setRefreshing(false);
        });
    }

    static void finishPtr() {
        final SwipeRefreshLayout p = ptr;
        if (p != null) p.post(() -> p.setRefreshing(false));
    }

    // Must match --bg in css/variables.css
    static final int BG_LIGHT = Color.parseColor("#faf7f1");
    static final int BG_DARK = Color.parseColor("#0d1117");

    private boolean resolveSavedDark() {
        boolean sysNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        try {
            SharedPreferences sp = getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE);
            if (sp.contains("dark")) return sp.getBoolean("dark", sysNight);
        } catch (Throwable ignored) { }
        return sysNight;
    }

    private boolean resolveSavedEnglish() {
        try {
            return getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE).getBoolean("en", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private final class SplashBridge {
        @JavascriptInterface
        public void sync(final boolean dark, final boolean english) {
            try {
                getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
                        .edit().putBoolean("dark", dark).putBoolean("en", english).apply();
            } catch (Throwable ignored) { }
            runOnUiThread(() -> {
                if (splashView != null && !splashDismissed) {
                    splashView.updatePrefs(dark, english);
                }
            });
        }

        @JavascriptInterface
        public void hide() {
            runOnUiThread(() -> {
                if (splashDismissed || splashView == null) return;
                long wait = Math.max(0L, SPLASH_MIN_MS - splashView.elapsedSinceStart());
                if (wait <= 16L) dismissSplash();
                else splashView.postDelayed(MainActivity.this::dismissSplash, wait);
            });
        }
    }

    @SuppressLint("AddJavascriptInterface")
    private void installNativeSplash(boolean night) {
        try {
            ViewGroup root = findViewById(android.R.id.content);
            if (root == null) return;
            splashView = new MuSplashView(this, night, resolveSavedEnglish());
            root.addView(splashView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            splashView.bringToFront();
            splashView.postDelayed(splashMaxRun, SPLASH_MAX_MS);
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().addJavascriptInterface(new SplashBridge(), "KRSplash");
            }
        } catch (Throwable ignored) { }
    }

    private void dismissSplash() {
        if (splashDismissed) return;
        splashDismissed = true;
        if (splashView != null) {
            splashView.removeCallbacks(splashMaxRun);
            splashView.dismiss();
            splashView = null;
        }
    }

    private void tuneWebView() {
        try {
            if (getBridge() == null || getBridge().getWebView() == null) return;
            WebView wv = getBridge().getWebView();
            wv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            wv.setVerticalScrollBarEnabled(false);
            wv.setHorizontalScrollBarEnabled(false);
            WebSettings s = wv.getSettings();
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
        } catch (Throwable ignored) { }
    }

    /**
     * Reliably detects soft-keyboard visibility on Android 10 (Vivo FunTouch OS, etc.) through Android 15
     * using both WindowInsetsCompat IME and decorView visible-frame measurement, toggling html.kb-open
     * so the floating bottom navigation dock never rises on top of the keyboard.
     */
    private MuLibraryView ensureLibraryView() {
        if (libraryView != null) return libraryView;
        ViewGroup root = findViewById(android.R.id.content);
        if (root == null) return null;
        libraryView = new MuLibraryView(this, (event, payload) -> runOnUiThread(() -> {
            try {
                final WebView wv = (getBridge() != null) ? getBridge().getWebView() : null;
                if (wv == null) return;
                String js = "window.__krLibEvent&&window.__krLibEvent("
                        + org.json.JSONObject.quote(event) + ","
                        + (payload != null ? payload.toString() : "{}") + ");";
                wv.evaluateJavascript(js, null);
            } catch (Throwable ignored) { }
        }));
        root.addView(libraryView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        libraryView.setInsets(lastTopInset, lastBottomInset);
        libraryView.setKeyboardOpen(lastKbOpen);
        if (splashView != null && !splashDismissed) splashView.bringToFront();
        try { ViewCompat.requestApplyInsets(root); } catch (Throwable ignored) { }
        return libraryView;
    }

    void showNativeLibrary(final org.json.JSONObject data) {
        runOnUiThread(() -> {
            try {
                MuLibraryView v = ensureLibraryView();
                if (v != null) v.show(data);
            } catch (Throwable ignored) { }
        });
    }

    void updateNativeLibrary(final org.json.JSONObject data) {
        runOnUiThread(() -> {
            try {
                if (libraryView != null) libraryView.updateData(data);
            } catch (Throwable ignored) { }
        });
    }

    void hideNativeLibrary(final boolean animated) {
        runOnUiThread(() -> {
            try {
                if (libraryView != null) libraryView.hide(animated);
            } catch (Throwable ignored) { }
        });
    }

    void pauseNativeLibrary(final boolean paused) {
        runOnUiThread(() -> {
            try {
                if (libraryView != null) libraryView.setPausedForReader(paused);
            } catch (Throwable ignored) { }
        });
    }

    void showNativeLibraryToast(final String msg) {
        runOnUiThread(() -> {
            try {
                if (libraryView != null && libraryView.isShowing()) libraryView.showToast(msg);
            } catch (Throwable ignored) { }
        });
    }

    private void pushKeyboardState(boolean open) {
        if (open == lastKbOpen) return;
        lastKbOpen = open;
        try {
            if (libraryView != null) libraryView.setKeyboardOpen(open);
        } catch (Throwable ignored) { }
        try {
            final WebView wv = (getBridge() != null) ? getBridge().getWebView() : null;
            if (wv != null) {
                wv.evaluateJavascript(
                        "document.documentElement.classList.toggle('kb-open'," + open + ");",
                        null);
            }
        } catch (Throwable ignored) { }
    }

    private boolean isKeyboardOpen(View decor, WindowInsetsCompat wi, int thresholdPx) {
        try {
            if (wi != null && (wi.isVisible(WindowInsetsCompat.Type.ime())
                    || wi.getInsets(WindowInsetsCompat.Type.ime()).bottom > thresholdPx)) {
                return true;
            }
            int rootH = decor.getHeight();
            if (rootH > 0) {
                decor.getWindowVisibleDisplayFrame(kbFrame);
                if (rootH - kbFrame.bottom > thresholdPx) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private void installKeyboardGuard() {
        try {
            final View decor = getWindow().getDecorView();
            final int thresholdPx = Math.round(120f * getResources().getDisplayMetrics().density);
            kbLayoutListener = () -> {
                try {
                    WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(decor);
                    pushKeyboardState(isKeyboardOpen(decor, wi, thresholdPx));
                } catch (Throwable ignored) { }
            };
            decor.getViewTreeObserver().addOnGlobalLayoutListener(kbLayoutListener);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(KRDownloaderPlugin.class);
        super.onCreate(savedInstanceState);
        // Paint the window / status bar / nav bar with the app background right away so no
        // white strip is ever visible. The web layer re-syncs this when the theme changes.
        boolean night = resolveSavedDark();
        applySystemBars(this, night ? BG_DARK : BG_LIGHT, !night);
        webCutout(getWindow());
        tuneWebView();
        installCutoutGuard();
        landscapeBars(this);
        installNativePullRefresh();
        installNativeSplash(night);
        installKeyboardGuard();
        // Hardware/gesture Back: let the web layer decide (close dialog, previous screen,
        // double-press to exit). Registered after super.onCreate so it runs before Capacitor's.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (libraryView != null && libraryView.isShowing() && libraryView.handleBack()) {
                    return;
                }
                final WebView wv = (getBridge() != null) ? getBridge().getWebView() : null;
                if (wv == null) { finish(); return; }
                wv.evaluateJavascript(
                    "(function(){try{return window.__krBack?window.__krBack():'none'}catch(e){return 'none'}})()",
                    value -> {
                        // "handled" -> stay. "exit"/"none"/null -> leave the app (keep it in recents).
                        if (value != null && value.contains("handled")) return;
                        moveTaskToBack(true);
                    });
            }
        });
        if (savedInstanceState == null) {
            KRDownloaderPlugin.setPendingIntent(this, getIntent());
        }
    }

    @Override
    public void onDestroy() {
        if (splashView != null) {
            splashView.removeCallbacks(splashMaxRun);
            splashView = null;
        }
        if (libraryView != null) {
            libraryView.destroy();
            libraryView = null;
        }
        if (ptr != null && ptr.getContext() == this) {
            ptr = null;
        }
        try {
            if (kbLayoutListener != null && getWindow() != null) {
                getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(kbLayoutListener);
                kbLayoutListener = null;
            }
        } catch (Throwable ignored) { }
        try {
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().removeJavascriptInterface("KRSplash");
            }
        } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        MuLibCover.trimMemory(level);
        MuBookPicker.trimMemory(level);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        webCutout(getWindow());
        landscapeBars(this);
        if (libraryView != null) {
            libraryView.onConfigChanged();
        }
        try {
            View content = findViewById(android.R.id.content);
            if (content != null) ViewCompat.requestApplyInsets(content);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) landscapeBars(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        KRDownloaderPlugin.setPendingIntent(this, intent);
    }

    static volatile boolean immersive = false;
    private static boolean statusHiddenByUs = false;

    /**
     * Main web UI: portrait keeps using the cutout strip at the top; landscape asks the system to keep
     * the window out of the camera cutout (that strip stays black). Android 15+ ignores NEVER for
     * apps targeting SDK 35, so installCutoutGuard() does the same job there.
     */
    static void webCutout(Window w) {
        try {
            if (Build.VERSION.SDK_INT < 28) return;
            boolean land = w.getContext().getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            int mode = land
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
                    : (Build.VERSION.SDK_INT >= 30
                        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES);
            WindowManager.LayoutParams lp = w.getAttributes();
            if (lp.layoutInDisplayCutoutMode != mode) {
                lp.layoutInDisplayCutoutMode = mode;
                w.setAttributes(lp);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Side cutout (landscape camera hole): pad the content area by the cutout width and paint the strip
     * black, then hide that cutout from the WebView so env(safe-area-inset-*) is not applied twice.
     * Also keeps MuSplashView bottom inset and IME keyboard state synced.
     */
    private void installCutoutGuard() {
        try {
            final View content = findViewById(android.R.id.content);
            if (content == null) return;
            final int kbThresholdPx = Math.round(120f * getResources().getDisplayMetrics().density);
            ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
                Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
                lastTopInset = Math.max(0, sys.top);
                lastBottomInset = Math.max(0, nav.bottom);
                if (splashView != null && !splashDismissed) {
                    splashView.setInsets(lastTopInset, lastBottomInset);
                }
                if (libraryView != null) {
                    libraryView.setInsets(lastTopInset, lastBottomInset);
                }
                try {
                    pushKeyboardState(isKeyboardOpen(getWindow().getDecorView(), insets, kbThresholdPx));
                } catch (Throwable ignored) { }

                Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
                int l = Math.max(0, cut.left);
                int r = Math.max(0, cut.right);
                if (v.getPaddingLeft() != l || v.getPaddingRight() != r) {
                    v.setPadding(l, v.getPaddingTop(), r, v.getPaddingBottom());
                }
                if (l == 0 && r == 0) {
                    if (v.getBackground() != null) v.setBackground(null);
                    return insets;
                }
                v.setBackgroundColor(Color.BLACK);
                return new WindowInsetsCompat.Builder(insets)
                        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, cut.top, 0, cut.bottom))
                        .setDisplayCutout(null)
                        .build();
            });
        } catch (Throwable ignored) { }
    }

    /** Lets the window use the camera-cutout strip in landscape too (no blank side/top band). */
    static void cutoutEdge(Window w) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
        } catch (Throwable ignored) { }
    }

    /** Landscape: the status bar is hidden (swipe from the top shows it briefly) so no empty strip is left. */
    static void landscapeBars(Activity a) {
        try {
            if (immersive) return;
            Window w = a.getWindow();
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
            if (c == null) return;
            boolean land = a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (land) { c.hide(WindowInsetsCompat.Type.statusBars()); statusHiddenByUs = true; }
            else if (statusHiddenByUs) { c.show(WindowInsetsCompat.Type.statusBars()); statusHiddenByUs = false; }
        } catch (Throwable ignored) { }
    }

    /** Colours the window behind/around the WebView and the system bars to match the app theme. */
    @SuppressWarnings("deprecation")
    static void applySystemBars(Activity activity, int color, boolean lightBackground) {
        try {
            Window w = activity.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(color));
            try { w.setStatusBarColor(color); } catch (Throwable ignored) { }
            try { w.setNavigationBarColor(color); } catch (Throwable ignored) { }
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
            if (c != null) {
                c.setAppearanceLightStatusBars(lightBackground);
                c.setAppearanceLightNavigationBars(lightBackground);
            }
            if (activity instanceof MainActivity) {
                try {
                    activity.getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
                            .edit().putBoolean("dark", !lightBackground).apply();
                } catch (Throwable ignored) { }
            }
            if (activity instanceof BridgeActivity) {
                BridgeActivity b = (BridgeActivity) activity;
                if (b.getBridge() != null && b.getBridge().getWebView() != null) {
                    b.getBridge().getWebView().setBackgroundColor(color);
                }
            }
        } catch (Throwable ignored) { }
    }
}
