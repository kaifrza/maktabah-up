package ak.maktabah.com;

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
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Illuminated Islamic-first native splash screen (v1.30).
 *
 * Renders an authentic Islamic manuscript & Mihrab sanctuary directly on the native Android Canvas
 * at 60fps: pointed double Mihrab arch with Hilal crescent finial, Bismillah crown calligraphy,
 * rotating 12-petal Shamsa rosette, octagonal Rub-el-Hizb emerald-and-gold medallion housing a
 * crisp vector Open Kitab on a carved Rehal, regal Urdu "مکتبہ" lockup, and a silky shimmer bar.
 *
 * Zero allocations inside onDraw(), hardware RenderThread crossfade dismissal, zero PNG scaling blur.
 */
final class MuSplashView extends View {

    private final float density;
    private final long startedAt;
    private boolean dark;
    private boolean english;
    private int bottomInsetPx = 0;

    // Palette (Illuminated Parchment & Emerald-Gold in Light; Nocturnal Masjid Obsidian-Emerald & Gold in Dark)
    private int bgTop, bgBot;
    private int inkPrimary, inkMuted;
    private int gold, goldBright, emerald, emeraldDeep, trackBg;

    // Pre-allocated paints (never allocated in onDraw)
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bismillahPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pageLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Typeface amiriReg;
    private final Typeface sansMed;

    // Pre-allocated geometry & matrices
    private final Path outerArch = new Path();
    private final Path innerArch = new Path();
    private final Path bookLeft = new Path();
    private final Path bookRight = new Path();
    private final Path rehalPath = new Path();
    private final Path crescentPath = new Path();
    private final Path starPath = new Path();
    private final RectF trackRect = new RectF();
    private final RectF barRect = new RectF();
    private final RectF sealRect = new RectF();
    private final Matrix shimmerMat = new Matrix();

    private LinearGradient bgGrad;
    private RadialGradient haloGrad;
    private RadialGradient sealGrad;
    private LinearGradient shimmerGrad;
    private LinearGradient archGrad;

    private int cachedW = 0, cachedH = 0;
    private boolean paletteDirty = true;
    private float archTopY, archBaseY, emblemCx, emblemCy, emblemR, mihrabHalfW;

    // Animation state
    private float intro = 0f;       // 0..1 entrance reveal
    private float cycle = 0f;       // 0..1 continuous ambient rotation & shimmer
    private ValueAnimator introAnim;
    private ValueAnimator loopAnim;
    private boolean dismissing = false;

    private static final String BISMILLAH = "\u0628\u0650\u0633\u0652\u0645\u0650 \u0627\u0644\u0644\u0651\u0670\u06C1\u0650 \u0627\u0644\u0631\u0651\u064E\u062D\u0652\u0645\u0670\u0646\u0650 \u0627\u0644\u0631\u0651\u064E\u062D\u0650\u06CC\u0652\u0645\u0650";
    private static final String NAME_UR = "\u0645\u06A9\u062A\u0628\u06C1";
    private static final String SUB_EN = "M A K T A B A H";
    private static final String TAG_UR = "\u0627\u0631\u062F\u0648 \u0627\u0648\u0631 \u0627\u0633\u0644\u0627\u0645\u06CC \u06A9\u062A\u0628 \u06A9\u0627 \u0688\u06CC\u062C\u06CC\u0679\u0644 \u06AF\u06BE\u0631";
    private static final String TAG_EN = "A Digital Home for Urdu & Islamic Books";

    MuSplashView(Context ctx, boolean dark, boolean english) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.startedAt = SystemClock.uptimeMillis();
        this.dark = dark;
        this.english = english;

