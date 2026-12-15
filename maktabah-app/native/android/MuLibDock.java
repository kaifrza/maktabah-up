package ak.maktabah.com;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Native Floating Glass Bottom Navigation Dock for MuLibraryView.
 * Pixel-matched to dock-v121.css + theme-v132.css:
 * - 58dp tall floating pill (52dp compact icon-only in short landscape)
 * - Smooth spring-animated active pill indicator
 * - Soft bottom canvas gradient scrim so scrolling books dissolve cleanly underneath
 * - Instant RTL/LTR Urdu & English switching + keyboard auto-hide
 */
final class MuLibDock extends FrameLayout {

    interface Listener {
        void onTabSelected(String route, boolean alreadyActive);
    }

    static final String[] ROUTES = {"home", "classes", "categories", "downloads", "more"};
    private static final int[] ICONS = {
            MuLibIcons.NAV_HOME,
            MuLibIcons.NAV_CLASSES,
            MuLibIcons.NAV_CATEGORIES,
            MuLibIcons.NAV_LIBRARY,
            MuLibIcons.NAV_MORE
    };
    private static final String[] LABELS_UR = {"گھر", "جماعت", "زمرہ", "لائبریری", "مزید"};
    private static final String[] LABELS_EN = {"Home", "Class", "Category", "Library", "More"};

    private final float density;
    private final Listener listener;
    private final View scrim;
    private final FrameLayout pillHost;
    private final IndicatorTrack track;
    private final LinearLayout row;
    private final LinearLayout[] tabCols = new LinearLayout[5];
    private final MuLibIcons.IconView[] tabIcons = new MuLibIcons.IconView[5];
    private final TextView[] tabLabels = new TextView[5];

    private boolean dark = false;
    private boolean ur = true;
    private boolean compact = false;
    private boolean kbOpen = false;
    private int bottomInset = 0;
    private int activeIndex = 3; // Library tab ("downloads")

    MuLibDock(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        density = ctx.getResources().getDisplayMetrics().density;
        setClipChildren(false);
        setClipToPadding(false);

        // Soft bottom fade scrim behind the floating pill
        scrim = new View(ctx);
        addView(scrim, new LayoutParams(-1, dp(96), Gravity.BOTTOM));

        // Floating pill container (max-width 500dp centered for tablets)
        pillHost = new FrameLayout(ctx);
        pillHost.setClipChildren(false);
        pillHost.setClipToPadding(false);
        pillHost.setElevation(dp(12));

        track = new IndicatorTrack(ctx);
        pillHost.addView(track, new LayoutParams(-1, -1));

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        pillHost.addView(row, new LayoutParams(-1, -1));

        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            col.setClickable(true);
            col.setFocusable(true);
            col.setPadding(0, dp(3), 0, dp(2));

            MuLibIcons.IconView ico = new MuLibIcons.IconView(ctx, ICONS[i]);
            col.addView(ico, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView lbl = new TextView(ctx);
            lbl.setTextSize(11.5f);
            lbl.setSingleLine(true);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            lbl.setGravity(Gravity.CENTER);
            lbl.setIncludeFontPadding(false);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            llp.topMargin = dp(2);
            col.addView(lbl, llp);

            MuFx.pressable(col, 0.93f);
            col.setOnClickListener(v -> selectTab(idx, true));

            tabCols[i] = col;
            tabIcons[i] = ico;
            tabLabels[i] = lbl;
            row.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        LayoutParams plp = new LayoutParams(-1, dp(58), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        plp.setMargins(dp(12), 0, dp(12), dp(10));
        addView(pillHost, plp);

        applyAppearance();
        selectTab(3, false);
    }

    void configure(boolean dark, boolean ur, int bottomInset, boolean compactLandscape) {
        this.dark = dark;
        this.ur = ur;
        this.bottomInset = Math.max(0, bottomInset);
        this.compact = compactLandscape;
        applyAppearance();
    }

    void resetToLibrary() {
        activeIndex = 3;
        track.setTargetIndex(3, false);
        updateTabColors();
    }

    void setKeyboardOpen(boolean open) {
        if (this.kbOpen == open) return;
        this.kbOpen = open;
        animate().cancel();
        if (open) {
            animate().translationY(dp(110) + bottomInset).alpha(0f).setDuration(140L)
                    .withEndAction(() -> { if (kbOpen) setVisibility(GONE); }).start();
        } else {
            setVisibility(VISIBLE);
            animate().translationY(0f).alpha(1f).setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator(1.5f)).start();
        }
    }

    int getReservedBottomHeight() {
        return dp(compact ? 68 : 78) + bottomInset;
    }

    private void selectTab(int idx, boolean fromUser) {
        boolean already = (idx == activeIndex);
        activeIndex = idx;
        track.setTargetIndex(idx, fromUser && !already);
        updateTabColors();
        if (fromUser && listener != null) {
            listener.onTabSelected(ROUTES[idx], already);
        }
    }

    private void applyAppearance() {
        int bg = dark ? 0xFF0D1117 : 0xFFFAF7F1;
        GradientDrawable scrimBg = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{bg, (bg & 0x00FFFFFF) | 0xCC000000, (bg & 0x00FFFFFF)});
        scrim.setBackground(scrimBg);

        int shellBg = dark ? 0xE6151B23 : 0xEBFFFDF8;
        int shellBorder = dark ? 0x1AEEF3F8 : 0x161C1915;
        int pillH = dp(compact ? 52 : 58);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(shellBg);
        pillBg.setCornerRadius(pillH * 0.5f);
        pillBg.setStroke(Math.max(1, dp(1)), shellBorder);
        pillHost.setBackground(pillBg);

        int maxW = Math.min(getResources().getDisplayMetrics().widthPixels - dp(24), dp(500));
        LayoutParams plp = (LayoutParams) pillHost.getLayoutParams();
        plp.width = maxW > 0 ? maxW : ViewGroup.LayoutParams.MATCH_PARENT;
        plp.height = pillH;
        plp.bottomMargin = dp(10) + bottomInset;
        pillHost.setLayoutParams(plp);

        LayoutParams slp = (LayoutParams) scrim.getLayoutParams();
        slp.height = pillH + dp(38) + bottomInset;
        scrim.setLayoutParams(slp);

        int dir = ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR;
        row.setLayoutDirection(dir);
        track.setRtl(ur);
        track.setTheme(dark, compact);

        String[] labels = ur ? LABELS_UR : LABELS_EN;
        for (int i = 0; i < 5; i++) {
            tabLabels[i].setText(labels[i]);
            MuFonts.apply(tabLabels[i], labels[i], i == activeIndex);
            tabLabels[i].setVisibility(compact ? GONE : VISIBLE);
            tabCols[i].setContentDescription(labels[i]);
        }
        updateTabColors();
    }

