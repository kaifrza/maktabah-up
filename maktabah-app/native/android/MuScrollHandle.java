package ak.maktabah.com;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Scroll handle for a PDF view: a slim pill on the screen edge that slides in while the book scrolls and hides when idle.
 * Touch it and it grows into a grip with a floating "page / total" bubble; drag = fast scroll, tap = go to page.
 * Shared by the single reader and every pane of the multi window. Place it over the reader, full height, at the edge.
 */
final class MuScrollHandle extends View {
    interface Cb {
        /** Dragging: position in the book, 0 = top, 1 = end. */
        void onScrub(float frac);
        void onScrubState(boolean dragging);
        /** A tap on the visible handle. */
        void onTapJump();
        /** Positions (0..1) to mark on the rail while dragging (highlights); may be null. */
        float[] ticks();
    }

    private final Cb cb;
    private final float d;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), r2 = new RectF();
    private final int slop;

    private int theme = 0, accent = 0xFF046492;
    private boolean left, compact;
    private float insetTop, insetBottom;
    private float frac = 0f, downY, grabDy;
    private int page = 1, pages = 1;
    private boolean dragging, pressed, moved, wasShown, shown, enabledByBook = true;
    private float slide = 0f, grow = 0f;                 // slide: 0 hidden .. 1 shown; grow: 0 idle .. 1 held
    private ValueAnimator slideAnim, growAnim;
    private long suppressUntil = 0;
    private int lastTickPage = -1;

    private final Runnable hideRun = new Runnable() {
        @Override public void run() {
            if (dragging || pressed) return;
            shown = false;
            slideTo(0f, 220);
        }
    };

    MuScrollHandle(Context c, Cb cb) {
        super(c);
        this.cb = cb;
        d = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        stroke.setStyle(Paint.Style.STROKE);
        setAlpha(0f);
    }

    private float dp(float v) { return v * d; }

    // ---- configuration
    void setLook(int themeIdx, int accentColor) {
        if (theme == themeIdx && accent == accentColor) return;
        theme = themeIdx; accent = accentColor;
        invalidate();
    }

    /** True when the handle lives on the left edge (tray on the right): the same shape, mirrored. */
    void setOnLeft(boolean l) { if (left != l) { left = l; invalidate(); } }

    void setInsets(int top, int bottom) { insetTop = top; insetBottom = bottom; invalidate(); }

    /** Small panes (multi window): a shorter pill and a smaller bubble. */
    void setCompact(boolean c) { if (compact != c) { compact = c; invalidate(); } }

    /** The handle stays away for a moment (a tap that only toggled the bars is not a scroll). */
    void suppress(long ms) { suppressUntil = System.currentTimeMillis() + ms; }

    void setPage(int p, int n) {
        page = Math.max(1, p); pages = Math.max(1, n);
        if (shown || dragging) invalidate();
    }

    /** The book scrolled: move the handle and bring it into view. */
    void onScroll(float f) {
        if (dragging) return;
        frac = f < 0f ? 0f : (f > 1f ? 1f : f);
        if (pages > 1 && enabledByBook && System.currentTimeMillis() >= suppressUntil) show(); else if (shown) invalidate();
    }

    void setBookReady(boolean ready) { enabledByBook = ready; }

    void show() {
        if (pages <= 1 || ! isAttachedToWindow()) return;
        shown = true;
        if (slideTarget != 1f) slideTo(1f, 170);
        keepAlive();
        invalidate();
    }

    // ---- animation
    private float slideTarget = 0f;

    private void slideTo(float to, long ms) {
        if (slideAnim != null) {
            slideAnim.removeAllUpdateListeners();
            slideAnim.cancel();
        }
        slideTarget = to;
        slideAnim = ValueAnimator.ofFloat(slide, to);
        slideAnim.setDuration(ms);
        slideAnim.setInterpolator(to > slide ? new DecelerateInterpolator() : new AccelerateInterpolator());
        slideAnim.addUpdateListener(a -> {
            if (!isAttachedToWindow()) return;
            slide = (float) a.getAnimatedValue();
            setAlpha(Math.min(1f, slide * 1.5f));
            invalidate();
        });
        slideAnim.start();
    }

    private void growTo(float to) {
        if (growAnim != null) {
            growAnim.removeAllUpdateListeners();
            growAnim.cancel();
        }
        growAnim = ValueAnimator.ofFloat(grow, to);
        growAnim.setDuration(to > grow ? 190 : 150);
        growAnim.setInterpolator(to > grow ? new OvershootInterpolator(1.4f) : new DecelerateInterpolator());
        growAnim.addUpdateListener(a -> {
            if (!isAttachedToWindow()) return;
            grow = (float) a.getAnimatedValue();
            invalidate();
        });
        growAnim.start();
    }

    private void keepAlive() {
        removeCallbacks(hideRun);
        if (!dragging && !pressed) postDelayed(hideRun, 1400);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(hideRun);
        if (slideAnim != null) {
            slideAnim.removeAllUpdateListeners();
            slideAnim.removeAllListeners();
            slideAnim.cancel();
            slideAnim = null;
        }
        if (growAnim != null) {
            growAnim.removeAllUpdateListeners();
            growAnim.removeAllListeners();
            growAnim.cancel();
            growAnim = null;
        }
        super.onDetachedFromWindow();
    }

    // ---- geometry
    private float thumbH() { return dp(compact ? 46 : 58); }
    private float trackH() { return Math.max(1f, getHeight() - insetTop - insetBottom); }
    private float thumbCy() { float hh = thumbH(); return insetTop + hh / 2f + frac * Math.max(0f, trackH() - hh); }
    private float thumbW() { return dp(compact ? 9f : 11f) + grow * dp(compact ? 5f : 7f); }
    private float edgeGap() { return dp(compact ? 8f : 11f); }

    /** Thumb rectangle in view coordinates (before the slide offset). */
    private void thumbRect(RectF o) {
        float w = thumbW(), cy = thumbCy(), hh = thumbH() * (1f + .08f * grow);
        float x1 = left ? edgeGap() : getWidth() - edgeGap() - w;
        o.set(x1, cy - hh / 2f, x1 + w, cy + hh / 2f);
    }

    private boolean hit(float x, float y) {
        float cy = thumbCy();
        float zone = dp(compact ? 40 : 50);
        boolean inX = left ? x <= zone : x >= getWidth() - zone;
        if (shown) return inX && Math.abs(y - cy) <= thumbH() / 2f + dp(20);
        float edge = dp(28);                           // hidden: comfortable inset zone brings it back without fighting edge-back
        return (left ? x <= edge : x >= getWidth() - edge) && Math.abs(y - cy) <= dp(46);
    }

    // ---- drawing
    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || pages <= 1 || slide <= 0.01f) return;
        boolean night = theme == 2;
        int fg = night ? 0xFFE7EBF0 : 0xFF1E2329;
        float off = (left ? -1f : 1f) * (1f - slide) * dp(26);
        c.save();
        c.translate(off, 0);

        // rail + highlight ticks while dragging
        if (grow > 0.02f) {
            thumbRect(r);
            float cx = r.centerX();
            float top = insetTop + thumbH() / 2f, bot = h - insetBottom - thumbH() / 2f;
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(withAlpha(night ? 0xFFFFFFFF : 0xFF000000, .12f * grow));
            r2.set(cx - dp(1), top, cx + dp(1), bot);
            c.drawRoundRect(r2, dp(1), dp(1), fill);
            float[] ts = cb != null && dragging ? cb.ticks() : null;
            if (ts != null) {
                fill.setColor(withAlpha(0xFFF2B705, grow));
                for (float t : ts) {
                    float y = top + Math.max(0f, Math.min(1f, t)) * Math.max(0f, bot - top);
                    c.drawCircle(cx, y, dp(2.4f), fill);
                }
            }
        }

        // bubble
        if (grow > 0.02f) drawBubble(c, night, fg);

        // thumb: soft halo so it reads on any page colour, then the body
        thumbRect(r);
        float rad = r.width() / 2f;
        stroke.setStrokeWidth(dp(1.2f));
        stroke.setColor(night ? 0x70000000 : 0xB3FFFFFF);
        fill.setStyle(Paint.Style.FILL);
        fill.setShadowLayer(dp(5), 0, dp(1.5f), night ? 0x66000000 : 0x40000000);
        fill.setColor(mix(night ? 0xEFE6ECE8 : 0xEB1F2A25, accent, grow));
        c.drawRoundRect(r, rad, rad, fill);
        fill.clearShadowLayer();
        c.drawRoundRect(r, rad, rad, stroke);

        // subtle tactile grip lines visible even at rest, crisper when held
        float gripAlpha = 0.45f + 0.52f * grow;
        int gripCol = night ? mix(0xFF14191F, 0xFF0E1218, grow) : 0xFFFFFFFF;
        fill.setColor(withAlpha(gripCol, gripAlpha));
        float cx = r.centerX(), cy = r.centerY(), gw = Math.max(dp(4.2f), r.width() * .46f);
        for (int i = -1; i <= 1; i++) {
            r2.set(cx - gw / 2f, cy + i * dp(4.5f) - dp(.8f), cx + gw / 2f, cy + i * dp(4.5f) + dp(.8f));
            c.drawRoundRect(r2, dp(.8f), dp(.8f), fill);
        }
        c.restore();
    }

    private void drawBubble(Canvas c, boolean night, int fg) {
        String a = String.valueOf(page), b = " / " + pages;
        float big = dp(compact ? 13.5f : 15.5f), small = dp(compact ? 10.5f : 11.5f);
        txt.setTextSize(big); txt.setFakeBoldText(true);
        float wa = txt.measureText(a);
        txt.setTextSize(small); txt.setFakeBoldText(false);
        float wb = txt.measureText(b);
        float padX = dp(compact ? 10 : 13), bh = dp(compact ? 28 : 34);
        float bw = wa + wb + 2 * padX;
        thumbRect(r);
        float gap = dp(10), cy = thumbCy();
        float x1 = left ? r.right + gap : r.left - gap - bw;
        float sc = .86f + .14f * Math.min(1f, grow);
        c.save();
        c.scale(sc, sc, left ? x1 : x1 + bw, cy);
        r2.set(x1, cy - bh / 2f, x1 + bw, cy + bh / 2f);
        float rad = bh / 2f;
        fill.setStyle(Paint.Style.FILL);
        fill.setShadowLayer(dp(8), 0, dp(2), night ? 0x80000000 : 0x38000000);
        fill.setColor(withAlpha(night ? 0xFF20252B : 0xFFFFFFFF, .97f * Math.min(1f, grow * 1.4f)));
        c.drawRoundRect(r2, rad, rad, fill);
        fill.clearShadowLayer();
        stroke.setStrokeWidth(dp(1));
        stroke.setColor(withAlpha(accent, .55f * Math.min(1f, grow * 1.4f)));
        c.drawRoundRect(r2, rad, rad, stroke);
        float ty = cy - 0f;
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setTextSize(big); txt.setFakeBoldText(true);
        txt.setColor(withAlpha(night ? 0xFFAFD3FE : accent, Math.min(1f, grow * 1.4f)));
        float base = ty - (txt.ascent() + txt.descent()) / 2f;
        c.drawText(a, x1 + padX, base, txt);
        txt.setTextSize(small); txt.setFakeBoldText(false);
        txt.setColor(withAlpha(night ? 0xFF9DA5B1 : 0xFF6D757F, Math.min(1f, grow * 1.4f)));
        c.drawText(b, x1 + padX + wa, base - (big - small) * 0.0f, txt);
        c.restore();
    }

    private static int withAlpha(int color, float a) {
        int al = Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a)));
        return (al << 24) | (color & 0x00FFFFFF);
    }

    private static int mix(int base, int over, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = Math.round(((base >>> 24) & 0xFF) * (1 - t) + 0xFF * t);
        int rr = Math.round(((base >> 16) & 0xFF) * (1 - t) + ((over >> 16) & 0xFF) * t);
        int gg = Math.round(((base >> 8) & 0xFF) * (1 - t) + ((over >> 8) & 0xFF) * t);
        int bb = Math.round((base & 0xFF) * (1 - t) + (over & 0xFF) * t);
        return (a << 24) | (rr << 16) | (gg << 8) | bb;
    }

    // ---- touch
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (pages <= 1 || !hit(e.getX(), e.getY())) return false;      // not on the handle: the page gets the touch
                wasShown = shown && slide > 0.6f; pressed = true; moved = false;
                downY = e.getY(); grabDy = e.getY() - thumbCy();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                show();
                growTo(1f);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!pressed) return false;
                if (!moved && Math.abs(e.getY() - downY) > slop) {
                    moved = true; dragging = true; lastTickPage = page;
                    if (cb != null) cb.onScrubState(true);
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                if (moved) {
                    float hh = thumbH();
                    float f = (e.getY() - grabDy - insetTop - hh / 2f) / Math.max(1f, trackH() - hh);
                    frac = f < 0f ? 0f : (f > 1f ? 1f : f);
                    if (cb != null) cb.onScrub(frac);
                    if (page != lastTickPage) { lastTickPage = page; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!pressed) return false;
                boolean wasDrag = dragging;
                boolean tap = !moved && e.getActionMasked() == MotionEvent.ACTION_UP;
                pressed = false; dragging = false;
                if (wasDrag && cb != null) cb.onScrubState(false);
                growTo(0f);
                keepAlive();
                invalidate();
                if (tap && wasShown && cb != null) cb.onTapJump();
                return true;
            }
            default:
                return false;
        }
    }
}
