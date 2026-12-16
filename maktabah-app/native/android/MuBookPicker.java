package com.maktabah.kaif;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen book shelf shown from the reader tray: every book as a cover card in one horizontal row.
 * Tap a card to read that book here, or "Together" to open it next to the current book in the multi window.
 * Covers are the first page of each PDF, drawn one at a time in the background and kept on disk.
 */
final class MuBookPicker extends FrameLayout {
    interface Cb {
        void onOpen(JSONObject item);
        void onTogether(JSONObject item);
        void onClose();
    }

    private static final class Holder {
        JSONObject item;
        FrameLayout wrap;
        LinearLayout card;
        ImageView img;
        TextView ph;
        String path;
        boolean built, loaded, loading;
        int gen;
    }

    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    static void trimMemory(int level) {
        try {
            if (level >= 15) MEM.evictAll();
            else if (level >= 10) MEM.trimToSize(4 * 1024 * 1024);
        } catch (Throwable ignored) { }
    }
    private static final int[][] TONES = {
            {0xFF2F5582, 0xFF3E7EBF}, {0xFF5B3A29, 0xFF8A5A3C}, {0xFF2B3F6B, 0xFF4A66A8}, {0xFF5A2B4D, 0xFF8C4A7A},
            {0xFF3F4B1F, 0xFF6B7F35}, {0xFF6B2B2B, 0xFFA84A4A}, {0xFF1F4F5A, 0xFF3A8497}, {0xFF4A3A1F, 0xFF8A6D2F}};

    private final boolean ur;
    private final boolean together;
    private final Cb cb;
    private final float density;
    private final int fg, sub, accent, onAccent, cardBg;
    private final int cardW, coverH, wrapW;
    private final HorizontalScrollView scroller;
    private final LinearLayout row;
    private final LinearLayout head;
    private final List<Holder> holders = new ArrayList<>();
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private boolean dismissing = false;

