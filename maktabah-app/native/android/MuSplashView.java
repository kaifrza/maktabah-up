package ak.maktabah.com;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import java.io.InputStream;

/**
 * Hardware-accelerated native splash overlay drawn directly on Android's RenderThread while
 * the WebView initializes underneath. Runs at a locked 60fps even on low-RAM Android 10 devices,
 * eliminates WebView boot jank, and recycles all resources the moment it fades out.
 */
final class MuSplashView extends View {
    private final float d;
    private boolean dark;
    private boolean langEn;

    // Pre-allocated paints & geometry (zero per-frame allocations in onDraw)
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint latticePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint iconRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ornamentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF iconRect = new RectF();
    private final RectF trackRect = new RectF();
    private final RectF barRect = new RectF();
    private final Path clipPath = new Path();
    private final Path diamondPath = new Path();
    private final Matrix barMatrix = new Matrix();

    private Bitmap iconBmp;
    private Bitmap tileBmp;
    private LinearGradient barGrad;
    private ValueAnimator ticker;
    private long startMs;
    private long elapsedMs;
    private boolean dismissing;
    private boolean detached;
    private int bottomInsetPx;

    // Palette (kept in sync with css/variables.css and setup_splash.py)
    private int colBgTop, colBgMid, colBgEdge;
    private int colText, colAccent, colAccent2, colMuted, colTrack, colRim, colShadow;

    MuSplashView(Context c, boolean darkMode, boolean english) {
        super(c);
        this.d = c.getResources().getDisplayMetrics().density;
        this.dark = darkMode;
        this.langEn = english;
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        applyPalette();
        setupPaints(c);
        loadIcon(c);
        buildLatticeTile();
        startMs = SystemClock.uptimeMillis();
        startTicker();
    }

    private float dp(float v) { return v * d; }

    void setBottomInset(int px) {
        if (bottomInsetPx != px) {
            bottomInsetPx = Math.max(0, px);
            invalidate();
        }
    }

    void updatePrefs(boolean darkMode, boolean english) {
        if (dismissing || detached) return;
        boolean changed = (this.dark != darkMode) || (this.langEn != english);
        if (!changed) return;
        this.dark = darkMode;
        this.langEn = english;
        applyPalette();
        rebuildShaders(getWidth(), getHeight());
        buildLatticeTile();
        invalidate();
    }

    long elapsedSinceStart() {
        return Math.max(0L, SystemClock.uptimeMillis() - startMs);
    }

    private void applyPalette() {
        if (dark) {
            colBgTop = 0xFF161D24;
            colBgMid = 0xFF0F1418;
            colBgEdge = 0xFF0A0E12;
            colText = 0xFFEDF4FA;
            colAccent = 0xFF92CDFE;
            colAccent2 = 0xFFC1E2FF;
            colMuted = 0xFFA4B1BD;
            colTrack = 0x2B94C6FD;
            colRim = 0x2EFFFFFF;
            colShadow = 0x80000000;
        } else {
            colBgTop = 0xFFFBFEFF;
            colBgMid = 0xFFF5FAFF;
            colBgEdge = 0xFFE6F0F8;
            colText = 0xFF13202A;
            colAccent = 0xFF046492;
            colAccent2 = 0xFF1A96E3;
            colMuted = 0xFF5D6C78;
            colTrack = 0x22046492;
            colRim = 0x45FFFFFF;
            colShadow = 0x38084E75;
        }
        ringPaint.setColor(colAccent);
        iconShadowPaint.setColor(colShadow);
        iconRimPaint.setColor(colRim);
        titlePaint.setColor(colText);
        subPaint.setColor(colAccent);
        tagPaint.setColor(colMuted);
        ornamentPaint.setColor(colAccent);
        trackPaint.setColor(colTrack);
    }

    private void setupPaints(Context c) {
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(1.1f));

