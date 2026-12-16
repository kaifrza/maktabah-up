package com.maktabah.kaif;

import android.app.AlertDialog;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.app.DownloadManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.TreeSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reads up to four books at once: split panes (stacked / side by side), draggable dividers, a tab strip to switch or maximise. */
public class MuMultiActivity extends Activity {
    static final int MAX = 4;

    private float density;
    private JSONObject cat;
    private boolean ur;
    private int theme;
    private float dim;
    private int bg, barBg, fg, sub, accent, sheetBg, chipBg, line;

    private FrameLayout root;
    private LinearLayout col, booksPill;
    private TextView pillCount;
    private int botInset;
    private TextView titleTv;
    private IconV layoutBtn, addBtn, backBtn;
    private PaneArea area;
    private final ArrayList<Pane> panes = new ArrayList<>();
    private int focus = 0, maxIdx = -1, mode = -1, lastMemState = -1;
    private float r1 = .5f, r2 = .5f;
    private Dialog picker;
    private MuDock dock;
    private final MuInk master = new MuInk();           // tray settings shared by every open book
    private SharedPreferences uiPrefs;
    private int traySide = 0;                           // 0 bottom, 1 left, 2 right (same setting as the single reader)
    private boolean trayOpen = false, keepAwake = false;
    private IconV trayBtn, booksIcon;
    private LinearLayout topBar;
    private View scrim, statusScrim;
    private Pane lastEdited;
    private int insT, insL, insR, areaL, areaR, statusBarH;
    private int cutL, cutR, cutTop;                    // display cutout (camera notch) per edge; panes draw under it, controls keep off it
    private boolean barsShown = true, autoHide = true;
    private final Runnable saveAnnotsRun = new Runnable() {
        @Override public void run() { for (Pane p : new ArrayList<>(panes)) p.saveAnnots(); }
    };
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private int dp(float v) { return Math.round(v * density); }

    // ------------------------------------------------------------------ strings
    private String s(String k) {
        String[] v = STR.get(k);
        if (v == null) return MuReaderActivity.str(ur, k);
        return ur ? v[1] : v[0];
    }

    private static final java.util.HashMap<String, String[]> STR = new java.util.HashMap<>();
    static {
        STR.put("title", new String[]{"Multi window", "ملٹی ونڈو"});
        STR.put("add", new String[]{"Add book", "کتاب شامل کریں"});
        STR.put("choose", new String[]{"Choose books", "کتابیں منتخب کریں"});
        STR.put("search", new String[]{"Search…", "تلاش کریں…"});
        STR.put("open", new String[]{"Open", "کھولیں"});
        STR.put("cancel", new String[]{"Cancel", "منسوخ"});
        STR.put("no_books", new String[]{"No offline books yet. Download a book first.", "ابھی کوئی آف لائن کتاب نہیں۔ پہلے کوئی کتاب ڈاؤنلوڈ کریں۔"});
        STR.put("max", new String[]{"Up to 4 books at once", "ایک وقت میں زیادہ سے زیادہ 4 کتابیں"});
        STR.put("dup", new String[]{"Already open", "یہ کتاب پہلے سے کھلی ہے"});
        STR.put("maximize", new String[]{"Maximise", "بڑا کریں"});
        STR.put("restore", new String[]{"Back to split", "تقسیم پر واپس"});
        STR.put("earlier", new String[]{"Move earlier", "پہلے لائیں"});
        STR.put("later", new String[]{"Move later", "بعد میں لے جائیں"});
        STR.put("close", new String[]{"Close book", "کتاب بند کریں"});
        STR.put("side", new String[]{"Side by side", "برابر برابر"});
        STR.put("stack", new String[]{"Stacked", "اوپر نیچے"});
        STR.put("layout", new String[]{"Change layout", "ترتیب بدلیں"});
        STR.put("back", new String[]{"Back", "واپس"});
        STR.put("failed", new String[]{"Could not open this book", "یہ کتاب نہیں کھل سکی"});
        STR.put("missing", new String[]{"File not found: ", "فائل نہیں ملی: "});
        STR.put("pw", new String[]{"This PDF is password protected", "یہ PDF پاس ورڈ سے محفوظ ہے"});
        STR.put("pw_wrong", new String[]{"Wrong password, try again", "پاس ورڈ غلط ہے، دوبارہ کوشش کریں"});
        STR.put("ok", new String[]{"OK", "ٹھیک ہے"});
        STR.put("copy", new String[]{"Copy", "کاپی"});
        STR.put("copied", new String[]{"Copied", "کاپی ہوگیا"});
        STR.put("info", new String[]{"Book info", "کتاب کی معلومات"});
        STR.put("books", new String[]{"Open books", "کھلی ہوئی کتابیں"});
        STR.put("page", new String[]{"Page", "صفحہ"});
        STR.put("file", new String[]{"File", "فائل"});
        STR.put("folder", new String[]{"Folder", "فولڈر"});
        STR.put("size", new String[]{"Size", "سائز"});
        STR.put("done", new String[]{"Close", "بند کریں"});
        STR.put("selected", new String[]{"selected", "منتخب"});
        STR.put("tray", new String[]{"Tools tray", "ٹول بار"});
        STR.put("save", new String[]{"Save", "محفوظ کریں"});
        STR.put("book_marks", new String[]{"Bookmarks", "نشانیاں"});
    }

    // ------------------------------------------------------------------ life cycle
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        cat = MuMultiStore.catalog(this);
        ur = "ur".equals(cat.optString("lang", "ur"));
        String th = cat.optString("theme", "paper");
        dim = (float) cat.optDouble("dim", 0);
        keepAwake = cat.optBoolean("keepAwake", false);
        autoHide = cat.optBoolean("autoHide", true);
        JSONObject pui = MuMultiStore.pendingUi(this);
        if (pui != null) {
            th = pui.optString("theme", th);
            dim = (float) pui.optDouble("dim", dim);
            keepAwake = pui.optBoolean("keepAwake", keepAwake);
        }
        theme = "night".equals(th) ? 2 : "sepia".equals(th) ? 1 : 0;
        if (keepAwake) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        MainActivity.cutoutEdge(getWindow());
        uiPrefs = getSharedPreferences("mu_reader_ui", MODE_PRIVATE);
        loadInkPrefs();
        look();
        buildUi();
        if (uiPrefs.getBoolean("multiTray", false)) setTrayOpen(true, false);

