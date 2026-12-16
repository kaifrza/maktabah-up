package com.maktabah.kaif;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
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
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Modern, minimal, brand-cohesive native splash screen (v1.32).
 *
 * Matches Maktabah's Warm Scholarly Paper (#FAF7F1 light, Deep Emerald #0D4F45, Antique Gold #9E7B3B)
 * and Midnight Study Slate (#0D1117 dark, Champagne Gold #DFC487) so cold launch -> splash -> home
 * transitions seamlessly with zero color band flash. Renders at 60fps on Canvas with zero allocations
 * in onDraw(), real bundled Amiri typography via MuFonts, and responsive portrait + landscape layout.
 */
final class MuSplashView extends View {

    private final float density;
    private final long startedAt;
    private boolean dark;
    private boolean english;
    private int topInsetPx = 0;
    private int bottomInsetPx = 0;

    // Cohesive Maktabah palette (exact match with MainActivity & css/variables.css)
    private int bgSolid;
    private int inkPrimary;
    private int inkSecondary;
    private int inkMuted;
    private int accentPrimary;
    private int accentGlow;
    private int trackBg;
    private int bismillahColor;

    // Pre-allocated paints (zero allocations inside onDraw)
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bookPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bookShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bismillahPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Typeface amiriReg;
    private final Typeface amiriBold;
    private final Typeface sansMed;
    private final Typeface sansReg;

    // Pre-allocated geometry & shaders
    private final RectF iconRect = new RectF();
    private final RectF iconStrokeRect = new RectF();
    private final RectF shadowRect = new RectF();
    private final RectF trackRect = new RectF();
    private final RectF barRect = new RectF();
    private final Path bookLeft = new Path();
    private final Path bookRight = new Path();
    private final Path bookSpineShadow = new Path();
    private final Matrix barMat = new Matrix();

    private RadialGradient ambientGrad;
    private LinearGradient iconGrad;
    private RadialGradient shadowGrad;
    private LinearGradient barGrad;

    // Cached responsive layout coordinates
    private int cachedW = 0, cachedH = 0;
    private boolean paletteDirty = true;
    private boolean compactLayout = false;
    private boolean showBismillah = true;
    private float centerX;
    private float iconCx, iconCy, iconSize, iconRadius;
    private float bismillahY, titleY, subY, barY, tagY;
    private float barW, barH;

    // Animation state
    private float intro = 0f;
    private float cycle = 0f;
    private ValueAnimator introAnim;
    private ValueAnimator loopAnim;
    private boolean dismissing = false;

    private static final String BISMILLAH = "\u0628\u0650\u0633\u0652\u0645\u0650 \u0627\u0644\u0644\u0651\u0670\u06C1\u0650 \u0627\u0644\u0631\u0651\u064E\u062D\u0652\u0645\u0670\u0646\u0650 \u0627\u0644\u0631\u0651\u064E\u062D\u0650\u06CC\u0652\u0645\u0650";
    private static final String NAME_UR = "\u0645\u06A9\u062A\u0628\u06C1";
    private static final String SUB_EN = "MAKTABAH";
    private static final String TAG_UR = "\u0627\u0631\u062F\u0648 \u0627\u0648\u0631 \u0627\u0633\u0644\u0627\u0645\u06CC \u06A9\u062A\u0628 \u06A9\u0627 \u0688\u06CC\u062C\u06CC\u0679\u0644 \u06AF\u06BE\u0631";
    private static final String TAG_EN = "A Digital Home for Urdu & Islamic Books";

    MuSplashView(Context ctx, boolean dark, boolean english) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.startedAt = SystemClock.uptimeMillis();
        this.dark = dark;
        this.english = english;

        Typeface loadedAmiri = MuFonts.amiri(ctx);
        this.amiriReg = loadedAmiri != null ? loadedAmiri : Typeface.DEFAULT;
        this.amiriBold = loadedAmiri != null
                ? Typeface.create(loadedAmiri, Typeface.BOLD)
                : Typeface.DEFAULT_BOLD;
        this.sansMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        this.sansReg = Typeface.create("sans-serif", Typeface.NORMAL);

        bgPaint.setStyle(Paint.Style.FILL);
        iconFillPaint.setStyle(Paint.Style.FILL);
        iconStrokePaint.setStyle(Paint.Style.STROKE);
        bookPaint.setStyle(Paint.Style.FILL);
        bookShadePaint.setStyle(Paint.Style.FILL);
        trackPaint.setStyle(Paint.Style.FILL);
        barPaint.setStyle(Paint.Style.FILL);

        bismillahPaint.setTextAlign(Paint.Align.CENTER);
        bismillahPaint.setTypeface(amiriReg);

        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTypeface(amiriBold);

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setTypeface(sansMed);
        if (Build.VERSION.SDK_INT >= 21) {
            subPaint.setLetterSpacing(0.30f);
        }

        tagPaint.setTextAlign(Paint.Align.CENTER);

        applyThemeAndLang();
        setClickable(true);
        setFocusable(true);
        startAnimations();
    }

    private float dp(float v) { return v * density; }
    private float sp(float v) { return v * density; }

    private void applyThemeAndLang() {
        if (dark) {
            bgSolid = 0xFF0D1117;
            inkPrimary = 0xFFEEF3F8;
            inkSecondary = 0xFFDFC487;
            inkMuted = 0xFF94A1B0;
            accentPrimary = 0xFFDFC487;
            accentGlow = 0xFF7CC4FA;
            trackBg = 0x26DFC487;
            bismillahColor = 0xFFB8C2CE;
        } else {
            bgSolid = 0xFFFAF7F1;
            inkPrimary = 0xFF1C1915;
            inkSecondary = 0xFF9E7B3B;
            inkMuted = 0xFF575148;
            accentPrimary = 0xFF9E7B3B;
            accentGlow = 0xFF0D4F45;
            trackBg = 0x249E7B3B;
            bismillahColor = 0xFF6B6154;
        }
        bgPaint.setColor(bgSolid);
        bismillahPaint.setColor(bismillahColor);
        titlePaint.setColor(inkPrimary);
        subPaint.setColor(inkSecondary);
        tagPaint.setColor(inkMuted);
        tagPaint.setTypeface(english ? sansReg : amiriReg);
        trackPaint.setColor(trackBg);
        paletteDirty = true;
    }

    void updatePrefs(boolean dark, boolean english) {
        if (this.dark == dark && this.english == english) return;
        this.dark = dark;
        this.english = english;
        applyThemeAndLang();
        invalidate();
    }

    void setInsets(int topPx, int bottomPx) {
        int t = Math.max(0, topPx);
        int b = Math.max(0, bottomPx);
        if (topInsetPx != t || bottomInsetPx != b) {
            topInsetPx = t;
            bottomInsetPx = b;
            paletteDirty = true;
            invalidate();
        }
    }

    void setBottomInset(int px) {
        setInsets(topInsetPx, px);
    }

    long elapsedSinceStart() {
        return Math.max(0L, SystemClock.uptimeMillis() - startedAt);
    }

    private void startAnimations() {
        introAnim = ValueAnimator.ofFloat(0f, 1f);
        introAnim.setDuration(640);
        introAnim.setInterpolator(new DecelerateInterpolator(2.1f));
        introAnim.addUpdateListener(a -> {
            intro = (float) a.getAnimatedValue();
            invalidate();
        });
        introAnim.start();

        loopAnim = ValueAnimator.ofFloat(0f, 1f);
        loopAnim.setDuration(1450);
        loopAnim.setRepeatCount(ValueAnimator.INFINITE);
        loopAnim.setInterpolator(new LinearInterpolator());
        loopAnim.addUpdateListener(a -> {
            cycle = (float) a.getAnimatedValue();
            invalidate();
        });
        loopAnim.start();
    }

    void dismiss() {
        dismiss(null);
    }

    void dismiss(Runnable onDone) {
        if (dismissing) return;
        dismissing = true;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        animate().cancel();
        animate()
                .alpha(0f)
                .scaleX(1.02f)
                .scaleY(1.02f)
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator(1.8f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        stopAnimations();
                        setLayerType(LAYER_TYPE_NONE, null);
                        ViewParent p = getParent();
                        if (p instanceof ViewGroup) ((ViewGroup) p).removeView(MuSplashView.this);
                        if (onDone != null) onDone.run();
                    }
                    @Override public void onAnimationCancel(Animator animation) {
                        stopAnimations();
                        setLayerType(LAYER_TYPE_NONE, null);
                    }
                })
                .start();
    }

    private void stopAnimations() {
        if (introAnim != null) { introAnim.cancel(); introAnim = null; }
        if (loopAnim != null) { loopAnim.cancel(); loopAnim = null; }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimations();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private void rebuildGeometry(int w, int h) {
        cachedW = w;
        cachedH = h;
        paletteDirty = false;

        float safeTop = topInsetPx + dp(16f);
        float safeBot = h - bottomInsetPx - dp(24f);
        float availH = Math.max(dp(220f), safeBot - safeTop);
        compactLayout = availH < dp(420f);
        showBismillah = availH >= dp(440f);

        centerX = w * 0.5f;

        // Typography sizes scale cleanly for compact landscape viewports
        bismillahPaint.setTextSize(sp(15.5f));
        titlePaint.setTextSize(sp(compactLayout ? 33f : 42f));
        subPaint.setTextSize(sp(compactLayout ? 10.5f : 11.5f));
        tagPaint.setTextSize(sp(english ? (compactLayout ? 11.8f : 12.8f) : (compactLayout ? 13.0f : 14.2f)));

        // Hero icon size & clean optical vertical centering
        iconSize = compactLayout ? dp(72f) : dp(90f);
        iconRadius = iconSize * 0.27f;
        iconCx = centerX;

        // Place hero block slightly above optical center (44% of safe band)
        float blockMid = safeTop + availH * (compactLayout ? 0.40f : 0.43f);
        iconCy = blockMid - dp(compactLayout ? 12f : 20f);

        float half = iconSize * 0.5f;
        iconRect.set(iconCx - half, iconCy - half, iconCx + half, iconCy + half);
        float inset = dp(0.75f);
        iconStrokeRect.set(iconRect.left + inset, iconRect.top + inset, iconRect.right - inset, iconRect.bottom - inset);

        // Soft ambient sapphire glow behind the squircle
        float glowR = Math.max(w, h) * (compactLayout ? 0.42f : 0.46f);
        int gCore = withAlpha(accentGlow, dark ? 0.16f : 0.085f);
        int gMid = withAlpha(accentGlow, dark ? 0.05f : 0.025f);
        ambientGrad = new RadialGradient(iconCx, iconCy, glowR,
                new int[]{ gCore, gMid, 0x00000000 },
                new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
        ambientPaint.setShader(ambientGrad);

        // Soft diffused elevation shadow beneath squircle
        float shadowCy = iconCy + dp(10f);
        float shadowR = iconSize * 0.78f;
        shadowRect.set(iconCx - shadowR, shadowCy - shadowR * 0.72f, iconCx + shadowR, shadowCy + shadowR * 0.72f);
        shadowGrad = new RadialGradient(iconCx, shadowCy, shadowR,
                new int[]{ dark ? 0x6E000000 : 0x360D4F45, dark ? 0x24000000 : 0x120D4F45, 0x00000000 },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        shadowPaint.setShader(shadowGrad);

        // Scholarly Emerald (Light) & Midnight Slate-Sapphire (Dark) icon gradient
        iconGrad = new LinearGradient(
                iconRect.left, iconRect.top,
                iconRect.right, iconRect.bottom,
                dark ? new int[]{ 0xFF1B5C78, 0xFF103C54, 0xFF0A2538 }
                     : new int[]{ 0xFF156B5E, 0xFF0D4F45, 0xFF07332C },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        iconFillPaint.setShader(iconGrad);

        // Build crisp geometric Maktabah Open-Book vector mark inside the squircle
        buildOpenBookMark(iconCx, iconCy, iconSize);

        // Bismillah sits comfortably in the upper quiet zone without ever crowding the icon
        bismillahY = Math.max(safeTop + dp(28f), Math.min(iconRect.top - dp(42f), safeTop + availH * 0.14f));

        // Editorial wordmark directly below the icon with clean vertical rhythm
        titleY = iconRect.bottom + dp(compactLayout ? 40f : 50f);
        subY = titleY + dp(compactLayout ? 20f : 24f);

        // Footer anchor: tagline + hairline sapphire loading capsule pinned cleanly near bottom
        barW = Math.min(dp(116f), w * 0.32f);
        barH = dp(2.6f);
        tagY = Math.max(subY + dp(compactLayout ? 26f : 44f), safeBot - dp(compactLayout ? 10f : 18f));
        barY = tagY - dp(compactLayout ? 22f : 28f);
        // Guarantee bar never overlaps subtitle on ultra-short viewports
        float minBarY = subY + dp(14f);
        if (barY < minBarY) {
            barY = minBarY;
            tagY = barY + dp(20f);
        }

        barGrad = new LinearGradient(0f, 0f, barW, 0f,
                new int[]{ 0x00000000, withAlpha(accentPrimary, 0.85f), accentPrimary, withAlpha(accentPrimary, 0.85f), 0x00000000 },
                new float[]{ 0f, 0.28f, 0.50f, 0.72f, 1f }, Shader.TileMode.CLAMP);
        barPaint.setShader(barGrad);
    }

    /**
     * Razor-sharp symmetric geometric Open-Book mark matching Maktabah's launcher icon (icon-512.png).
     */
    private void buildOpenBookMark(float cx, float cy, float size) {
        float u = size * 0.29f;   // half-width of the open book
        float h = size * 0.21f;   // half-height of page
        float topY = cy - h;
        float botY = cy + h * 0.92f;
        float gap = size * 0.020f;
        float dip = size * 0.058f;

        // Left page (curved top & bottom edges tapering gracefully into central spine)
        bookLeft.reset();
        bookLeft.moveTo(cx - gap, topY + dip);
        bookLeft.cubicTo(
                cx - u * 0.36f, topY - dip * 0.35f,
                cx - u * 0.74f, topY - dip * 0.15f,
                cx - u, topY + dip * 0.45f);
        bookLeft.lineTo(cx - u, botY - dip * 0.25f);
        bookLeft.cubicTo(
                cx - u * 0.72f, botY - dip * 0.75f,
                cx - u * 0.34f, botY - dip * 0.60f,
                cx - gap, botY + dip * 0.42f);
        bookLeft.close();

        // Right page (exact horizontal mirror)
        bookRight.reset();
        bookRight.moveTo(cx + gap, topY + dip);
        bookRight.cubicTo(
                cx + u * 0.36f, topY - dip * 0.35f,
                cx + u * 0.74f, topY - dip * 0.15f,
                cx + u, topY + dip * 0.45f);
        bookRight.lineTo(cx + u, botY - dip * 0.25f);
        bookRight.cubicTo(
                cx + u * 0.72f, botY - dip * 0.75f,
                cx + u * 0.34f, botY - dip * 0.60f,
                cx + gap, botY + dip * 0.42f);
        bookRight.close();

        // Subtle second-sheet folio base beneath the open pages for tactile depth
        float baseY = botY + dip * 0.68f;
        bookSpineShadow.reset();
        bookSpineShadow.moveTo(cx - u * 0.94f, botY + dip * 0.18f);
        bookSpineShadow.quadTo(cx - u * 0.46f, botY - dip * 0.10f, cx, baseY);
        bookSpineShadow.quadTo(cx + u * 0.46f, botY - dip * 0.10f, cx + u * 0.94f, botY + dip * 0.18f);
        bookSpineShadow.lineTo(cx + u * 0.94f, botY + dip * 0.48f);
        bookSpineShadow.quadTo(cx + u * 0.46f, botY + dip * 0.22f, cx, baseY + dip * 0.34f);
        bookSpineShadow.quadTo(cx - u * 0.46f, botY + dip * 0.22f, cx - u * 0.94f, botY + dip * 0.48f);
        bookSpineShadow.close();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (w != cachedW || h != cachedH || paletteDirty) rebuildGeometry(w, h);

        // 1. Seamless brand surface
        c.drawRect(0f, 0f, w, h, bgPaint);

        // 2. Whisper-soft sapphire ambient radiance
        float ambientA = clamp01(intro * 1.35f);
        ambientPaint.setAlpha((int) (255f * ambientA));
        c.drawRect(0f, 0f, w, h, ambientPaint);

        // 3. Dignified Bismillah in upper quiet zone (auto-hidden on short landscape screens)
        if (showBismillah) {
            float bisT = clamp01((intro - 0.12f) / 0.60f);
            if (bisT > 0.01f) {
                bismillahPaint.setAlpha((int) ((dark ? 168f : 178f) * bisT));
                c.drawText(BISMILLAH, centerX, bismillahY + (1f - bisT) * dp(4f), bismillahPaint);
            }
        }

        // 4. Flagship Maktabah Sapphire Squircle + Geometric Open-Book Mark
        float iconT = clamp01(intro / 0.68f);
        float iconScale = 0.92f + 0.08f * iconT;
        float iconShift = (1f - iconT) * dp(8f);

        c.save();
        c.translate(0f, iconShift);
        c.scale(iconScale, iconScale, iconCx, iconCy);

        // Soft diffused shadow
        shadowPaint.setAlpha((int) (255f * iconT));
        c.drawOval(shadowRect, shadowPaint);

        // Sapphire squircle body
        iconFillPaint.setAlpha((int) (255f * iconT));
        c.drawRoundRect(iconRect, iconRadius, iconRadius, iconFillPaint);

        // Crisp 1dp inner glass-edge hairline
        iconStrokePaint.setStrokeWidth(dp(1.0f));
        iconStrokePaint.setColor(withAlpha(0xFFFFFFFF, (dark ? 0.18f : 0.24f) * iconT));
        c.drawRoundRect(iconStrokeRect, iconRadius - dp(0.75f), iconRadius - dp(0.75f), iconStrokePaint);

        // Crisp white Open-Book mark + subtle lower folio edge
        bookShadePaint.setColor(withAlpha(0xFFFFFFFF, 0.36f * iconT));
        c.drawPath(bookSpineShadow, bookShadePaint);

        bookPaint.setColor(withAlpha(0xFFFFFFFF, 0.98f * iconT));
        c.drawPath(bookLeft, bookPaint);
        c.drawPath(bookRight, bookPaint);
        c.restore();

        // 5. Editorial Wordmark: Amiri "مکتبہ" + tracked "MAKTABAH"
        float textT = clamp01((intro - 0.16f) / 0.62f);
        if (textT > 0.01f) {
            float textShift = (1f - textT) * dp(7f);
            titlePaint.setAlpha((int) (255f * textT));
            c.drawText(NAME_UR, centerX, titleY + textShift, titlePaint);

            subPaint.setAlpha((int) ((dark ? 228f : 236f) * textT));
            c.drawText(SUB_EN, centerX, subY + textShift, subPaint);
        }

        // 6. Minimal hairline sapphire loading capsule + quiet footer tagline
        float footT = clamp01((intro - 0.30f) / 0.56f);
        if (footT > 0.01f) {
            float barX = (w - barW) * 0.5f;
            trackRect.set(barX, barY, barX + barW, barY + barH);
            trackPaint.setColor(withAlpha(trackBg, footT));
            c.drawRoundRect(trackRect, barH * 0.5f, barH * 0.5f, trackPaint);

            // Smooth ease-in-out glide across the hairline capsule
            float eased = easeInOutSine(cycle);
            float travel = -barW * 0.65f + eased * (barW * 2.30f);
            barMat.setTranslate(barX + travel - barW * 0.5f, 0f);
            barGrad.setLocalMatrix(barMat);
            barPaint.setAlpha((int) (245f * footT));

            c.save();
            c.clipRect(trackRect);
            barRect.set(barX, barY, barX + barW, barY + barH);
            c.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, barPaint);
            c.restore();

            tagPaint.setAlpha((int) ((dark ? 185f : 195f) * footT));
            c.drawText(english ? TAG_EN : TAG_UR, centerX, tagY, tagPaint);
        }
    }

    private static float clamp01(float v) { return v < 0f ? 0f : Math.min(1f, v); }

    private static float easeInOutSine(float t) {
        return 0.5f * (1f - (float) Math.cos(Math.PI * t));
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(clamp01(alpha) * 255f)));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