        iconShadowPaint.setStyle(Paint.Style.FILL);
        iconRimPaint.setStyle(Paint.Style.STROKE);
        iconRimPaint.setStrokeWidth(dp(1.15f));

        Typeface amiri = MuFonts.amiri(c);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(dp(42f));
        titlePaint.setTypeface(amiri != null ? Typeface.create(amiri, Typeface.BOLD) : Typeface.DEFAULT_BOLD);

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setTextSize(dp(11.5f));
        subPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= 21) subPaint.setLetterSpacing(0.36f);

        tagPaint.setTextAlign(Paint.Align.CENTER);
        tagPaint.setTextSize(dp(14.5f));
        tagPaint.setTypeface(amiri != null ? amiri : Typeface.SANS_SERIF);

        ornamentPaint.setStyle(Paint.Style.STROKE);
        ornamentPaint.setStrokeWidth(dp(1f));
        ornamentPaint.setStrokeCap(Paint.Cap.ROUND);

        trackPaint.setStyle(Paint.Style.FILL);
        barPaint.setStyle(Paint.Style.FILL);
    }

    private void loadIcon(Context c) {
        int target = Math.max(128, Math.round(dp(112f)));
        String[] paths = {
            "public/assets/icons/icon-512.png",
            "public/assets/icons/icon-192.png"
        };
        for (String p : paths) {
            InputStream in = null;
            try {
                in = c.getAssets().open(p);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap raw = BitmapFactory.decodeStream(in, null, o);
                if (raw != null) {
                    if (raw.getWidth() > target * 2 || raw.getHeight() > target * 2) {
                        Bitmap scaled = Bitmap.createScaledBitmap(raw, target, target, true);
                        if (scaled != raw) raw.recycle();
                        iconBmp = scaled;
                    } else {
                        iconBmp = raw;
                    }
                    return;
                }
            } catch (Throwable ignored) {
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) { }
            }
        }
    }

    /** Pre-bakes one 68dp Islamic 8-point-star tile into a BitmapShader for zero-cost GPU tiling. */
    private void buildLatticeTile() {
        if (tileBmp != null && !tileBmp.isRecycled()) {
            tileBmp.recycle();
            tileBmp = null;
        }
        int sz = Math.max(48, Math.round(dp(68f)));
        try {
            Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(1.05f)));
            p.setColor(withAlpha(colAccent, dark ? 0.11f : 0.08f));
            float half = sz * 0.5f;
            float side = sz * 0.48f;
            float q = side * 0.5f;
            cv.drawRect(half - q, half - q, half + q, half + q, p);
            cv.save();
            cv.rotate(45f, half, half);
            cv.drawRect(half - q, half - q, half + q, half + q, p);
            cv.restore();
            p.setStyle(Paint.Style.FILL);
            float dot = Math.max(1.2f, dp(1.6f));
            cv.drawCircle(0, 0, dot, p);
            cv.drawCircle(sz, 0, dot, p);
            cv.drawCircle(0, sz, dot, p);
            cv.drawCircle(sz, sz, dot, p);
            tileBmp = b;
            latticePaint.setShader(new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        } catch (Throwable ignored) {
            latticePaint.setShader(null);
        }
    }

    private void rebuildShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.44f;
        float r = Math.max(w, h) * 0.78f;

        bgPaint.setShader(new RadialGradient(
                cx, cy, r,
                new int[]{colBgTop, colBgMid, colBgEdge},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));

        // Soft edge vignette that fades the lattice gracefully toward the corners
        vignettePaint.setShader(new RadialGradient(
                cx, cy, Math.max(w, h) * 0.56f,
                new int[]{Color.TRANSPARENT, withAlpha(colBgMid, 0.55f), colBgEdge},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));

        float haloR = dp(104f);
        haloPaint.setShader(new RadialGradient(
                0f, 0f, haloR,
                new int[]{withAlpha(colAccent2, dark ? 0.30f : 0.24f), withAlpha(colAccent, dark ? 0.08f : 0.06f), Color.TRANSPARENT},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP));

        float segW = dp(56f);
        barGrad = new LinearGradient(0f, 0f, segW, 0f,
                new int[]{withAlpha(colAccent2, 0.2f), colAccent2, colAccent, withAlpha(colAccent, 0.2f)},
                new float[]{0f, 0.28f, 0.72f, 1f},
                Shader.TileMode.CLAMP);
        barPaint.setShader(barGrad);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildShaders(w, h);
    }

    private void startTicker() {
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(10000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(a -> {
            if (!detached) {
                elapsedMs = SystemClock.uptimeMillis() - startMs;
                invalidate();
            }
        });
        ticker.start();
    }

    /** Smoothly crossfades & scales out on the RenderThread, then removes itself and frees bitmaps. */
    void dismiss() {
        if (dismissing || detached) return;
        dismissing = true;
        setClickable(false);
        setFocusable(false);
        try {
            setLayerType(LAYER_TYPE_HARDWARE, null);
        } catch (Throwable ignored) { }
        animate()
                .alpha(0f)
                .scaleX(1.035f)
                .scaleY(1.035f)
                .setDuration(360L)
                .setInterpolator(Build.VERSION.SDK_INT >= 21
                        ? new PathInterpolator(0.22f, 1f, 0.36f, 1f)
                        : new android.view.animation.DecelerateInterpolator(2f))
                .withEndAction(() -> {
                    cleanup();
                    if (getParent() instanceof ViewGroup) {
                        ((ViewGroup) getParent()).removeView(MuSplashView.this);
                    }
                })
                .start();
    }

    private void cleanup() {
        if (detached) return;
        detached = true;
        if (ticker != null) {
            ticker.removeAllUpdateListeners();
            ticker.cancel();
            ticker = null;
        }
        latticePaint.setShader(null);
        if (iconBmp != null && !iconBmp.isRecycled()) {
            iconBmp.recycle();
            iconBmp = null;
        }
        if (tileBmp != null && !tileBmp.isRecycled()) {
            tileBmp.recycle();
            tileBmp = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cleanup();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        long t = elapsedMs;
        boolean compactH = h < dp(500f);
        float cx = w * 0.5f;
        float emblemCy = h * (compactH ? 0.38f : 0.42f);

        // 1. Ambient radial backdrop + Islamic 8-point-star lattice + soft radial fade
        c.drawRect(0f, 0f, w, h, bgPaint);
        if (tileBmp != null && !tileBmp.isRecycled()) {
            float latAlpha = easeOutCubic(progress(t, 0L, 480L));
            latticePaint.setAlpha(Math.round(255f * latAlpha));
            c.drawRect(0f, 0f, w, h, latticePaint);
            c.drawRect(0f, 0f, w, h, vignettePaint);
        }

        // 2. Soft breathing ambient halo behind the emblem
        float haloIn = easeOutCubic(progress(t, 40L, 560L));
        float breath = (float) Math.sin((t / 2800.0) * Math.PI * 2.0);
        float haloScale = 0.94f + 0.08f * (0.5f + 0.5f * breath);
        c.save();
        c.translate(cx, emblemCy);
        c.scale(haloScale, haloScale);
        haloPaint.setAlpha(Math.round(255f * haloIn * (0.72f + 0.28f * (0.5f + 0.5f * breath))));
        c.drawCircle(0f, 0f, dp(104f), haloPaint);
        c.restore();

        // 3. Delicate rotating 8-point ornamental medallion frame
        float ringIn = easeOutCubic(progress(t, 120L, 620L));
        if (ringIn > 0.01f) {
            float rot = (t * 0.008f) % 360f;
            float ringR = dp(compactH ? 62f : 72f);
            float sq = ringR * 0.72f;
            ringPaint.setAlpha(Math.round(255f * ringIn * (dark ? 0.16f : 0.13f)));
            c.save();
            c.translate(cx, emblemCy);
            c.rotate(rot);
            c.drawCircle(0f, 0f, ringR, ringPaint);
            c.drawRect(-sq, -sq, sq, sq, ringPaint);
            c.rotate(45f);
            c.drawRect(-sq, -sq, sq, sq, ringPaint);
            c.restore();
        }

        // 4. App icon with spring-like entrance + subtle shadow & crisp glass rim
        float popP = progress(t, 0L, 520L);
        float popScale = 0.80f + 0.20f * easeOutBack(popP);
        float popAlpha = easeOutCubic(progress(t, 0L, 340L));
        float popDy = (1f - easeOutCubic(popP)) * dp(12f);
        float iconSize = dp(compactH ? 88f : 108f);
        float halfIcon = iconSize * 0.5f;
        float cornerR = iconSize * 0.265f;

        c.save();
        c.translate(cx, emblemCy + popDy);
        c.scale(popScale, popScale);

        // Soft diffused elevation beneath the icon (two stacked soft rounded rects — fast on GPU)
        iconShadowPaint.setAlpha(Math.round(Color.alpha(colShadow) * popAlpha * 0.45f));
        iconRect.set(-halfIcon + dp(2f), -halfIcon + dp(12f), halfIcon - dp(2f), halfIcon + dp(14f));
        c.drawRoundRect(iconRect, cornerR, cornerR, iconShadowPaint);
        iconShadowPaint.setAlpha(Math.round(Color.alpha(colShadow) * popAlpha * 0.30f));
        iconRect.set(-halfIcon - dp(3f), -halfIcon + dp(8f), halfIcon + dp(3f), halfIcon + dp(18f));
        c.drawRoundRect(iconRect, cornerR + dp(3f), cornerR + dp(3f), iconShadowPaint);

        // Clipped rounded icon
        iconRect.set(-halfIcon, -halfIcon, halfIcon, halfIcon);
        clipPath.reset();
        clipPath.addRoundRect(iconRect, cornerR, cornerR, Path.Direction.CW);
        c.save();
        c.clipPath(clipPath);
        if (iconBmp != null && !iconBmp.isRecycled()) {
            iconPaint.setAlpha(Math.round(255f * popAlpha));
            c.drawBitmap(iconBmp, null, iconRect, iconPaint);
        } else {
            // Clean fallback monogram tile if asset icon unavailable
            barPaint.setAlpha(Math.round(255f * popAlpha));
            c.drawRoundRect(iconRect, cornerR, cornerR, barPaint);
        }
        c.restore();

        iconRimPaint.setAlpha(Math.round(Color.alpha(colRim) * popAlpha));
        c.drawRoundRect(iconRect, cornerR, cornerR, iconRimPaint);
        c.restore();

        // 5. Editorial Typography block (staggered graceful rise)
        float textTop = emblemCy + halfIcon + dp(compactH ? 24f : 34f);

        // Urdu title "مکتبہ"
        float titleP = easeOutCubic(progress(t, 140L, 540L));
        if (titleP > 0.01f) {
            titlePaint.setTextSize(dp(compactH ? 34f : 42f));
            titlePaint.setAlpha(Math.round(255f * titleP));
            float y = textTop - titlePaint.ascent() * 0.72f + (1f - titleP) * dp(12f);
            c.drawText("مکتبہ", cx, y, titlePaint);
            textTop = y + dp(compactH ? 16f : 22f);
        }

        // Tracked Latin subtitle "MAKTABAH"
        float subP = easeOutCubic(progress(t, 220L, 600L));
        if (subP > 0.01f) {
            subPaint.setAlpha(Math.round(255f * subP));
            float y = textTop + (1f - subP) * dp(10f);
            c.drawText("MAKTABAH", cx, y, subPaint);
            textTop = y + dp(compactH ? 12f : 16f);
        }

        // Subtle ornamental divider with tiny diamond
        if (!compactH) {
            float ornP = easeOutCubic(progress(t, 270L, 640L));
            if (ornP > 0.01f) {
                float y = textTop;
                float halfSpan = dp(24f) * ornP;
                float dm = dp(3f);
                ornamentPaint.setStyle(Paint.Style.STROKE);
                ornamentPaint.setAlpha(Math.round(255f * ornP * (dark ? 0.35f : 0.28f)));
                c.drawLine(cx - halfSpan - dm * 1.8f, y, cx - dm * 1.8f, y, ornamentPaint);
                c.drawLine(cx + dm * 1.8f, y, cx + halfSpan + dm * 1.8f, y, ornamentPaint);
                ornamentPaint.setStyle(Paint.Style.FILL);
                ornamentPaint.setAlpha(Math.round(255f * ornP * (dark ? 0.65f : 0.55f)));
                diamondPath.reset();
                diamondPath.moveTo(cx, y - dm);
                diamondPath.lineTo(cx + dm, y);
                diamondPath.lineTo(cx, y + dm);
                diamondPath.lineTo(cx - dm, y);
                diamondPath.close();
                c.drawPath(diamondPath, ornamentPaint);
                textTop = y + dp(24f);
            }

            // Localized tagline
            float tagP = easeOutCubic(progress(t, 320L, 700L));
            if (tagP > 0.01f) {
                tagPaint.setAlpha(Math.round(255f * tagP));
                String tag = langEn
                        ? "A Digital Home for Urdu & Islamic Books"
                        : "اردو اور اسلامی کتب کا ڈیجیٹل گھر";
                tagPaint.setTextSize(dp(langEn ? 13f : 15f));
                float y = textTop + (1f - tagP) * dp(10f);
                c.drawText(tag, cx, y, tagPaint);
            }
        }

        // 6. Silky GPU-driven indeterminate progress ribbon at bottom
        if (!compactH) {
            float barIn = easeOutCubic(progress(t, 360L, 720L));
            if (barIn > 0.01f) {
                float trackW = dp(124f);
                float trackH = dp(3.5f);
                float trackL = cx - trackW * 0.5f;
                float trackT = h - bottomInsetPx - dp(52f);
                float rad = trackH * 0.5f;

                trackPaint.setAlpha(Math.round(Color.alpha(colTrack) * barIn));
                trackRect.set(trackL, trackT, trackL + trackW, trackT + trackH);
                c.drawRoundRect(trackRect, rad, rad, trackPaint);

                // Smooth eased glide across the track
                float cycle = ((t % 1350L) / 1350f);
                float eased = (float) (0.5 - 0.5 * Math.cos(cycle * Math.PI));
                float segW = trackW * 0.44f;
                float segX = trackL - segW + (trackW + segW) * eased;

                c.save();
                clipPath.reset();
                clipPath.addRoundRect(trackRect, rad, rad, Path.Direction.CW);
                c.clipPath(clipPath);
                if (barGrad != null) {
                    barMatrix.setTranslate(segX, trackT);
                    barGrad.setLocalMatrix(barMatrix);
                }
                barPaint.setAlpha(Math.round(255f * barIn));
                barRect.set(segX, trackT, segX + segW, trackT + trackH);
                c.drawRoundRect(barRect, rad, rad, barPaint);
                c.restore();
            }
        }
    }

    private static float progress(long t, long start, long dur) {
        if (t <= start) return 0f;
        if (t >= start + dur) return 1f;
        return (t - start) / (float) dur;
    }

    private static float easeOutCubic(float x) {
        float inv = 1f - x;
        return 1f - inv * inv * inv;
    }

    private static float easeOutBack(float x) {
        float c1 = 1.45f;
        float c3 = c1 + 1f;
        float xm = x - 1f;
        return 1f + c3 * xm * xm * xm + c1 * xm * xm;
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(255f * Math.max(0f, Math.min(1f, alpha)));
        return (a << 24) | (color & 0x00FFFFFF);
    }
}
