package ak.maktabah.com;

import android.animation.ValueAnimator;
import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Physical hardcover cover component and asynchronous multi-tier cover/thumbnail pipeline
 * for the native Android Library screen.
 *
 * Features:
 * - In-memory LruCache + persistent disk caches (remote covers & PDF page-1 thumbnails)
 * - Generation-tagged async cancellation so fast 120Hz flinging never stalls decoding off-screen items
 * - 6 scholarly typeset cover palettes (matching book-card.css tc-0..tc-5) + embossed mini open-book mark
 * - Synchronized diagonal luminous shimmer skeleton driven by one shared ValueAnimator
 * - RTL/LTR-aware physical hardcover spine crease lighting + soft specular sheen
 * - Inline 2-col brushed antique-gold progress scrim + missing file alert badge + floating more button
 */
final class MuLibCover {

    interface PageCountListener {
        void onPagesDiscovered(String pagesKey, int pages);
    }

    // Matches .tc-0 .. .tc-5 in css/book-card.css
    static final int[][] PALETTES = {
            {0xFF1A6B4F, 0xFF0A3A2B},
            {0xFF1C6570, 0xFF0C3840},
            {0xFF2B4A78, 0xFF132540},
            {0xFF62335F, 0xFF341830},
            {0xFF85562A, 0xFF47290F},
            {0xFF466556, 0xFF22352B}
    };

    static int paletteIndex(String id) {
        if (id == null) return 0;
        long h = 0;
        for (int i = 0; i < id.length(); i++) {
            h = (h * 31L + id.charAt(i)) & 0xFFFFFFFFL;
        }
        return (int) (h % PALETTES.length);
    }