    private void updateTabColors() {
        int activeColor = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int mutedColor = dark ? 0xFF94A1B0 : 0xFF575148;
        for (int i = 0; i < 5; i++) {
            boolean on = (i == activeIndex);
            tabIcons[i].setColor(on ? activeColor : mutedColor);
            tabIcons[i].setFilled(on);
            tabLabels[i].setTextColor(on ? activeColor : mutedColor);
            tabLabels[i].setTypeface(tabLabels[i].getTypeface(), on ? Typeface.BOLD : Typeface.NORMAL);
            MuFonts.apply(tabLabels[i], tabLabels[i].getText(), on);
        }
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    /** Draws the spring-sliding pill indicator behind the active tab. */
    private static final class IndicatorTrack extends View {
        private final float density;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private float visualPos = 3f;
        private boolean rtl = true;
        private boolean compact = false;
        private ValueAnimator slideAnim;

        IndicatorTrack(Context ctx) {
            super(ctx);
            density = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, density));
        }

        void setRtl(boolean rtl) {
            if (this.rtl == rtl) return;
            this.rtl = rtl;
            invalidate();
        }

        void setTheme(boolean dark, boolean compact) {
            this.compact = compact;
            fillPaint.setColor(dark ? 0x267CC4FA : 0x1D0D4F45);
            strokePaint.setColor(dark ? 0x427CC4FA : 0x380D4F45);
            invalidate();
        }

        void setTargetIndex(int idx, boolean animate) {
            if (slideAnim != null) {
                slideAnim.cancel();
                slideAnim = null;
            }
            if (!animate) {
                visualPos = idx;
                invalidate();
                return;
            }
            slideAnim = ValueAnimator.ofFloat(visualPos, (float) idx);
            slideAnim.setDuration(270L);
            slideAnim.setInterpolator(new OvershootInterpolator(0.85f));
            slideAnim.addUpdateListener(a -> {
                visualPos = (float) a.getAnimatedValue();
                invalidate();
            });
            slideAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (slideAnim != null) {
                slideAnim.cancel();
                slideAnim = null;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = 5f * density;
            float innerW = w - pad * 2f;
            float slotW = innerW / 5f;
            float drawSlot = rtl ? (4f - visualPos) : visualPos;
            float cx = pad + (drawSlot + 0.5f) * slotW;
            float pillW = Math.min(72f * density, Math.max(42f * density, slotW - 6f * density));
            float pillH = h - 10f * density;
            float top = (h - pillH) * 0.5f;
            float r = pillH * 0.5f;
            rf.set(cx - pillW * 0.5f, top, cx + pillW * 0.5f, top + pillH);
            c.drawRoundRect(rf, r, r, fillPaint);
            c.drawRoundRect(rf, r, r, strokePaint);
        }
    }
}