    MuBookPicker(Activity a, boolean ur, int theme, List<JSONObject> items, boolean together, int topInset, int botInset, Cb cb) {
        super(a);
        this.ur = ur;
        this.together = together;
        this.cb = cb;
        density = a.getResources().getDisplayMetrics().density;
        setElevation(dp(120));              // above the tray and every other card of the reader
        int bg;
        if (theme == 2) { bg = 0xF50D1117; cardBg = 0xFF161C24; fg = 0xFFEEF3F8; sub = 0xFF94A1B0; accent = 0xFF7CC4FA; onAccent = 0xFF07243A; }
        else if (theme == 1) { bg = 0xF5F1E8D2; cardBg = 0xFFE7DCC2; fg = 0xFF2B2418; sub = 0xFF7A6D55; accent = 0xFF0D4F45; onAccent = 0xFFFFFFFF; }
        else { bg = 0xF5FAF7F1; cardBg = 0xFFF3EDE2; fg = 0xFF1C1915; sub = 0xFF575148; accent = 0xFF0D4F45; onAccent = 0xFFFFFFFF; }
        setBackgroundColor(bg);
        setClickable(true);

        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int below = dp(110) + dp(16);                       // title, author and buttons under the cover + bottom space
        int avail = dm.heightPixels - topInset - botInset - dp(100) - below - dp(24);
        int ch = Math.max(dp(120), Math.min(dp(300), avail));
        int cw = Math.round(ch / 1.42f);
        cw = Math.max(dp(120), Math.min(Math.min(dp(190), Math.round(dm.widthPixels * 0.5f)), cw));
        cardW = cw;
        coverH = Math.round(cw * 1.42f);
        wrapW = cw + dp(16);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        addView(col, new FrameLayout.LayoutParams(-1, -1));

        // ---- header
        head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        head.setPadding(dp(8), topInset + dp(4), dp(16), 0);
        MuReaderActivity.IconView back = new MuReaderActivity.IconView(a, MuReaderActivity.IconView.BACK).fx();
        back.setColor(fg);
        back.setContentDescription(str("books_close"));
        back.setOnClickListener(v -> dismiss());
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = tv(str("books_title"), 20f, true, fg);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView count = tv(String.valueOf(items.size()), 13f, true, accent);
        count.setGravity(Gravity.CENTER);
        count.setPadding(dp(12), dp(4), dp(12), dp(4));
        count.setBackground(round(blend(cardBg, accent, .14f), 14));
        head.addView(count, new LinearLayout.LayoutParams(-2, -2));
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView hint = tv(str(together ? "books_hint_t" : "books_hint"), 13f, false, sub);
        hint.setPadding(dp(20), dp(6), dp(20), dp(2));
        hint.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        col.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout stage = new FrameLayout(a);
        col.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        scroller = new HorizontalScrollView(a);
        scroller.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int side = Math.max(dp(12), (dm.widthPixels - wrapW) / 2);
        row.setPadding(side, dp(8), side, dp(8));
        scroller.addView(row, new FrameLayout.LayoutParams(-2, -2));
        stage.addView(scroller, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        stage.setPadding(0, 0, 0, botInset + dp(16));

        if (items.isEmpty()) {
            stage.removeView(scroller);
            TextView none = tv(str("books_none"), 15f, false, sub);
            none.setGravity(Gravity.CENTER);
            none.setPadding(dp(32), 0, dp(32), 0);
            stage.addView(none, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        }

        for (int i = 0; i < items.size(); i++) addShell(items.get(i), i);      // empty frames only: the cards are built when they come near the screen

        scroller.setOnScrollChangeListener((v, x, y, ox, oy) -> onScrolled());
        scroller.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> onScrolled());
    }

    // ------------------------------------------------------------------ cards
    /** A cheap empty frame for one book. The card itself is built by build() when it gets close to the screen. */
    private void addShell(JSONObject it, int index) {
        Holder h = new Holder();
        h.item = it;
        h.wrap = new FrameLayout(getContext());
        if (index < 6) {                       // the first cards fly in one after the other (see show())
            h.wrap.setAlpha(0f);
            h.wrap.setTranslationY(dp(40));
        }
        row.addView(h.wrap, new LinearLayout.LayoutParams(wrapW, -2));
        holders.add(h);
    }

    private void build(final Holder h) {
        h.built = true;
        final JSONObject it = h.item;
        final Context a = getContext();
        String t = it.optString("t", "PDF");
        String au = it.optString("a", "");
        int pg = it.optInt("pg", 1);

        h.card = new LinearLayout(a);
        h.card.setOrientation(LinearLayout.VERTICAL);
        h.card.setGravity(Gravity.CENTER_HORIZONTAL);
        h.card.setLayoutDirection(ur ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        FrameLayout cover = new FrameLayout(a);
        int[] tone = TONES[(t.hashCode() & 0x7fffffff) % TONES.length];
        GradientDrawable cbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, tone);
        cbg.setCornerRadius(dp(16));
        cover.setBackground(cbg);
        cover.setClipToOutline(true);
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(16)); }
        });
        cover.setElevation(dp(6));
        cover.setContentDescription(t);
        h.ph = tv(t, 13.5f, true, 0xE6FFFFFF);
        h.ph.setGravity(Gravity.CENTER);
        h.ph.setMaxLines(6);
        h.ph.setEllipsize(TextUtils.TruncateAt.END);
        h.ph.setPadding(dp(12), dp(12), dp(12), dp(12));
        cover.addView(h.ph, new FrameLayout.LayoutParams(-1, -1));
        h.img = new ImageView(a);
        h.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        h.img.setAlpha(0f);
        cover.addView(h.img, new FrameLayout.LayoutParams(-1, -1));
        if (pg > 1) {
            TextView badge = tv(str("books_page") + " " + pg, 10.5f, true, 0xFFFFFFFF);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            badge.setBackground(round(0xB3000000, 10));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            blp.setMargins(dp(8), 0, dp(8), dp(8));
            cover.addView(badge, blp);
        }
        cover.setOnClickListener(v -> cb.onOpen(it));
        MuFx.pressable(cover, .96f);
        h.card.addView(cover, new LinearLayout.LayoutParams(cardW, coverH));

        TextView name = tv(t, 13.5f, true, fg);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(cardW, -2);
        nlp.topMargin = dp(10);
        h.card.addView(name, nlp);
        if (!au.isEmpty()) {
            TextView by = tv(au, 11.5f, false, sub);
            by.setSingleLine(true);
            by.setEllipsize(TextUtils.TruncateAt.END);
            by.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(cardW, -2);
            alp.topMargin = dp(2);
            h.card.addView(by, alp);
        }

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView open = tv(str("books_open"), 12f, true, onAccent);
        open.setGravity(Gravity.CENTER);
        open.setBackground(round(accent, 18));
        open.setSingleLine(true);
        open.setOnClickListener(v -> cb.onOpen(it));
        MuFx.pressable(open, .94f);
        btns.addView(open, new LinearLayout.LayoutParams(0, dp(36), 1f));
        if (together) {
            LinearLayout tg = new LinearLayout(a);
            tg.setOrientation(LinearLayout.HORIZONTAL);
            tg.setGravity(Gravity.CENTER);
            GradientDrawable tb = round(0x00000000, 18);
            tb.setStroke(dp(1) + 1, accent);
            tg.setBackground(tb);
            tg.setContentDescription(str("books_together"));
            MuReaderActivity.IconView ic = new MuReaderActivity.IconView(a, MuReaderActivity.IconView.SPLIT);
            ic.setClickable(false);
            ic.setBackground(null);
            ic.setScale(.95f);
            ic.setColor(accent);
            tg.addView(ic, new LinearLayout.LayoutParams(dp(16), dp(16)));
            TextView tt = tv(str("books_together"), 12f, true, accent);
            tt.setSingleLine(true);
            tt.setPadding(dp(4), 0, 0, 0);
            tg.addView(tt, new LinearLayout.LayoutParams(-2, -2));
            tg.setOnClickListener(v -> cb.onTogether(it));
            MuFx.pressable(tg, .94f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            tlp.setMarginStart(dp(6));
            btns.addView(tg, tlp);
        }
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(cardW, -2);
        blp2.topMargin = dp(10);
        h.card.addView(btns, blp2);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2);
        clp.setMargins(dp(8), dp(4), dp(8), dp(10));
        h.wrap.addView(h.card, clp);
    }

    // ------------------------------------------------------------------ show / hide
    void show() {
        setAlpha(0f);
        animate().alpha(1f).setDuration(220).start();
        head.setTranslationY(-dp(18));
        head.animate().translationY(0f).setDuration(320).setInterpolator(new DecelerateInterpolator()).start();
        for (int i = 0; i < holders.size() && i < 6; i++) {
            holders.get(i).wrap.animate().alpha(1f).translationY(0f).setStartDelay(90L + i * 60L).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }

    void dismiss() {
        if (dismissing) return;
        dismissing = true;
        animate().alpha(0f).setDuration(180).withEndAction(() -> {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(MuBookPicker.this);
            cb.onClose();
        }).start();
    }

    boolean isDismissing() { return dismissing; }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------ scroll effect + lazy covers
    private void onScrolled() {
        int w = scroller.getWidth();
        if (w <= 0) return;
        int sx = scroller.getScrollX();
        float cx = sx + w / 2f;
        int budget = 3;                        // build a few cards per pass so opening the shelf never stalls
        boolean more = false;
        for (Holder h : holders) {
            float left = h.wrap.getLeft() - sx;
            if (!h.built) {
                if (!(left + wrapW > -2f * wrapW && left < w + 2f * wrapW)) continue;
                if (budget-- <= 0) { more = true; continue; }
                build(h);
            }
            float c = h.wrap.getLeft() + h.wrap.getWidth() / 2f;
            float d = Math.min(1f, Math.abs(c - cx) / (w * 0.6f));
            float s = 1f - 0.12f * d;
            h.card.setScaleX(s);
            h.card.setScaleY(s);
            h.card.setAlpha(1f - 0.4f * d);
            if (left + wrapW > -2f * wrapW && left < w + 2f * wrapW) request(h);
            else if (h.loaded && (left + wrapW < -5f * wrapW || left > w + 5f * wrapW)) clear(h);
        }
        if (more) post(() -> onScrolled());
    }

    private void request(final Holder h) {
        if (h.loaded || h.loading) return;
        h.loading = true;
        final int g = ++h.gen;
        final Context c = getContext().getApplicationContext();
        try {
            pool.execute(() -> {
                Bitmap bmp = null;
                try {
                    if (h.path == null) {
                        File f = resolve(c, h.item);
                        h.path = f == null ? "" : f.getAbsolutePath();
                    }
                    if (!h.path.isEmpty()) bmp = thumb(c, new File(h.path), cardW);
                } catch (Throwable ignored) { }
                final Bitmap res = bmp;
                post(() -> {
                    if (h.gen != g) return;
                    h.loading = false;
                    h.loaded = true;
                    if (res == null) return;
                    h.img.setImageBitmap(res);
                    h.img.animate().alpha(1f).setDuration(260).start();
                    h.ph.animate().alpha(0f).setDuration(260).start();
                });
            });
        } catch (Throwable e) {
            h.loading = false;
        }
    }

    private void clear(Holder h) {
        h.gen++;
        h.loading = false;
        h.loaded = false;
        h.img.animate().cancel();
        h.ph.animate().cancel();
        h.img.setImageDrawable(null);
        h.img.setAlpha(0f);
        h.ph.setAlpha(1f);
    }

    // ------------------------------------------------------------------ files + covers
    static File resolve(Context c, JSONObject it) {
        try {
            String p = it.optString("p", "");
            if (!p.isEmpty()) { File f = new File(p); return f.isFile() ? f : null; }
            long id = it.optLong("id", -1);
            if (id < 0) return null;
            if (KRDownloadEngine.isOwn(id)) return KRDownloadEngine.publicFile(c, id);
            return legacyFile(c, id);
        } catch (Throwable e) {
            return null;
        }
    }

    private static File legacyFile(Context c, long id) {
        Cursor q = null;
        try {
            DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
            q = dm.query(new DownloadManager.Query().setFilterById(id));
            if (q != null && q.moveToFirst()
                    && q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                String p = q.getString(q.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME));
                if (p != null && !p.isEmpty()) {
                    File f = new File(p);
                    if (f.isFile() && f.length() > 0) {
                        try (FileInputStream probe = new FileInputStream(f)) { if (probe.read() >= 0) return f; }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (q != null) q.close();
        }
        return null;
    }

    static Bitmap thumb(Context c, File f, int width) {
        String key = f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified() + "|" + width;
        Bitmap m = MEM.get(key);
        if (m != null) return m;
        File dir = new File(c.getCacheDir(), "mu_picker");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File cf = new File(dir, md5(key) + ".jpg");
        if (cf.isFile() && cf.length() > 0) {
            Bitmap b = BitmapFactory.decodeFile(cf.getAbsolutePath());
            if (b != null) { MEM.put(key, b); return b; }
        }
        ParcelFileDescriptor pfd = null;
        PdfRenderer r = null;
        PdfRenderer.Page pg = null;
        try {
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            r = new PdfRenderer(pfd);
            if (r.getPageCount() < 1) return null;
            pg = r.openPage(0);
            int pw = Math.max(1, pg.getWidth());
            int h = Math.max(1, Math.min(width * 2, Math.round((float) pg.getHeight() * width / pw)));
            Bitmap b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            try (FileOutputStream o = new FileOutputStream(cf)) { b.compress(Bitmap.CompressFormat.JPEG, 78, o); } catch (Throwable ignored) { }
            MEM.put(key, b);
            return b;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (pg != null) pg.close(); } catch (Throwable ignored) { }
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        }
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Throwable e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    // ------------------------------------------------------------------ small helpers
    private String str(String key) { return MuReaderActivity.str(ur, key); }

    private int dp(float v) { return Math.round(v * density); }

    private TextView tv(CharSequence t, float sp, boolean bold, int color) {
        TextView v = new TextView(getContext());
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        MuFonts.apply(v, t, bold);
        v.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        return v;
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private static int blend(int base, int over, float a) {
        int r = Math.round(Color.red(base) * (1 - a) + Color.red(over) * a);
        int g = Math.round(Color.green(base) * (1 - a) + Color.green(over) * a);
        int b = Math.round(Color.blue(base) * (1 - a) + Color.blue(over) * a);
        return Color.rgb(r, g, b);
    }
}
