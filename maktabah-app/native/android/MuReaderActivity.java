package com.maktabah.kaif;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Native PDF reader (MuPDF). Launched from KRDownloaderPlugin.openMuReader().
 * All state (position, bookmarks, look) comes in through intent extras and goes back out through
 * the result intent, so the web layer stays the single place where it is stored.
 *
 * The page view is native; every control around it (header, tray, sheets, menus, scroll handle, book shelf)
 * is HTML/CSS in assets/public/reader-ui, shown by a transparent WebView on top (MuWebUi).
 * This class owns the state and the PDF view; the page draws and reports taps (see handleMessage).
 */
public class MuReaderActivity extends Activity implements MuPdfView.Host, MuWebUi.Cb {

    // ------------------------------------------------------------ extras
    static final String X_PATH = "path", X_TITLE = "title", X_LANG = "lang", X_PAGE = "page", X_FRAC = "frac",
            X_THEME = "theme", X_DIM = "dim", X_AWAKE = "keepAwake", X_AUTOHIDE = "autoHide", X_MARKS = "marks",
            X_HL = "highlights", X_KEY = "key", R_TOTAL = "total", R_ERROR = "error";

    private boolean ur;
    private String title, path;
    private int theme;                 // 0 paper 1 sepia 2 night
    private float dim;
    private boolean keepAwake, autoHide;
    private final TreeSet<Integer> marks = new TreeSet<>();   // 1-based
    private int startPage0;
    private float startFrac;
    private String hlJson = "[]";      // highlights as they came in; handed back untouched if the book never opened

    // ------------------------------------------------------------ ui
    private MuPdfView view;
    private FrameLayout root;
    private MuWebUi ui;
    private boolean trayShown = false, recovered = false, backupOff = false;
    private boolean trayAuto = true;            // true: the tray follows the header. false: it only opens with the header's tray button
    private boolean trayManual = false;         // trayAuto off: the tray is open because the user opened it
    private File backupFile;
    private String posKey;                     // the book's key in the web layer: its reading position is saved on every pause
    private String nextKey, nextMode;          // set when the user picked another book: handed to the web layer with the result
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable saveBackup = new Runnable() {
        @Override public void run() {
            if (view == null || !opened || backupOff || backupFile == null) return;
            final String j = MuAnnot.toJson(view.highlights());
            final File f = backupFile;
            try { io.execute(() -> { if (!backupOff) writeFile(f, j); }); } catch (Throwable ignored) { }
        }
    };
    private int topInset = 0, botInset = 0, insLeft = 0, insRight = 0, statusBarH = 0;
    private View statusScrim;
    private float kbDp = 0f;
    private int traySide = 0;               // 0 bottom, 1 left, 2 right
    private boolean barsShown = true, opened = false, searching = false;
    private int total = 0;
    private int curPage0 = 0;
    private List<MuPdfView.OutlineItem> outline = new ArrayList<>();
    private float density;

    // highlights
    private SharedPreferences uiPrefs;
    private int hlColor = 0, hlStyle = 0;       // last used, remembered between books

    // state reported by the page
    private int uiBack = 0;                     // open sheets / dialogs / shelf / card: Back closes those first
    private boolean popOn = false;              // a floating menu is showing
    private boolean pickerOn = false;
    private boolean hlSub = false;              // the contents sheet is open and wants the annotation list
    private String menuId = null;               // annotation the floating menu belongs to (null: a fresh selection)
    private boolean menuExisting = false;
    private float lastFrac = 0f;
    private long lastScrollPush = 0L, userScrollUntil = 0L;
    private boolean scrollPending = false;
    private boolean searchDone = true;
    private final Map<Integer, Runnable> snackActs = new HashMap<>();
    private int snackSeq = 0;
    private final Map<String, Float> inkWStart = new HashMap<>();
    private MuAnnot stkEditing;                 // sticker editor: the values it started with (restored, then applied as one undo step)
    private String stkNote;
    private int stkColor, stkRgb, stkAlpha;
    private float stkSize;
    private final Map<String, String> thumbCache = new HashMap<>();
    private final Runnable pushLists = new Runnable() {
        @Override public void run() { sendUndo(); sendTicks(); if (hlSub) sendHlList(); }
    };

    // ================================================================= lifecycle
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        Intent in = getIntent();
        path = in.getStringExtra(X_PATH);
        posKey = in.getStringExtra(X_KEY);
        title = in.getStringExtra(X_TITLE);
        if (title == null) title = "PDF";
        ur = "ur".equals(in.getStringExtra(X_LANG));
        startPage0 = Math.max(0, in.getIntExtra(X_PAGE, 1) - 1);
        startFrac = in.getFloatExtra(X_FRAC, 0f);
        String th = in.getStringExtra(X_THEME);
        theme = "night".equals(th) ? 2 : "sepia".equals(th) ? 1 : 0;
        dim = in.getFloatExtra(X_DIM, 0f);
        keepAwake = in.getBooleanExtra(X_AWAKE, false);
        autoHide = in.getBooleanExtra(X_AUTOHIDE, true);
        int[] m = in.getIntArrayExtra(X_MARKS);
        if (m != null) for (int x : m) if (x > 0) marks.add(x);
        String hj = in.getStringExtra(X_HL);
        if (hj != null) hlJson = hj;
        String hf = in.getStringExtra("highlightsFile");
        if (hf != null) { String t = readFile(new File(hf)); if (t != null) hlJson = t; }
        backupFile = path == null ? null : new File(getFilesDir(), "mu_ink_" + md5(path) + ".json");
        uiPrefs = getSharedPreferences("mu_reader_ui", MODE_PRIVATE);
        hlColor = Math.max(0, Math.min(MuAnnot.FILL.length - 1, uiPrefs.getInt("hlColor", 0)));
        hlStyle = Math.max(0, Math.min(2, uiPrefs.getInt("hlStyle", 0)));
        if (b != null) {   // recreated (rotation, dark-mode switch...): resume where the reader was, not where it started
            startPage0 = Math.max(0, b.getInt("s_page", startPage0 + 1) - 1);
            startFrac = b.getFloat("s_frac", startFrac);
            theme = b.getInt("s_theme", theme);
            dim = b.getFloat("s_dim", dim);
            keepAwake = b.getBoolean("s_awake", keepAwake);
            int[] sm = b.getIntArray("s_marks");
            if (sm != null) { marks.clear(); for (int x : sm) if (x > 0) marks.add(x); }
            String sh = b.getString("s_hl");
            if (sh != null) hlJson = sh;
        }

        Window w = getWindow();
        WindowCompat.setDecorFitsSystemWindows(w, false);
        MainActivity.cutoutEdge(w);
        try { w.setStatusBarColor(statusBarColor()); w.setNavigationBarColor(Color.TRANSPARENT); } catch (Throwable ignored) { }
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (keepAwake) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String bk = readFile(backupFile);
        if (bk != null && !bk.isEmpty()) {              // the last session never finished: its marks are newer than the saved ones
            recovered = b == null && MuAnnot.parse(bk).size() != MuAnnot.parse(hlJson).size();
            hlJson = bk;
        }

        buildUi();
        loadInkPrefs();
        if (b != null) trayManual = !trayAuto && b.getBoolean("s_tray", false);   // rotation: the saved instance wins over the stored preference
        view.setHighlights(MuPdfView.parseHighlights(hlJson));
        applyLook();

