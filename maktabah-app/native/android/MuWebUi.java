package com.maktabah.kaif;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The reader's chrome (header, tray, sheets, menus, scroll handle, book shelf) is plain HTML/CSS in assets/public/reader-ui.
 * This transparent WebView sits above the native page view. Touches only stay here when they land on something the page
 * drew (rectangles reported by the page), otherwise they fall through to the PDF view underneath.
 * Page -> native: window.KRBridge.post(json).  Native -> page: KRUI.recv(name, data), KRUI.s(frac), KRUI.back().
 */
@SuppressLint({"SetJavaScriptEnabled", "ViewConstructor"})
final class MuWebUi extends WebView {

    interface Cb {
        void onMessage(String json);
        /** Called on a worker thread. Returns a JPEG of the book's cover, or null. */
        byte[] cover(String key, int widthPx);
    }

    static final String HOST = "kr-reader.local";
    static final String URL = "https://" + HOST + "/reader-ui/index.html";

    private final Cb cb;
    private final float density;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean modal;
    private float[][] rects = new float[0][];
    private float frac;                         // scroll position of the book (0..1), for the native hit test of the scroll handle
    private boolean hsEn, hsShown, hsLeft;
    private float hsTop, hsBottom = 12f, hsThumb = 54f, hsIns;
    private boolean pageReady;
    private volatile boolean dead;