        Intent in = getIntent();
        String start = in != null ? in.getStringExtra("start") : null;
        if (!"new".equals(start) && !"open".equals(start)) restoreSession();
        handleIntent(in);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        cat = MuMultiStore.catalog(this);
        handleIntent(intent);
    }

    private void handleIntent(Intent in) {
        String start = in != null ? in.getStringExtra("start") : null;
        if (start == null) start = "resume";
        if ("new".equals(start)) {
            closeAll();
            mode = -1; r1 = .5f; r2 = .5f;
            showPicker();
        } else if ("open".equals(start)) {
            closeAll();
            mode = -1; r1 = .5f; r2 = .5f;
            openByKeys(in.getStringArrayExtra("openKeys"));
        } else if ("add".equals(start) && in != null && in.getStringExtra("addPath") != null) {
            addPane(in.getStringExtra("addPath"), in.getStringExtra("addTitle"), in.getStringExtra("addKey"),
                    in.getIntExtra("addPage", 1), in.getFloatExtra("addFrac", 0f));
            if (panes.size() < 2) showPicker();
        } else if (panes.isEmpty()) {
            showPicker();
        }
    }

    /** Opens the listed books side by side (the reader's "Together" button): current book + the one picked on the shelf. */
    private void openByKeys(String[] keys) {
        final ArrayList<JSONObject> chosen = new ArrayList<>();
        JSONArray arr = cat.optJSONArray("items");
        if (keys != null && arr != null) {
            for (String k : keys) {
                if (k == null || k.isEmpty()) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && k.equals(o.optString("k", ""))) { chosen.add(o); break; }
                }
            }
        }
        if (chosen.isEmpty()) { showPicker(); return; }
        io.execute(() -> {
            final ArrayList<String> paths = new ArrayList<>();
            final ArrayList<JSONObject> items = new ArrayList<>();
            final ArrayList<String> missing = new ArrayList<>();
            for (JSONObject o : chosen) {
                String path = resolvePath(o);
                if (path == null) missing.add(o.optString("t", "PDF"));
                else { paths.add(path); items.add(o); }
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                for (int i = 0; i < items.size(); i++) {
                    JSONObject o = items.get(i);
                    addPane(paths.get(i), o.optString("t", "PDF"), o.optString("k", ""), o.optInt("pg", 1), (float) o.optDouble("fr", 0));
                }
                for (String m : missing) toast(s("missing") + m);
                if (panes.isEmpty()) showPicker();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Pane p : panes) {
            p.reloadAnnots();
            p.view.onHostResume();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (root != null) root.removeCallbacks(saveAnnotsRun);
        saveAll();
    }

    @Override
    protected void onDestroy() {
        try { if (picker != null && picker.isShowing()) picker.dismiss(); } catch (Throwable ignored) { }
        dismissScrub();
        if (snackView != null) snackView.removeCallbacks(snackHide);
        for (Pane p : panes) {
            try { if (p.notePop != null && p.notePop.isShowing()) p.notePop.dismiss(); } catch (Throwable ignored) { }
            p.notePop = null;
            p.view.destroy();
        }
        panes.clear();
        io.shutdown();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        MuPdfView.emptyMuPdfStore();
        MuBookPicker.trimMemory(level);
        for (Pane p : panes) p.view.trimMemory(level);
    }

    @Override
    public void onBackPressed() {
        if (dock != null && dock.dismissOverlays()) return;
        if (master.active()) { selectTool(MuInk.OFF); return; }
        if (maxIdx >= 0) { setMax(-1); return; }
        leaveToLibrary();
    }

    private void leaveToLibrary() {
        MuMultiStore.setGoLibrary(this, true);
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) { }
        finish();
    }

    // ------------------------------------------------------------------ session
    private void restoreSession() {
        JSONObject s = MuMultiStore.session(this);
        mode = s.optInt("mode", -1);
        r1 = clampRatio((float) s.optDouble("r1", .5));
        r2 = clampRatio((float) s.optDouble("r2", .5));
        JSONArray a = s.optJSONArray("panes");
        if (a == null) return;
        for (int i = 0; i < a.length() && panes.size() < MAX; i++) {
            JSONObject p = a.optJSONObject(i);
            if (p == null) continue;
            String path = p.optString("path", "");
            if (path.isEmpty() || !new File(path).isFile()) continue;
            createPane(path, p.optString("title", "PDF"), p.optString("key", ""), p.optInt("page", 1), (float) p.optDouble("frac", 0));
        }
        focus = Math.max(0, Math.min(panes.size() - 1, s.optInt("focus", 0)));
        refreshAll();
    }

    private void saveAll() {
        try {
            JSONObject s = new JSONObject();
            JSONArray a = new JSONArray();
            for (Pane p : panes) {
                p.sync();
                p.saveAnnots();
                JSONObject o = new JSONObject();
                o.put("path", p.path); o.put("title", p.title); o.put("key", p.key);
                o.put("page", p.page); o.put("frac", p.frac); o.put("total", p.total);
                a.put(o);
                if (p.opened) MuMultiStore.putProgress(this, p.key, p.page, p.frac, p.total);
            }
            s.put("panes", a); s.put("mode", mode); s.put("r1", r1); s.put("r2", r2); s.put("focus", focus);
            MuMultiStore.saveSession(this, s);
            KRMultiWidget.refresh(this);
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ look
    private void look() {
        if (theme == 2) { bg = 0xFF0D1117; barBg = 0xFF151B23; fg = 0xFFEEF3F8; sub = 0xFF94A1B0; accent = 0xFF7CC4FA; sheetBg = 0xFF151B23; chipBg = 0xFF1F2732; line = 0xFF2A3340; }
        else if (theme == 1) { bg = 0xFFE9DFC8; barBg = 0xFFEFE6D2; fg = 0xFF2B2418; sub = 0xFF7A6D55; accent = 0xFF0D4F45; sheetBg = 0xFFF4ECD8; chipBg = 0xFFE7DCC2; line = 0xFFD2C6A8; }
        else { bg = 0xFFEDE6D8; barBg = 0xFFFAF7F1; fg = 0xFF1C1915; sub = 0xFF575148; accent = 0xFF0D4F45; sheetBg = 0xFFFFFFFF; chipBg = 0xFFF3EDE2; line = 0xFFD6CEC0; }
    }

    private int statusBarColor() {
        if (theme == 2) return 0xFF0D1117;
        if (theme == 1) return 0xFFEFE6D2;
        return 0xFFFAF7F1;
    }

    private GradientDrawable headerCapsule() {
        GradientDrawable g = new GradientDrawable();
        g.setColor((sheetBg & 0x00FFFFFF) | (theme == 2 ? 0xF2000000 : 0xF6000000));
        g.setCornerRadius(dp(26));
        g.setStroke(Math.max(1, dp(1f)), theme == 2 ? 0x24FFFFFF : 0x1D0F2030);
        return g;
    }

    private RippleDrawable booksPillBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(chipBg);
        g.setCornerRadius(dp(17));
        g.setStroke(Math.max(1, dp(0.9f)), theme == 2 ? 0x22FFFFFF : 0x180F2030);
        return new RippleDrawable(ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x44000000), g, round(0xFFFFFFFF, 17));
    }

    private RippleDrawable ripple(int color, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x47000000), round(color, radiusDp), round(0xFFFFFFFF, radiusDp));
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView text(String t, float sp, boolean bold, int color) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        v.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        MuFonts.apply(v, t, bold);
        return v;
    }

    private TextView centered(TextView v) {
        v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        return v;
    }

    private void toast(String m) { try { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { } }

    // ------------------------------------------------------------------ UI
    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        root.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackground(headerCapsule());
        top.setElevation(dp(8));
        top.setClipToOutline(true);
        top.setPadding(dp(6), 0, dp(6), 0);
        topBar = top;
        backBtn = new IconV(this, IconV.BACK, fg);
        backBtn.setContentDescription(s("back"));
        backBtn.setOnClickListener(v -> leaveToLibrary());
        top.addView(backBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        titleTv = text(s("title"), 16f, true, fg);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setPadding(dp(6), 0, dp(6), 0);
        top.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));
        layoutBtn = new IconV(this, IconV.LAYOUT_STACK, fg);
        layoutBtn.setContentDescription(s("layout"));
        layoutBtn.setOnClickListener(v -> toggleLayout());
        top.addView(layoutBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        booksPill = new LinearLayout(this);
        booksPill.setOrientation(LinearLayout.HORIZONTAL);
        booksPill.setGravity(Gravity.CENTER);
        booksPill.setPadding(dp(10), 0, dp(11), 0);
        booksPill.setBackground(booksPillBg());
        booksPill.setClickable(true);
        booksPill.setContentDescription(s("books"));
        IconV bi = new IconV(this, IconV.BOOKS, fg);
        bi.setClickable(false);
        bi.plain();
        booksIcon = bi;
        booksPill.addView(bi, new LinearLayout.LayoutParams(dp(20), dp(20)));
        pillCount = text("0", 13f, true, fg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.setMarginStart(dp(5));
        booksPill.addView(pillCount, plp);
        booksPill.setOnClickListener(v -> showBooksMenu(false));
        installScrub();
        LinearLayout.LayoutParams blp0 = new LinearLayout.LayoutParams(-2, dp(34));
        blp0.setMarginStart(dp(2));
        blp0.setMarginEnd(dp(4));
        top.addView(booksPill, blp0);
        addBtn = new IconV(this, IconV.PLUS, accent);
        addBtn.setContentDescription(s("add"));
        addBtn.setOnClickListener(v -> showPicker());
        top.addView(addBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        trayBtn = new IconV(this, IconV.TRAY, fg);
        trayBtn.setContentDescription(s("tray"));
        trayBtn.setOnClickListener(v -> setTrayOpen(!trayOpen, true));
        top.addView(trayBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        area = new PaneArea(this);
        col.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));

        statusScrim = new View(this);
        statusScrim.setClickable(false);
        statusScrim.setFocusable(false);
        statusScrim.setBackgroundColor(statusBarColor());
        statusScrim.setVisibility(View.GONE);
        root.addView(statusScrim, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));

        root.addView(top, new FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP));

        scrim = new View(this);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> { if (dock != null) dock.dismissOverlays(); });
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        dock = new MuDock(this, master, new MuDock.Cb() {
            @Override public void onTool(int tool) { applyInkTool(); saveInkPrefs(); }
            @Override public void onAction(int id) { onTrayAction(id); }
            @Override public void onChanged() { syncInkSettings(); saveInkPrefs(); }
            @Override public void onUndo() { Pane p = editTarget(); if (p != null) p.view.store().undo(); }
            @Override public void onRedo() { Pane p = editTarget(); if (p != null) p.view.store().redo(); }
            @Override public void onDone() { }
            @Override public void onOverlay(boolean shown) { overlayChanged(shown); }
        }, key -> s(key));
        dock.enableMark(s("book_marks"));
        dock.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        dock.setElevation(dp(12));
        dock.setVisibility(View.GONE);
        root.addView(dock, new FrameLayout.LayoutParams(-1, dp(58), Gravity.BOTTOM));
        dock.overlayView().setElevation(dp(16));
        root.addView(dock.overlayView(), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        dock.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, orr, ob) -> {
            if (bt - t != ob - ot || r - l != orr - ol) { layoutOverlay(); updatePaneInsets(); }
        });
        dock.restyle(sheetBg, fg, sub, chipBg, accent);
        dock.setThemeIdx(theme);
        applyTraySide();

        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sb = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets sbPerm = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars());
            Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
            int rawStatus = Math.max(sb.top, sbPerm.top);
            if (rawStatus > 0) statusBarH = rawStatus;
            botInset = sb.bottom; insL = sb.left; insR = sb.right;
            Insets cu = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            cutL = cu.left; cutR = cu.right; cutTop = cu.top;
            insT = Math.max(statusBarH, cutTop);
            // Android 9-10 report the notch inside the navigation-bar inset: only a bigger inset is a real bar
            areaL = Build.VERSION.SDK_INT >= 30 || nav.left > cu.left ? nav.left : 0;
            areaR = Build.VERSION.SDK_INT >= 30 || nav.right > cu.right ? nav.right : 0;
            updateStatusScrim();
            applyTopBarInsets();
            applyDockPadding();
            layoutArea();
            layoutOverlay();
            updatePaneInsets();
            return insets;
        });
        applyWindowColors();
        syncSystemBars();
        refreshAll();
    }

    private boolean isLandscape() { return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE; }

    private void updateStatusScrim() {
        if (statusScrim == null) return;
        statusScrim.setBackgroundColor(statusBarColor());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) statusScrim.getLayoutParams();
        if (lp.height != statusBarH) { lp.height = statusBarH; statusScrim.setLayoutParams(lp); }
        statusScrim.setVisibility(barsShown && statusBarH > 0 ? View.VISIBLE : View.GONE);
    }

    private void applyTopBarInsets() {
        topBar.setPadding(dp(6), 0, dp(6), 0);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        int tm = insT + dp(8), lm = insL + dp(10), rm = insR + dp(10), h = dp(52);
        if (lp.height != h || lp.topMargin != tm || lp.leftMargin != lm || lp.rightMargin != rm) {
            lp.height = h;
            lp.topMargin = tm;
            lp.leftMargin = lm;
            lp.rightMargin = rm;
            topBar.setLayoutParams(lp);
        }
    }

    /** Solid non-transparent status bar & navigation bar follow the reader header (show/hide smoothly). */
    private void syncSystemBars() {
        try { getWindow().setStatusBarColor(statusBarColor()); } catch (Throwable ignored) { }
        updateStatusScrim();
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (c == null) return;
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.setAppearanceLightStatusBars(theme != 2);
        c.setAppearanceLightNavigationBars(theme != 2);
        if (barsShown) {
            c.show(WindowInsetsCompat.Type.statusBars());
            c.show(WindowInsetsCompat.Type.navigationBars());
        } else {
            c.hide(WindowInsetsCompat.Type.statusBars());
            c.hide(WindowInsetsCompat.Type.navigationBars());
        }
    }

    private void setBars(boolean show) {
        if (barsShown == show || topBar == null) return;
        barsShown = show;
        topBar.animate().cancel();
        if (show) {
            topBar.setVisibility(View.VISIBLE);
            topBar.animate().alpha(1f).translationY(0f).setDuration(190).start();
        } else {
            topBar.animate().alpha(0f).translationY(-dp(76)).setDuration(165)
                    .withEndAction(() -> { if (!barsShown) topBar.setVisibility(View.INVISIBLE); }).start();
        }
        syncSystemBars();
        applyDockPadding();
        layoutOverlay();
        updatePaneInsets();
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        MainActivity.cutoutEdge(getWindow());
        syncSystemBars();
        if (root != null) root.requestApplyInsets();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) { MainActivity.cutoutEdge(getWindow()); syncSystemBars(); }
    }

    private boolean effectiveSide() {
        if (mode == 0) return false;
        if (mode == 1) return true;
        return area.getWidth() > area.getHeight() && area.getWidth() > 0;
    }

    private void toggleLayout() {
        boolean side = effectiveSide();
        mode = side ? 0 : 1;
        toast(s(side ? "stack" : "side"));
        refreshAll();
        area.requestLayout();
    }

    private void quietHandles() {
        for (Pane p : panes) p.handle.suppress(900);
    }

    private void refreshAll() {
        quietHandles();
        int n = panes.size();
        titleTv.setText(s("title"));
        booksPill.setVisibility(n >= 1 ? View.VISIBLE : View.GONE);
        pillCount.setText(String.valueOf(n));
        layoutBtn.setVisibility(n >= 2 ? View.VISIBLE : View.GONE);
        layoutBtn.setType(effectiveSide() ? IconV.LAYOUT_SIDE : IconV.LAYOUT_STACK);
        addBtn.setAlpha(n >= MAX ? .35f : 1f);
        area.setOrder(panes);
        int memState = n * 10 + (maxIdx + 2);
        boolean memChanged = memState != lastMemState;
        lastMemState = memState;
        for (int i = 0; i < n; i++) {
            Pane p = panes.get(i);
            boolean visible = maxIdx < 0 || maxIdx == i;
            p.box.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (memChanged) {
                p.view.setPaneHidden(!visible);
                p.view.limitMemory(maxIdx >= 0 ? (visible ? 1 : Math.max(2, n)) : Math.max(2, n));
            }
            p.styleBorder(i == focus);
        }
        area.requestLayout();
        if (dock != null) updateUndo();
    }

    private void setFocus(int i) {
        if (i < 0 || i >= panes.size() || focus == i) return;
        focus = i;
        for (int k = 0; k < panes.size(); k++) panes.get(k).styleBorder(k == focus);
        refreshAll();
    }

    private void setMax(int i) {
        maxIdx = i;
        if (i >= 0) focus = i;
        refreshAll();
    }

    // ------------------------------------------------------------------ panes
    private void addPane(String path, String title, String key, int page, float frac) {
        if (path == null) return;
        for (int i = 0; i < panes.size(); i++) {
            if (path.equals(panes.get(i).path)) { toast(s("dup")); setFocus(i); return; }
        }
        if (panes.size() >= MAX) { toast(s("max")); return; }
        createPane(path, title == null || title.isEmpty() ? "PDF" : title, key == null ? "" : key, page, frac);
        focus = panes.size() - 1;
        if (maxIdx >= 0) maxIdx = -1;
        refreshAll();
        saveAll();
    }

    private void createPane(String path, String title, String key, int page, float frac) {
        Pane p = new Pane(path, title, key, page, frac);
        panes.add(p);
        area.addView(p.box);
        p.start(null);
    }

    private void closePane(Pane p) {
        int i = panes.indexOf(p);
        if (i < 0) return;
        hideNote(p);
        p.sync();
        p.saveAnnots();
        if (lastEdited == p) lastEdited = null;
        if (p.opened) MuMultiStore.putProgress(this, p.key, p.page, p.frac, p.total);
        panes.remove(i);
        area.removeView(p.box);
        p.view.destroy();
        if (maxIdx >= 0) maxIdx = -1;
        focus = Math.max(0, Math.min(focus, panes.size() - 1));
        refreshAll();
        saveAll();
        updateMarkState();
        if (panes.isEmpty()) showPicker();
    }

    private void closeAll() {
        for (Pane p : panes) {
            hideNote(p);
            p.sync();
            p.saveAnnots();
            if (p.opened) MuMultiStore.putProgress(this, p.key, p.page, p.frac, p.total);
            area.removeView(p.box);
            p.view.destroy();
        }
        panes.clear();
        maxIdx = -1; focus = 0; lastEdited = null;
        refreshAll();
    }

    private void movePane(Pane p, int delta) {
        int i = panes.indexOf(p), j = i + delta;
        if (i < 0 || j < 0 || j >= panes.size()) return;
        Collections.swap(panes, i, j);
        if (focus == i) focus = j; else if (focus == j) focus = i;
        refreshAll();
        saveAll();
    }

    private final class Pane implements MuPdfView.Host {
        String path, title, key;
        int page, total;
        float frac;
        boolean opened;
        LinearLayout box;
        TextView msg, copyChip;
        int iT, iH, iB, iL, iR;         // notch/status bar (iT), header/bottom-tray handle clearance (iH, iB), side cutouts (iL, iR)
        MuPdfView view;
        FrameLayout holder;
        MuScrollHandle handle;
        FrameLayout.LayoutParams handleLp;
        View noteCard;
        android.widget.PopupWindow notePop;
        MuAnnot noteHl;
        final TreeSet<Integer> marks = new TreeSet<>();
        boolean dirty, loading;

        Pane(String path, String title, String key, int page, float frac) {
            this.path = path; this.title = title; this.key = key == null || key.isEmpty() ? "file:" + path : key;
            this.page = Math.max(1, page); this.frac = frac;
            box = new LinearLayout(MuMultiActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            int bw = dp(2);
            box.setPadding(bw, bw, bw, bw);

            holder = new FrameLayout(MuMultiActivity.this);
            view = new MuPdfView(MuMultiActivity.this);
            view.limitMemory(Math.max(2, panes.size() + 1));
            view.setHost(this);
            view.setLook(theme, dim);
            view.setOnAnnotChanged(() -> onPaneAnnot(this));
            view.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) setFocus(panes.indexOf(this));
                return false;
            });
            holder.addView(view, new FrameLayout.LayoutParams(-1, -1));
            handle = new MuScrollHandle(MuMultiActivity.this, new MuScrollHandle.Cb() {
                @Override public void onScrub(float f) { view.scrollToFraction(f); }
                @Override public void onScrubState(boolean on) { view.setScrubbing(on); if (on) setFocus(panes.indexOf(Pane.this)); }
                @Override public void onTapJump() { showJump(Pane.this); }
                @Override public float[] ticks() {
                    java.util.List<MuAnnot> hs = view.highlights();
                    float[] t = new float[hs.size()];
                    for (int i = 0; i < t.length; i++) t[i] = view.pageFraction(hs.get(i).page0);
                    return t;
                }
            });
            handle.setLook(theme, accent);
            handle.setInsets(dp(4), dp(6));
            handleLp = new FrameLayout.LayoutParams(dp(146), -1, traySide == 2 ? Gravity.LEFT : Gravity.RIGHT);
            holder.addView(handle, handleLp);
            handle.setOnLeft(traySide == 2);
            view.setScrollListener(f -> handle.onScroll(f));
            holder.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> handle.setCompact(b - t < dp(300) || r - l < dp(200)));
            msg = text("", 13f, false, sub);
            msg.setGravity(Gravity.CENTER);
            msg.setPadding(dp(16), dp(16), dp(16), dp(16));
            msg.setVisibility(View.GONE);
            holder.addView(msg, new FrameLayout.LayoutParams(-1, -1));
            copyChip = text(s("copy"), 13f, true, 0xFFFFFFFF);
            copyChip.setPadding(dp(14), dp(8), dp(14), dp(8));
            copyChip.setBackground(round(0xE6222B26, 14));
            copyChip.setVisibility(View.GONE);
            copyChip.setOnClickListener(v -> {
                try {
                    String t = view.selectionText();
                    if (t != null && !t.isEmpty()) {
                        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("text", t));
                        toast(s("copied"));
                    }
                } catch (Throwable ignored) { }
                view.clearSelection();
                copyChip.setVisibility(View.GONE);
            });
            holder.addView(copyChip, new FrameLayout.LayoutParams(-2, -2));
            box.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1f));
            styleBorder(false);
            loadAnnots();
        }

        void loadAnnots() {
            JSONObject a = MuMultiStore.getAnnots(MuMultiActivity.this, key);
            if (a == null) return;
            JSONArray m = a.optJSONArray("m");
            if (m != null) for (int i = 0; i < m.length(); i++) { int x = m.optInt(i, 0); if (x > 0) marks.add(x); }
            String h = a.optString("h", "[]");
            loading = true;
            try { view.setHighlights(MuPdfView.parseHighlights(h)); } catch (Throwable ignored) { }
            loading = false;
        }

        void reloadAnnots() {
            if (dirty || !opened) return;
            JSONObject a = MuMultiStore.getAnnots(MuMultiActivity.this, key);
            String h = a == null ? "[]" : a.optString("h", "[]");
            TreeSet<Integer> m = new TreeSet<>();
            JSONArray ma = a == null ? null : a.optJSONArray("m");
            if (ma != null) for (int i = 0; i < ma.length(); i++) { int x = ma.optInt(i, 0); if (x > 0) m.add(x); }
            boolean same = m.equals(marks);
            if (same) {
                try { same = MuAnnot.parse(h).size() == view.highlights().size(); } catch (Throwable e) { same = true; }
            }
            if (same) return;
            marks.clear(); marks.addAll(m);
            loading = true;
            try { view.setHighlights(MuPdfView.parseHighlights(h)); } catch (Throwable ignored) { }
            loading = false;
            updateUndo();
        }

        void saveAnnots() {
            if (!dirty) return;
            dirty = false;
            JSONArray m = new JSONArray();
            for (int x : marks) m.put(x);
            MuMultiStore.putAnnots(MuMultiActivity.this, key, m, MuPdfView.highlightsToJson(view.highlights()), false);
        }

        void restyle() {
            msg.setTextColor(sub);
            view.setLook(theme, dim);
            handle.setLook(theme, accent);
            styleBorder(panes.indexOf(this) == focus);
        }

        void start(String password) {
            final int p0 = Math.max(0, page - 1);
            view.post(() -> view.open(path, password, p0, frac));
        }

        void styleBorder(boolean focused) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(bg);
            g.setCornerRadius(dp(6));
            g.setStroke(dp(focused ? 2 : 1), focused ? accent : line);
            box.setBackground(g);
        }

        void sync() {
            if (opened && view != null) {
                try { page = view.currentPage0() + 1; frac = view.currentFrac(); total = view.pageCount() > 0 ? view.pageCount() : total; } catch (Throwable ignored) { }
            }
        }

        void applyInsets(int t, int hTop, int hBot, int l, int r) {
            if (t == iT && hTop == iH && hBot == iB && l == iL && r == iR) return;
            iT = t; iH = hTop; iB = hBot; iL = l; iR = r;
            view.setTopPad(t);
            boolean onLeft = traySide == 2;
            handle.setInsets(dp(4) + hTop, dp(6) + hBot);
            handleLp.leftMargin = onLeft ? l : 0;
            handleLp.rightMargin = onLeft ? 0 : r;
            handle.setLayoutParams(handleLp);
            msg.setPadding(dp(16) + l, dp(16) + t, dp(16) + r, dp(16));
        }

        void showMenu(View anchor, Runnable after) {
            PopupMenu m = new PopupMenu(MuMultiActivity.this, anchor);
            int i = panes.indexOf(this);
            if (panes.size() > 1) m.getMenu().add(0, 1, 0, s(maxIdx == i ? "restore" : "maximize"));
            if (i > 0) m.getMenu().add(0, 2, 1, s("earlier"));
            if (i < panes.size() - 1) m.getMenu().add(0, 3, 2, s("later"));
            m.getMenu().add(0, 5, 3, s("info"));
            m.getMenu().add(0, 4, 4, s("close"));
            m.setOnMenuItemClickListener(it -> {
                switch (it.getItemId()) {
                    case 1: setMax(maxIdx == panes.indexOf(this) ? -1 : panes.indexOf(this)); break;
                    case 2: movePane(this, -1); break;
                    case 3: movePane(this, 1); break;
                    case 5: showInfo(this); break;
                    default: closePane(this); break;
                }
                if (after != null) after.run();
                return true;
            });
            m.show();
        }

        void showMsg(String t) {
            msg.setText(t);
            msg.setVisibility(View.VISIBLE);
        }

        @Override public void onOpened(int pageCount, boolean hasOutline) {
            opened = true; total = pageCount; msg.setVisibility(View.GONE);
            handle.setPage(page, total);
            copyInk(view.ink());
            if (master.tool != MuInk.OFF) view.setInkTool(master.tool);
            updateMarkState();
            updateUndo();
        }
        @Override public void onOpenFailed(String message) { opened = false; showMsg(s("failed")); }
        @Override public void onNeedPassword(boolean wrongBefore) { askPassword(this, wrongBefore); }
        @Override public void onPageChanged(int page0, int t) {
            page = page0 + 1; total = t; opened = true;
            handle.setPage(page, total);
            updateMarkState();
        }
        @Override public void onTap() {
            if (noteCard != null) { hideNote(this); return; }
            setFocus(panes.indexOf(this));
            setBars(!barsShown);
        }
        @Override public void onUserScroll() {
            handle.show();
            if (noteCard != null) hideNote(this);
            if (autoHide && barsShown) setBars(false);
        }
        @Override public void onExternalLink(String uri) {
            try {
                if (uri != null && (uri.startsWith("http://") || uri.startsWith("https://"))) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
            } catch (Throwable ignored) { }
        }
        @Override public void onOutline(java.util.List<MuPdfView.OutlineItem> items) { }
        @Override public void onSelectionStart() { copyChip.setVisibility(View.GONE); hideNote(this); }
        @Override public void onSelectionMenu(RectF anchor) {
            if (anchor == null) { copyChip.setVisibility(View.GONE); return; }
            int w = dp(84), h = dp(38);
            int x = Math.round(anchor.centerX() - w / 2f);
            int y = Math.round(anchor.top - h - dp(10));
            if (y < dp(4) + iT) y = Math.round(anchor.bottom + dp(14));
            int minX = dp(4) + iL, maxX = Math.max(minX, holder.getWidth() - w - dp(4) - iR);
            x = Math.max(minX, Math.min(maxX, x));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
            lp.leftMargin = x; lp.topMargin = Math.max(dp(4) + iT, y);
            copyChip.setLayoutParams(lp);
            copyChip.setVisibility(View.VISIBLE);
        }
        @Override public void onSelectionEnd() { copyChip.setVisibility(View.GONE); }
        @Override public void onHighlightTap(MuAnnot h, RectF anchor) { setFocus(panes.indexOf(this)); showMarkSheet(this, h); }
        @Override public void onStickerTap(MuAnnot st, RectF anchor) {
            setFocus(panes.indexOf(this));
            if (anchor == null || st.note == null || st.note.trim().isEmpty()) { showStickerEditor(this, st, true, null); return; }
            showStickerNote(this, st, anchor);
        }
        @Override public void onStickerDragStart() { hideNote(this); }
        @Override public void onNotice(int code) { }
    }

    private void askPassword(final Pane p, boolean wrong) {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setSingleLine(true);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(p.title)
                .setMessage(s(wrong ? "pw_wrong" : "pw"))
                .setView(et)
                .setCancelable(false)
                .setPositiveButton(s("ok"), (x, w) -> p.start(et.getText().toString()))
                .setNegativeButton(s("cancel"), (x, w) -> closePane(p))
                .create();
        d.show();
    }

    // ------------------------------------------------------------------ tray: one set of tools for every open book
    private void loadInkPrefs() {
        MuInk k = master;
        k.color = Math.max(0, Math.min(MuAnnot.FILL.length - 1, uiPrefs.getInt("inkColor", 0)));
        k.rgb = uiPrefs.getInt("inkRgb", 0);
        k.markerShape = Math.max(0, Math.min(2, uiPrefs.getInt("inkShape", 0)));
        k.penShape = Math.max(0, Math.min(2, uiPrefs.getInt("inkShapePen", 0)));
        k.snap = uiPrefs.getBoolean("inkSnap2", false);
        traySide = Math.max(0, Math.min(2, uiPrefs.getInt("traySide", 0)));
        k.eraseMode = uiPrefs.getInt("inkEraseMode", 0) == 1 ? MuInk.FREEHAND : MuInk.WHOLE;
        k.eraserW = Math.max(MuInk.MIN_W, Math.min(MuInk.ERASER_MAX_W, uiPrefs.getFloat("inkEW", 0.05f)));
        k.flat = uiPrefs.getBoolean("inkFlat", true);
        k.markerW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, uiPrefs.getFloat("inkMW", 0.024f)));
        k.penW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, uiPrefs.getFloat("inkPW", 0.006f)));
        k.markerAlpha = Math.max(15, Math.min(100, uiPrefs.getInt("inkMA", 70)));
        k.penAlpha = Math.max(15, Math.min(100, uiPrefs.getInt("inkPA", 100)));
    }

    private void saveInkPrefs() {
        MuInk k = master;
        uiPrefs.edit().putInt("inkColor", k.color).putInt("inkRgb", k.rgb).putInt("inkShape", k.markerShape).putInt("inkShapePen", k.penShape)
                .putBoolean("inkSnap2", k.snap).putInt("traySide", traySide).putBoolean("inkFlat", k.flat)
                .putInt("inkEraseMode", k.eraseMode).putFloat("inkEW", k.eraserW).putFloat("inkMW", k.markerW).putFloat("inkPW", k.penW)
                .putInt("inkMA", k.markerAlpha).putInt("inkPA", k.penAlpha).apply();
    }

    private void copyInk(MuInk to) {
        MuInk k = master;
        to.color = k.color; to.rgb = k.rgb; to.markerShape = k.markerShape; to.penShape = k.penShape; to.snap = k.snap;
        to.eraseMode = k.eraseMode; to.eraserW = k.eraserW; to.flat = k.flat;
        to.markerW = k.markerW; to.penW = k.penW; to.markerAlpha = k.markerAlpha; to.penAlpha = k.penAlpha;
    }

    private void syncInkSettings() {
        for (Pane p : panes) { copyInk(p.view.ink()); p.view.invalidate(); }
    }

    private void applyInkTool() {
        for (Pane p : panes) {
            copyInk(p.view.ink());
            if (p.view.ink().tool != master.tool) p.view.setInkTool(master.tool);
        }
    }

    private void selectTool(int tool) {
        master.tool = tool;
        applyInkTool();
        if (dock != null) dock.refresh();
        saveInkPrefs();
    }

    private Pane focusPane() { return focus >= 0 && focus < panes.size() ? panes.get(focus) : null; }

    private Pane editTarget() {
        if (lastEdited != null && panes.contains(lastEdited)) return lastEdited;
        return focusPane();
    }

    private void onPaneAnnot(Pane p) {
        if (!p.loading) {
            lastEdited = p;
            p.dirty = true;
            if (root != null) { root.removeCallbacks(saveAnnotsRun); root.postDelayed(saveAnnotsRun, 1200); }
        }
        updateUndo();
    }

    private void updateUndo() {
        if (dock == null) return;
        Pane t = editTarget();
        dock.setUndoState(t != null && t.view.store().canUndo(), t != null && t.view.store().canRedo());
    }

    private void updateMarkState() {
        if (dock == null) return;
        boolean any = false, all = true;
        for (Pane p : panes) {
            if (!p.opened) continue;
            any = true;
            if (!p.marks.contains(p.page)) all = false;
        }
        dock.setMarkOn(any && all);
    }

    private void toggleMarkAll() {
        boolean any = false, all = true;
        for (Pane p : panes) {
            if (!p.opened) continue;
            any = true;
            if (!p.marks.contains(p.page)) all = false;
        }
        if (!any) return;
        for (Pane p : panes) {
            if (!p.opened) continue;
            if (all) p.marks.remove(p.page); else p.marks.add(p.page);
            p.dirty = true;
        }
        updateMarkState();
        if (root != null) { root.removeCallbacks(saveAnnotsRun); root.postDelayed(saveAnnotsRun, 1200); }
        toast(s(all ? "removed" : "added"));
    }

    private void onTrayAction(int id) {
        switch (id) {
            case MuDock.THEME: cycleTheme(); break;
            case MuDock.LOOK: toggleLook(); break;
            case MuDock.GOTO: showJump(focusPane()); break;
            case MuDock.NOTE: addSticker(); break;
            case MuDock.MARK: toggleMarkAll(); break;
            default: break;
        }
    }

    // ------------------------------------------------------------------ tray: placement
    private float trayShiftX() { return traySide == 1 ? -dp(30) : traySide == 2 ? dp(30) : 0f; }
    private float trayShiftY() { return traySide == 0 ? dp(30) : 0f; }
    private int headerH() { return barsShown ? insT + dp(60) : cutTop; }

    private void applyDockPadding() {
        if (dock == null || !(dock.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dock.getLayoutParams();
        if (traySide == 0) {
            dock.setPadding(dp(2), 0, dp(2), 0);
            int lm = insL + dp(10), rm = insR + dp(10), bm = botInset + dp(10);
            if (lp.leftMargin != lm || lp.rightMargin != rm || lp.bottomMargin != bm || lp.topMargin != 0 || lp.height != dp(58)) {
                lp.leftMargin = lm; lp.rightMargin = rm; lp.bottomMargin = bm; lp.topMargin = 0; lp.height = dp(58);
                dock.setLayoutParams(lp);
            }
        } else {
            dock.setPadding(0, dp(2), 0, dp(2));
            int lm = traySide == 1 ? insL + dp(8) : 0;
            int rm = traySide == 2 ? insR + dp(8) : 0;
            int tm = headerH() + dp(10);
            int bm = botInset + dp(12);
            if (lp.leftMargin != lm || lp.rightMargin != rm || lp.topMargin != tm || lp.bottomMargin != bm || lp.width != dp(64)) {
                lp.leftMargin = lm; lp.rightMargin = rm; lp.topMargin = tm; lp.bottomMargin = bm; lp.width = dp(64);
                dock.setLayoutParams(lp);
            }
        }
    }

    private void applyTraySide() {
        dock.setSide(traySide);
        FrameLayout.LayoutParams lp = traySide == 0 ? new FrameLayout.LayoutParams(-1, dp(58), Gravity.BOTTOM)
                : new FrameLayout.LayoutParams(dp(64), -1, traySide == 1 ? Gravity.LEFT : Gravity.RIGHT);
        dock.setLayoutParams(lp);
        dock.setElevation(dp(12));
        applyDockPadding();
        dock.animate().cancel();
        dock.setTranslationX(0f);
        dock.setTranslationY(0f);
        if (trayOpen) {
            dock.setAlpha(1f);
            dock.bringToFront();
            dock.overlayView().bringToFront();
        }
        applyHandleSides();
        layoutArea();
        layoutOverlay();
        applyWindowColors();
    }

    private void applyHandleSides() {
        boolean onLeft = traySide == 2;
        for (Pane p : panes) {
            FrameLayout.LayoutParams hl = (FrameLayout.LayoutParams) p.handle.getLayoutParams();
            int g = onLeft ? Gravity.LEFT : Gravity.RIGHT;
            if (hl.gravity != g) { hl.gravity = g; p.handle.setLayoutParams(hl); }
            p.handle.setOnLeft(onLeft);
            p.iT = -1;
        }
        updatePaneInsets();
    }

    /** Each pane learns status bar / notch clearance; scrub handle reaches status bar when reading and clears floating header/bottom tray without shifting pages. */
    private void updatePaneInsets() {
        if (area == null || root == null) return;
        int rw = root.getWidth(), rh = root.getHeight();
        if (rw <= 0) return;
        int ax = area.getLeft(), ay = area.getTop();
        int topEdge = barsShown ? insT : cutTop;
        int handleEdge = barsShown ? (insT + dp(62)) : cutTop;
        int dockH = dock != null && dock.getHeight() > 0 ? dock.getHeight() : dp(58);
        int bottomEdge = (trayOpen && traySide == 0 && rh > 0)
                ? (rh - botInset - dp(10) - dockH - dp(6))
                : rh;
        for (Pane p : panes) {
            if (p.box.getVisibility() != View.VISIBLE || p.box.getWidth() <= 0) continue;
            int paneTop = ay + p.box.getTop();
            int paneBottom = ay + p.box.getBottom();
            int t = Math.max(0, topEdge - paneTop);
            int hTop = Math.max(0, handleEdge - paneTop);
            int hBot = (trayOpen && traySide == 0 && rh > 0) ? Math.max(0, paneBottom - bottomEdge) : 0;
            int l = Math.max(0, cutL - (ax + p.box.getLeft()));
            int r = Math.max(0, cutR - (rw - (ax + p.box.getRight())));
            p.applyInsets(t, hTop, hBot, l, r);
        }
    }

    /** Books always stay full-bleed inside system-bar insets; the tools tray floats cleanly over panes like the normal reader. */
    private void layoutArea() {
        if (area == null) return;
        int l = areaL, r = areaR, b = botInset, t = 0;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) area.getLayoutParams();
        if (lp.leftMargin != l || lp.rightMargin != r || lp.bottomMargin != b || lp.topMargin != t) {
            quietHandles();
            lp.leftMargin = l; lp.rightMargin = r; lp.bottomMargin = b; lp.topMargin = t;
            area.setLayoutParams(lp);
        }
    }

    private void setTrayOpen(boolean open, boolean animate) {
        if (dock == null || (open == trayOpen && (dock.getVisibility() == View.VISIBLE) == open)) return;
        quietHandles();
        trayOpen = open;
        uiPrefs.edit().putBoolean("multiTray", open).apply();
        dock.animate().cancel();
        if (open) {
            dock.setThemeIdx(theme);
            dock.restyle(sheetBg, fg, sub, chipBg, accent);
            dock.setElevation(dp(12));
            updateUndo();
            updateMarkState();
            dock.setAlpha(0f);
            dock.setTranslationX(trayShiftX());
            dock.setTranslationY(trayShiftY());
            dock.setVisibility(View.VISIBLE);
            dock.bringToFront();
            dock.overlayView().bringToFront();
            dock.animate().alpha(1f).translationX(0f).translationY(0f)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .setDuration(animate ? 190 : 0).start();
        } else {
            if (master.active()) selectTool(MuInk.OFF);
            dock.dismissOverlays();
            dock.animate().alpha(0f).translationX(trayShiftX()).translationY(trayShiftY())
                    .setInterpolator(new DecelerateInterpolator(1.4f))
                    .setDuration(animate ? 150 : 0)
                    .withEndAction(() -> { if (!trayOpen) dock.setVisibility(View.GONE); }).start();
        }
        trayBtn.setColor(open ? accent : fg);
        trayBtn.setActive(open);
        updatePaneInsets();
        layoutOverlay();
        applyWindowColors();
    }

    private void layoutOverlay() {
        if (dock == null || root == null) return;
        View card = dock.overlayView();
        FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) card.getLayoutParams();
        int gap = dp(8);
        int rootW = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int top = headerH() + gap;
        if (traySide == 0) {
            cl.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            cl.width = Math.min(dp(400), Math.max(dp(240), rootW - insL - insR - 2 * gap));
            cl.leftMargin = 0; cl.rightMargin = 0;
            cl.topMargin = top;
            cl.bottomMargin = botInset + dp(10) + (dock.getHeight() > 0 ? dock.getHeight() : dp(58)) + gap;
        } else {
            int strip = (traySide == 1 ? insL : insR) + dp(8) + (dock.getWidth() > 0 ? dock.getWidth() : dock.stripWidth());
            int outer = traySide == 1 ? insR : insL;
            cl.width = Math.max(dp(230), Math.min(dp(300), rootW - strip - outer - 2 * gap));
            cl.gravity = (traySide == 1 ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL;
            cl.leftMargin = traySide == 1 ? strip + gap : 0;
            cl.rightMargin = traySide == 2 ? strip + gap : 0;
            cl.topMargin = top;
            cl.bottomMargin = botInset + gap;
        }
        card.setLayoutParams(cl);
    }

    private void overlayChanged(boolean shown) {
        if (scrim != null) scrim.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (dock == null) return;
        View card = dock.overlayView();
        layoutOverlay();
        card.animate().cancel();
        if (shown) { card.bringToFront(); card.setElevation(dp(16)); card.requestLayout(); card.setAlpha(0f); card.animate().alpha(1f).setDuration(140).start(); }
        else card.setAlpha(1f);
    }

    // ------------------------------------------------------------------ one look for every book
    private void applyWindowColors() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(bg));
        try { w.setStatusBarColor(statusBarColor()); w.setNavigationBarColor(bg); } catch (Throwable ignored) { }
        updateStatusScrim();
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
        if (c != null) { c.setAppearanceLightStatusBars(theme != 2); c.setAppearanceLightNavigationBars(theme != 2); }
    }

    private void saveUi() {
        MuMultiStore.putUi(this, theme == 2 ? "night" : theme == 1 ? "sepia" : "paper", dim, keepAwake);
    }

    private void applyTheme(int t) {
        theme = t;
        look();
        restyleAll();
        saveUi();
    }

    private void cycleTheme() {
        applyTheme((theme + 1) % 3);
        toast(s(theme == 2 ? "night" : theme == 1 ? "sepia" : "paper"));
    }

    private void setDim(float d) {
        dim = d;
        for (Pane p : panes) p.view.setLook(theme, dim);
    }

    private void restyleAll() {
        if (root == null) return;
        root.setBackgroundColor(bg);
        topBar.setBackground(headerCapsule());
        titleTv.setTextColor(fg);
        backBtn.setColor(fg);
        layoutBtn.setColor(fg);
        booksIcon.setColor(fg);
        addBtn.setColor(accent);
        trayBtn.setColor(trayOpen ? accent : fg);
        trayBtn.setActive(trayOpen);
        pillCount.setTextColor(fg);
        booksPill.setBackground(booksPillBg());
        area.restyle();
        for (Pane p : panes) p.restyle();
        applyWindowColors();
        if (dock != null) { dock.setThemeIdx(theme); dock.restyle(sheetBg, fg, sub, chipBg, accent); }
    }

    private TextView chip(String t, boolean on) {
        TextView v = centered(text(t, 12.5f, true, on ? (theme == 2 ? 0xFF0E1218 : 0xFFFFFFFF) : fg));
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setPadding(dp(6), dp(9), dp(6), dp(9));
        v.setBackground(round(on ? accent : chipBg, 12));
        return v;
    }

    private void toggleLook() {
        if (dock.isPanelShown()) { dock.hidePanel(); return; }
        showLook();
    }

    private void showLook() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(s("look"), 15f, true, fg));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(10);
        col.addView(row, rp);
        final String[] names = {s("paper"), s("sepia"), s("night")};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView c = chip(names[i], theme == i);
            c.setOnClickListener(v -> { if (theme != idx) applyTheme(idx); showLook(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(i == 0 ? 0 : dp(6), 0, 0, 0);
            row.addView(c, lp);
        }

        TextView bl = text(s("brightness"), 12.5f, false, sub);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.topMargin = dp(14);
        col.addView(bl, bp);
        SeekBar br = new SeekBar(this);
        br.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        br.setMax(70);
        br.setProgress(70 - Math.round(dim * 100));
        try { br.getProgressDrawable().setTint(accent); br.getThumb().setTint(accent); } catch (Throwable ignored) { }
        br.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { if (fromUser) setDim((70 - p) / 100f); }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { saveUi(); }
        });
        col.addView(br, new LinearLayout.LayoutParams(-1, dp(34)));

        LinearLayout awake = new LinearLayout(this);
        awake.setOrientation(LinearLayout.HORIZONTAL);
        awake.setGravity(Gravity.CENTER_VERTICAL);
        awake.addView(text(s("awake"), 13f, false, fg), new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(keepAwake);
        sw.setOnCheckedChangeListener((b, on) -> {
            keepAwake = on;
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            saveUi();
        });
        awake.addView(sw);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(6);
        col.addView(awake, ap);

        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.topMargin = dp(12);
        col.addView(text(s("tray_pos"), 12.5f, false, sub), plp);
        LinearLayout posRow = new LinearLayout(this);
        posRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] posNames = {s("tray_bottom"), s("tray_left"), s("tray_right")};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView pc = chip(posNames[i], traySide == i);
            pc.setOnClickListener(v -> {
                if (traySide == idx) return;
                traySide = idx;
                saveInkPrefs();
                applyTraySide();
                showLook();
            });
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, -2, 1f);
            pl.setMargins(i == 0 ? 0 : dp(6), 0, 0, 0);
            posRow.addView(pc, pl);
        }
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(-1, -2);
        prp.topMargin = dp(8);
        col.addView(posRow, prp);

        TextView fit = chip(s("fit"), false);
        fit.setOnClickListener(v -> { for (Pane p : panes) p.view.resetZoom(); dock.hidePanel(); });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = dp(12);
        col.addView(fit, fp);
        dock.showPanel(col);
    }

    // ------------------------------------------------------------------ jump, sticky notes, marks
    private void showJump(final Pane p) {
        if (p == null || !p.opened || p.total <= 0) return;
        p.sync();
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(10), dp(18), dp(16) + botInset);
        sheet.addView(handle());
        sheet.addView(text(s("jump") + "  (1 – " + p.total + ")", 17f, true, fg));
        TextView bt = text(p.title, 12.5f, false, sub);
        bt.setSingleLine(true);
        bt.setEllipsize(TextUtils.TruncateAt.END);
        sheet.addView(bt);
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setSingleLine(true);
        et.setText(String.valueOf(p.page));
        et.setSelectAllOnFocus(true);
        et.setTextColor(fg);
        et.setTextSize(22f);
        et.setGravity(Gravity.CENTER);
        et.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        et.setBackground(round(chipBg, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(56));
        lp.topMargin = dp(12);
        sheet.addView(et, lp);
        Button2 go = new Button2(this, s("go"), true);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, dp(52));
        gp.topMargin = dp(12);
        sheet.addView(go, gp);
        final Dialog d = sheetDialog(sheet, 0f);
        final Runnable doGo = () -> {
            try {
                int n = Integer.parseInt(et.getText().toString().trim());
                if (n >= 1 && n <= p.total) { p.view.goToPage(n - 1); d.dismiss(); return; }
            } catch (Throwable ignored) { }
            et.setError(" ");
        };
        go.setOnClickListener(v -> doGo.run());
        et.setOnEditorActionListener((tv, id, ev) -> { doGo.run(); return true; });
        d.show();
        et.requestFocus();
    }

    private void addSticker() {
        Pane p = focusPane();
        if (p == null || !p.opened) return;
        MuAnnot st = p.view.addStickerAtCenter();
        if (st == null) { snack(s("hl_limit"), null, null); return; }
        snack(s("sticker_hint"), null, null);
    }

    private void hideNote(final Pane p) {
        if (p.notePop != null) { p.notePop.dismiss(); p.notePop = null; }
        if (p.noteCard == null) return;
        final View m = p.noteCard;
        p.noteCard = null;
        p.noteHl = null;
        m.animate().alpha(0f).scaleX(.96f).scaleY(.96f).setDuration(110).withEndAction(() -> p.holder.removeView(m)).start();
    }

    private void deleteNote(final Pane p, final MuAnnot st) {
        p.view.removeHighlight(st);
        hideNote(p);
        snack(s("note_deleted"), s("undo"), () -> p.view.addHighlight(st));
    }

    private void showStickerNote(final Pane p, final MuAnnot st, RectF anchor) {
        if (p.holder.getWidth() == 0) return;
        if (p.noteCard != null && p.noteHl == st) { hideNote(p); return; }
        hideNote(p);
        p.noteHl = st;

        final FrameLayout card = new FrameLayout(this);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        card.setClickable(true);
        card.setMinimumHeight(dp(48));
        GradientDrawable cbg = round((sheetBg & 0x00FFFFFF) | 0xF7000000, 18);
        cbg.setStroke(dp(2), (st.fillC() & 0x00FFFFFF) | 0xFF000000);
        card.setBackground(cbg);
        card.setElevation(dp(12));

        TextView tv = text(st.note.trim(), 15f, false, fg);
        tv.setLineSpacing(0f, 1.18f);
        MuFonts.applyNote(tv, st.note);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tv.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        tv.setPadding(dp(14), dp(12), dp(40), dp(12));
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(tv);
        card.addView(sc, new FrameLayout.LayoutParams(-2, -2));

        final MuReaderActivity.IconView dots = new MuReaderActivity.IconView(this, MuReaderActivity.IconView.MORE);
        dots.setScale(.5f);
        dots.setColor(sub);
        dots.setBackground(null);
        dots.setContentDescription(s("edit"));
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP | Gravity.RIGHT);
        dl.topMargin = dp(3); dl.rightMargin = dp(2);
        card.addView(dots, dl);
        dots.setOnClickListener(v -> showNoteOptions(p, dots, st));

        int sw0 = p.holder.getWidth(), sh0 = p.holder.getHeight();
        int edge = dp(8), gap = dp(8), minTop = dp(6), maxBottom = sh0 - dp(6);
        int maxW = Math.min(dp(270), sw0 - 2 * edge);
        int aTop = Math.round(anchor.top), aBot = Math.round(anchor.bottom), aL = Math.round(anchor.left), aR = Math.round(anchor.right);
        int[] availW = {sw0 - 2 * edge, sw0 - 2 * edge, sw0 - edge - aR - gap, aL - gap - edge};
        int[] availH = {aTop - gap - minTop, maxBottom - aBot - gap, maxBottom - minTop, maxBottom - minTop};
        int side = -1;
        for (int k = 0; k < 4; k++) {
            int w = Math.min(maxW, availW[k]);
            if (w < dp(150)) continue;
            card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (card.getMeasuredHeight() <= availH[k]) { side = k; break; }
        }
        if (side < 0) {
            side = availH[0] >= availH[1] ? 0 : 1;
            int h = Math.max(dp(90), Math.min(Math.max(dp(60), availH[side]), dp(300)));
            card.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST));
        }
        int mw = card.getMeasuredWidth(), mh = card.getMeasuredHeight();
        int cx = Math.round(anchor.centerX()), cy = Math.round(anchor.centerY());
        int x, y;
        if (side == 0) { x = cx - mw / 2; y = aTop - gap - mh; }
        else if (side == 1) { x = cx - mw / 2; y = aBot + gap; }
        else if (side == 2) { x = aR + gap; y = cy - mh / 2; }
        else { x = aL - gap - mw; y = cy - mh / 2; }
        x = Math.max(edge, Math.min(sw0 - mw - edge, x));
        y = Math.max(minTop, Math.min(maxBottom - mh, y));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(mw, mh, Gravity.TOP | Gravity.LEFT);
        lp.leftMargin = x;
        lp.topMargin = y;
        card.setAlpha(0f);
        card.setScaleX(.94f);
        card.setScaleY(.94f);
        card.setPivotX(Math.max(0, Math.min(mw, cx - x)));
        card.setPivotY(side == 0 ? mh : side == 1 ? 0 : mh / 2f);
        p.holder.addView(card, lp);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start();
        p.noteCard = card;
    }

    private void showNoteOptions(final Pane p, View from, final MuAnnot st) {
        if (p.notePop != null) { p.notePop.dismiss(); return; }
        LinearLayout colx = new LinearLayout(this);
        colx.setOrientation(LinearLayout.VERTICAL);
        colx.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        colx.setPadding(dp(6), dp(6), dp(6), dp(6));
        colx.addView(noteRow(MuReaderActivity.IconView.PEN, s("edit"), fg, v -> { hideNote(p); showStickerEditor(p, st, false, null); }));
        colx.addView(noteRow(MuReaderActivity.IconView.TRASH, s("delete"), 0xFFD64545, v -> deleteNote(p, st)));
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(colx, -2, -2, true);
        GradientDrawable pbg = round(sheetBg | 0xFF000000, 16);
        pbg.setStroke(dp(1), (sub & 0x00FFFFFF) | 0x33000000);
        pw.setBackgroundDrawable(pbg);
        pw.setElevation(dp(14));
        pw.setOutsideTouchable(true);
        pw.setOnDismissListener(() -> { if (p.notePop == pw) p.notePop = null; });
        p.notePop = pw;
        pw.showAsDropDown(from, 0, 0, Gravity.END);
    }

    private View noteRow(int icon, String label, int color, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), 0, dp(18), 0);
        row.setMinimumWidth(dp(150));
        MuReaderActivity.IconView ic = new MuReaderActivity.IconView(this, icon);
        ic.setScale(.5f);
        ic.setColor(color);
        ic.setBackground(null);
        ic.setClickable(false);
        TextView t = text(label, 15f, true, color);
        t.setSingleLine(true);
        row.addView(ic, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.setMarginStart(dp(6));
        row.addView(t, tl);
        row.setContentDescription(label);
        row.setOnClickListener(l);
        row.setMinimumHeight(dp(46));
        row.setBackground(ripple(Color.TRANSPARENT, 12));
        return row;
    }

    private SeekBar tinted(SeekBar sb) {
        try {
            sb.getProgressDrawable().setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN);
            sb.getThumb().setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN);
        } catch (Throwable ignored) { }
        return sb;
    }

    /** Sticker editor: the note, paper colour, opacity, size, delete (changes recorded for Undo). */
    private void showStickerEditor(final Pane p, final MuAnnot st, final boolean focusNote, final Runnable onDone) {
        hideNote(p);
        final String origNote = st.note == null ? "" : st.note;
        final int origColor = st.color, origRgb = st.rgb, origAlpha = st.alpha;
        final float origSize = st.size;

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(10), dp(18), dp(16) + botInset);
        sheet.addView(handle());

        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(s("sticker"), 17f, true, fg), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView pg = centered(text(s("page") + " " + (st.page0 + 1), 12f, true, fg));
        pg.setPadding(dp(12), dp(6), dp(12), dp(6));
        pg.setBackground(round(chipBg, 12));
        head.addView(pg);
        col.addView(head);
        TextView bk = text(p.title, 12f, false, sub);
        bk.setSingleLine(true);
        bk.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(bk);

        final EditText et = new EditText(this);
        et.setHint(s("note_hint"));
        et.setHintTextColor(sub);
        et.setTextColor(fg);
        et.setTextSize(16f);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setMinLines(4);
        et.setMaxLines(8);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setBackground(round(chipBg, 14));
        et.setPadding(dp(14), dp(12), dp(14), dp(12));
        et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        et.setText(st.note);
        et.setSelection(et.length());
        MuFonts.applyNote(et, st.note);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) { MuFonts.applyNote(et, e); }
        });
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = dp(12);
        col.addView(et, ep);

        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.HORIZONTAL);
        opts.setGravity(Gravity.CENTER_VERTICAL);
        opts.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        final int paperN = 6;
        final MuReaderActivity.Swatch[] sw = new MuReaderActivity.Swatch[paperN];
        final View[] prev = new View[1];
        final Runnable paintPrev = () -> {
            if (prev[0] == null) return;
            int a = Math.max(13, Math.min(255, Math.round(st.alpha * 2.55f)));
            GradientDrawable g = round((st.fillC() & 0x00FFFFFF) | (a << 24), 8);
            g.setStroke(dp(1), (sub & 0x00FFFFFF) | 0x44000000);
            prev[0].setBackground(g);
        };
        for (int i = 0; i < paperN; i++) {
            final int ci = i;
            sw[i] = new MuReaderActivity.Swatch(this, MuAnnot.FILL[i], st.rgb == 0 && i == st.color);
            sw[i].setContentDescription(s("c" + i));
            sw[i].setOnClickListener(v -> {
                st.color = ci; st.rgb = 0;
                for (int k = 0; k < sw.length; k++) sw[k].setOn(k == ci);
                paintPrev.run();
                p.view.invalidate();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
            if (i > 0) lp.setMargins(dp(8), 0, 0, 0);
            opts.addView(sw[i], lp);
        }
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
        op.topMargin = dp(14);
        col.addView(opts, op);

        LinearLayout orow = new LinearLayout(this);
        orow.setOrientation(LinearLayout.HORIZONTAL);
        orow.setGravity(Gravity.CENTER_VERTICAL);
        orow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView ol = text(s("opacity"), 13f, false, sub);
        final TextView ov = text(st.alpha + "%", 13f, true, fg);
        ov.setGravity(Gravity.END);
        SeekBar ob = tinted(new SeekBar(this));
        ob.setMax(85);
        ob.setProgress(Math.max(0, Math.min(85, st.alpha - 15)));
        ob.setPadding(dp(12), 0, dp(12), 0);
        ob.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int pr, boolean user) {
                st.alpha = 15 + pr;
                ov.setText(st.alpha + "%");
                paintPrev.run();
                if (user) p.view.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { }
        });
        View pv = new View(this);
        prev[0] = pv;
        paintPrev.run();
        orow.addView(ol, new LinearLayout.LayoutParams(dp(70), -2));
        orow.addView(ob, new LinearLayout.LayoutParams(0, dp(34), 1f));
        orow.addView(ov, new LinearLayout.LayoutParams(dp(44), -2));
        LinearLayout.LayoutParams pvl = new LinearLayout.LayoutParams(dp(26), dp(26));
        pvl.setMarginStart(dp(8));
        orow.addView(pv, pvl);
        LinearLayout.LayoutParams orp = new LinearLayout.LayoutParams(-1, -2);
        orp.topMargin = dp(10);
        col.addView(orow, orp);

        final float szMin = MuAnnot.STICKER_MIN, szMax = 0.30f;
        final double szSpan = Math.log(szMax / szMin);
        LinearLayout srow = new LinearLayout(this);
        srow.setOrientation(LinearLayout.HORIZONTAL);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        srow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView sl = text(s("size"), 13f, false, sub);
        final TextView sv = text(Math.round(st.stkSize() / MuAnnot.STICKER_DEF * 100f) + "%", 13f, true, fg);
        sv.setGravity(Gravity.END);
        SeekBar sb = tinted(new SeekBar(this));
        sb.setMax(100);
        sb.setProgress((int) Math.max(0, Math.min(100, Math.round(100.0 * Math.log(Math.max(szMin, st.stkSize()) / szMin) / szSpan))));
        sb.setPadding(dp(12), 0, dp(12), 0);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int pr, boolean user) {
                if (!user) return;
                st.size = (float) (szMin * Math.exp(szSpan * pr / 100.0));
                sv.setText(Math.round(st.stkSize() / MuAnnot.STICKER_DEF * 100f) + "%");
                p.view.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { }
        });
        srow.addView(sl, new LinearLayout.LayoutParams(dp(70), -2));
        srow.addView(sb, new LinearLayout.LayoutParams(0, dp(34), 1f));
        srow.addView(sv, new LinearLayout.LayoutParams(dp(44), -2));
        srow.addView(new View(this), new LinearLayout.LayoutParams(dp(34), dp(26)));
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(-1, -2);
        srp.topMargin = dp(6);
        col.addView(srow, srp);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(col);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        Button2 del = sheetBtn(s("delete"), false, 0xFFD64545), done = sheetBtn(MuReaderActivity.str(ur, "done"), true, 0);
        sheet.addView(btnRow(del, done));

        final boolean[] removed = {false};
        final Dialog d = sheetDialog(sheet, 0f);
        d.setOnDismissListener(x -> {
            if (!removed[0]) {
                final String newNote = et.getText().toString().trim();
                final int newColor = st.color, newRgb = st.rgb, newAlpha = st.alpha;
                final float newSize = st.size;
                boolean changed = !newNote.equals(origNote) || newColor != origColor || newRgb != origRgb || newAlpha != origAlpha || Math.abs(newSize - origSize) > 0.0001f;
                if (changed) {
                    st.note = origNote; st.color = origColor; st.rgb = origRgb; st.alpha = origAlpha; st.size = origSize;
                    p.view.editHighlight(st, () -> {
                        st.note = newNote; st.color = newColor; st.rgb = newRgb; st.alpha = newAlpha; st.size = newSize;
                    });
                } else {
                    p.view.refreshHighlights();
                }
            }
            try {
                android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (im != null) im.hideSoftInputFromWindow(et.getWindowToken(), 0);
            } catch (Throwable ignored) { }
            if (onDone != null) onDone.run();
        });
        done.setOnClickListener(v -> d.dismiss());
        del.setOnClickListener(v -> {
            removed[0] = true;
            st.note = origNote; st.color = origColor; st.rgb = origRgb; st.alpha = origAlpha; st.size = origSize;
            deleteNote(p, st);
            d.dismiss();
        });
        if (focusNote && d.getWindow() != null) {
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        if (focusNote) et.requestFocus();
    }

    // ---- snackbar
    private View snackView;
    private final Runnable snackHide = new Runnable() { @Override public void run() { hideSnack(); } };

    private void hideSnack() {
        if (snackView == null) return;
        final View sv = snackView;
        snackView = null;
        sv.removeCallbacks(snackHide);
        sv.animate().alpha(0f).translationY(dp(10)).setDuration(160).withEndAction(() -> root.removeView(sv)).start();
    }

    private void snack(String msg, String action, final Runnable onAction) {
        if (snackView != null) {
            snackView.removeCallbacks(snackHide);
            snackView.animate().cancel();
            root.removeView(snackView);
            snackView = null;
        }
        final LinearLayout sv = new LinearLayout(this);
        sv.setOrientation(LinearLayout.HORIZONTAL);
        sv.setGravity(Gravity.CENTER_VERTICAL);
        sv.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        sv.setMinimumHeight(dp(44));
        sv.setPadding(dp(18), 0, dp(action != null ? 6 : 18), 0);
        sv.setBackground(round(theme == 2 ? 0xF2262E29 : 0xF21C2420, 16));
        sv.setElevation(dp(8));
        sv.setClickable(true);
        TextView m = text(msg, 13.5f, false, 0xFFFFFFFF);
        m.setMaxWidth(dp(250));
        m.setPadding(0, dp(11), 0, dp(11));
        sv.addView(m);
        if (action != null) {
            TextView a = text(action, 13.5f, true, 0xFFA9D1FE);
            a.setPadding(dp(16), dp(11), dp(14), dp(11));
            a.setOnClickListener(v -> { hideSnack(); if (onAction != null) onAction.run(); });
            sv.addView(a);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        boolean bottomTray = trayOpen && traySide == 0;
        lp.bottomMargin = bottomTray ? botInset + dp(10) + (dock.getHeight() > 0 ? dock.getHeight() : dp(58)) + dp(10) : botInset + dp(24);
        lp.leftMargin = dp(16) + (trayOpen && traySide == 1 && dock.getWidth() > 0 ? dock.getWidth() + dp(8) : 0);
        lp.rightMargin = dp(16) + (trayOpen && traySide == 2 && dock.getWidth() > 0 ? dock.getWidth() + dp(8) : 0);
        sv.setElevation(dp(14));
        sv.setAlpha(0f);
        sv.setTranslationY(dp(12));
        root.addView(sv, lp);
        sv.animate().alpha(1f).translationY(0f).setDuration(190).start();
        snackView = sv;
        sv.postDelayed(snackHide, action != null ? 4600 : 2600);
    }

    private Button2 sheetBtn(String label, boolean primary, int textColor) {
        Button2 b = new Button2(this, label, primary);
        if (textColor != 0) b.setTextColor(textColor);
        return b;
    }

    private LinearLayout btnRow(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(0, dp(52), 1f);
        la.setMarginEnd(dp(8));
        r.addView(a, la);
        r.addView(b, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = dp(16);
        r.setLayoutParams(rl);
        return r;
    }

    private void showMarkSheet(final Pane p, final MuAnnot h) {
        if (h.isSticker()) { showStickerEditor(p, h, false, null); return; }
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(10), dp(18), dp(16) + botInset);
        sheet.addView(handle());
        boolean txt = h.type == MuAnnot.TEXT;
        sheet.addView(text(txt ? s("highlights") : s(h.type == MuAnnot.BOX ? "shape_box" : h.marker ? "tool_marker" : "tool_pen"), 17f, true, fg));
        TextView meta = text(s("page") + " " + (h.page0 + 1) + "  ·  " + p.title, 12f, false, sub);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        sheet.addView(meta);
        if (txt && h.text != null && !h.text.trim().isEmpty()) {
            TextView q = text(h.text.trim(), 15f, false, fg);
            q.setMaxLines(8);
            q.setEllipsize(TextUtils.TruncateAt.END);
            q.setLineSpacing(0f, 1.2f);
            q.setPadding(dp(14), dp(12), dp(14), dp(12));
            q.setBackground(round(chipBg, 14));
            LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, -2);
            qp.topMargin = dp(12);
            sheet.addView(q, qp);
        }
        Button2 del = sheetBtn(s("delete"), false, 0xFFD64545), done = sheetBtn(s("done"), true, 0);
        sheet.addView(btnRow(del, done));
        final Dialog d = sheetDialog(sheet, 0f);
        done.setOnClickListener(v -> d.dismiss());
        del.setOnClickListener(v -> { p.view.removeHighlight(h); d.dismiss(); });
        d.show();
    }

    // ------------------------------------------------------------------ book picker
    private String resolvePath(JSONObject it) {
        try {
            String p = it.optString("p", "");
            if (!p.isEmpty()) { File f = new File(p); return f.isFile() ? f.getAbsolutePath() : null; }
            long id = it.optLong("id", -1);
            if (id < 0) return null;
            File f;
            if (KRDownloadEngine.isOwn(id)) f = KRDownloadEngine.publicFile(this, id);
            else f = legacyFile(id);
            return f != null ? f.getAbsolutePath() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private File legacyFile(long id) {
        Cursor c = null;
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            c = dm.query(new DownloadManager.Query().setFilterById(id));
            if (c != null && c.moveToFirst()
                    && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                String p = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME));
                if (p != null && !p.isEmpty()) {
                    File f = new File(p);
                    if (f.isFile() && f.length() > 0) {
                        try (FileInputStream probe = new FileInputStream(f)) { if (probe.read() >= 0) return f; }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private Dialog sheetDialog(LinearLayout sheet, float heightFrac) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(sheetBg);
        float rr = dp(26);
        sbg.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
        sheet.setBackground(sbg);
        sheet.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        d.setContentView(sheet);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int h = heightFrac > 0 ? (int) (getResources().getDisplayMetrics().heightPixels * heightFrac) : WindowManager.LayoutParams.WRAP_CONTENT;
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, h);
            w.setGravity(Gravity.BOTTOM);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return d;
    }

    private View handle() {
        View h = new View(this);
        h.setBackground(round(line, 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(5));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(12);
        h.setLayoutParams(lp);
        return h;
    }

    private void showPicker() {
        if (picker != null && picker.isShowing()) return;
        final int room = MAX - panes.size();
        if (room <= 0) { toast(s("max")); return; }
        JSONArray arr = cat.optJSONArray("items");
        if (arr == null || arr.length() == 0) {
            toast(s("no_books"));
            if (panes.isEmpty()) finish();
            return;
        }
        final ArrayList<JSONObject> all = new ArrayList<>();
        final LinkedHashSet<String> open = new LinkedHashSet<>();
        for (Pane p : panes) open.add(p.key);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !open.contains(o.optString("k", ""))) all.add(o);
        }
        final ArrayList<JSONObject> shown = new ArrayList<>(all);
        final LinkedHashSet<String> picked = new LinkedHashSet<>();
        final boolean[] opening = {false};

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(12) + botInset);
        sheet.addView(handle());

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView head = text(s("choose"), 18f, true, fg);
        headRow.addView(head, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView countChip = text("0/" + room, 13f, true, accent);
        centered(countChip);
        countChip.setPadding(dp(12), dp(5), dp(12), dp(5));
        headRow.addView(countChip, new LinearLayout.LayoutParams(-2, -2));
        sheet.addView(headRow, new LinearLayout.LayoutParams(-1, -2));

        final EditText q = new EditText(this);
        q.setHint(s("search"));
        q.setHintTextColor(sub);
        q.setTextColor(fg);
        q.setTextSize(14.5f);
        q.setSingleLine(true);
        q.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (ur) MuFonts.apply(q, s("search"), false);
        q.setPadding(dp(16), 0, dp(16), 0);
        q.setBackground(round(chipBg, 16));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, dp(48));
        qlp.topMargin = dp(12); qlp.bottomMargin = dp(8);
        sheet.addView(q, qlp);

        final ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, dp(2), 0, dp(6));
        final Button2 openBtn = new Button2(this, s("open"), true);
        final BaseAdapter ad = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                JSONObject o = shown.get(i);
                boolean on = picked.contains(o.optString("k", ""));
                FrameLayout wrap = new FrameLayout(MuMultiActivity.this);
                wrap.setPadding(0, dp(4), 0, dp(4));
                LinearLayout row = new LinearLayout(MuMultiActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(62));
                row.setPadding(dp(14), dp(10), dp(14), dp(10));
                GradientDrawable rb = round(on ? blend(chipBg, accent, .16f) : chipBg, 16);
                rb.setStroke(dp(on ? 2 : 1), on ? accent : Color.TRANSPARENT);
                row.setBackground(rb);
                TextView mark = text(on ? "✓" : "", 14f, true, theme == 2 ? 0xFF0E1218 : 0xFFFFFFFF);
                centered(mark);
                GradientDrawable mb = new GradientDrawable();
                mb.setShape(GradientDrawable.OVAL);
                if (on) mb.setColor(accent); else { mb.setColor(Color.TRANSPARENT); mb.setStroke(dp(2), line); }
                mark.setBackground(mb);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(24), dp(24));
                mlp.setMarginEnd(dp(12));
                row.addView(mark, mlp);
                LinearLayout tx = new LinearLayout(MuMultiActivity.this);
                tx.setOrientation(LinearLayout.VERTICAL);
                TextView t = text(o.optString("t", "PDF"), 14.5f, true, fg);
                t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);
                tx.addView(t, new LinearLayout.LayoutParams(-1, -2));
                String a = o.optString("a", "");
                if (!a.isEmpty()) {
                    TextView at = text(a, 12f, false, sub);
                    at.setSingleLine(true);
                    at.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
                    alp.topMargin = dp(2);
                    tx.addView(at, alp);
                }
                row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
                wrap.addView(row, new FrameLayout.LayoutParams(-1, -2));
                return wrap;
            }
        };
        list.setAdapter(ad);
        final Runnable upd = () -> {
            openBtn.set(s("open") + (picked.isEmpty() ? "" : "  (" + picked.size() + ")"));
            openBtn.setAlpha(picked.isEmpty() ? .45f : 1f);
            countChip.setText(picked.size() + "/" + room);
            countChip.setBackground(round(blend(sheetBg, accent, picked.isEmpty() ? .08f : .2f), 14));
        };
        upd.run();
        list.setOnItemClickListener((pa, v, pos, id) -> {
            String k = shown.get(pos).optString("k", "");
            if (picked.contains(k)) picked.remove(k);
            else if (picked.size() >= room) { toast(s("max")); return; }
            else picked.add(k);
            ad.notifyDataSetChanged();
            upd.run();
        });
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int n) { }
            @Override public void afterTextChanged(Editable e) {
                String f = e.toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (JSONObject o : all) {
                    if (f.isEmpty() || (o.optString("t", "") + " " + o.optString("a", "")).toLowerCase(Locale.ROOT).contains(f)) shown.add(o);
                }
                ad.notifyDataSetChanged();
            }
        });
        sheet.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        final Dialog d = sheetDialog(sheet, 0.86f);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Button2 cancel = new Button2(this, s("cancel"), false);
        cancel.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, dp(52), 1f);
        c1.setMarginEnd(dp(10));
        btns.addView(cancel, c1);
        openBtn.setOnClickListener(v -> {
            if (picked.isEmpty()) return;
            final ArrayList<JSONObject> chosen = new ArrayList<>();
            for (JSONObject o : all) if (picked.contains(o.optString("k", ""))) chosen.add(o);
            opening[0] = true;
            d.dismiss();
            io.execute(() -> {
                final ArrayList<String> paths = new ArrayList<>();
                final ArrayList<JSONObject> items = new ArrayList<>();
                final ArrayList<String> missing = new ArrayList<>();
                for (JSONObject o : chosen) {
                    String path = resolvePath(o);
                    if (path == null) missing.add(o.optString("t", "PDF"));
                    else { paths.add(path); items.add(o); }
                }
                runOnUiThread(() -> {
                    for (int i = 0; i < items.size(); i++) {
                        JSONObject o = items.get(i);
                        addPane(paths.get(i), o.optString("t", "PDF"), o.optString("k", ""), o.optInt("pg", 1), (float) o.optDouble("fr", 0));
                    }
                    for (String m : missing) toast(s("missing") + m);
                    if (panes.isEmpty()) finish();
                });
            });
        });
        btns.addView(openBtn, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(8);
        sheet.addView(btns, blp);

        d.setOnDismissListener(x -> { if (!opening[0] && panes.isEmpty() && !isFinishing()) finish(); });
        picker = d;
        d.show();
    }

    private static int blend(int base, int over, float a) {
        int r = Math.round(Color.red(base) * (1 - a) + Color.red(over) * a);
        int g = Math.round(Color.green(base) * (1 - a) + Color.green(over) * a);
        int b = Math.round(Color.blue(base) * (1 - a) + Color.blue(over) * a);
        return Color.rgb(r, g, b);
    }

    // ---- press-hold-slide on the books button ------------------------------------------------------
    private android.widget.PopupWindow scrubPw;
    private final java.util.ArrayList<LinearLayout> scrubRows = new java.util.ArrayList<>();
    private final java.util.ArrayList<Boolean> scrubOn = new java.util.ArrayList<>();
    private int scrubHover = -1;
    private static final int ROW_GAP = 6;
    private boolean scrubOpen = false;

    @SuppressLint("ClickableViewAccessibility")
    private void installScrub() {
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        final Runnable open = () -> {
            if (panes.size() < 2 || scrubOpen) return;
            booksPill.getParent().requestDisallowInterceptTouchEvent(true);
            booksPill.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            showBooksMenu(true);
        };
        final float[] down = new float[2];
        booksPill.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX(); down[1] = ev.getRawY();
                    scrubOpen = false;
                    v.drawableHotspotChanged(ev.getX(), ev.getY());
                    v.setPressed(true);
                    v.animate().scaleX(.92f).scaleY(.92f).setDuration(90).start();
                    v.postDelayed(open, 130);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!scrubOpen && Math.abs(ev.getRawY() - down[1]) > slop) { v.removeCallbacks(open); open.run(); }
                    if (scrubOpen) scrubTo(ev.getRawY());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    v.removeCallbacks(open);
                    v.setPressed(false);
                    v.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                    boolean up = ev.getActionMasked() == MotionEvent.ACTION_UP;
                    if (!scrubOpen) { if (up) v.performClick(); return true; }
                    int pick = up ? scrubHover : -1;
                    dismissScrub();
                    if (pick >= 0) pickBook(pick);
                    else if (up) showBooksMenu(false);
                    return true;
                }
                default:
                    return true;
            }
        });
    }

    private void dismissScrub() {
        scrubOpen = false;
        scrubHover = -1;
        try { if (scrubPw != null) scrubPw.dismiss(); } catch (Throwable ignored) { }
        scrubPw = null;
        scrubRows.clear();
        scrubOn.clear();
    }

    private void scrubTo(float rawY) {
        int h = -1;
        int[] loc = new int[2];
        for (int i = 0; i < scrubRows.size(); i++) {
            LinearLayout r = scrubRows.get(i);
            r.getLocationOnScreen(loc);
            int half = dp(ROW_GAP) / 2;
            if (rawY >= loc[1] - half && rawY < loc[1] + r.getHeight() + half) { h = i; break; }
        }
        if (h < 0 && !scrubRows.isEmpty()) {
            LinearLayout first = scrubRows.get(0);
            first.getLocationOnScreen(loc);
            if (rawY >= loc[1]) h = scrubRows.size() - 1;
        }
        if (h == scrubHover) return;
        scrubHover = h;
        booksPill.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        for (int i = 0; i < scrubRows.size(); i++) {
            boolean on = scrubOn.get(i);
            scrubRows.get(i).setBackground(round(i == h ? blend(sheetBg, accent, .26f) : (on ? blend(sheetBg, accent, .12f) : Color.TRANSPARENT), 14));
        }
    }

    private void pickBook(int idx) {
        if (idx < 0 || idx >= panes.size()) return;
        if (maxIdx >= 0) setMax(idx);
        else { focus = -1; setFocus(idx); }
    }

    private void showBooksMenu(boolean scrub) {
        if (panes.isEmpty()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable bgd = round(sheetBg, 20);
        bgd.setStroke(dp(1), line);
        box.setBackground(bgd);
        box.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(box, Math.min(dp(280), getResources().getDisplayMetrics().widthPixels - dp(20)), ViewGroup.LayoutParams.WRAP_CONTENT, !scrub);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setElevation(dp(10));
        if (scrub) { pw.setTouchable(false); scrubRows.clear(); scrubOn.clear(); scrubHover = -1; }
        int cur = maxIdx >= 0 ? maxIdx : focus;
        for (int i = 0; i < panes.size(); i++) {
            final int idx = i;
            Pane p = panes.get(i);
            p.sync();
            boolean on = i == cur;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(scrub ? 12 : 4), dp(9));
            int rowBg = on ? blend(sheetBg, accent, .12f) : Color.TRANSPARENT;
            row.setBackground(scrub ? round(rowBg, 14) : ripple(rowBg, 14));
            TextView num = text(String.valueOf(i + 1), 12f, true, on ? (theme == 2 ? 0xFF0E1218 : 0xFFFFFFFF) : fg);
            centered(num);
            GradientDrawable nb = new GradientDrawable();
            nb.setShape(GradientDrawable.OVAL);
            nb.setColor(on ? accent : chipBg);
            num.setBackground(nb);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(24), dp(24));
            nlp.setMarginEnd(dp(10));
            row.addView(num, nlp);
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            TextView t = text(p.title, 13f, true, fg);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            tx.addView(t, new LinearLayout.LayoutParams(-1, -2));
            if (p.opened && p.total > 0) {
                TextView pg = text(s("page") + " " + p.page + " / " + p.total, 11f, false, sub);
                LinearLayout.LayoutParams plp2 = new LinearLayout.LayoutParams(-1, -2);
                plp2.topMargin = dp(1);
                tx.addView(pg, plp2);
            }
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            if (!scrub) {
                IconV more = new IconV(this, IconV.MORE, sub);
                more.setContentDescription(s("info"));
                more.setOnClickListener(v -> p.showMenu(v, pw::dismiss));
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(40), dp(40));
                mlp.setMarginStart(dp(4));
                row.addView(more, mlp);
            }
            if (scrub) { scrubRows.add(row); scrubOn.add(on); }
            else row.setOnClickListener(v -> { pw.dismiss(); pickBook(idx); });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rlp.topMargin = dp(ROW_GAP);
            box.addView(row, rlp);
        }
        int[] loc = new int[2];
        booksPill.getLocationOnScreen(loc);
        if (scrub) { scrubPw = pw; scrubOpen = true; }
        pw.showAtLocation(root, Gravity.TOP | Gravity.END, dp(10) + (ur ? insL : insR), loc[1] + booksPill.getHeight() + dp(4));
    }

    private void showInfo(Pane p) {
        p.sync();
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(10), dp(20), dp(16) + botInset);
        sheet.addView(handle());
        TextView head = text(s("info"), 12.5f, true, accent);
        sheet.addView(head, new LinearLayout.LayoutParams(-1, -2));
        TextView name = text(p.title, 18f, true, fg);
        name.setTextIsSelectable(true);
        name.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = dp(6); nlp.bottomMargin = dp(14);
        sheet.addView(name, nlp);
        File f = new File(p.path);
        if (p.total > 0) sheet.addView(infoRow(s("page"), p.page + " / " + p.total));
        sheet.addView(infoRow(s("file"), f.getName()));
        String parent = f.getParent();
        if (parent != null) sheet.addView(infoRow(s("folder"), parent));
        if (f.isFile()) sheet.addView(infoRow(s("size"), humanSize(f.length())));
        final Dialog d = sheetDialog(sheet, 0f);
        Button2 close = new Button2(this, s("done"), true);
        close.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(52));
        clp.topMargin = dp(14);
        sheet.addView(close, clp);
        d.show();
    }

    private View infoRow(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(14), dp(10), dp(14), dp(10));
        r.setBackground(round(chipBg, 14));
        r.addView(text(label, 11.5f, true, sub), new LinearLayout.LayoutParams(-1, -2));
        TextView v = text(value, 14f, false, fg);
        v.setTextIsSelectable(true);
        r.addView(v, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);
        return r;
    }

    private static String humanSize(long n) {
        if (n >= 1048576L) return String.format(Locale.US, "%.1f MB", n / 1048576f);
        if (n >= 1024L) return (n / 1024L) + " KB";
        return n + " B";
    }

    private final class Button2 extends TextView {
        Button2(Context c, String label, boolean primary) {
            super(c);
            setText(label);
            setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            setGravity(Gravity.CENTER);
            setTextSize(14.5f);
            setTypeface(Typeface.DEFAULT_BOLD);
            setTextColor(primary ? (theme == 2 ? 0xFF0E1218 : 0xFFFFFFFF) : fg);
            setBackground(round(primary ? accent : chipBg, 26));
            MuFonts.apply(this, label, true);
            setIncludeFontPadding(false);
            setPadding(dp(12), 0, dp(12), 0);
            setSingleLine(true);
        }
        void set(String t) { setText(t); }
    }

    // ------------------------------------------------------------------ split container
    private final class PaneArea extends ViewGroup {
        private final ArrayList<View> order = new ArrayList<>();
        private final Rect[] rc = new Rect[MAX];
        private final Rect[] dv = new Rect[2];
        private final boolean[] dvVert = new boolean[2];
        private int drag = -1;
        private final int gap = dp(10);
        private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();

        PaneArea(Context c) {
            super(c);
            setWillNotDraw(false);
            pill.setColor(sub);
            pill.setAlpha(150);
        }

        private void setAllPanesResizing(boolean active) {
            for (Pane p : panes) p.view.setResizing(active);
        }

        void restyle() {
            pill.setColor(sub);
            pill.setAlpha(150);
            invalidate();
        }

        void setOrder(ArrayList<Pane> ps) {
            order.clear();
            for (Pane p : ps) order.add(p.box);
        }

        private Rect R(int l, int t, int r, int b) { return new Rect(l, t, r, b); }

        private void compute(int W, int H) {
            for (int i = 0; i < MAX; i++) rc[i] = null;
            dv[0] = null; dv[1] = null;
            int n = order.size();
            if (n == 0) return;
            if (maxIdx >= 0 && maxIdx < n) { rc[maxIdx] = R(0, 0, W, H); return; }
            boolean side = effectiveSide();
            if (n == 1) {
                rc[0] = R(0, 0, W, H);
            } else if (n == 2) {
                if (!side) {
                    int h = (int) ((H - gap) * r1);
                    rc[0] = R(0, 0, W, h); rc[1] = R(0, h + gap, W, H);
                    dv[0] = R(0, h, W, h + gap); dvVert[0] = false;
                } else {
                    int w = (int) ((W - gap) * r1);
                    rc[0] = R(0, 0, w, H); rc[1] = R(w + gap, 0, W, H);
                    dv[0] = R(w, 0, w + gap, H); dvVert[0] = true;
                }
            } else if (n == 3) {
                if (!side) {
                    int h = (int) ((H - gap) * r1), w = (int) ((W - gap) * r2);
                    rc[0] = R(0, 0, W, h); rc[1] = R(0, h + gap, w, H); rc[2] = R(w + gap, h + gap, W, H);
                    dv[0] = R(0, h, W, h + gap); dvVert[0] = false;
                    dv[1] = R(w, h + gap, w + gap, H); dvVert[1] = true;
                } else {
                    int w = (int) ((W - gap) * r1), h = (int) ((H - gap) * r2);
                    rc[0] = R(0, 0, w, H); rc[1] = R(w + gap, 0, W, h); rc[2] = R(w + gap, h + gap, W, H);
                    dv[0] = R(w, 0, w + gap, H); dvVert[0] = true;
                    dv[1] = R(w + gap, h, W, h + gap); dvVert[1] = false;
                }
            } else {
                int h = (int) ((H - gap) * r1), w = (int) ((W - gap) * r2);
                rc[0] = R(0, 0, w, h); rc[1] = R(w + gap, 0, W, h);
                rc[2] = R(0, h + gap, w, H); rc[3] = R(w + gap, h + gap, W, H);
                dv[0] = R(0, h, W, h + gap); dvVert[0] = false;
                dv[1] = R(w, 0, w + gap, H); dvVert[1] = true;
            }
            if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
                for (int i = 0; i < MAX; i++) if (rc[i] != null) rc[i] = R(W - rc[i].right, rc[i].top, W - rc[i].left, rc[i].bottom);
                for (int k = 0; k < 2; k++) if (dv[k] != null) dv[k] = R(W - dv[k].right, dv[k].top, W - dv[k].left, dv[k].bottom);
            }
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec), MeasureSpec.getSize(hSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int W = r - l, H = b - t;
            compute(W, H);
            if (changed) quietHandles();
            for (int i = 0; i < order.size(); i++) {
                View v = order.get(i);
                Rect q = rc[i];
                if (q == null || q.width() <= 0 || q.height() <= 0) continue;
                v.measure(MeasureSpec.makeMeasureSpec(q.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(q.height(), MeasureSpec.EXACTLY));
                v.layout(q.left, q.top, q.right, q.bottom);
            }
            if (drag < 0) post(MuMultiActivity.this::updatePaneInsets);
            if (changed && drag < 0) post(MuMultiActivity.this::refreshLayoutIcon);
        }

        @Override
        protected void onDraw(Canvas cv) {
            for (int k = 0; k < 2; k++) {
                Rect d = dv[k];
                if (d == null) continue;
                boolean active = (drag == k);
                float cx = d.exactCenterX(), cy = d.exactCenterY();
                float len = dp(active ? 46 : 38), th = dp(active ? 5 : 4);
                if (dvVert[k]) pillRect.set(cx - th / 2f, cy - len / 2f, cx + th / 2f, cy + len / 2f);
                else pillRect.set(cx - len / 2f, cy - th / 2f, cx + len / 2f, cy + th / 2f);
                pill.setColor(active ? accent : sub);
                pill.setAlpha(active ? 235 : 150);
                cv.drawRoundRect(pillRect, th, th, pill);
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                int slop = dp(14);
                for (int k = 1; k >= 0; k--) {
                    Rect d = dv[k];
                    if (d == null) continue;
                    if (ev.getX() >= d.left - (dvVert[k] ? slop : 0) && ev.getX() <= d.right + (dvVert[k] ? slop : 0)
                            && ev.getY() >= d.top - (dvVert[k] ? 0 : slop) && ev.getY() <= d.bottom + (dvVert[k] ? 0 : slop)) {
                        drag = k;
                        setAllPanesResizing(true);
                        quietHandles();
                        invalidate();
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (drag < 0) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float ex = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? getWidth() - ev.getX() : ev.getX();
                    float v = dvVert[drag] ? (ex - gap / 2f) / Math.max(1, getWidth() - gap)
                            : (ev.getY() - gap / 2f) / Math.max(1, getHeight() - gap);
                    v = clampRatio(v);
                    float prev = (drag == 0) ? r1 : r2;
                    if (Math.abs(v - prev) > 0.0005f) {
                        if (drag == 0) r1 = v; else r2 = v;
                        requestLayout();
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    drag = -1;
                    setAllPanesResizing(false);
                    post(MuMultiActivity.this::updatePaneInsets);
                    invalidate();
                    saveAll();
                    return true;
                default:
                    return true;
            }
        }
    }

    private void refreshLayoutIcon() {
        if (layoutBtn != null) layoutBtn.setType(effectiveSide() ? IconV.LAYOUT_SIDE : IconV.LAYOUT_STACK);
    }

    private static float clampRatio(float v) { return Math.max(.2f, Math.min(.8f, Float.isNaN(v) ? .5f : v)); }

    // ------------------------------------------------------------------ crisp 24x24 vector icons
    static final class IconV extends View {
        static final int BACK = 0, PLUS = 1, CLOSE = 2, MORE = 3, LAYOUT_STACK = 4, LAYOUT_SIDE = 5, BOOKS = 6, TRAY = 7, MORE_H = 8;
        private int type;
        private int baseColor;
        private boolean fx = true;
        private boolean active;
        private final float density;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rf = new RectF();

        IconV(Context c, int type, int color) {
            super(c);
            this.type = type;
            this.baseColor = color;
            this.density = c.getResources().getDisplayMetrics().density;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.85f * density);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(color);
            fillP.setStyle(Paint.Style.FILL);
            fillP.setColor(color);
            ringP.setStyle(Paint.Style.STROKE);
            ringP.setStrokeWidth(1.1f * density);
            ringP.setColor(color);
            setClickable(true);
            setFocusable(true);
            applyRipple(color);
        }

        private void applyRipple(int color) { setBackground(MuFx.ovalRipple(color)); }

        void setColor(int color) {
            baseColor = color;
            p.setColor(color);
            fillP.setColor(color);
            ringP.setColor(color);
            if (fx) applyRipple(color);
            invalidate();
        }

        void setActive(boolean on) {
            if (active != on) { active = on; invalidate(); }
        }

        void plain() {
            fx = false;
            p.setStrokeWidth(1.6f * density);
            setBackground(null);
            setClickable(false);
        }

        @Override
        public void setPressed(boolean pressed) {
            boolean was = isPressed();
            super.setPressed(pressed);
            if (fx && was != pressed) MuFx.pressScale(this, pressed, MuFx.ICON_SCALE);
        }

        void setType(int t) { if (t != type) { type = t; invalidate(); } }

        private int withAlpha(int alpha) {
            return (baseColor & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
            float minDim = Math.min(w, h);
            if (minDim <= 0f) return;

            if (active && fx) {
                float bgR = minDim * 0.41f;
                fillP.setColor(withAlpha(32));
                cv.drawCircle(cx, cy, bgR, fillP);
                ringP.setColor(withAlpha(68));
                cv.drawCircle(cx, cy, bgR - 0.55f * density, ringP);
            }

            float box = minDim * (fx ? 0.52f : 0.88f);
            float ox = cx - box / 2f, oy = cy - box / 2f, s = box / 24f;
            path.reset();

            switch (type) {
                case BACK:
                    cv.save();
                    if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) cv.scale(-1f, 1f, cx, cy);
                    path.moveTo(ox + 15.2f * s, oy + 5.2f * s);
                    path.lineTo(ox + 8.4f * s, oy + 12f * s);
                    path.lineTo(ox + 15.2f * s, oy + 18.8f * s);
                    cv.drawPath(path, p);
                    cv.restore();
                    break;
                case PLUS:
                    fillP.setColor(withAlpha(26));
                    cv.drawCircle(cx, cy, 8.8f * s, fillP);
                    cv.drawCircle(cx, cy, 8.8f * s, p);
                    cv.drawLine(ox + 8.5f * s, oy + 12f * s, ox + 15.5f * s, oy + 12f * s, p);
                    cv.drawLine(ox + 12f * s, oy + 8.5f * s, ox + 12f * s, oy + 15.5f * s, p);
                    break;
                case CLOSE:
                    cv.drawLine(ox + 6.4f * s, oy + 6.4f * s, ox + 17.6f * s, oy + 17.6f * s, p);
                    cv.drawLine(ox + 17.6f * s, oy + 6.4f * s, ox + 6.4f * s, oy + 17.6f * s, p);
                    break;
                case MORE: {
                    fillP.setColor(baseColor);
                    float r = 1.6f * s;
                    cv.drawCircle(cx, oy + 6.2f * s, r, fillP);
                    cv.drawCircle(cx, oy + 12f * s, r, fillP);
                    cv.drawCircle(cx, oy + 17.8f * s, r, fillP);
                    break;
                }
                case MORE_H: {
                    fillP.setColor(baseColor);
                    float r = 1.6f * s;
                    cv.drawCircle(ox + 6.2f * s, cy, r, fillP);
                    cv.drawCircle(ox + 12f * s, cy, r, fillP);
                    cv.drawCircle(ox + 17.8f * s, cy, r, fillP);
                    break;
                }
                case TRAY: {
                    // Bottom dock band subtle tint inside tray frame
                    rf.set(ox + 3.4f * s, oy + 13.8f * s, ox + 20.6f * s, oy + 19.2f * s);
                    fillP.setColor(withAlpha(active ? 54 : 32));
                    cv.drawRoundRect(rf, 2.4f * s, 2.4f * s, fillP);
                    // Crisp outer rounded frame
                    rf.set(ox + 2.8f * s, oy + 4.2f * s, ox + 21.2f * s, oy + 19.8f * s);
                    cv.drawRoundRect(rf, 3.8f * s, 3.8f * s, p);
                    // Tray divider line
                    cv.drawLine(ox + 3.2f * s, oy + 13.6f * s, ox + 20.8f * s, oy + 13.6f * s, p);
                    // Three crisp tool dots inside the tray bar
                    fillP.setColor(baseColor);
                    float dr = 1.15f * s;
                    cv.drawCircle(ox + 8.1f * s, oy + 16.7f * s, dr, fillP);
                    cv.drawCircle(ox + 12f * s, oy + 16.7f * s, dr, fillP);
                    cv.drawCircle(ox + 15.9f * s, oy + 16.7f * s, dr, fillP);
                    break;
                }
                case BOOKS: {
                    // Symmetrical scholarly open book matching Maktabah's icon language
                    path.moveTo(ox + 2.6f * s, oy + 6.2f * s);
                    path.cubicTo(ox + 5.6f * s, oy + 5.3f * s, ox + 9.4f * s, oy + 5.8f * s, ox + 12f * s, oy + 7.7f * s);
                    path.cubicTo(ox + 14.6f * s, oy + 5.8f * s, ox + 18.4f * s, oy + 5.3f * s, ox + 21.4f * s, oy + 6.2f * s);
                    path.lineTo(ox + 21.4f * s, oy + 17.8f * s);
                    path.cubicTo(ox + 18.4f * s, oy + 17.0f * s, ox + 14.6f * s, oy + 17.4f * s, ox + 12f * s, oy + 19.2f * s);
                    path.cubicTo(ox + 9.4f * s, oy + 17.4f * s, ox + 5.6f * s, oy + 17.0f * s, ox + 2.6f * s, oy + 17.8f * s);
                    path.close();
                    fillP.setColor(withAlpha(22));
                    cv.drawPath(path, fillP);
                    cv.drawPath(path, p);
                    cv.drawLine(ox + 12f * s, oy + 7.7f * s, ox + 12f * s, oy + 19.0f * s, p);
                    break;
                }
                case LAYOUT_SIDE: {
                    // Two distinct side-by-side rounded split panes with soft left-pane tint
                    float rr = 2.3f * s;
                    rf.set(ox + 2.8f * s, oy + 4.0f * s, ox + 10.6f * s, oy + 20.0f * s);
                    fillP.setColor(withAlpha(28));
                    cv.drawRoundRect(rf, rr, rr, fillP);
                    cv.drawRoundRect(rf, rr, rr, p);
                    rf.set(ox + 13.4f * s, oy + 4.0f * s, ox + 21.2f * s, oy + 20.0f * s);
                    cv.drawRoundRect(rf, rr, rr, p);
                    break;
                }
                default: {
                    // LAYOUT_STACK: two distinct stacked rounded panes with soft top-pane tint
                    float rr = 2.3f * s;
                    rf.set(ox + 3.4f * s, oy + 3.0f * s, ox + 20.6f * s, oy + 10.6f * s);
                    fillP.setColor(withAlpha(28));
                    cv.drawRoundRect(rf, rr, rr, fillP);
                    cv.drawRoundRect(rf, rr, rr, p);
                    rf.set(ox + 3.4f * s, oy + 13.4f * s, ox + 20.6f * s, oy + 21.0f * s);
                    cv.drawRoundRect(rf, rr, rr, p);
                    break;
                }
            }
        }
    }
}