    // ------------------------------------------------------------------
    // Shared Memory Cache + Background Executor
    // ------------------------------------------------------------------
    private static final int MEM_BYTES = (int) Math.min(32L * 1024L * 1024L,
            Math.max(12L * 1024L * 1024L, Runtime.getRuntime().maxMemory() / 8L));

    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(MEM_BYTES) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b == null ? 0 : b.getByteCount();
        }
    };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService PDF_POOL = Executors.newFixedThreadPool(2);
    private static final ExecutorService NET_POOL = Executors.newFixedThreadPool(3);
    private static final Object PDF_LOCK = new Object();

    static void trimMemory(int level) {
        try {
            if (level >= 15) MEM.evictAll();
            else if (level >= 10) MEM.trimToSize(MEM_BYTES / 4);
        } catch (Throwable ignored) { }
    }

    private static String md5Hex(String v) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(v.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(32);
            for (byte x : d) sb.append(String.format(Locale.ROOT, "%02x", x));
            return sb.toString();
        } catch (Throwable e) {
            return Integer.toHexString(v.hashCode()) + "_" + v.length();
        }
    }

    private static Bitmap decodeSampled(File f, int reqW) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            int sample = 1;
            int target = Math.max(120, reqW);
            while ((opts.outWidth / (sample * 2)) >= target) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap loadRemoteCover(Context ctx, String url, int reqW) {
        if (url == null || url.isEmpty()) return null;
        String memKey = "url|" + url + "|" + (reqW <= 160 ? "sm" : "lg");
        Bitmap cached = MEM.get(memKey);
        if (cached != null && !cached.isRecycled()) return cached;

        try {
            Uri u = Uri.parse(url);
            String scheme = u.getScheme();
            if (!"https".equalsIgnoreCase(scheme)) return null;

            File dir = new File(ctx.getCacheDir(), "lib_covers");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, md5Hex(url) + ".img");
            if (!f.isFile() || f.length() == 0) {
                HttpURLConnection conn = null;
                File tmp = new File(dir, f.getName() + ".tmp." + Thread.currentThread().getId());
                try {
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(12000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "Maktabah-Android");
                    int code = conn.getResponseCode();
                    if (code >= 200 && code < 300) {
                        try (InputStream in = conn.getInputStream();
                             FileOutputStream out = new FileOutputStream(tmp)) {
                            byte[] buf = new byte[16384];
                            int n;
                            long total = 0;
                            while ((n = in.read(buf)) > 0) {
                                total += n;
                                if (total > 8L * 1024L * 1024L) {
                                    total = -1;
                                    break;
                                }
                                out.write(buf, 0, n);
                            }
                            if (total > 0) {
                                out.flush();
                                tmp.renameTo(f);
                            } else {
                                tmp.delete();
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    tmp.delete();
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
            if (f.isFile() && f.length() > 0) {
                Bitmap b = decodeSampled(f, reqW);
                if (b != null) {
                    MEM.put(memKey, b);
                    return b;
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static ParcelFileDescriptor openDownloadedPfd(Context ctx, long id) {
        if (id < 0) return null;
        try {
            if (KRDownloadEngine.isOwn(id)) return KRDownloadEngine.open(ctx, id);
            DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            return dm != null ? dm.openDownloadedFile(id) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File downloadedFile(Context ctx, long id) {
        if (id < 0) return null;
        try {
            if (KRDownloadEngine.isOwn(id)) return KRDownloadEngine.publicFile(ctx, id);
            DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return null;
            Cursor c = null;
            try {
                c = dm.query(new DownloadManager.Query().setFilterById(id));
                if (c != null && c.moveToFirst()
                        && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                    String p = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME));
                    if (p != null && !p.isEmpty()) {
                        File f = new File(p);
                        if (f.isFile() && f.length() > 0) {
                            try (FileInputStream probe = new FileInputStream(f)) {
                                if (probe.read() >= 0) return f;
                            }
                        }
                    }
                }
            } finally {
                if (c != null) c.close();
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static final class PdfThumbResult {
        final Bitmap bitmap;
        final int pages;

        PdfThumbResult(Bitmap bitmap, int pages) {
            this.bitmap = bitmap;
            this.pages = pages;
        }
    }

    private static PdfThumbResult loadPdfThumb(Context ctx, String path, long downloadId, String pagesKey, int reqW) {
        int width = Math.max(120, Math.min(360, reqW));
        String resolvedPath = path == null ? "" : path;
        if (resolvedPath.isEmpty() && downloadId >= 0) {
            File df = downloadedFile(ctx, downloadId);
            if (df != null) resolvedPath = df.getAbsolutePath();
        }
        String key = (pagesKey != null && !pagesKey.isEmpty())
                ? pagesKey
                : (!resolvedPath.isEmpty() ? resolvedPath : (downloadId >= 0 ? "dl_" + downloadId : ""));
        if (resolvedPath.isEmpty() && downloadId < 0) return null;

        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        PdfRenderer.Page page = null;
        try {
            File dir = new File(ctx.getCacheDir(), "thumbs");
            if (!dir.exists()) dir.mkdirs();

            File canonFile = null;
            String cacheSeed;
            if (!resolvedPath.isEmpty()) {
                File src = new File(resolvedPath);
                if (!KRDownloaderPlugin.isPdfFile(ctx, src)) return null;
                canonFile = src.getCanonicalFile();
                cacheSeed = key + "|" + canonFile.length() + "|" + canonFile.lastModified();
            } else {
                pfd = openDownloadedPfd(ctx, downloadId);
                if (pfd == null) return null;
                cacheSeed = key + "|dl|" + downloadId + "|" + pfd.getStatSize();
            }

            String memKey = "pdf|" + cacheSeed;
            Bitmap mem = MEM.get(memKey);
            File cached = new File(dir, md5Hex(cacheSeed) + ".jpg");
            File pgFile = new File(dir, cached.getName() + ".pg");
            int pageCount = 0;
            if (pgFile.isFile()) {
                try (FileInputStream in = new FileInputStream(pgFile)) {
                    byte[] b = new byte[24];
                    int n = in.read(b);
                    if (n > 0) pageCount = Integer.parseInt(new String(b, 0, n).trim());
                } catch (Throwable ignored) { }
            }
            if (mem != null && !mem.isRecycled()) {
                return new PdfThumbResult(mem, pageCount);
            }
            if (cached.isFile() && cached.length() > 0) {
                Bitmap b = decodeSampled(cached, width);
                if (b != null) {
                    MEM.put(memKey, b);
                    return new PdfThumbResult(b, pageCount);
                }
            }

            if (pfd == null && canonFile != null) {
                pfd = ParcelFileDescriptor.open(canonFile, ParcelFileDescriptor.MODE_READ_ONLY);
            }
            if (pfd == null) return null;

            // PdfRenderer is not thread-safe across processes/instances on some Android 10 ROMs;
            // serializing the actual render step keeps it rock solid while disk/network stay parallel.
            synchronized (PDF_LOCK) {
                renderer = new PdfRenderer(pfd);
                pageCount = renderer.getPageCount();
                if (pageCount < 1) return null;
                try (FileOutputStream fos = new FileOutputStream(pgFile)) {
                    fos.write(String.valueOf(pageCount).getBytes());
                } catch (Throwable ignored) { }

                page = renderer.openPage(0);
                int pw = Math.max(1, page.getWidth());
                int h = Math.max(1, Math.min(width * 2, Math.round((float) page.getHeight() * width / pw)));
                Bitmap bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                try (FileOutputStream fos = new FileOutputStream(cached)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 78, fos);
                } catch (Throwable ignored) { }
                MEM.put(memKey, bmp);
                return new PdfThumbResult(bmp, pageCount);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (page != null) page.close(); } catch (Throwable ignored) { }
            try { if (renderer != null) renderer.close(); } catch (Throwable ignored) { }
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        }
    }

    // ------------------------------------------------------------------
    // Shared Synchronized Shimmer Engine (1 ValueAnimator for all covers)
    // ------------------------------------------------------------------
    private static final CopyOnWriteArraySet<ShimmerOverlay> ACTIVE_SHIMMERS = new CopyOnWriteArraySet<>();
    private static ValueAnimator shimmerAnim;
    private static float shimmerPhase = 0f;
    private static boolean shimmerPaused = false;

    static void setShimmerPaused(boolean paused) {
        shimmerPaused = paused;
        if (paused) {
            if (shimmerAnim != null && shimmerAnim.isRunning()) shimmerAnim.cancel();
        } else if (!ACTIVE_SHIMMERS.isEmpty()) {
            ensureShimmerRunning();
        }
    }

    private static void registerShimmer(ShimmerOverlay v) {
        ACTIVE_SHIMMERS.add(v);
        if (!shimmerPaused) ensureShimmerRunning();
    }

    private static void unregisterShimmer(ShimmerOverlay v) {
        ACTIVE_SHIMMERS.remove(v);
        if (ACTIVE_SHIMMERS.isEmpty() && shimmerAnim != null) {
            shimmerAnim.cancel();
            shimmerAnim = null;
        }
    }

    private static void ensureShimmerRunning() {
        if (shimmerAnim != null && shimmerAnim.isRunning()) return;
        shimmerAnim = ValueAnimator.ofFloat(0f, 1f);
        shimmerAnim.setDuration(1450L);
        shimmerAnim.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnim.setInterpolator(new LinearInterpolator());
        shimmerAnim.addUpdateListener(a -> {
            shimmerPhase = (float) a.getAnimatedValue();
            for (ShimmerOverlay v : ACTIVE_SHIMMERS) {
                if (v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE && v.getAlpha() > 0.01f) {
                    v.invalidate();
                }
            }
        });
        shimmerAnim.start();
    }

    static final class ShimmerOverlay extends View {
        private boolean dark;
        private boolean mini;
        private boolean rtl;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix waveMatrix = new Matrix();
        private final RectF rf = new RectF();
        private LinearGradient bgGrad;
        private LinearGradient waveGrad;
        private int lastW = -1, lastH = -1;
        private boolean lastDark = false;

        ShimmerOverlay(Context ctx) {
            super(ctx);
        }

        void configure(boolean dark, boolean mini, boolean rtl) {
            boolean changed = (this.dark != dark) || (this.mini != mini) || (this.rtl != rtl);
            this.dark = dark;
            this.mini = mini;
            this.rtl = rtl;
            if (changed) {
                lastW = -1;
                invalidate();
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (getVisibility() == VISIBLE) registerShimmer(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            unregisterShimmer(this);
            super.onDetachedFromWindow();
        }

        @Override
        public void setVisibility(int visibility) {
            super.setVisibility(visibility);
            if (visibility == VISIBLE && isAttachedToWindow()) registerShimmer(this);
            else unregisterShimmer(this);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density;

            if (w != lastW || h != lastH || dark != lastDark) {
                lastW = w;
                lastH = h;
                lastDark = dark;
                bgGrad = new LinearGradient(0, 0, w * 0.7f, h,
                        dark ? 0xFF171F2A : 0xFFEDE7DB,
                        dark ? 0xFF111720 : 0xFFE3DBC9,
                        Shader.TileMode.CLAMP);
                bgPaint.setShader(bgGrad);
                int glow = dark ? 0x26A6CDF5 : 0xADFFFDF8;
                waveGrad = new LinearGradient(0, 0, w * 0.85f, h * 0.25f,
                        new int[]{0x00000000, glow, 0x00000000},
                        new float[]{0.18f, 0.50f, 0.82f},
                        Shader.TileMode.CLAMP);
                wavePaint.setShader(waveGrad);
            }

            c.drawRect(0, 0, w, h, bgPaint);

            // Ghost book spine + cover typography silhouette
            float spineW = (mini ? 7f : 11f) * d;
            barPaint.setColor(dark ? 0x0DFFFFFF : 0x111C1915);
            if (rtl) c.drawRect(w - spineW, 0, w, h, barPaint);
            else c.drawRect(0, 0, spineW, h, barPaint);

            if (!mini) {
                barPaint.setColor(dark ? 0x16FFFFFF : 0x181C1915);
                float cx = w * 0.5f;
                float cy = h * 0.5f;
                float w1 = w * 0.58f;
                float h1 = 7f * d;
                rf.set(cx - w1 * 0.5f, cy - 16f * d, cx + w1 * 0.5f, cy - 16f * d + h1);
                c.drawRoundRect(rf, h1, h1, barPaint);

                float rW = 22f * d;
                float rH = 2f * d;
                rf.set(cx - rW * 0.5f, cy - 1f * d, cx + rW * 0.5f, cy - 1f * d + rH);
                c.drawRoundRect(rf, rH, rH, barPaint);

                float w2 = w * 0.38f;
                float h2 = 5.5f * d;
                rf.set(cx - w2 * 0.5f, cy + 9f * d, cx + w2 * 0.5f, cy + 9f * d + h2);
                c.drawRoundRect(rf, h2, h2, barPaint);
            }

            // Diagonal luminous shimmer sweep
            float span = w * 2.2f;
            float dx = -w * 0.9f + shimmerPhase * span;
            waveMatrix.setTranslate(dx, 0f);
            waveGrad.setLocalMatrix(waveMatrix);
            c.drawRect(0, 0, w, h, wavePaint);
        }
    }

    // ------------------------------------------------------------------
    // Physical Hardcover Cover View (2-Col, 3-Col, Mini List, Detail Sheet)
    // ------------------------------------------------------------------
    static final class CoverView extends FrameLayout {
        static final int MODE_EDITORIAL = 0;
        static final int MODE_GRID = 1;
        static final int MODE_MINI = 2;

        private final float density;
        private int mode = MODE_EDITORIAL;
        private boolean rtl = true;
        private boolean dark = false;
        private boolean fixedAspect = true;

        private final View typesetBg;
        private final LinearLayout typesetBox;
        private final TextView tcTitle;
        private final View tcRule;
        private final TextView tcAuthor;
        private final MuLibIcons.IconView miniBookIcon;
        private final LinearLayout pdfBox;
        private final MuLibIcons.IconView pdfGlyph;
        private final TextView pdfExt;

        private final ImageView image;
        private final ShimmerOverlay shimmer;
        private final LinearLayout scrimProg;
        private final View scrimTrackFill;
        private final TextView scrimPct;
        private final FrameLayout alertBadge;
        private final MuLibIcons.IconView alertIcon;

        private final Paint spinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF borderRect = new RectF();
        private LinearGradient spineGrad;
        private LinearGradient sheenGrad;
        private int lastGradW = -1, lastGradH = -1;
        private boolean lastGradRtl = false;
        private int lastGradMode = -1;

        private final AtomicInteger bindGen = new AtomicInteger(0);
        private float cornerRadiusPx;

        CoverView(Context ctx) {
            super(ctx);
            density = ctx.getResources().getDisplayMetrics().density;
            cornerRadiusPx = dp(11);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), cornerRadiusPx);
                }
            });

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density * 0.9f));

            // 1. Typeset gradient base
            typesetBg = new View(ctx);
            addView(typesetBg, new LayoutParams(-1, -1));

            // 2. Typeset cover text column (for KR books without image)
            typesetBox = new LinearLayout(ctx);
            typesetBox.setOrientation(LinearLayout.VERTICAL);
            typesetBox.setGravity(Gravity.CENTER);
            typesetBox.setPadding(dp(12), dp(14), dp(12), dp(14));

            tcTitle = new TextView(ctx);
            tcTitle.setTextColor(0xFFFFFFFF);
            tcTitle.setGravity(Gravity.CENTER);
            tcTitle.setMaxLines(4);
            tcTitle.setEllipsize(TextUtils.TruncateAt.END);
            tcTitle.setShadowLayer(dp(4), 0, dp(1), 0x45000000);
            typesetBox.addView(tcTitle, new LinearLayout.LayoutParams(-1, -2));

            tcRule = new View(ctx);
            GradientDrawable ruleBg = new GradientDrawable();
            ruleBg.setColor(0x8CFFFFFF);
            ruleBg.setCornerRadius(dp(2));
            tcRule.setBackground(ruleBg);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(24), dp(2));
            rlp.topMargin = dp(7);
            rlp.bottomMargin = dp(6);
            typesetBox.addView(tcRule, rlp);

            tcAuthor = new TextView(ctx);
            tcAuthor.setTextColor(0xD4FFFFFF);
            tcAuthor.setGravity(Gravity.CENTER);
            tcAuthor.setMaxLines(2);
            tcAuthor.setEllipsize(TextUtils.TruncateAt.END);
            typesetBox.addView(tcAuthor, new LinearLayout.LayoutParams(-1, -2));

            addView(typesetBox, new LayoutParams(-1, -1));

            // 2b. Embossed mini open-book mark (for 54dp mini list covers)
            miniBookIcon = new MuLibIcons.IconView(ctx, MuLibIcons.BOOK_OPEN);
            miniBookIcon.setFilled(true);
            miniBookIcon.setColor(0xE0FFFFFF);
            miniBookIcon.setVisibility(GONE);
            addView(miniBookIcon, new LayoutParams(dp(24), dp(24), Gravity.CENTER));

            // 2c. Device PDF fallback placeholder
            pdfBox = new LinearLayout(ctx);
            pdfBox.setOrientation(LinearLayout.VERTICAL);
            pdfBox.setGravity(Gravity.CENTER);
            pdfBox.setVisibility(GONE);
            pdfGlyph = new MuLibIcons.IconView(ctx, MuLibIcons.PDF_DOC);
            pdfBox.addView(pdfGlyph, new LinearLayout.LayoutParams(dp(28), dp(28)));
            pdfExt = new TextView(ctx);
            pdfExt.setText("PDF");
            pdfExt.setTextSize(10f);
            pdfExt.setTypeface(Typeface.DEFAULT_BOLD);
            pdfExt.setLetterSpacing(0.08f);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
            elp.topMargin = dp(4);
            pdfBox.addView(pdfExt, elp);
            addView(pdfBox, new LayoutParams(-1, -1));

            // 3. Cover / PDF thumbnail ImageView
            image = new ImageView(ctx);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setAlpha(0f);
            addView(image, new LayoutParams(-1, -1));

            // 4. Inline bottom scrim + brushed antique-gold progress bar (2-Col Editorial only)
            scrimProg = new LinearLayout(ctx);
            scrimProg.setOrientation(LinearLayout.HORIZONTAL);
            scrimProg.setGravity(Gravity.CENTER_VERTICAL);
            scrimProg.setPadding(dp(10), dp(18), dp(10), dp(8));
            GradientDrawable scrimBg = new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{0xC4080A0E, 0x52080A0E, 0x00080A0E});
            scrimProg.setBackground(scrimBg);
            scrimProg.setVisibility(GONE);

            FrameLayout trackWrap = new FrameLayout(ctx);
            GradientDrawable trackBg = new GradientDrawable();
            trackBg.setColor(0x47FFFFFF);
            trackBg.setCornerRadius(dp(3));
            trackWrap.setBackground(trackBg);
            scrimTrackFill = new View(ctx);
            trackWrap.addView(scrimTrackFill, new FrameLayout.LayoutParams(0, -1));
            LinearLayout.LayoutParams twlp = new LinearLayout.LayoutParams(0, dp(3), 1f);
            scrimProg.addView(trackWrap, twlp);

            scrimPct = new TextView(ctx);
            scrimPct.setTextSize(10.5f);
            scrimPct.setTypeface(Typeface.DEFAULT_BOLD);
            scrimPct.setTextColor(0xEBFFFCF5);
            scrimPct.setShadowLayer(dp(2), 0, dp(1), 0x8C000000);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
            plp.setMarginStart(dp(7));
            scrimProg.addView(scrimPct, plp);
            addView(scrimProg, new LayoutParams(-1, -2, Gravity.BOTTOM));

            // 5. Missing file alert badge (bottom-start)
            alertBadge = new FrameLayout(ctx);
            GradientDrawable abg = new GradientDrawable();
            abg.setShape(GradientDrawable.OVAL);
            abg.setColor(0xE0B42318);
            alertBadge.setBackground(abg);
            alertIcon = new MuLibIcons.IconView(ctx, MuLibIcons.ALERT);
            alertIcon.setColor(0xFFFFFFFF);
            alertBadge.addView(alertIcon, new LayoutParams(dp(15), dp(15), Gravity.CENTER));
            LayoutParams ablp = new LayoutParams(dp(24), dp(24), Gravity.BOTTOM | Gravity.START);
            ablp.setMargins(dp(7), 0, dp(7), dp(7));
            alertBadge.setVisibility(GONE);
            addView(alertBadge, ablp);

            // 6. Per-cover silky shimmer skeleton overlay (on top until cover loads)
            shimmer = new ShimmerOverlay(ctx);
            shimmer.setVisibility(GONE);
            addView(shimmer, new LayoutParams(-1, -1));
        }

        void setFixedAspect(boolean fixed) {
            this.fixedAspect = fixed;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (fixedAspect && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
                int w = MeasureSpec.getSize(widthMeasureSpec);
                int h = Math.round(w * 1.5f); // 2:3 hardcover book ratio
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            } else {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        }

        void configureMode(int mode, boolean dark, boolean rtl) {
            this.mode = mode;
            this.dark = dark;
            this.rtl = rtl;
            if (mode == MODE_EDITORIAL) {
                cornerRadiusPx = dp(11);
                tcTitle.setTextSize(14f);
                tcAuthor.setTextSize(10.5f);
                typesetBox.setPadding(dp(13), dp(14), dp(13), dp(14));
                setElevation(dp(dark ? 5f : 3.5f));
            } else if (mode == MODE_GRID) {
                cornerRadiusPx = dp(8);
                tcTitle.setTextSize(11.5f);
                tcAuthor.setTextSize(9.5f);
                typesetBox.setPadding(dp(8), dp(10), dp(8), dp(10));
                setElevation(dp(dark ? 4f : 2.5f));
            } else {
                cornerRadiusPx = dp(7);
                setElevation(dp(dark ? 3f : 2f));
            }
            shimmer.configure(dark, mode == MODE_MINI, rtl);
            scrimProg.setLayoutDirection(rtl ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            invalidateOutline();
            lastGradW = -1;
            invalidate();
        }

        void bindItem(final MuLibraryView.LibItem item, boolean missing, final int reqW, final PageCountListener pageCb) {
            final int gen = bindGen.incrementAndGet();
            image.animate().cancel();
            shimmer.animate().cancel();
            image.setImageDrawable(null);
            image.setAlpha(0f);

            alertBadge.setVisibility(missing && mode != MODE_MINI ? VISIBLE : GONE);

            // Inline 2-col scrim progress
            if (mode == MODE_EDITORIAL && item.prStarted) {
                scrimProg.setVisibility(VISIBLE);
                int pctInt = Math.round(item.prPct);
                scrimPct.setText(pctInt + "%");
                GradientDrawable fill = new GradientDrawable();
                fill.setCornerRadius(dp(3));
                fill.setColor(item.prDone ? 0xFF6AD2A0 : 0xFFE2C27D);
                scrimTrackFill.setBackground(fill);
                final float frac = Math.max(0.03f, Math.min(1f, item.prPct / 100f));
                scrimTrackFill.post(() -> {
                    View p = (View) scrimTrackFill.getParent();
                    if (p != null && p.getWidth() > 0) {
                        ViewGroup.LayoutParams lp = scrimTrackFill.getLayoutParams();
                        lp.width = Math.max(dp(3), Math.round(p.getWidth() * frac));
                        scrimTrackFill.setLayoutParams(lp);
                    }
                });
            } else {
                scrimProg.setVisibility(GONE);
            }

            // Fallback cover art underneath image
            if (item.isKr) {
                pdfBox.setVisibility(GONE);
                int[] pal = PALETTES[paletteIndex(item.id)];
                GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, pal);
                bg.setStroke(dp(1), 0x26FFFFFF);
                typesetBg.setBackground(bg);

                if (mode == MODE_MINI) {
                    typesetBox.setVisibility(GONE);
                    miniBookIcon.setVisibility(VISIBLE);
                } else {
                    miniBookIcon.setVisibility(GONE);
                    typesetBox.setVisibility(VISIBLE);
                    tcTitle.setText(item.title);
                    MuFonts.apply(tcTitle, item.title, true);
                    tcTitle.setTypeface(tcTitle.getTypeface(), Typeface.BOLD);
                    if (item.author != null && !item.author.isEmpty()) {
                        tcAuthor.setText(item.author);
                        MuFonts.apply(tcAuthor, item.author, false);
                        tcAuthor.setVisibility(VISIBLE);
                        tcRule.setVisibility(VISIBLE);
                    } else {
                        tcAuthor.setVisibility(GONE);
                        tcRule.setVisibility(GONE);
                    }
                }
            } else {
                typesetBox.setVisibility(GONE);
                miniBookIcon.setVisibility(GONE);
                GradientDrawable bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        dark ? new int[]{0xFF1A222D, 0xFF121821} : new int[]{0xFFF4EFE5, 0xFFE8E0D0});
                typesetBg.setBackground(bg);
                pdfBox.setVisibility(VISIBLE);
                int pdfAccent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
                pdfGlyph.setColor(pdfAccent);
                pdfExt.setTextColor(dark ? 0xFF94A1B0 : 0xFF575148);
                pdfExt.setVisibility(mode == MODE_MINI ? GONE : VISIBLE);
            }

            // Fast path: check memory cache synchronously to avoid even 1 frame of shimmer on cached items!
            final boolean hasRemote = item.cover != null && !item.cover.isEmpty();
            final boolean hasPdf = !item.isKr || item.downloadId >= 0;

            if (hasRemote) {
                String memKey = "url|" + item.cover + "|" + (reqW <= 160 ? "sm" : "lg");
                Bitmap hit = MEM.get(memKey);
                if (hit != null && !hit.isRecycled()) {
                    hideShimmerImmediate();
                    image.setImageBitmap(hit);
                    image.setAlpha(1f);
                    return;
                }
            }

            if (!hasRemote && !hasPdf) {
                hideShimmerImmediate();
                return;
            }

            // Show smooth diagonal shimmer while loading asynchronously
            showShimmer();

            final Context appCtx = getContext().getApplicationContext();
            ExecutorService exec = hasRemote ? NET_POOL : PDF_POOL;
            exec.execute(() -> {
                if (bindGen.get() != gen) return;
                Bitmap bmp = null;
                int discoveredPages = 0;

                if (hasRemote) {
                    bmp = loadRemoteCover(appCtx, item.cover, reqW);
                }
                if (bmp == null && bindGen.get() == gen && hasPdf) {
                    PdfThumbResult res = loadPdfThumb(appCtx, item.path, item.downloadId, item.pagesKey, reqW);
                    if (res != null) {
                        bmp = res.bitmap;
                        discoveredPages = res.pages;
                    }
                }

                final Bitmap finalBmp = bmp;
                final int finalPages = discoveredPages;
                MAIN.post(() -> {
                    if (bindGen.get() != gen) return;
                    if (finalPages > 0 && pageCb != null && item.pagesKey != null) {
                        pageCb.onPagesDiscovered(item.pagesKey, finalPages);
                    }
                    if (finalBmp != null && !finalBmp.isRecycled()) {
                        image.setImageBitmap(finalBmp);
                        image.animate().alpha(1f).setDuration(220L)
                                .setInterpolator(new DecelerateInterpolator()).start();
                    }
                    fadeOutShimmer();
                });
            });
        }

        void cancelLoad() {
            bindGen.incrementAndGet();
            image.animate().cancel();
            shimmer.animate().cancel();
            hideShimmerImmediate();
        }

        private void showShimmer() {
            shimmer.animate().cancel();
            shimmer.setAlpha(1f);
            shimmer.setVisibility(VISIBLE);
        }

        private void hideShimmerImmediate() {
            shimmer.animate().cancel();
            shimmer.setAlpha(0f);
            shimmer.setVisibility(GONE);
        }

        private void fadeOutShimmer() {
            if (shimmer.getVisibility() != VISIBLE) return;
            shimmer.animate().alpha(0f).setDuration(240L).withEndAction(() -> {
                if (shimmer.getAlpha() <= 0.02f) shimmer.setVisibility(GONE);
            }).start();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            // Rebuild spine lighting + specular sheen gradients only when geometry/RTL/mode changes
            if (w != lastGradW || h != lastGradH || rtl != lastGradRtl || mode != lastGradMode) {
                lastGradW = w;
                lastGradH = h;
                lastGradRtl = rtl;
                lastGradMode = mode;

                float spineW = dp(mode == MODE_MINI ? 9 : 14);
                int[] colors = {0x33FFFFFF, 0x0AFFFFFF, 0x47000000, 0x24FFFFFF, 0x00000000};
                float[] stops = {0f, 0.24f, 0.42f, 0.54f, 1f};
                if (rtl) {
                    spineGrad = new LinearGradient(w, 0, w - spineW, 0, colors, stops, Shader.TileMode.CLAMP);
                    sheenGrad = new LinearGradient(w, 0, w * 0.45f, h * 0.45f, 0x1EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
                } else {
                    spineGrad = new LinearGradient(0, 0, spineW, 0, colors, stops, Shader.TileMode.CLAMP);
                    sheenGrad = new LinearGradient(0, 0, w * 0.55f, h * 0.45f, 0x1EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
                }
                spinePaint.setShader(spineGrad);
                sheenPaint.setShader(sheenGrad);
            }

            // Physical hardcover spine groove along reading-start edge
            float sw = dp(mode == MODE_MINI ? 9 : 14);
            if (rtl) canvas.drawRect(w - sw, 0, w, h, spinePaint);
            else canvas.drawRect(0, 0, sw, h, spinePaint);

            // Subtle ambient diagonal sheen
            canvas.drawRect(0, 0, w, h, sheenPaint);

            // Hairline crisp outer edge
            borderPaint.setColor(dark ? 0x1AFFFFFF : 0x16000000);
            float half = borderPaint.getStrokeWidth() * 0.5f;
            borderRect.set(half, half, w - half, h - half);
            canvas.drawRoundRect(borderRect, cornerRadiusPx, cornerRadiusPx, borderPaint);
        }

        private int dp(float v) {
            return Math.round(v * density);
        }
    }
}