        if (path == null || !new File(path).exists()) { finishWith("File not found"); return; }
        view.open(path, null, startPage0, startFrac);
    }

    @Override protected void onResume() {
        super.onResume();
        if (view != null) view.onHostResume();
    }

    @Override protected void onPause() {
        super.onPause();
        saveBackup.run();
        if (view != null && opened && posKey != null) MuPos.put(this, posKey, view.currentPage0() + 1, view.currentFrac(), total);
        publishResult(null);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (view != null && opened) {
            out.putInt("s_page", view.currentPage0() + 1);
            out.putFloat("s_frac", view.currentFrac());
        }
        out.putInt("s_theme", theme);
        out.putFloat("s_dim", dim);
        out.putBoolean("s_awake", keepAwake);
        out.putBoolean("s_tray", trayManual);
        int[] arr = new int[marks.size()]; int i = 0; for (int x : marks) arr[i++] = x;
        out.putIntArray("s_marks", arr);
        String hs = currentHighlightsJson();
        if (hs.length() < 90000) out.putString("s_hl", hs);   // stay well below the Binder limit (backupFile has the rest)
    }

    @Override protected void onDestroy() {
        snackActs.clear();
        if (root != null) { root.removeCallbacks(pushScroll); root.removeCallbacks(pushLists); root.removeCallbacks(saveBackup); }
        if (ui != null) { ui.destroyUi(); ui = null; }
        if (view != null) view.destroy();
        io.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (ui != null && (pickerOn || uiBack > 0)) { ui.back(); return; }
        if (view.ink().active()) { selectTool(MuInk.OFF); return; }
        if (popOn || view.hasSelection()) { toUi("menuHide", "null"); view.clearSelection(); return; }
        if (searching) { toUi("closeSearch", "null"); return; }
        finishWith(null);
    }

    private String currentHighlightsJson() {
        return view != null && opened ? MuPdfView.highlightsToJson(view.highlights()) : hlJson;
    }

    // Remembered so that onPause() (which also publishes the result) cannot overwrite the error with RESULT_OK.
    private String failure;

    private void finishWith(String error) {
        failure = error;
        publishResult(error);
        if (error == null && backupFile != null) {          // final copy: stays on disk until the web layer confirms it saved (dropInkBackup)
            final String j = currentHighlightsJson();
            final File bf = backupFile;
            backupOff = true;                                // older queued writes are skipped, this one always runs last
            try { io.execute(() -> writeFile(bf, j)); } catch (Throwable ignored) { }
        }
        finish();
    }

    private void publishResult(String error) {
        if (error == null) error = failure;
        Intent r = new Intent();
        if (view != null && opened) {
            r.putExtra(X_PAGE, view.currentPage0() + 1);
            r.putExtra(X_FRAC, view.currentFrac());
            r.putExtra(R_TOTAL, total);
        }
        r.putExtra(X_THEME, theme == 2 ? "night" : theme == 1 ? "sepia" : "paper");
        r.putExtra(X_DIM, dim);
        r.putExtra(X_AWAKE, keepAwake);
        int[] arr = new int[marks.size()]; int i = 0; for (int x : marks) arr[i++] = x;
        r.putExtra(X_MARKS, arr);
        String hjOut = currentHighlightsJson();
        if (hjOut.length() < 90000) {
            r.putExtra(X_HL, hjOut);
        } else {
            File of = new File(getCacheDir(), "mu_hl_out.json");
            if (writeFile(of, hjOut)) r.putExtra("highlightsFile", of.getAbsolutePath());
            else if (backupFile != null && writeFile(backupFile, hjOut)) r.putExtra("highlightsFile", backupFile.getAbsolutePath());
        }
        if (backupFile != null) r.putExtra("backup", backupFile.getAbsolutePath());
        if (nextKey != null) { r.putExtra("next", nextKey); r.putExtra("nextMode", nextMode == null ? "here" : nextMode); }
        if (error != null) r.putExtra(R_ERROR, error);
        setResult(error == null ? RESULT_OK : RESULT_CANCELED, r);
    }

    // ================================================================= strings
    private String s(String key) { return str(ur, key); }

    /** Shared with the multi window so both readers speak the same words. */
    static String str(boolean ur, String key) {
        if (ur) {
            switch (key) {
                case "search": return "تلاش کریں";
                case "contents": return "فہرست";
                case "marks": return "نشانیاں";
                case "look": return "ظاہری شکل";
                case "look_s": return "ظاہری";
                case "paper": return "کاغذ";
                case "sepia": return "سیپیا";
                case "night": return "رات";
                case "brightness": return "روشنی";
                case "awake": return "اسکرین جاگتی رکھیں";
                case "tray_pos": return "ٹول بار کی جگہ";
                case "tray_auto": return "ٹول بار ہیڈر کے ساتھ دکھائیں";
                case "tray_auto_hint": return "بند ہونے پر ٹول بار چھپی رہتی ہے۔ اسے ہیڈر کے بٹن سے کھولیں یا بند کریں۔";
                case "tray_btn": return "ٹول بار";
                case "books_s": return "کتابیں";
                case "books_title": return "آپ کی کتابیں";
                case "books_close": return "بند کریں";
                case "books_hint": return "پڑھنے کے لیے کتاب پر ٹیپ کریں";
                case "books_hint_t": return "کتاب پر ٹیپ کریں، یا «ساتھ» دبا کر اسے موجودہ کتاب کے ساتھ کھولیں";
                case "books_open": return "کھولیں";
                case "books_together": return "ساتھ";
                case "books_page": return "صفحہ";
                case "books_none": return "کوئی اور کتاب نہیں ملی۔ لائبریری سے کتاب ڈاؤنلوڈ کریں۔";
                case "tray_bottom": return "نیچے";
                case "tray_left": return "بائیں";
                case "tray_right": return "دائیں";
                case "fit": return "چوڑائی کے مطابق";
                case "jump": return "صفحے پر جائیں";
                case "go": return "جائیں";
                case "cancel": return "منسوخ";
                case "pick_new": return "نیا رنگ";
                case "pick_add": return "شامل کریں";
                case "ok": return "ٹھیک ہے";
                case "pw_title": return "یہ PDF محفوظ ہے";
                case "pw_hint": return "پاس ورڈ";
                case "pw_wrong": return "پاس ورڈ درست نہیں";
                case "nocontents": return "اس کتاب میں فہرست موجود نہیں";
                case "nomarks": return "ابھی کوئی نشانی نہیں لگائی گئی";
                case "added": return "نشانی لگا دی گئی";
                case "removed": return "نشانی ہٹا دی گئی";
                case "noresult": return "کچھ نہیں ملا";
                case "page": return "صفحہ";
                case "pages": return "صفحات";
                case "of": return "از";
                case "loading": return "کھل رہی ہے…";
                case "highlights": return "ہائی لائٹس";
                case "highlight": return "ہائی لائٹ";
                case "underline": return "انڈر لائن";
                case "strike": return "کٹی لکیر";
                case "copy": return "کاپی";
                case "note": return "نوٹ";
                case "share": return "شیئر";
                case "delete": return "حذف";
                case "edit": return "ترمیم";
                case "done": return "مکمل";
                case "undo": return "واپس";
                case "copied": return "کاپی ہو گیا";
                case "hl_saved": return "ہائی لائٹ محفوظ ہو گئی";
                case "hl_deleted": return "ہائی لائٹ حذف ہو گئی";
                case "note_deleted": return "اسٹکر نوٹ حذف ہو گیا";
                case "hl_limit": return "ہائی لائٹس کی حد پوری ہو گئی";
                case "no_text": return "اس صفحے پر منتخب ہونے والا متن نہیں ہے";
                case "no_text_here": return "یہاں متن نہیں ملا، لفظ کے قریب دبائیں";
                case "note_hint": return "اپنا نوٹ یہاں لکھیں…";
                case "sticker": return "اسٹکر نوٹ";
                case "sticker_empty": return "خالی نوٹ";
                case "sticker_hint": return "اسٹکر کو دیر تک دبا کر گھسیٹیں، دو انگلیوں سے چھوٹا بڑا کریں۔ نوٹ دیکھنے کے لیے ٹیپ کریں۔";
                case "no_hl": return "ابھی کوئی ہائی لائٹ نہیں";
                case "no_hl_sub": return "متن والے صفحے پر لفظ کو دبائے رکھیں، اور اسکین صفحات پر قلم کا بٹن استعمال کریں۔ آپ کے نشانات اور نوٹس یہاں جمع ہوں گے۔";
                case "start_hl": return "نشان لگانا شروع کریں";
                case "hl_hint": return "کسی لفظ کو دبائے رکھیں";
                case "all": return "سب";
                case "search_hl": return "ہائی لائٹس میں تلاش";
                case "share_all": return "سب شیئر کریں";
                case "clear_all": return "سب حذف کریں";
                case "clear_q": return "کیا اس کتاب کی تمام ہائی لائٹس حذف کر دی جائیں؟";
                case "goto": return "اس صفحے پر جائیں";
                case "bm_this": return "اس صفحے پر نشانی لگائیں";
                case "search_sel": return "تلاش";
                case "c0": return "پیلا";
                case "c1": return "سبز";
                case "c2": return "نیلا";
                case "c3": return "گلابی";
                case "c4": return "جامنی";
                case "c5": return "نارنجی";
                case "c6": return "سرخ";
                case "c7": return "سیاہ";
                case "tool_marker": return "مارکر";
                case "tool_pen": return "قلم";
                case "tool_eraser": return "مٹائیں";
                case "erase_whole": return "پورا نشان";
                case "erase_free": return "آزاد مٹائیں";
                case "thick": return "موٹائی";
                case "opacity": return "گہرائی";
                case "notes": return "نوٹس";
                case "search_notes": return "نوٹس میں تلاش";
                case "no_notes": return "ابھی کوئی نوٹ نہیں";
                case "no_notes_sub": return "نوٹ کا بٹن دبا کر صفحے پر اسٹکر نوٹ لگائیں، پھر اسے دبا کر لکھیں۔";
                case "add_note": return "نوٹ لگائیں";
                case "clear_q_n": return "کیا اس کتاب کے تمام نوٹس حذف کر دیے جائیں؟";
                case "size": return "سائز";
                case "shape_free": return "آزاد";
                case "shape_line": return "سیدھی لکیر";
                case "shape_box": return "ڈبہ";
                case "snap": return "لائن پر چپکائیں";
                case "tip_flat": return "چپٹی نوک";
                case "tip_round": return "گول نوک";
                case "redo": return "دوبارہ";
                case "ink": return "نشان لگائیں";
                case "drawing": return "نشان";
                case "read": return "پڑھیں";
                case "search_book": return "کتاب میں تلاش کریں";
                case "options": return "آپشنز";
                case "ink_no_line": return "لائن نہیں ملی، آزاد لکیر لگ رہی ہے";
                case "ink_recovered": return "غیر محفوظ شدہ نشانات بحال کر دیے گئے";
                default: return key;
            }
        }
        switch (key) {
            case "search": return "Search";
            case "contents": return "Contents";
            case "marks": return "Bookmarks";
            case "look": return "Appearance";
            case "look_s": return "Look";
            case "paper": return "Paper";
            case "sepia": return "Sepia";
            case "night": return "Night";
            case "brightness": return "Brightness";
            case "awake": return "Keep screen on";
            case "tray_pos": return "Tray position";
            case "tray_auto": return "Show tray with header";
            case "tray_auto_hint": return "When off, the tray stays hidden. Open or close it with the button in the header.";
            case "tray_btn": return "Tools tray";
            case "books_s": return "Books";
            case "books_title": return "Your books";
            case "books_close": return "Close";
            case "books_hint": return "Tap a book to read it here";
            case "books_hint_t": return "Tap a book to read it here, or press Together to open it next to this one";
            case "books_open": return "Open";
            case "books_together": return "Together";
            case "books_page": return "Page";
            case "books_none": return "No other books found. Download one from the Library.";
            case "tray_bottom": return "Bottom";
            case "tray_left": return "Left";
            case "tray_right": return "Right";
            case "fit": return "Fit width";
            case "jump": return "Go to page";
            case "go": return "Go";
            case "cancel": return "Cancel";
            case "pick_new": return "New colour";
            case "pick_add": return "Add";
            case "ok": return "OK";
            case "pw_title": return "This PDF is protected";
            case "pw_hint": return "Password";
            case "pw_wrong": return "Wrong password";
            case "nocontents": return "This book has no table of contents";
            case "nomarks": return "No bookmarks yet";
            case "added": return "Bookmark added";
            case "removed": return "Bookmark removed";
            case "noresult": return "No results";
            case "page": return "Page";
            case "pages": return "pages";
            case "of": return "of";
            case "loading": return "Opening…";
            case "highlights": return "Highlights";
            case "highlight": return "Highlight";
            case "underline": return "Underline";
            case "strike": return "Strikethrough";
            case "copy": return "Copy";
            case "note": return "Note";
            case "share": return "Share";
            case "delete": return "Delete";
            case "edit": return "Edit";
            case "done": return "Done";
            case "undo": return "Undo";
            case "copied": return "Copied";
            case "hl_saved": return "Highlight saved";
            case "hl_deleted": return "Highlight deleted";
            case "note_deleted": return "Note deleted";
            case "hl_limit": return "Highlight limit reached";
            case "no_text": return "No selectable text on this page";
            case "no_text_here": return "No text here — press closer to a word";
            case "note_hint": return "Write your note here…";
            case "sticker": return "Sticky note";
            case "sticker_empty": return "Empty note";
            case "sticker_hint": return "Long-press the note to move it, pinch with two fingers to resize. Tap it to read.";
            case "no_hl": return "No highlights yet";
            case "no_hl_sub": return "On text pages press and hold a word; on scanned pages use the pen button. Your marks and notes will collect here.";
            case "start_hl": return "Start marking up";
            case "hl_hint": return "Press and hold a word";
            case "all": return "All";
            case "search_hl": return "Search highlights";
            case "share_all": return "Share all";
            case "clear_all": return "Delete all";
            case "clear_q": return "Delete all highlights in this book?";
            case "goto": return "Go to page";
            case "bm_this": return "Bookmark this page";
            case "search_sel": return "Search";
            case "c0": return "Yellow";
            case "c1": return "Green";
            case "c2": return "Blue";
            case "c3": return "Pink";
            case "c4": return "Purple";
            case "c5": return "Orange";
            case "c6": return "Red";
            case "c7": return "Black";
            case "tool_marker": return "Marker";
            case "tool_pen": return "Pen";
            case "tool_eraser": return "Eraser";
            case "erase_whole": return "Whole mark";
            case "erase_free": return "Freehand";
            case "thick": return "Thickness";
            case "opacity": return "Opacity";
            case "notes": return "Notes";
            case "search_notes": return "Search notes";
            case "no_notes": return "No notes yet";
            case "no_notes_sub": return "Use the Note button to drop a sticky note on a page, then tap it to write.";
            case "add_note": return "Add a note";
            case "clear_q_n": return "Delete all notes in this book?";
            case "size": return "Size";
            case "shape_free": return "Freehand";
            case "shape_line": return "Straight";
            case "shape_box": return "Box";
            case "snap": return "Snap to line";
            case "tip_flat": return "Flat tip";
            case "tip_round": return "Round tip";
            case "redo": return "Redo";
            case "ink": return "Mark up";
            case "drawing": return "Drawing";
            case "read": return "Read";
            case "search_book": return "Search in this book";
            case "options": return "Options";
            case "ink_no_line": return "No text line found — drawing freely";
            case "ink_recovered": return "Unsaved marks were restored";
            default: return key;
        }
    }

    // ================================================================= UI construction
    private int dp(float v) { return Math.round(v * density); }

    private final Runnable pushScroll = new Runnable() {
        @Override public void run() {
            scrollPending = false;
            lastScrollPush = SystemClock.uptimeMillis();
            if (ui != null) ui.scroll(lastFrac, lastFrac >= 0f && SystemClock.uptimeMillis() < userScrollUntil);
        }
    };

    private void buildUi() {
        root = new FrameLayout(this);
        root.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.setMotionEventSplittingEnabled(false);     // one finger owns the whole gesture: the page keeps its pinch, the UI keeps its sliders
        view = new MuPdfView(this);
        view.setHost(this);
        view.setOnAnnotChanged(this::onAnnotsChanged);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));

        statusScrim = new View(this);
        statusScrim.setClickable(false);
        statusScrim.setFocusable(false);
        statusScrim.setBackgroundColor(statusBarColor());
        statusScrim.setVisibility(View.GONE);
        root.addView(statusScrim, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));

        ui = new MuWebUi(this, this);
        root.addView(ui, new FrameLayout.LayoutParams(-1, -1));
        view.setScrollListener(f -> {
            lastFrac = f;
            long now = SystemClock.uptimeMillis();
            if (now - lastScrollPush >= 30) { root.removeCallbacks(pushScroll); pushScroll.run(); }
            else if (!scrollPending) { scrollPending = true; root.postDelayed(pushScroll, 30); }
        });

        setContentView(root);
        syncSystemBars();

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sb = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets sbPerm = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars());
            int rawStatus = Math.max(sb.top, sbPerm.top);
            if (rawStatus > 0) statusBarH = rawStatus;
            int cutTop = insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top;
            topInset = Math.max(statusBarH, cutTop);
            botInset = sb.bottom; insLeft = sb.left; insRight = sb.right;
            FrameLayout.LayoutParams vl = (FrameLayout.LayoutParams) view.getLayoutParams();
            if (vl.topMargin != 0) { vl.topMargin = 0; view.setLayoutParams(vl); }
            view.setTopPad(Math.max(statusBarH, cutTop));
            updateStatusScrim();
            sendInsets();
            float kb = 0f;
            try {
                if (insets.isVisible(WindowInsetsCompat.Type.ime())) kb = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom / density;
            } catch (Throwable ignored) { }
            if (Math.abs(kb - kbDp) > 0.5f) { kbDp = kb; toUi("kb", String.valueOf(Math.round(kb))); }
            return insets;
        });
    }

    private int statusBarColor() {
        if (theme == 2) return 0xFF0D1117;
        if (theme == 1) return 0xFFEFE6D2;
        return 0xFFFAF7F1;
    }

    private void updateStatusScrim() {
        if (statusScrim == null) return;
        statusScrim.setBackgroundColor(statusBarColor());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) statusScrim.getLayoutParams();
        if (lp.height != statusBarH) { lp.height = statusBarH; statusScrim.setLayoutParams(lp); }
        statusScrim.setVisibility(barsShown && statusBarH > 0 ? View.VISIBLE : View.GONE);
    }

    private void applyLook() {
        view.setLook(theme, dim);
        root.setBackgroundColor(view.backgroundColor());
        try { getWindow().setStatusBarColor(statusBarColor()); } catch (Throwable ignored) { }
        updateStatusScrim();
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (c != null) { c.setAppearanceLightStatusBars(theme != 2); c.setAppearanceLightNavigationBars(theme != 2); }
        sendLook();
    }

    // ================================================================= bridge helpers
    private static JSONObject jo(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Throwable ignored) { }
        return o;
    }

    private static double r5(float f) { return Math.round(f * 100000f) / 100000.0; }

    private void toUi(String name, String json) { if (ui != null) ui.recv(name, json); }

    private void toUi(String name, JSONObject o) { toUi(name, o.toString()); }

    private static String css(int c) { return String.format(Locale.ROOT, "#%06x", c & 0xFFFFFF); }

    private void sendInsets() { toUi("insets", jo("t", r5(topInset / density), "b", r5(botInset / density), "l", r5(insLeft / density), "r", r5(insRight / density))); }

    private void sendLook() { toUi("look", jo("th", theme, "dim", r5(dim), "awake", keepAwake)); }

    private JSONObject inkJson() {
        MuInk k = view.ink();
        return jo("tool", k.tool, "color", k.color, "rgb", k.rgb, "markerShape", k.markerShape, "penShape", k.penShape, "snap", k.snap,
                "flat", k.flat, "eraseMode", k.eraseMode == MuInk.FREEHAND ? 1 : 0, "eraserW", r5(k.eraserW), "markerW", r5(k.markerW), "penW", r5(k.penW),
                "markerAlpha", k.markerAlpha, "penAlpha", k.penAlpha);
    }

    private void sendInk() { toUi("ink", inkJson()); }

    private JSONArray recentJson() {
        JSONArray a = new JSONArray();
        String t = uiPrefs.getString("inkRecent", "");
        if (t != null && !t.isEmpty()) for (String p : t.split(",")) { try { a.put(Integer.parseInt(p.trim())); } catch (Throwable ignored) { } }
        return a;
    }

    private JSONArray marksJson() { JSONArray a = new JSONArray(); for (int p : marks) a.put(p); return a; }

    private void sendMarks() { toUi("marks", marksJson().toString()); }

    private void sendUndo() { toUi("undo", jo("u", view.store().canUndo(), "r", view.store().canRedo())); }

    private void sendTicks() {
        if (!opened) return;
        JSONArray a = new JSONArray();
        try { for (MuAnnot h : view.highlights()) a.put(r5(view.pageFraction(h.page0))); } catch (Throwable ignored) { }
        toUi("ticks", a.toString());
    }

    private void sendPage() { toUi("page", jo("p", curPage0 + 1, "total", total)); }

    private boolean uiLive = false, recoveredPending = false;

    private void sendInit() {
        uiLive = true;
        int pg = opened ? curPage0 : Math.min(startPage0, Math.max(0, total - 1));
        JSONObject o = jo("ur", ur, "title", title, "total", total, "page", pg + 1, "marks", marksJson(), "ink", inkJson(), "recent", recentJson(),
                "books", true, "undo", view.store().canUndo(), "redo", view.store().canRedo(), "land", isLandscape(),
                "stk", jo("def", r5(MuAnnot.STICKER_DEF), "min", r5(MuAnnot.STICKER_MIN), "max", 0.30),
                "dim", r5(dim), "awake", keepAwake,
                "ins", jo("t", r5(topInset / density), "b", r5(botInset / density), "l", r5(insLeft / density), "r", r5(insRight / density)),
                "th", theme, "bars", barsShown, "side", traySide, "auto", trayAuto, "manual", trayManual, "trayOn", trayShown,
                "opened", opened, "frac", r5(lastFrac));
        toUi("init", o);
        if (kbDp > 0) toUi("kb", String.valueOf(Math.round(kbDp)));
        if (opened) { sendOutline(); sendTicks(); maybeRecovered(); }
    }

    private void maybeRecovered() {
        if (recoveredPending && opened && uiLive) { recoveredPending = false; snack(s("ink_recovered"), null, null); }
    }

    private void sendOutline() {
        JSONArray a = new JSONArray();
        for (MuPdfView.OutlineItem it : outline) a.put(jo("t", it.title == null ? "" : it.title, "l", Math.min(it.level, 4), "p", it.page0));
        toUi("outline", a.toString());
    }

    private void snack(String msg, String action, Runnable onAction) {
        int token = 0;
        if (action != null && onAction != null) {
            token = ++snackSeq;
            if (snackActs.size() > 8) snackActs.clear();
            snackActs.put(token, onAction);
        }
        toUi("snack", jo("m", msg, "act", action == null ? "" : action, "token", token));
    }

    private void toast(String m) { snack(m, null, null); }

    // ================================================================= bars
    private void setBars(boolean show) {
        if (barsShown == show) return;
        barsShown = show;
        toUi("bars", jo("on", show));
        updateTray();
        syncSystemBars();
    }

    private boolean isLandscape() { return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE; }

    /** Solid non-transparent status bar & navigation bar follow the reader header (show when bars are shown, hide when reading). */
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

    @Override public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        syncSystemBars();
        if (root != null) root.requestApplyInsets();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) syncSystemBars();
    }

    // ================================================================= MuPdfView.Host
    @Override public void onOpened(int pageCount, boolean hasOutline) {
        opened = true; total = pageCount;
        curPage0 = Math.max(0, Math.min(pageCount - 1, startPage0));
        toUi("opened", jo("total", total));
        sendPage();
        updateTray();
        sendTicks();
        sendUndo();
        if (recovered) { recovered = false; recoveredPending = true; }
        maybeRecovered();
    }

    @Override public void onOutline(List<MuPdfView.OutlineItem> items) {
        outline = items == null ? new ArrayList<MuPdfView.OutlineItem>() : items;
        sendOutline();
    }

    @Override public void onOpenFailed(String message) { finishWith(message == null ? "open failed" : message); }

    @Override public void onNeedPassword(boolean wrongBefore) { toUi("needPw", jo("wrong", wrongBefore)); }

    @Override public void onPageChanged(int page0, int pageTotal) {
        curPage0 = page0;
        total = pageTotal;
        sendPage();
    }

    @Override public void onTap() {
        if (popOn) { hideMenuUi(); return; }
        if (!searching) setBars(!barsShown); else toUi("hideKb", "null");
    }

    @Override public void onUserScroll() {
        userScrollUntil = SystemClock.uptimeMillis() + 1500;
        if (popOn && menuExisting) hideMenuUi();
        if (autoHide && barsShown && !searching) setBars(false);
    }

    @Override public void onSelectionStart() {
        hideMenuUi();
        if (barsShown && !searching) setBars(false);
    }

    @Override public void onSelectionMenu(RectF anchor) {
        if (anchor == null) hideMenuUi(); else showMenu(anchor, null);
    }

    @Override public void onSelectionEnd() { hideMenuUi(); }

    @Override public void onHighlightTap(MuAnnot h, RectF anchor) {
        if (anchor == null) return;
        if (barsShown && !searching) setBars(false);
        showMenu(anchor, h);
    }

    @Override public void onStickerTap(MuAnnot st, RectF anchor) {
        if (popOn && st.id.equals(menuId)) { hideMenuUi(); return; }
        if (anchor == null || st.note == null || st.note.trim().isEmpty()) { openStickerEditor(st, true); return; }
        if (barsShown && !searching) setBars(false);
        showMenu(anchor, st);
    }

    @Override public void onStickerDragStart() { hideMenuUi(); }

    @Override public void onNotice(int code) {
        snack(s(code == MuPdfView.NOTICE_NO_TEXT ? "no_text" : code == MuPdfView.NOTICE_NO_LINE ? "ink_no_line" : "no_text_here"), null, null);
    }

    @Override public void onExternalLink(String uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri))); } catch (Throwable ignored) { }
    }

    // ================================================================= ink (marker / pen / eraser)
    private void loadInkPrefs() {
        MuInk k = view.ink();
        k.color = Math.max(0, Math.min(MuAnnot.FILL.length - 1, uiPrefs.getInt("inkColor", 0)));
        k.rgb = uiPrefs.getInt("inkRgb", 0);
        k.markerShape = Math.max(0, Math.min(2, uiPrefs.getInt("inkShape", 0)));
        k.penShape = Math.max(0, Math.min(2, uiPrefs.getInt("inkShapePen", 0)));
        k.snap = uiPrefs.getBoolean("inkSnap2", false);
        traySide = Math.max(0, Math.min(2, uiPrefs.getInt("traySide", 0)));
        trayAuto = uiPrefs.getBoolean("trayAuto", true);
        trayManual = !trayAuto && uiPrefs.getBoolean("trayManual", false);
        k.eraseMode = uiPrefs.getInt("inkEraseMode", 0) == 1 ? MuInk.FREEHAND : MuInk.WHOLE;
        k.eraserW = Math.max(MuInk.MIN_W, Math.min(MuInk.ERASER_MAX_W, uiPrefs.getFloat("inkEW", 0.05f)));
        k.flat = uiPrefs.getBoolean("inkFlat", true);
        k.markerW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, uiPrefs.getFloat("inkMW", 0.024f)));
        k.penW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, uiPrefs.getFloat("inkPW", 0.006f)));
        k.markerAlpha = Math.max(15, Math.min(100, uiPrefs.getInt("inkMA", 70)));
        k.penAlpha = Math.max(15, Math.min(100, uiPrefs.getInt("inkPA", 100)));
    }

    private void saveInkPrefs() {
        MuInk k = view.ink();
        SharedPreferences.Editor e = uiPrefs.edit();
        e.putInt("inkColor", k.color).putInt("inkRgb", k.rgb).putInt("inkShape", k.markerShape).putInt("inkShapePen", k.penShape).putBoolean("inkSnap2", k.snap).putInt("traySide", traySide).putBoolean("trayAuto", trayAuto).putBoolean("trayManual", trayManual).putBoolean("inkFlat", k.flat)
                .putInt("inkEraseMode", k.eraseMode).putFloat("inkEW", k.eraserW).putFloat("inkMW", k.markerW).putFloat("inkPW", k.penW).putInt("inkMA", k.markerAlpha).putInt("inkPA", k.penAlpha);
        if (k.tool != MuInk.OFF) e.putInt("inkTool", k.tool);
        e.apply();
    }

    private String traySig = "";

    private void updateTray() {
        boolean want = opened && (trayAuto ? ((barsShown && !searching) || view.ink().active()) : (trayManual && !searching));
        trayShown = want;
        sendTray();
    }

    private void sendTray() {
        String sig = trayShown + "|" + traySide + "|" + trayAuto + "|" + trayManual;
        if (sig.equals(traySig)) return;
        traySig = sig;
        toUi("tray", jo("on", trayShown, "side", traySide, "auto", trayAuto, "manual", trayManual));
    }

    private void toggleTray() {
        if (!opened || trayAuto) return;
        trayManual = !trayManual;
        if (!trayManual && view.ink().active()) { view.ink().tool = MuInk.OFF; view.setInkTool(MuInk.OFF); sendInk(); }
        saveInkPrefs();
        updateTray();
    }

    private void selectTool(int tool) {
        view.ink().tool = tool;
        view.setInkTool(tool);
        saveInkPrefs();
        if (tool != MuInk.OFF && !trayAuto && !trayManual) { trayManual = true; saveInkPrefs(); }
        updateTray();
        sendInk();
    }

    /** The page changed the pen settings: copy them into the ink state the PDF view draws with. */
    private void applyInk(JSONObject o) {
        MuInk k = view.ink();
        int oldTool = k.tool;
        k.color = Math.max(0, Math.min(MuAnnot.FILL.length - 1, o.optInt("color", k.color)));
        k.rgb = o.optInt("rgb", k.rgb);
        k.markerShape = Math.max(0, Math.min(2, o.optInt("markerShape", k.markerShape)));
        k.penShape = Math.max(0, Math.min(2, o.optInt("penShape", k.penShape)));
        k.snap = o.optBoolean("snap", k.snap);
        k.flat = o.optBoolean("flat", k.flat);
        k.eraseMode = o.optInt("eraseMode", k.eraseMode == MuInk.FREEHAND ? 1 : 0) == 1 ? MuInk.FREEHAND : MuInk.WHOLE;
        k.eraserW = Math.max(MuInk.MIN_W, Math.min(MuInk.ERASER_MAX_W, (float) o.optDouble("eraserW", k.eraserW)));
        k.markerW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, (float) o.optDouble("markerW", k.markerW)));
        k.penW = Math.max(MuInk.MIN_W, Math.min(MuInk.MAX_W, (float) o.optDouble("penW", k.penW)));
        k.markerAlpha = Math.max(15, Math.min(100, o.optInt("markerAlpha", k.markerAlpha)));
        k.penAlpha = Math.max(15, Math.min(100, o.optInt("penAlpha", k.penAlpha)));
        int tool = o.optInt("tool", oldTool);
        if (tool != oldTool) {
            k.tool = tool;
            view.setInkTool(tool);
            if (tool != MuInk.OFF && !trayAuto && !trayManual) trayManual = true;
            saveInkPrefs();
            updateTray();
        } else {
            saveInkPrefs();
            view.invalidate();
        }
    }

    // ================================================================= book shelf
    /** The web layer writes the list of readable books here (same file the multi window uses). Not referenced by class, so a build without the multi window still compiles. */
    private JSONArray catalogItems() {
        try {
            String t = readFile(new File(getFilesDir(), "multi_catalog.json"));
            if (t == null) return null;
            return new JSONObject(t).optJSONArray("items");
        } catch (Throwable e) { return null; }
    }

    private boolean multiAvailable() {
        try { Class.forName(MuReaderActivity.class.getPackage().getName() + ".MuMultiActivity"); return true; } catch (Throwable e) { return false; }
    }

    private void showBookPicker() {
        if (root == null) return;
        JSONArray arr = catalogItems();
        JSONArray list = new JSONArray();
        String me = posKey == null ? "" : posKey;
        boolean known = false;
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String k = o.optString("k", "");
            if (k.isEmpty()) continue;
            if (k.equals(me)) { known = true; continue; }
            list.put(jo("k", k, "t", o.optString("t", ""), "a", o.optString("a", ""), "pg", o.optInt("pg", 0)));
        }
        pickerOn = true;
        toUi("books", jo("items", list, "together", known && multiAvailable()));
    }

    private volatile Map<String, JSONObject> coverIndex;
    private volatile long coverIndexAt;
    private static final Object COVER_LOCK = new Object();

    @Override public byte[] cover(String key, int widthPx) {
        try {
            synchronized (COVER_LOCK) {
                Map<String, JSONObject> idx = coverIndex;
                if (idx == null || idx.get(key) == null || SystemClock.uptimeMillis() - coverIndexAt > 20000) {
                    idx = new HashMap<>();
                    JSONArray arr = catalogItems();
                    if (arr != null) for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null) idx.put(o.optString("k", ""), o);
                    }
                    coverIndex = idx; coverIndexAt = SystemClock.uptimeMillis();
                }
                JSONObject it = idx.get(key);
                if (it == null) return null;
                Context c = getApplicationContext();
                File f = MuBookPicker.resolve(c, it);
                if (f == null) return null;
                Bitmap b = MuBookPicker.thumb(c, f, widthPx);
                if (b == null || b.isRecycled()) return null;
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(48 * 1024);
                b.compress(Bitmap.CompressFormat.JPEG, 82, bo);
                return bo.toByteArray();
            }
        } catch (Throwable t) { return null; }
    }

    /** Closes this reader exactly like Back (position, marks and drawings go to the web layer) and names the book to open next. */
    private void leaveForBook(String key, String mode) {
        if (key == null || key.isEmpty() || nextKey != null) return;
        nextKey = key;
        nextMode = mode;
        finishWith(null);
    }

    private void onAnnotsChanged() {
        if (root == null) return;
        root.removeCallbacks(saveBackup); root.postDelayed(saveBackup, 1200);
        root.removeCallbacks(pushLists); root.postDelayed(pushLists, 120);
    }

    // ================================================================= bookmarks
    private void toggleMark() {
        if (!opened) return;
        int p = view.currentPage0() + 1;
        if (marks.contains(p)) { marks.remove(p); toast(s("removed")); } else { marks.add(p); toast(s("added")); }
        sendMarks();
    }

    // ================================================================= search
    private void runSearch(String q) {
        searchDone = false;
        view.search(q, (hits, done) -> {
            searchDone = done;
            sendSearch();
            if (done && hits == 0) toast(s("noresult"));
        });
    }

    private void sendSearch() {
        toUi("search", jo("n", view.hitCount(), "i", view.currentHitIndex(), "done", searchDone));
    }

    // ================================================================= highlights / notes
    private List<MuAnnot> sortedHighlights(boolean stickers) {
        List<MuAnnot> l = new ArrayList<>();
        for (MuAnnot h : view.highlights()) if (h.isSticker() == stickers) l.add(h);
        java.util.Collections.sort(l, (a, b) -> a.page0 != b.page0 ? Integer.compare(a.page0, b.page0) : Float.compare(sortY(a), sortY(b)));
        return l;
    }

    private static float sortY(MuAnnot a) {
        if (a.type == MuAnnot.TEXT) return a.rects.length > 1 ? a.rects[1] : 0f;
        return a.pts.length > 1 ? a.pts[1] * 595f : 0f;
    }

    private String inkLabel(MuAnnot a) {
        return s(a.type == MuAnnot.BOX ? "shape_box" : a.marker ? "tool_marker" : "tool_pen");
    }

    private String exportText(List<MuAnnot> list) {
        StringBuilder sb = new StringBuilder();
        boolean notesOnly = !list.isEmpty() && list.get(0).isSticker();
        sb.append(title).append('\n').append(s(notesOnly ? "notes" : "highlights")).append(" (").append(list.size()).append(")\n\n");
        for (MuAnnot h : list) {
            sb.append(s("page")).append(' ').append(h.page0 + 1).append('\n');
            if (h.isInk()) sb.append('[').append(inkLabel(h)).append("]\n");
            else if (h.isSticker()) sb.append('[').append(s("sticker")).append("] ").append(h.note == null ? "" : h.note).append('\n');
            else sb.append('“').append(h.text).append("”\n");
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    private String thumbOf(MuAnnot h) {
        String key = h.id + "|" + h.color + "|" + h.rgb + "|" + h.width + "|" + h.alpha + "|" + h.pts.length + "|" + h.cuts.size() + "|" + theme;
        String hit = thumbCache.get(key);
        if (hit != null) return hit;
        Bitmap b = view.thumb(h, 360, 112);
        if (b == null) return null;
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(16 * 1024);
        b.compress(Bitmap.CompressFormat.JPEG, 72, bo);
        b.recycle();
        String url = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
        if (thumbCache.size() > 160) thumbCache.clear();
        thumbCache.put(key, url);
        return url;
    }

    private JSONObject annotJson(MuAnnot h, boolean withThumb) {
        JSONObject o = jo("id", h.id, "k", h.type, "p", h.page0 + 1, "c", h.color, "rgb", h.rgb, "col", css(h.isSticker() ? h.fillC() : h.inkC()), "s", h.style,
                "text", h.text == null ? "" : h.text, "note", h.note == null ? "" : h.note, "d", h.created, "ink", h.isInk(), "marker", h.marker,
                "a", h.alpha, "z", r5(h.stkSize()), "y", r5(sortY(h)));
        if (withThumb && h.isInk()) { String t = thumbOf(h); if (t != null) try { o.put("thumb", t); } catch (Throwable ignored) { } }
        return o;
    }

    private void sendHlList() {
        JSONArray a = new JSONArray();
        int thumbs = 0;
        for (MuAnnot h : view.highlights()) {
            boolean t = h.isInk() && thumbs < 40;
            if (t) thumbs++;
            a.put(annotJson(h, t));
        }
        toUi("hlList", jo("items", a));
    }

    private String quoteOf(String text, int page0) {
        return '“' + text + '”' + "\n— " + title + ", " + s("page") + ' ' + (page0 + 1);
    }

    private void copyText(String t) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(title, t));
        } catch (Throwable ignored) { }
    }

    private void shareText(String t) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, t);
            startActivity(Intent.createChooser(i, null));
        } catch (Throwable ignored) { }
    }

    /** anchor: a rectangle in the PDF view's pixels -> the page's CSS pixels (the WebView covers the whole window). */
    private JSONArray anchorJson(RectF a) {
        float top = view.getTop();
        JSONArray r = new JSONArray();
        try { r.put(r5(a.left / density)); r.put(r5((a.top + top) / density)); r.put(r5(a.right / density)); r.put(r5((a.bottom + top) / density)); } catch (Throwable ignored) { }
        return r;
    }

    private void showMenu(RectF anchor, MuAnnot existing) {
        if (!opened) return;
        menuId = existing == null ? null : existing.id;
        menuExisting = existing != null;
        JSONObject o;
        if (existing == null) o = jo("kind", "sel", "c", hlColor, "s", hlStyle);
        else if (existing.isSticker()) o = jo("kind", "stk", "id", existing.id, "note", existing.note == null ? "" : existing.note, "fill", css(existing.fillC()));
        else if (existing.isInk()) o = jo("kind", "ink", "id", existing.id, "c", existing.color, "rgb", existing.rgb, "marker", existing.marker, "wp", MuInk.progressOf(existing.width));
        else o = jo("kind", "hl", "id", existing.id, "c", existing.color, "s", existing.style);
        try { o.put("anchor", anchorJson(anchor)); } catch (Throwable ignored) { }
        popOn = true; popAt = System.nanoTime();
        toUi("menu", o);
    }

    private void hideMenuUi() {
        popOn = false; menuId = null; menuExisting = false;
        toUi("menuHide", "null");
    }

    private void pickColor(int ci) {
        hlColor = ci;
        uiPrefs.edit().putInt("hlColor", ci).apply();
        final List<MuAnnot> removed = new ArrayList<>();
        final MuAnnot h = view.commitSelection(ci, hlStyle, removed);
        if (h == null) { snack(s("hl_limit"), null, null); return; }
        snack(s("hl_saved"), s("undo"), () -> {
            view.removeHighlight(h);
            for (MuAnnot o : removed) view.addHighlight(o);
        });
    }

    private void deleteHighlight(final MuAnnot h) {
        view.removeHighlight(h);
        snack(s(h.isSticker() ? "note_deleted" : "hl_deleted"), s("undo"), () -> view.addHighlight(h));
    }

    private void addSticker() {
        if (!opened) return;
        MuAnnot st = view.addStickerAtCenter();
        if (st == null) { snack(s("hl_limit"), null, null); return; }
        snack(s("sticker_hint"), null, null);
    }

    private void openStickerEditor(MuAnnot st, boolean focus) {
        hideMenuUi();
        toUi("openStk", jo("item", annotJson(st, false), "focus", focus));
    }

    private void restoreSticker() {
        if (stkEditing == null) return;
        stkEditing.note = stkNote; stkEditing.color = stkColor; stkEditing.rgb = stkRgb; stkEditing.alpha = stkAlpha; stkEditing.size = stkSize;
    }

    // ================================================================= messages from the page
    @Override public void onMessage(String json) {
        JSONObject o;
        try { o = new JSONObject(json); } catch (Throwable t) { return; }
        String a = o.optString("a", "");
        try { handle(a, o); } catch (Throwable t) { /* a bad message must never take the reader down */ }
    }

    private MuAnnot byId(JSONObject o) { return view.store().byId(o.optString("id", "")); }

    private void handle(String a, final JSONObject o) {
        switch (a) {
            case "hit":
                uiBack = o.optInt("back", 0);
                popOn = o.optBoolean("pop", false) || (popOn && System.nanoTime() - popAt < 250000000L);
                break;
            case "ready": sendInit(); break;
            case "uiReady": break;
            case "close": finishWith(null); break;
            case "trayToggle": toggleTray(); break;
            case "searchOpen":
                if (!opened) break;
                searching = true;
                updateTray();
                if (!barsShown) setBars(true);
                break;
            case "searchClose":
                searching = false;
                updateTray();
                view.clearSearch();
                break;
            case "search": runSearch(o.optString("q", "")); break;
            case "searchNav": view.nextHit(o.optInt("d", 1) < 0 ? -1 : 1); sendSearch(); break;
            case "mark": toggleMark(); break;
            case "markRemove": marks.remove(o.optInt("p", -1)); sendMarks(); break;
            case "goto":
                view.goToPage(o.optInt("p0", 0));
                if (o.optBoolean("hide", false)) setBars(false);
                break;
            case "gotoHl": {
                MuAnnot h = byId(o);
                if (h != null) { setBars(false); view.goToHighlight(h); }
                break;
            }
            case "theme":
                theme = o.has("th") ? Math.max(0, Math.min(2, o.optInt("th"))) : (theme + 1) % 3;
                applyLook();
                if (!o.has("th")) toast(s(theme == 2 ? "night" : theme == 1 ? "sepia" : "paper"));
                break;
            case "dim":
                dim = Math.max(0f, Math.min(0.8f, (float) o.optDouble("v", dim)));
                view.setLook(theme, dim);
                break;
            case "awake":
                keepAwake = o.optBoolean("on", false);
                if (keepAwake) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                break;
            case "trayAuto":
                trayAuto = o.optBoolean("on", true);
                if (trayAuto) trayManual = false;
                else trayManual = trayShown;
                saveInkPrefs();
                updateTray();
                break;
            case "traySide":
                traySide = Math.max(0, Math.min(2, o.optInt("v", 0)));
                saveInkPrefs();
                updateTray();
                break;
            case "fit": view.resetZoom(); break;
            case "lookOpen": toUi("zoom", String.valueOf(r5(view.zoom()))); break;
            case "ink": applyInk(o); break;
            case "recent": {
                JSONArray r = o.optJSONArray("list");
                StringBuilder sb = new StringBuilder();
                if (r != null) for (int i = 0; i < r.length() && i < 12; i++) { if (i > 0) sb.append(','); sb.append(r.optInt(i)); }
                uiPrefs.edit().putString("inkRecent", sb.toString()).apply();
                break;
            }
            case "undo": view.store().undo(); break;
            case "redo": view.store().redo(); break;
            case "note": addSticker(); break;
            case "noteFromList": if (!barsShown) setBars(true); addSticker(); break;
            case "startMark": if (!barsShown) setBars(true); selectTool(MuInk.MARKER); break;
            case "books": showBookPicker(); break;
            case "openBook": leaveForBook(o.optString("k", ""), "together".equals(o.optString("mode", "")) ? "together" : "here"); break;
            case "pickerClosed": pickerOn = false; break;
            case "selCommit": pickColor(Math.max(0, Math.min(MuAnnot.TEXT_COLORS - 1, o.optInt("c", 0)))); break;
            case "selStyle":
                hlStyle = Math.max(0, Math.min(2, o.optInt("s", 0)));
                uiPrefs.edit().putInt("hlStyle", hlStyle).apply();
                break;
            case "selCopy": {
                String t = view.selectionText();
                if (!t.isEmpty()) { copyText(t); toast(s("copied")); }
                view.clearSelection();
                break;
            }
            case "selShare": {
                String t = view.selectionText();
                if (!t.isEmpty()) shareText(quoteOf(t, curPage0));
                view.clearSelection();
                break;
            }
            case "selSearch": {
                String t = view.selectionText().trim();
                view.clearSelection();
                if (!t.isEmpty()) toUi("openSearch", jo("q", t.length() > 120 ? t.substring(0, 120) : t));
                break;
            }
            case "hlColor": {
                final MuAnnot h = byId(o);
                if (h == null) break;
                final int c = Math.max(0, Math.min(MuAnnot.FILL.length - 1, o.optInt("c", 0)));
                if (h.rgb != 0 || h.color != c) view.editHighlight(h, () -> { h.color = c; h.rgb = 0; });
                break;
            }
            case "hlStyle": {
                final MuAnnot h = byId(o);
                if (h == null) break;
                final int st = Math.max(0, Math.min(2, o.optInt("s", 0)));
                if (h.style != st) view.editHighlight(h, () -> h.style = st);
                break;
            }
            case "hlCopy": {
                MuAnnot h = byId(o);
                String t = h == null ? "" : h.isSticker() ? h.note : h.text;
                if (t != null && !t.isEmpty()) { copyText(t); toast(s("copied")); }
                break;
            }
            case "hlShare": {
                MuAnnot h = byId(o);
                if (h == null) break;
                if (h.isSticker()) shareText(h.note == null ? "" : h.note);
                else if (h.isInk()) shareText(title + ", " + s("page") + " " + (h.page0 + 1));
                else shareText(quoteOf(h.text, h.page0));
                break;
            }
            case "hlDelete": {
                MuAnnot h = byId(o);
                if (h != null) deleteHighlight(h);
                break;
            }
            case "inkW": {
                final MuAnnot h = byId(o);
                if (h == null) break;
                String id = h.id;
                if (!inkWStart.containsKey(id)) inkWStart.put(id, h.width);
                final float w = MuInk.widthOf(o.optInt("p", 0));
                h.width = w;
                view.invalidate();
                if (o.optBoolean("fin", false)) {
                    final float start = inkWStart.remove(id);
                    h.width = start;
                    if (Math.abs(w - start) > 0.0001f) view.editHighlight(h, () -> h.width = w);
                    else view.invalidate();
                }
                break;
            }
            case "stkEdit": {
                MuAnnot h = byId(o);
                if (h != null && h.isSticker()) openStickerEditor(h, false);
                break;
            }
            case "stkOpen": {
                MuAnnot h = byId(o);
                if (h == null) break;
                stkEditing = h; stkNote = h.note == null ? "" : h.note; stkColor = h.color; stkRgb = h.rgb; stkAlpha = h.alpha; stkSize = h.size;
                break;
            }
            case "stkLive": {
                MuAnnot h = byId(o);
                if (h == null) break;
                h.color = Math.max(0, Math.min(MuAnnot.FILL.length - 1, o.optInt("c", h.color)));
                h.rgb = o.optInt("rgb", h.rgb);
                h.alpha = Math.max(15, Math.min(100, o.optInt("alpha", h.alpha)));
                h.size = Math.max(MuAnnot.STICKER_MIN, Math.min(MuAnnot.STICKER_MAX, (float) o.optDouble("z", h.stkSize())));
                view.invalidate();
                break;
            }
            case "stkClose": {
                final MuAnnot h = byId(o);
                if (h == null || stkEditing != h) { stkEditing = null; break; }
                restoreSticker();
                stkEditing = null;
                if (o.optBoolean("deleted", false)) { deleteHighlight(h); break; }
                final String nn = o.optString("note", "").trim();
                final int nc = Math.max(0, Math.min(MuAnnot.FILL.length - 1, o.optInt("c", h.color)));
                final int nr = o.optInt("rgb", h.rgb);
                final int na = Math.max(15, Math.min(100, o.optInt("alpha", h.alpha)));
                final float nz = Math.max(MuAnnot.STICKER_MIN, Math.min(MuAnnot.STICKER_MAX, (float) o.optDouble("z", h.stkSize())));
                boolean changed = !nn.equals(h.note == null ? "" : h.note) || nc != h.color || nr != h.rgb || na != h.alpha || Math.abs(nz - h.stkSize()) > 0.0001f;
                if (changed) view.editHighlight(h, () -> { h.note = nn; h.color = nc; h.rgb = nr; h.alpha = na; h.size = nz; });
                else view.refreshHighlights();
                break;
            }
            case "shareAll": {
                List<MuAnnot> l = sortedHighlights(o.optBoolean("notes", false));
                if (!l.isEmpty()) shareText(exportText(l));
                break;
            }
            case "clearAll": {
                final boolean notes = o.optBoolean("notes", false);
                final List<MuAnnot> backup = new ArrayList<>(view.highlights());
                final List<MuAnnot> keep = new ArrayList<>();
                for (MuAnnot h : backup) if (h.isSticker() != notes) keep.add(h);
                view.setHighlights(keep);
                snack(s(notes ? "note_deleted" : "hl_deleted"), s("undo"), () -> view.setHighlights(backup));
                break;
            }
            case "hlList":
                hlSub = o.optBoolean("on", false);
                if (hlSub) sendHlList();
                break;
            case "pw": {
                String pw = o.optString("v", "");
                view.open(path, pw, startPage0, startFrac);
                break;
            }
            case "pwCancel": finishWith(null); break;
            case "scrub": view.scrollToFraction((float) o.optDouble("f", 0)); break;
            case "scrubState": view.setScrubbing(o.optBoolean("on", false)); break;
            case "snackAct": {
                Runnable r = snackActs.remove(o.optInt("token", -1));
                if (r != null) r.run();
                break;
            }
            case "haptic": {
                String k = o.optString("k", "tick");
                int c = "key".equals(k) ? HapticFeedbackConstants.KEYBOARD_TAP : "long".equals(k) ? HapticFeedbackConstants.LONG_PRESS
                        : "tool".equals(k) ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.CLOCK_TICK;
                if (root != null) root.performHapticFeedback(c);
                break;
            }
            case "kb":
                if (o.optBoolean("on", false)) ui.showKeyboard(); else ui.hideKeyboard();
                break;
            default: break;
        }
    }

    private long popAt = 0L;


    private static String readFile(File f) {
        try {
            if (f == null || !f.exists() || f.length() > 8000000L) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) { return null; }
    }

    private static boolean writeFile(File f, String text) {
        try {
            File tmp = new File(f.getPath() + ".tmp");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            return tmp.renameTo(f) || (f.delete() && tmp.renameTo(f));
        } catch (Throwable t) { return false; }
    }

    private static String md5(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Throwable t) { return Integer.toHexString(s.hashCode()); }
    }


    /** Round colour dot; the selected one gets a ring and a tick. */
    static final class Swatch extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private boolean on;

        Swatch(Context c, int color, boolean on) {
            super(c);
            this.color = color;
            this.on = on;
            setClickable(true);
        }

        void setOn(boolean o) { on = o; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(getWidth(), getHeight()) / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            cv.drawCircle(cx, cy, r * (on ? 0.66f : 0.74f), p);
            if (on) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f * d);
                p.setColor(color);
                cv.drawCircle(cx, cy, r - d, p);
                p.setColor(0xFFFFFFFF);
                p.setStrokeWidth(2f * d);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                Path t = new Path();
                t.moveTo(cx - r * 0.24f, cy + r * 0.02f);
                t.lineTo(cx - r * 0.06f, cy + r * 0.2f);
                t.lineTo(cx + r * 0.26f, cy - r * 0.16f);
                cv.drawPath(t, p);
            }
        }
    }

    // ================================================================= icons
    static final class IconView extends View {
        static final int BACK = 0, SEARCH = 1, MARK = 2, LIST = 3, SLIDERS = 4, UP = 5, DOWN = 6,
                PEN = 7, UNDERLINE = 8, STRIKE = 9, COPY = 10, NOTE = 11, SHARE = 12, TRASH = 13, MORE = 14, GOTO = 15,
                MARKER = 16, ERASER = 17, UNDO = 18, REDO = 19, CHECK = 20, POINTER = 21, THEME = 22, OPTIONS = 23, TRAY = 24, LIBRARY = 25, SPLIT = 26;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tmpRect = new RectF();
        private boolean filled = false;
        private float scale = 0.5f;

        IconView(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(2f * c.getResources().getDisplayMetrics().density);
            p.setColor(Color.BLACK);
            setClickable(true);
            setBackgroundResource(android.R.drawable.list_selector_background);
        }

        private boolean fx = false;

        IconView fx() {
            fx = true;
            setBackground(MuFx.ovalRipple(p.getColor()));
            return this;
        }

        @Override public void setPressed(boolean pressed) {
            boolean was = isPressed();
            super.setPressed(pressed);
            if (fx && was != pressed) MuFx.pressScale(this, pressed, MuFx.ICON_SCALE);
        }

        void setColor(int c) { p.setColor(c); if (fx) setBackground(MuFx.ovalRipple(c)); invalidate(); }
        void setFilled(boolean f) { filled = f; invalidate(); }
        void setScale(float s) { scale = s; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()) * scale;
            float u = s / 24f;
            float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
            cv.save();
            cv.translate(ox, oy);
            cv.scale(u, u);
            float sw = p.getStrokeWidth();
            p.setStrokeWidth(2f * getResources().getDisplayMetrics().density / u);
            Path path = new Path();
            switch (kind) {
                case BACK: {
                    boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                    if (rtl) { path.moveTo(9, 5); path.lineTo(16, 12); path.lineTo(9, 19); }
                    else { path.moveTo(15, 5); path.lineTo(8, 12); path.lineTo(15, 19); }
                    cv.drawPath(path, p); break;
                }
                case SEARCH:
                    cv.drawCircle(10.5f, 10.5f, 6.5f, p);
                    cv.drawLine(15.3f, 15.3f, 21f, 21f, p); break;
                case MARK: {
                    path.moveTo(6, 3.5f); path.lineTo(18, 3.5f); path.lineTo(18, 21); path.lineTo(12, 16.5f); path.lineTo(6, 21); path.close();
                    Paint.Style st = p.getStyle();
                    if (filled) p.setStyle(Paint.Style.FILL_AND_STROKE);
                    cv.drawPath(path, p);
                    p.setStyle(st); break;
                }
                case LIST:
                    cv.drawLine(8, 6, 21, 6, p); cv.drawLine(8, 12, 21, 12, p); cv.drawLine(8, 18, 21, 18, p);
                    cv.drawPoint(3.5f, 6, p); cv.drawPoint(3.5f, 12, p); cv.drawPoint(3.5f, 18, p); break;
                case TRAY:
                    tmpRect.set(3.5f, 4f, 20.5f, 20f);
                    cv.drawRoundRect(tmpRect, 4f, 4f, p);
                    cv.drawLine(3.5f, 14.5f, 20.5f, 14.5f, p);
                    cv.drawPoint(8.5f, 17.3f, p); cv.drawPoint(12f, 17.3f, p); cv.drawPoint(15.5f, 17.3f, p); break;
                case SLIDERS: {
                    cv.drawLine(4f, 6.5f, 20f, 6.5f, p); cv.drawLine(4f, 12f, 20f, 12f, p); cv.drawLine(4f, 17.5f, 20f, 17.5f, p);
                    Paint.Style st0 = p.getStyle();
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(9f, 6.5f, 2.2f, p); cv.drawCircle(15.5f, 12f, 2.2f, p); cv.drawCircle(10.5f, 17.5f, 2.2f, p);
                    p.setStyle(st0); break;
                }
                case UP:
                    path.moveTo(6, 15); path.lineTo(12, 9); path.lineTo(18, 15); cv.drawPath(path, p); break;
                case DOWN:
                    path.moveTo(6, 9); path.lineTo(12, 15); path.lineTo(18, 9); cv.drawPath(path, p); break;
                case PEN:
                    path.moveTo(17f, 3.5f); path.lineTo(20.5f, 7f); path.lineTo(9.4f, 17.1f); path.lineTo(4.5f, 18.5f); path.lineTo(5.9f, 13.6f); path.close();
                    cv.drawPath(path, p);
                    cv.drawLine(14.2f, 6.3f, 17.2f, 9.3f, p);
                    cv.drawLine(4f, 21f, 13.5f, 21f, p); break;
                case UNDERLINE:
                    path.moveTo(7f, 4f); path.lineTo(7f, 11f); path.arcTo(new RectF(7f, 6f, 17f, 16f), 180f, -180f); path.lineTo(17f, 4f);
                    cv.drawPath(path, p); cv.drawLine(5f, 20.5f, 19f, 20.5f, p); break;
                case STRIKE:
                    path.moveTo(16f, 7.5f); path.cubicTo(15f, 5f, 9.5f, 4.5f, 8.5f, 8f); path.cubicTo(7.5f, 12f, 16.5f, 11f, 15.5f, 16f);
                    path.cubicTo(14.5f, 19.5f, 8.5f, 19.5f, 7.5f, 16.5f);
                    cv.drawPath(path, p); cv.drawLine(4f, 12f, 20f, 12f, p); break;
                case COPY:
                    tmpRect.set(9f, 9f, 20f, 20f); cv.drawRoundRect(tmpRect, 2.5f, 2.5f, p);
                    path.moveTo(6f, 15f); path.lineTo(6f, 7f); path.quadTo(6f, 5f, 8f, 5f); path.lineTo(15f, 5f); cv.drawPath(path, p); break;
                case NOTE:
                    path.moveTo(5.5f, 3.5f); path.lineTo(18.5f, 3.5f); path.quadTo(20.5f, 3.5f, 20.5f, 5.5f);
                    path.lineTo(20.5f, 14.5f); path.lineTo(15f, 20f); path.lineTo(5.5f, 20f);
                    path.quadTo(3.5f, 20f, 3.5f, 18f); path.lineTo(3.5f, 5.5f); path.quadTo(3.5f, 3.5f, 5.5f, 3.5f); path.close();
                    cv.drawPath(path, p);
                    path.reset(); path.moveTo(14.5f, 20f); path.lineTo(14.5f, 14.5f); path.lineTo(20f, 14.5f); cv.drawPath(path, p);
                    cv.drawLine(7.5f, 8.5f, 16.5f, 8.5f, p); cv.drawLine(7.5f, 12.5f, 13f, 12.5f, p); break;
                case SHARE:
                    cv.drawCircle(18f, 5.5f, 2.6f, p); cv.drawCircle(6f, 12f, 2.6f, p); cv.drawCircle(18f, 18.5f, 2.6f, p);
                    cv.drawLine(8.3f, 10.8f, 15.7f, 6.7f, p); cv.drawLine(8.3f, 13.2f, 15.7f, 17.3f, p); break;
                case TRASH:
                    cv.drawLine(4f, 7f, 20f, 7f, p);
                    path.moveTo(9f, 7f); path.lineTo(9f, 4.5f); path.lineTo(15f, 4.5f); path.lineTo(15f, 7f);
                    path.moveTo(6.5f, 7f); path.lineTo(7.5f, 20f); path.lineTo(16.5f, 20f); path.lineTo(17.5f, 7f);
                    cv.drawPath(path, p); cv.drawLine(10f, 10.5f, 10f, 16.5f, p); cv.drawLine(14f, 10.5f, 14f, 16.5f, p); break;
                case MORE:
                    cv.drawCircle(5f, 12f, 1.3f, p); cv.drawCircle(12f, 12f, 1.3f, p); cv.drawCircle(19f, 12f, 1.3f, p); break;
                case GOTO:
                    path.moveTo(13f, 3.5f); path.lineTo(18f, 3.5f); path.quadTo(20f, 3.5f, 20f, 5.5f);
                    path.lineTo(20f, 18.5f); path.quadTo(20f, 20.5f, 18f, 20.5f); path.lineTo(13f, 20.5f);
                    cv.drawPath(path, p);
                    cv.drawLine(3.5f, 12f, 14.5f, 12f, p);
                    path.reset(); path.moveTo(10.5f, 8f); path.lineTo(14.5f, 12f); path.lineTo(10.5f, 16f); cv.drawPath(path, p); break;
                case MARKER: {
                    path.moveTo(15.2f, 3.4f); path.lineTo(20.6f, 8.8f); path.lineTo(11.8f, 17.6f); path.lineTo(6.4f, 12.2f); path.close();
                    cv.drawPath(path, p);
                    path.reset(); path.moveTo(6.4f, 12.2f); path.lineTo(3.8f, 17.1f); path.lineTo(7.4f, 18.7f); path.lineTo(11.8f, 17.6f);
                    cv.drawPath(path, p);
                    float oldSw = p.getStrokeWidth();
                    p.setStrokeWidth(oldSw * 1.35f);
                    cv.drawLine(4f, 21f, 20f, 21f, p);
                    p.setStrokeWidth(oldSw); break;
                }
                case ERASER:
                    path.moveTo(13.5f, 4.2f); path.lineTo(19.8f, 10.5f); path.lineTo(13.5f, 19.3f); path.lineTo(8.2f, 19.3f); path.lineTo(4.2f, 15.3f); path.lineTo(11f, 6.7f); path.close();
                    cv.drawPath(path, p);
                    cv.drawLine(8.6f, 9.4f, 14.9f, 15.7f, p);
                    cv.drawLine(13f, 19.3f, 20.5f, 19.3f, p); break;
                case UNDO:
                    path.moveTo(9f, 5.5f); path.lineTo(4f, 10.5f); path.lineTo(9f, 15.5f);
                    cv.drawPath(path, p);
                    path.reset();
                    path.moveTo(4.5f, 10.5f); path.lineTo(14f, 10.5f); path.quadTo(19.5f, 10.5f, 19.5f, 16f); path.quadTo(19.5f, 21f, 14f, 21f); path.lineTo(11.5f, 21f);
                    cv.drawPath(path, p); break;
                case REDO:
                    path.moveTo(15f, 5.5f); path.lineTo(20f, 10.5f); path.lineTo(15f, 15.5f);
                    cv.drawPath(path, p);
                    path.reset();
                    path.moveTo(19.5f, 10.5f); path.lineTo(10f, 10.5f); path.quadTo(4.5f, 10.5f, 4.5f, 16f); path.quadTo(4.5f, 21f, 10f, 21f); path.lineTo(12.5f, 21f);
                    cv.drawPath(path, p); break;
                case POINTER:
                    path.moveTo(3f, 6f); path.quadTo(7.5f, 5f, 12f, 7.1f); path.quadTo(16.5f, 5f, 21f, 6f);
                    path.lineTo(21f, 18.5f); path.quadTo(16.5f, 17.5f, 12f, 19.6f); path.quadTo(7.5f, 17.5f, 3f, 18.5f); path.close();
                    cv.drawPath(path, p);
                    cv.drawLine(12f, 7.1f, 12f, 19.6f, p); break;
                case THEME: {
                    cv.drawCircle(12f, 12f, 4.4f, p);
                    cv.drawLine(12f, 3f, 12f, 5f, p); cv.drawLine(12f, 19f, 12f, 21f, p);
                    cv.drawLine(3f, 12f, 5f, 12f, p); cv.drawLine(19f, 12f, 21f, 12f, p);
                    cv.drawLine(5.6f, 5.6f, 7f, 7f, p); cv.drawLine(17f, 17f, 18.4f, 18.4f, p);
                    cv.drawLine(18.4f, 5.6f, 17f, 7f, p); cv.drawLine(7f, 17f, 5.6f, 18.4f, p);
                    Paint.Style st2 = p.getStyle();
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(12f, 7.6f); path.arcTo(new RectF(7.6f, 7.6f, 16.4f, 16.4f), -90f, 180f); path.close();
                    cv.drawPath(path, p);
                    p.setStyle(st2); break;
                }
                case OPTIONS:
                    tmpRect.set(4f, 4f, 10.5f, 10.5f); cv.drawRoundRect(tmpRect, 2f, 2f, p);
                    tmpRect.set(13.5f, 4f, 20f, 10.5f); cv.drawRoundRect(tmpRect, 2f, 2f, p);
                    tmpRect.set(4f, 13.5f, 10.5f, 20f); cv.drawRoundRect(tmpRect, 2f, 2f, p);
                    tmpRect.set(13.5f, 13.5f, 20f, 20f); cv.drawRoundRect(tmpRect, 2f, 2f, p); break;
                case LIBRARY:
                    tmpRect.set(3.5f, 4f, 8.3f, 19f); cv.drawRoundRect(tmpRect, 1.2f, 1.2f, p);
                    tmpRect.set(9.5f, 5.5f, 14.3f, 19f); cv.drawRoundRect(tmpRect, 1.2f, 1.2f, p);
                    path.moveTo(15.8f, 6f); path.lineTo(19.6f, 5.1f); path.lineTo(21.5f, 18.2f); path.lineTo(17.7f, 19.1f); path.close();
                    cv.drawPath(path, p);
                    cv.drawLine(2.5f, 20.8f, 21.5f, 20.8f, p); break;
                case SPLIT:
                    tmpRect.set(3.5f, 4f, 20.5f, 20f); cv.drawRoundRect(tmpRect, 3f, 3f, p);
                    cv.drawLine(12f, 4f, 12f, 20f, p); break;
                case CHECK:
                    path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f);
                    cv.drawPath(path, p); break;
                default: break;
            }
            p.setStrokeWidth(sw);
            cv.restore();
        }
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        MuPdfView.emptyMuPdfStore();
        MuBookPicker.trimMemory(level);
        if (view != null) view.trimMemory(level);
    }
}