    @SuppressLint("AddJavascriptInterface")
    MuWebUi(Context c, Cb cb) {
        super(c);
        this.cb = cb;
        this.density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.TRANSPARENT);
        setLayerType(LAYER_TYPE_NONE, null);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
        setLongClickable(false);
        setHapticFeedbackEnabled(false);
        setFocusable(true);
        setFocusableInTouchMode(true);
        WebSettings s = getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSaveFormData(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setGeolocationEnabled(false);
        addJavascriptInterface(new Bridge(), "KRBridge");
        setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r == null ? null : r.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public void onPageFinished(WebView v, String u) { }
        });
        loadUrl(URL);
    }

    // ------------------------------------------------------------------ page -> native
    private final class Bridge {
        @JavascriptInterface public void post(final String json) {
            if (dead || json == null) return;
            ui.post(() -> { if (!dead) handle(json); });
        }
    }

    private void handle(String json) {
        // the geometry messages are consumed here (they only matter for touch routing); everything else goes to the activity
        try {
            if (json.startsWith("{\"a\":\"hit\"")) { readHit(json); return; }
            if (json.startsWith("{\"a\":\"hs\"")) { readHandle(json); return; }
            if (json.startsWith("{\"a\":\"ready\"")) pageReady = true;
        } catch (Throwable ignored) { }
        cb.onMessage(json);
    }

    private void readHit(String json) throws org.json.JSONException {
        org.json.JSONObject o = new org.json.JSONObject(json);
        modal = o.optBoolean("modal", false);
        org.json.JSONArray a = o.optJSONArray("rects");
        int n = a == null ? 0 : a.length();
        float[][] r = new float[n][];
        for (int i = 0; i < n; i++) {
            org.json.JSONArray q = a.optJSONArray(i);
            if (q == null || q.length() < 4) { r[i] = new float[]{0, 0, 0, 0}; continue; }
            r[i] = new float[]{(float) q.optDouble(0), (float) q.optDouble(1), (float) q.optDouble(2), (float) q.optDouble(3)};
        }
        rects = r;
        cb.onMessage(json);          // the activity reads "back" from it
    }

    private void readHandle(String json) throws org.json.JSONException {
        org.json.JSONObject o = new org.json.JSONObject(json);
        hsEn = o.optBoolean("en", false);
        hsShown = o.optBoolean("shown", false);
        hsLeft = o.optBoolean("left", false);
        hsTop = (float) o.optDouble("top", 0);
        hsBottom = (float) o.optDouble("bottom", 12);
        hsThumb = (float) o.optDouble("th", 54);
        hsIns = (float) o.optDouble("ins", 0);
    }

    // ------------------------------------------------------------------ native -> page
    private static String q(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                case '\u2028': b.append("\\u2028"); break;
                case '\u2029': b.append("\\u2029"); break;
                default:
                    if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c)); else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static String esc2028(String s) { return s.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029"); }

    /** KRUI.recv(name, data). json = already valid JSON (object, array, number...). */
    void recv(String name, String json) {
        run("KRUI.recv(" + q(name) + "," + esc2028(json == null ? "null" : json) + ");");
    }

    void scroll(float f, boolean user) {
        frac = f;
        if (pageReady) evaluateJavascript("KRUI.s(" + f + "," + (user ? 1 : 0) + ")", null);
    }

    void back() { run("KRUI.back();"); }

    private void run(String js) {
        if (dead) return;
        if (pageReady) evaluateJavascript(js, null);      // before the page announced itself everything is dropped: init carries the full state
    }

    void setFrac(float f) { frac = f; }

    void showKeyboard() {
        requestFocus();
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(this, 0);
    }

    void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(getWindowToken(), 0);
        clearFocus();
    }

    void destroyUi() {
        dead = true;
        ui.removeCallbacksAndMessages(null);
        try { removeJavascriptInterface("KRBridge"); } catch (Throwable ignored) { }
        try { stopLoading(); loadUrl("about:blank"); } catch (Throwable ignored) { }
        try {
            ViewParent vp = getParent();
            if (vp instanceof ViewGroup) ((ViewGroup) vp).removeView(this);
        } catch (Throwable ignored) { }
        try { destroy(); } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ touch routing
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            ownsGesture = wants(e.getX() / density, e.getY() / density);
            if (!ownsGesture) return false;
        } else if (!ownsGesture) {
            return false;
        }
        return super.dispatchTouchEvent(e);
    }

    private boolean ownsGesture;

    private boolean wants(float x, float y) {
        if (!pageReady) return false;
        if (modal) return true;
        for (float[] r : rects) if (x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3]) return true;
        return inHandle(x, y);
    }

    private boolean inHandle(float x, float y) {
        if (!hsEn) return false;
        float w = getWidth() / density, h = getHeight() / density;
        float track = Math.max(1f, h - hsTop - hsBottom);
        float cy = hsTop + hsThumb / 2f + Math.max(0f, Math.min(1f, frac)) * Math.max(0f, track - hsThumb);
        float edge = hsShown ? 56f : 30f, reach = hsShown ? hsThumb / 2f + 22f : 48f;
        boolean inX = hsLeft ? x <= hsIns + edge : x >= w - hsIns - edge;
        return inX && Math.abs(y - cy) <= reach;
    }

    // ------------------------------------------------------------------ assets
    private static final Map<String, String> MIME = new HashMap<>();
    static {
        MIME.put("html", "text/html"); MIME.put("css", "text/css"); MIME.put("js", "application/javascript"); MIME.put("json", "application/json");
        MIME.put("woff2", "font/woff2"); MIME.put("woff", "font/woff"); MIME.put("ttf", "font/ttf"); MIME.put("otf", "font/otf");
        MIME.put("svg", "image/svg+xml"); MIME.put("png", "image/png"); MIME.put("jpg", "image/jpeg"); MIME.put("jpeg", "image/jpeg"); MIME.put("webp", "image/webp");
    }

    private static final Map<String, String> CORS = new HashMap<>();
    static { CORS.put("Access-Control-Allow-Origin", "*"); CORS.put("Cache-Control", "no-store"); }

    private WebResourceResponse serve(android.net.Uri u) {
        if (u == null || !HOST.equals(u.getHost())) return deny();
        String path = u.getPath();
        if (path == null || path.contains("..")) return deny();
        try {
            if ("/cover".equals(path)) {
                String k = u.getQueryParameter("k");
                int w = 360;
                try { w = Math.max(80, Math.min(720, Integer.parseInt(u.getQueryParameter("w")))); } catch (Throwable ignored) { }
                byte[] b = k == null ? null : cb.cover(k, w);
                if (b == null) return reply(404, "image/jpeg", new byte[0]);
                return reply(200, "image/jpeg", b);
            }
            InputStream in = null;
            try { in = getContext().getAssets().open("public" + path); }
            catch (Throwable first) {
                if (path.startsWith("/assets/fonts/")) {          // the CI step also copies the fonts next to the app's assets
                    try { in = getContext().getAssets().open("fonts/" + path.substring("/assets/fonts/".length())); } catch (Throwable ignored) { }
                }
            }
            if (in == null) return reply(404, "text/plain", new byte[0]);
            int dot = path.lastIndexOf('.');
            String ext = dot >= 0 ? path.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
            String mime = MIME.get(ext);
            return new WebResourceResponse(mime == null ? "application/octet-stream" : mime, "utf-8", 200, "OK", CORS, in);
        } catch (Throwable t) {
            return reply(404, "text/plain", new byte[0]);
        }
    }

    private static WebResourceResponse deny() { return reply(403, "text/plain", new byte[0]); }

    private static WebResourceResponse reply(int code, String mime, byte[] body) {
        return new WebResourceResponse(mime, null, code, code == 200 ? "OK" : "Not Found", CORS, new ByteArrayInputStream(body));
    }
}