        Typeface amiriBold = loadFont(ctx, "public/assets/fonts/amiri-700.woff2",
                "public/assets/fonts/noto-naskh-arabic-700.ttf", true);
        this.amiriReg = loadFont(ctx, "public/assets/fonts/amiri-400.woff2",
                "public/assets/fonts/noto-naskh-arabic-400.ttf", false);
        this.sansMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);

        bismillahPaint.setTextAlign(Paint.Align.CENTER);
        bismillahPaint.setTextSize(sp(17f));
        bismillahPaint.setTypeface(amiriReg);

        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(sp(44f));
        titlePaint.setTypeface(amiriBold);
        titlePaint.setFakeBoldText(amiriBold == Typeface.DEFAULT_BOLD);

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setTextSize(sp(12.2f));
        subPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));

        tagPaint.setTextAlign(Paint.Align.CENTER);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setStyle(Paint.Style.FILL);
        pageLinePaint.setStyle(Paint.Style.STROKE);
        pageLinePaint.setStrokeCap(Paint.Cap.ROUND);

        applyThemeAndLang();
        setClickable(true);
        setFocusable(true);
        startAnimations();
    }

    private float dp(float v) { return v * density; }
    private float sp(float v) { return v * density; }

    private static Typeface loadFont(Context ctx, String primary, String fallback, boolean bold) {
        for (String p : new String[]{ primary, fallback }) {
            try { return Typeface.createFromAsset(ctx.getAssets(), p); } catch (Throwable ignored) { }
        }
        return bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    private void applyThemeAndLang() {
        if (dark) {
            bgTop = 0xFF0A1718;
            bgBot = 0xFF040A0B;
            inkPrimary = 0xFFF6EFE0;
            inkMuted = 0xFF9EB5AE;
            gold = 0xFFD9B25F;
            goldBright = 0xFFF2D68A;
            emerald = 0xFF2FA894;
            emeraldDeep = 0xFF0E2C29;
            trackBg = 0x24FFFFFF;
        } else {
            bgTop = 0xFFFBF8F1;
            bgBot = 0xFFEDE2CC;
            inkPrimary = 0xFF0B3630;
            inkMuted = 0xFF536B64;
            gold = 0xFFB88832;
            goldBright = 0xFFD7AD56;
            emerald = 0xFF0C6B5D;
            emeraldDeep = 0xFF084B41;
            trackBg = 0x1A0B3630;
        }
        bismillahPaint.setColor(gold);
        titlePaint.setColor(inkPrimary);
        subPaint.setColor(gold);
        tagPaint.setColor(inkMuted);
        tagPaint.setTextSize(sp(english ? 12.8f : 14.5f));
        tagPaint.setTypeface(english ? sansMed : amiriReg);
        paletteDirty = true;
    }

    void updatePrefs(boolean dark, boolean english) {
        if (this.dark == dark && this.english == english) return;
        this.dark = dark;
        this.english = english;
        applyThemeAndLang();
        invalidate();
    }

    void setBottomInset(int px) {
        int clamped = Math.max(0, px);
        if (bottomInsetPx != clamped) {
            bottomInsetPx = clamped;
            invalidate();
        }
    }

    long elapsedSinceStart() {
        return Math.max(0L, SystemClock.uptimeMillis() - startedAt);
    }

    private void startAnimations() {
        introAnim = ValueAnimator.ofFloat(0f, 1f);
        introAnim.setDuration(920);
        introAnim.setInterpolator(new DecelerateInterpolator(2.2f));
        introAnim.addUpdateListener(a -> {
            intro = (float) a.getAnimatedValue();
            invalidate();
        });
        introAnim.start();

        loopAnim = ValueAnimator.ofFloat(0f, 1f);
        loopAnim.setDuration(2400);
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
                .scaleX(1.035f)
                .scaleY(1.035f)
                .setDuration(320)
                .setInterpolator(new DecelerateInterpolator(1.9f))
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
        emblemCx = w * 0.5f;
        emblemCy = h * 0.43f;
        float minDim = Math.min(w, h);
        emblemR = Math.max(dp(48f), Math.min(dp(64f), minDim * 0.148f));
        mihrabHalfW = Math.min(w * 0.41f, dp(168f));
        archTopY = Math.max(dp(64f), emblemCy - emblemR * 2.55f);
        archBaseY = Math.min(h - dp(92f) - bottomInsetPx, emblemCy + emblemR * 2.95f);

        bgGrad = new LinearGradient(0f, 0f, 0f, h, bgTop, bgBot, Shader.TileMode.CLAMP);
        bgPaint.setShader(bgGrad);

        int haloCore = dark ? 0x38D9B25F : 0x28C4953B;
        int haloMid = dark ? 0x1E2FA894 : 0x160C6B5D;
        haloGrad = new RadialGradient(emblemCx, emblemCy, emblemR * 2.5f,
                new int[]{ haloCore, haloMid, 0x00000000 },
                new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
        glowPaint.setShader(haloGrad);

        sealGrad = new RadialGradient(emblemCx - emblemR * 0.2f, emblemCy - emblemR * 0.25f, emblemR * 1.4f,
                dark ? new int[]{ 0xFF14423C, 0xFF0A2421 } : new int[]{ 0xFF0F7C6B, 0xFF07493F },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);

        archGrad = new LinearGradient(emblemCx, archTopY, emblemCx, archBaseY,
                new int[]{ withAlpha(goldBright, 0.92f), withAlpha(gold, 0.46f), withAlpha(gold, 0.06f) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);

        float barW = Math.min(dp(168f), w * 0.44f);
        shimmerGrad = new LinearGradient(0f, 0f, barW, 0f,
                new int[]{ 0x00000000, withAlpha(emerald, 0.9f), goldBright, withAlpha(emerald, 0.9f), 0x00000000 },
                new float[]{ 0f, 0.26f, 0.5f, 0.74f, 1f }, Shader.TileMode.CLAMP);
        shimmerPaint.setShader(shimmerGrad);

        buildMihrabPath(outerArch, emblemCx, archTopY, archBaseY, mihrabHalfW);
        buildMihrabPath(innerArch, emblemCx, archTopY + dp(8f), archBaseY, mihrabHalfW - dp(8f));
        buildKitabAndRehal(emblemCx, emblemCy, emblemR);
        buildFinial(emblemCx, archTopY - dp(16f), dp(11f));
    }

    /** Classic pointed Islamic Ogee/Mihrab arch. */
    private void buildMihrabPath(Path out, float cx, float topY, float botY, float hw) {
        out.reset();
        float shoulderY = topY + hw * 0.86f;
        out.moveTo(cx - hw, botY);
        out.lineTo(cx - hw, shoulderY);
        out.cubicTo(cx - hw, topY + hw * 0.28f, cx - hw * 0.34f, topY + hw * 0.16f, cx, topY);
        out.cubicTo(cx + hw * 0.34f, topY + hw * 0.16f, cx + hw, topY + hw * 0.28f, cx + hw, shoulderY);
        out.lineTo(cx + hw, botY);
    }

    /** Crisp vector Open Kitab resting on a carved Rehal (book stand). */
    private void buildKitabAndRehal(float cx, float cy, float r) {
        float s = r * 0.56f;
        float spineY = cy + s * 0.18f;
        float topY = cy - s * 0.50f;

        bookLeft.reset();
        bookLeft.moveTo(cx - s * 0.04f, spineY);
        bookLeft.quadTo(cx - s * 0.45f, spineY - s * 0.16f, cx - s * 0.92f, spineY - s * 0.04f);
        bookLeft.lineTo(cx - s * 0.82f, topY + s * 0.08f);
        bookLeft.quadTo(cx - s * 0.40f, topY - s * 0.08f, cx - s * 0.04f, topY + s * 0.14f);
        bookLeft.close();

        bookRight.reset();
        bookRight.moveTo(cx + s * 0.04f, spineY);
        bookRight.quadTo(cx + s * 0.45f, spineY - s * 0.16f, cx + s * 0.92f, spineY - s * 0.04f);
        bookRight.lineTo(cx + s * 0.82f, topY + s * 0.08f);
        bookRight.quadTo(cx + s * 0.40f, topY - s * 0.08f, cx + s * 0.04f, topY + s * 0.14f);
        bookRight.close();

        rehalPath.reset();
        float rTopY = spineY + s * 0.04f;
        float rMidY = spineY + s * 0.34f;
        float rBotY = spineY + s * 0.72f;
        rehalPath.moveTo(cx - s * 0.78f, rTopY);
        rehalPath.lineTo(cx + s * 0.50f, rBotY);
        rehalPath.moveTo(cx + s * 0.78f, rTopY);
        rehalPath.lineTo(cx - s * 0.50f, rBotY);
        rehalPath.moveTo(cx - s * 0.36f, rMidY + s * 0.22f);
        rehalPath.lineTo(cx + s * 0.36f, rMidY + s * 0.22f);
    }

    /** Crescent (Hilal) & 4-point gleam star above the Mihrab apex. */
    private void buildFinial(float cx, float cy, float r) {
        crescentPath.reset();
        RectF outer = new RectF(cx - r, cy - r, cx + r, cy + r);
        crescentPath.addArc(outer, 36f, 288f);
        float ir = r * 0.78f;
        float ix = cx + r * 0.28f;
        crescentPath.quadTo(ix - ir * 0.55f, cy, cx + r * (float) Math.cos(Math.toRadians(36)),
                cy + r * (float) Math.sin(Math.toRadians(36)));
        crescentPath.close();

        starPath.reset();
        float sx = cx + r * 0.42f, sy = cy - r * 0.12f, sr = r * 0.34f;
        starPath.moveTo(sx, sy - sr);
        starPath.quadTo(sx, sy, sx + sr, sy);
        starPath.quadTo(sx, sy, sx, sy + sr);
        starPath.quadTo(sx, sy, sx - sr, sy);
        starPath.quadTo(sx, sy, sx, sy - sr);
        starPath.close();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (w != cachedW || h != cachedH || paletteDirty) rebuildGeometry(w, h);

        // 1. Background parchment / nocturnal masjid gradient
        c.drawRect(0f, 0f, w, h, bgPaint);

        // 2. Subtle illuminated manuscript border & corner ornaments
        float borderAlpha = clamp01(intro * 1.4f);
        drawManuscriptFrame(c, w, h, borderAlpha);

        // 3. Soft breathing golden-emerald radiance behind crest
        float breathe = 0.88f + 0.12f * (float) Math.sin(cycle * Math.PI * 2.0);
        glowPaint.setAlpha((int) (255f * borderAlpha * breathe));
        c.drawCircle(emblemCx, emblemCy, emblemR * 2.4f, glowPaint);

        // 4. Pointed Mihrab Double-Arch + Hilal Finial
        float archReveal = clamp01((intro - 0.05f) / 0.72f);
        c.save();
        linePaint.setShader(archGrad);
        linePaint.setStrokeWidth(dp(1.6f));
        linePaint.setAlpha((int) (220f * archReveal));
        c.drawPath(outerArch, linePaint);
        linePaint.setStrokeWidth(dp(0.85f));
        linePaint.setAlpha((int) (135f * archReveal));
        c.drawPath(innerArch, linePaint);
        linePaint.setShader(null);
        c.restore();

        float finialA = clamp01((intro - 0.25f) / 0.55f);
        if (finialA > 0.01f) {
            fillPaint.setShader(null);
            fillPaint.setColor(withAlpha(goldBright, finialA * 0.92f));
            c.drawPath(crescentPath, fillPaint);
            fillPaint.setColor(withAlpha(goldBright, finialA * (0.65f + 0.35f * breathe)));
            c.drawPath(starPath, fillPaint);
        }

        // 5. Bismillah crown calligraphy nestled under the Mihrab apex
        float bisA = clamp01((intro - 0.18f) / 0.55f);
        if (bisA > 0.01f) {
            bismillahPaint.setAlpha((int) (215f * bisA));
            float bisY = archTopY + dp(46f) + (1f - bisA) * dp(6f);
            c.drawText(BISMILLAH, emblemCx, bisY, bismillahPaint);
        }

        // 6. Rotating 12-petal Shamsa geometric filigree ring
        float shamsaA = clamp01((intro - 0.10f) / 0.65f);
        if (shamsaA > 0.01f) {
            c.save();
            c.rotate(cycle * 30f, emblemCx, emblemCy);
            drawShamsa(c, emblemCx, emblemCy, emblemR * 1.38f, shamsaA);
            c.restore();
        }

        // 7. Central Octagonal Rub-el-Hizb Medallion + Vector Open Kitab on Rehal
        float sealT = clamp01((intro - 0.06f) / 0.58f);
        float sealScale = 0.86f + 0.14f * sealT;
        c.save();
        c.scale(sealScale, sealScale, emblemCx, emblemCy);
        drawRubElHizbSeal(c, emblemCx, emblemCy, emblemR, sealT);
        drawKitabEmblem(c, sealT);
        c.restore();

        // 8. Typography lockup: Urdu "مکتبہ" + golden arabesque divider + MAKTABAH + tagline
        float textT = clamp01((intro - 0.28f) / 0.58f);
        float shiftY = (1f - textT) * dp(12f);
        float titleY = emblemCy + emblemR * 1.98f + shiftY;
        titlePaint.setAlpha((int) (255f * textT));
        c.drawText(NAME_UR, emblemCx, titleY, titlePaint);

        float divY = titleY + dp(18f);
        float divW = dp(52f) * textT;
        linePaint.setShader(null);
        linePaint.setColor(withAlpha(gold, 0.55f * textT));
        linePaint.setStrokeWidth(dp(1.0f));
        c.drawLine(emblemCx - divW, divY, emblemCx - dp(8f), divY, linePaint);
        c.drawLine(emblemCx + dp(8f), divY, emblemCx + divW, divY, linePaint);
        fillPaint.setShader(null);
        fillPaint.setColor(withAlpha(goldBright, 0.92f * textT));
        c.save();
        c.translate(emblemCx, divY);
        c.rotate(45f);
        float dm = dp(3.1f);
        c.drawRect(-dm, -dm, dm, dm, fillPaint);
        c.restore();

        float subY = divY + dp(20f);
        subPaint.setAlpha((int) (225f * textT));
        c.drawText(SUB_EN, emblemCx, subY, subPaint);

        float tagY = subY + dp(22f);
        tagPaint.setAlpha((int) (215f * textT));
        c.drawText(english ? TAG_EN : TAG_UR, emblemCx, tagY, tagPaint);

        // 9. Silky golden-emerald progress ribbon
        float barAlpha = clamp01((intro - 0.42f) / 0.48f);
        if (barAlpha > 0.01f) {
            float barW = Math.min(dp(156f), w * 0.42f);
            float barH = dp(3.2f);
            float barX = (w - barW) * 0.5f;
            float barY = Math.min(h - dp(46f) - bottomInsetPx, tagY + dp(34f));

            trackRect.set(barX, barY, barX + barW, barY + barH);
            fillPaint.setShader(null);
            fillPaint.setColor(withAlpha(trackBg, barAlpha));
            c.drawRoundRect(trackRect, barH * 0.5f, barH * 0.5f, fillPaint);

            float travel = -barW * 0.7f + cycle * (barW * 2.4f);
            shimmerMat.setTranslate(barX + travel - barW * 0.5f, 0f);
            shimmerGrad.setLocalMatrix(shimmerMat);
            shimmerPaint.setAlpha((int) (245f * barAlpha));

            c.save();
            c.clipRect(trackRect);
            barRect.set(barX, barY, barX + barW, barY + barH);
            c.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, shimmerPaint);
            c.restore();
        }
    }

    private void drawManuscriptFrame(Canvas c, int w, int h, float alpha) {
        float m = dp(16f);
        float bot = h - m - bottomInsetPx * 0.5f;
        linePaint.setShader(null);
        linePaint.setColor(withAlpha(gold, (dark ? 0.16f : 0.22f) * alpha));
        linePaint.setStrokeWidth(dp(0.9f));
        c.drawRoundRect(m, m, w - m, bot, dp(18f), dp(18f), linePaint);

        float cm = m + dp(7f);
        float d = dp(3.2f);
        fillPaint.setShader(null);
        fillPaint.setColor(withAlpha(gold, (dark ? 0.22f : 0.28f) * alpha));
        drawCornerDiamond(c, cm + d, cm + d, d);
        drawCornerDiamond(c, w - cm - d, cm + d, d);
        drawCornerDiamond(c, cm + d, bot - dp(7f) - d, d);
        drawCornerDiamond(c, w - cm - d, bot - dp(7f) - d, d);
    }

    private void drawCornerDiamond(Canvas c, float cx, float cy, float r) {
        c.save();
        c.translate(cx, cy);
        c.rotate(45f);
        c.drawRect(-r, -r, r, r, fillPaint);
        c.restore();
    }

    private void drawShamsa(Canvas c, float cx, float cy, float r, float alpha) {
        linePaint.setShader(null);
        linePaint.setColor(withAlpha(gold, (dark ? 0.24f : 0.26f) * alpha));
        linePaint.setStrokeWidth(dp(0.85f));
        c.drawCircle(cx, cy, r, linePaint);
        c.drawCircle(cx, cy, r * 0.90f, linePaint);

        fillPaint.setShader(null);
        fillPaint.setColor(withAlpha(goldBright, (dark ? 0.38f : 0.42f) * alpha));
        float dotR = dp(1.9f);
        for (int i = 0; i < 12; i++) {
            double ang = Math.toRadians(i * 30.0);
            float x1 = cx + (float) Math.cos(ang) * r * 0.90f;
            float y1 = cy + (float) Math.sin(ang) * r * 0.90f;
            float x2 = cx + (float) Math.cos(ang) * r * 1.07f;
            float y2 = cy + (float) Math.sin(ang) * r * 1.07f;
            c.drawLine(x1, y1, x2, y2, linePaint);
            c.drawCircle(x2, y2, dotR, fillPaint);
        }
    }

    private void drawRubElHizbSeal(Canvas c, float cx, float cy, float r, float alpha) {
        float half = r * 0.80f;
        float corner = dp(9f);
        sealRect.set(cx - half, cy - half, cx + half, cy + half);

        fillPaint.setShader(sealGrad);
        fillPaint.setAlpha((int) (255f * alpha));
        c.drawRoundRect(sealRect, corner, corner, fillPaint);
        c.save();
        c.rotate(45f, cx, cy);
        c.drawRoundRect(sealRect, corner, corner, fillPaint);
        c.restore();
        fillPaint.setShader(null);

        linePaint.setShader(null);
        linePaint.setColor(withAlpha(goldBright, 0.88f * alpha));
        linePaint.setStrokeWidth(dp(1.5f));
        c.drawRoundRect(sealRect, corner, corner, linePaint);
        c.save();
        c.rotate(45f, cx, cy);
        c.drawRoundRect(sealRect, corner, corner, linePaint);
        c.restore();

        linePaint.setColor(withAlpha(goldBright, 0.34f * alpha));
        linePaint.setStrokeWidth(dp(0.9f));
        c.drawCircle(cx, cy, r * 0.72f, linePaint);
    }

    private void drawKitabEmblem(Canvas c, float alpha) {
        fillPaint.setShader(null);
        fillPaint.setColor(withAlpha(0xFFFAF3E2, 0.97f * alpha));
        c.drawPath(bookLeft, fillPaint);
        c.drawPath(bookRight, fillPaint);

        linePaint.setShader(null);
        linePaint.setColor(withAlpha(goldBright, 0.92f * alpha));
        linePaint.setStrokeWidth(dp(1.25f));
        c.drawPath(bookLeft, linePaint);
        c.drawPath(bookRight, linePaint);

        float s = emblemR * 0.56f;
        pageLinePaint.setColor(withAlpha(emeraldDeep, 0.42f * alpha));
        pageLinePaint.setStrokeWidth(dp(1.05f));
        for (int i = 0; i < 3; i++) {
            float ly = emblemCy - s * (0.28f - i * 0.14f);
            c.drawLine(emblemCx - s * 0.68f, ly, emblemCx - s * 0.18f, ly + s * 0.04f, pageLinePaint);
            c.drawLine(emblemCx + s * 0.18f, ly + s * 0.04f, emblemCx + s * 0.68f, ly, pageLinePaint);
        }

        linePaint.setColor(withAlpha(goldBright, 0.96f * alpha));
        linePaint.setStrokeWidth(dp(2.3f));
        c.drawPath(rehalPath, linePaint);

        fillPaint.setColor(withAlpha(goldBright, 0.92f * alpha));
        c.drawCircle(emblemCx, emblemCy - s * 0.60f, dp(2.4f), fillPaint);
    }

    private static float clamp01(float v) { return v < 0f ? 0f : Math.min(1f, v); }

    private static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(clamp01(alpha) * 255f)));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
