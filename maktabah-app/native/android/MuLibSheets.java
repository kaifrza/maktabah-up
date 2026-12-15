package ak.maktabah.com;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Native animated overlays for MuLibraryView:
 * 1. Touch-scrubbable 4-mode Sort Popup (tap OR press-and-slide down with radial ripple + haptics)
 * 2. Interactive drag-to-dismiss Book Details Bottom Sheet
 * 3. Interactive drag-to-dismiss Multi-Window Bottom Sheet
 * 4. Styled Delete / Missing-File Confirmation Dialogs
 */
final class MuLibSheets {

    interface HapticSink {
        void fire(String kind);
    }

    interface SortCallback {
        void onSortSelected(String key);
        void onDismissed();
    }

    interface DetailCallback {
        void onOpen(MuLibraryView.LibItem item);
        void onDeleteConfirmed(MuLibraryView.LibItem item);
        void onClosed();
    }

    interface MultiCallback {
        void onChoose(String mode);
        void onClosed();
    }

    interface ConfirmCallback {
        void onConfirm();
        void onCancel();
    }

    private MuLibSheets() { }

    // ------------------------------------------------------------------
    // 1. Touch-Scrubbable Sort Popup (with radial hover ripple + spring open)
    // ------------------------------------------------------------------
    static final class SortPopup extends FrameLayout {
        private static final String[] KEYS = {"date", "recent", "name", "size"};
        private final float density;
        private final boolean dark;
        private final boolean ur;
        private final HapticSink haptic;
        private final SortCallback cb;
        private final LinearLayout card;
        private final ScrubRow[] rows = new ScrubRow[4];
        private final int[] cardLoc = new int[2];
        private int hotIdx = -1;
        private boolean dismissing = false;

        SortPopup(Context ctx, boolean dark, boolean ur, String currentSort, String[] labels,
                  View anchor, ViewGroup host, HapticSink haptic, SortCallback cb) {
            super(ctx);
            this.dark = dark;
            this.ur = ur;
            this.haptic = haptic;
            this.cb = cb;
            this.density = ctx.getResources().getDisplayMetrics().density;

            setClickable(true);
            setOnClickListener(v -> dismiss());

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), dp(6), dp(6), dp(6));
            card.setElevation(dp(18));
            card.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setColor(dark ? 0xFF171E27 : 0xFFFFFFFF);
            cbg.setCornerRadius(dp(22));
            cbg.setStroke(Math.max(1, dp(1)), dark ? 0x1CEEF3F8 : 0xFFE5DED2);
            card.setBackground(cbg);

            int menuW = dp(194);
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                boolean checked = KEYS[i].equals(currentSort);
                ScrubRow r = new ScrubRow(ctx, dark, ur, labels[i], checked);
                r.setOnClickListener(v -> choose(idx));
                rows[i] = r;
                card.addView(r, new LinearLayout.LayoutParams(menuW - dp(12), dp(46)));
            }

            // Position anchored beneath sort button (RTL/LTR aware)
            int[] hostLoc = new int[2];
            int[] anchorLoc = new int[2];
            host.getLocationInWindow(hostLoc);
            anchor.getLocationInWindow(anchorLoc);
            int top = (anchorLoc[1] - hostLoc[1]) + anchor.getHeight() + dp(6);
            int left;
            if (ur) {
                left = Math.max(dp(12), anchorLoc[0] - hostLoc[0]);
            } else {
                left = (anchorLoc[0] - hostLoc[0]) + anchor.getWidth() - menuW;
                left = Math.max(dp(12), Math.min(left, host.getWidth() - menuW - dp(12)));
            }
            int maxTop = Math.max(dp(60), host.getHeight() - dp(240));
            top = Math.min(top, maxTop);

            LayoutParams lp = new LayoutParams(menuW, -2, Gravity.TOP | Gravity.LEFT);
            lp.leftMargin = left;
            lp.topMargin = top;
            addView(card, lp);

            // Spring open animation
            card.setPivotX(ur ? dp(20) : menuW - dp(20));
            card.setPivotY(0f);
            card.setAlpha(0f);
            card.setScaleX(0.92f);
            card.setScaleY(0.88f);
            card.setTranslationY(-dp(6));
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setDuration(190L).setInterpolator(new OvershootInterpolator(0.9f)).start();
        }

        void updateScrub(float rawX, float rawY) {
            if (dismissing) return;
            card.getLocationOnScreen(cardLoc);
            float localY = rawY - cardLoc[1] - card.getPaddingTop();
            float localX = rawX - cardLoc[0] - card.getPaddingLeft();
            int hit = -1;
            if (localY >= 0) {
                int rowH = dp(46);
                int idx = (int) (localY / rowH);
                if (idx >= 0 && idx < rows.length) hit = idx;
                else if (idx >= rows.length) hit = rows.length - 1;
            }
            if (hit != hotIdx) {
                if (hotIdx >= 0) rows[hotIdx].setHot(false, 0f);
                hotIdx = hit;
                for (ScrubRow r : rows) r.setScrubActive(hotIdx >= 0);
                if (hotIdx >= 0) {
                    rows[hotIdx].setHot(true, localX);
                    if (haptic != null) haptic.fire("tick");
                }
            }
        }

        void finishScrub() {
            if (hotIdx >= 0) choose(hotIdx);
            else dismiss();
        }

        private void choose(int idx) {
            if (dismissing) return;
            if (haptic != null) haptic.fire("light");
            dismiss();
            if (cb != null) cb.onSortSelected(KEYS[idx]);
        }

        void dismiss() {
            if (dismissing) return;
            dismissing = true;
            card.animate().cancel();
            card.animate().alpha(0f).scaleX(0.94f).scaleY(0.92f).translationY(-dp(4))
                    .setDuration(120L).setInterpolator(new AccelerateInterpolator())
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            ViewGroup p = (ViewGroup) getParent();
                            if (p != null) p.removeView(SortPopup.this);
                            if (cb != null) cb.onDismissed();
                        }
                    }).start();
        }

        private int dp(float v) {
            return Math.round(v * density);
        }

        private static final class ScrubRow extends FrameLayout {
            private final float density;
            private final boolean dark;
            private final boolean checked;
            private final TextView label;
            private final MuLibIcons.IconView checkIcon;
            private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private boolean hot = false;
            private float ripX, ripR, ripMaxR, ripAlpha;
            private ValueAnimator ripAnim;

            ScrubRow(Context ctx, boolean dark, boolean ur, String text, boolean checked) {
                super(ctx);
                this.dark = dark;
                this.checked = checked;
                this.density = ctx.getResources().getDisplayMetrics().density;
                setWillNotDraw(false);
                setClickable(true);

                int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
                int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), 0, dp(14), 0);
                row.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);

                label = new TextView(ctx);
                label.setText(text);
                label.setTextSize(14.5f);
                label.setTextColor(checked ? accent : ink);
                label.setTypeface(Typeface.DEFAULT, checked ? Typeface.BOLD : Typeface.NORMAL);
                MuFonts.apply(label, text, checked);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

                checkIcon = new MuLibIcons.IconView(ctx, MuLibIcons.CHECK);
                checkIcon.setColor(accent);
                checkIcon.setAlpha(checked ? 1f : 0f);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(18), dp(18));
                clp.setMarginStart(dp(8));
                row.addView(checkIcon, clp);

                addView(row, new LayoutParams(-1, -1));
                bgPaint.setColor(dark ? 0x267CC4FA : 0x1A0D4F45);
                ripplePaint.setColor(dark ? 0x3D7CC4FA : 0x290D4F45);
            }

            void setScrubActive(boolean active) {
                if (checked) {
                    checkIcon.animate().alpha(active ? 0f : 1f).scaleX(active ? 0.5f : 1f).scaleY(active ? 0.5f : 1f)
                            .setDuration(120L).start();
                }
            }

            void setHot(boolean isHot, float touchX) {
                if (this.hot == isHot) return;
                this.hot = isHot;
                if (ripAnim != null) {
                    ripAnim.cancel();
                    ripAnim = null;
                }
                if (isHot) {
                    int w = Math.max(1, getWidth());
                    int h = Math.max(1, getHeight());
                    ripX = Math.max(0f, Math.min(w, touchX));
                    ripMaxR = (float) Math.hypot(Math.max(ripX, w - ripX), h * 0.6f);
                    ripAnim = ValueAnimator.ofFloat(0f, 1f);
                    ripAnim.setDuration(380L);
                    ripAnim.setInterpolator(new DecelerateInterpolator(1.6f));
                    ripAnim.addUpdateListener(a -> {
                        float f = (float) a.getAnimatedValue();
                        ripR = ripMaxR * f;
                        ripAlpha = 1f - f * 0.7f;
                        invalidate();
                    });
                    ripAnim.start();
                } else {
                    ripAlpha = 0f;
                    invalidate();
                }
            }

            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                int w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                float r = dp(15);
                if (hot) {
                    c.drawRoundRect(0, 0, w, h, r, r, bgPaint);
                }
                if (ripAlpha > 0.01f && ripR > 0f) {
                    ripplePaint.setAlpha(Math.round(ripAlpha * (dark ? 75 : 52)));
                    c.save();
                    android.graphics.Path clip = new android.graphics.Path();
                    clip.addRoundRect(0, 0, w, h, r, r, android.graphics.Path.Direction.CW);
                    c.clipPath(clip);
                    c.drawCircle(ripX, h * 0.5f, ripR, ripplePaint);
                    c.restore();
                }
            }

            private int dp(float v) {
                return Math.round(v * density);
            }
        }
    }

    // ------------------------------------------------------------------
    // 2. Reusable Interactive Bottom Sheet Shell (drag-to-dismiss + spring)
    // ------------------------------------------------------------------
    static class BottomSheetOverlay extends FrameLayout {
        final float density;
        final boolean dark;
        final boolean ur;
        final View scrim;
        final LinearLayout sheet;
        final LinearLayout body;
        final Runnable onClosed;
        private boolean dismissing = false;
        private float dragStartY;
        private boolean dragging = false;
        private VelocityTracker vt;
        private final int touchSlop;

        @SuppressLint("ClickableViewAccessibility")
        BottomSheetOverlay(Context ctx, boolean dark, boolean ur, String title, int bottomInset, Runnable onClosed) {
            super(ctx);
            this.dark = dark;
            this.ur = ur;
            this.onClosed = onClosed;
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            scrim = new View(ctx);
            scrim.setBackgroundColor(dark ? 0xA8000000 : 0x6214100A);
            scrim.setAlpha(0f);
            scrim.setOnClickListener(v -> dismiss());
            addView(scrim, new LayoutParams(-1, -1));

            sheet = new LinearLayout(ctx);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setClickable(true);
            sheet.setElevation(dp(24));
            sheet.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            sheet.setPadding(dp(20), dp(10), dp(20), dp(20) + Math.max(0, bottomInset));
            GradientDrawable sbg = new GradientDrawable();
            sbg.setColor(dark ? 0xFF151B23 : 0xFFFAF7F1);
            float r = dp(28);
            sbg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            sbg.setStroke(Math.max(1, dp(1)), dark ? 0x1AEEF3F8 : 0xFFE5DED2);
            sheet.setBackground(sbg);

            // Drag handle pill
            View handle = new View(ctx);
            GradientDrawable hbg = new GradientDrawable();
            hbg.setColor(dark ? 0x38EEF3F8 : 0x2B1C1915);
            hbg.setCornerRadius(dp(3));
            handle.setBackground(hbg);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(40), dp(4.5f));
            hlp.gravity = Gravity.CENTER_HORIZONTAL;
            hlp.bottomMargin = dp(12);
            sheet.addView(handle, hlp);

            // Header row (title + close button)
            LinearLayout head = new LinearLayout(ctx);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title);
            tvTitle.setTextSize(18f);
            tvTitle.setTextColor(dark ? 0xFFEEF3F8 : 0xFF1C1915);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            MuFonts.apply(tvTitle, title, true);
            head.addView(tvTitle, new LinearLayout.LayoutParams(0, -2, 1f));

            FrameLayout closeBtn = new FrameLayout(ctx);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setShape(GradientDrawable.OVAL);
            cbg.setColor(dark ? 0x16FFFFFF : 0x101C1915);
            closeBtn.setBackground(cbg);
            MuLibIcons.IconView closeIco = new MuLibIcons.IconView(ctx, MuLibIcons.CLOSE);
            closeIco.setColor(dark ? 0xFF94A1B0 : 0xFF575148);
            closeBtn.addView(closeIco, new LayoutParams(dp(18), dp(18), Gravity.CENTER));
            closeBtn.setOnClickListener(v -> dismiss());
            MuFx.pressable(closeBtn, 0.90f);
            head.addView(closeBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
            headLp.bottomMargin = dp(14);
            sheet.addView(head, headLp);

            ScrollView sv = new ScrollView(ctx);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(OVER_SCROLL_NEVER);
            body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            sv.addView(body, new LayoutParams(-1, -2));
            sheet.addView(sv, new LinearLayout.LayoutParams(-1, -2));

            int maxW = Math.min(ctx.getResources().getDisplayMetrics().widthPixels, dp(520));
            LayoutParams slp = new LayoutParams(maxW, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            addView(sheet, slp);

            // Interactive swipe-down-to-dismiss on the header/sheet
            sheet.setOnTouchListener((v, e) -> {
                if (dismissing) return true;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dragStartY = e.getRawY();
                        dragging = false;
                        if (vt != null) vt.recycle();
                        vt = VelocityTracker.obtain();
                        vt.addMovement(e);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (vt != null) vt.addMovement(e);
                        float dy = e.getRawY() - dragStartY;
                        if (!dragging && dy > touchSlop) dragging = true;
                        if (dragging) {
                            float clamped = Math.max(0f, dy);
                            sheet.setTranslationY(clamped);
                            float h = Math.max(dp(180), sheet.getHeight());
                            scrim.setAlpha(Math.max(0f, 1f - clamped / h));
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        float velY = 0f;
                        if (vt != null) {
                            vt.computeCurrentVelocity(1000);
                            velY = vt.getYVelocity();
                            vt.recycle();
                            vt = null;
                        }
                        if (dragging) {
                            float cur = sheet.getTranslationY();
                            if (cur > dp(90) || velY > dp(650)) dismiss();
                            else {
                                sheet.animate().translationY(0f).setDuration(240L)
                                        .setInterpolator(new OvershootInterpolator(0.75f)).start();
                                scrim.animate().alpha(1f).setDuration(200L).start();
                            }
                            dragging = false;
                        }
                        return true;
                    default:
                        return false;
                }
            });

            // Entrance spring
            sheet.post(() -> {
                sheet.setTranslationY(Math.max(dp(260), sheet.getHeight()));
                scrim.animate().alpha(1f).setDuration(220L).start();
                sheet.animate().translationY(0f).setDuration(300L)
                        .setInterpolator(new DecelerateInterpolator(2.1f)).start();
            });
        }

        void dismiss() {
            if (dismissing) return;
            dismissing = true;
            scrim.animate().alpha(0f).setDuration(180L).start();
            sheet.animate().translationY(Math.max(dp(260), sheet.getHeight()))
                    .setDuration(200L).setInterpolator(new AccelerateInterpolator(1.3f))
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            ViewGroup p = (ViewGroup) getParent();
                            if (p != null) p.removeView(BottomSheetOverlay.this);
                            if (onClosed != null) onClosed.run();
                        }
                    }).start();
        }

        int dp(float v) {
            return Math.round(v * density);
        }
    }

    // ------------------------------------------------------------------
    // 3. Book Details Bottom Sheet
    // ------------------------------------------------------------------
    static BottomSheetOverlay createBookDetailsSheet(
            Context ctx, boolean dark, boolean ur, int bottomInset,
            final MuLibraryView.LibItem item, boolean missing,
            String titleStr, String infoSize, String infoPages, String infoAdded,
            String openBookTxt, String deletePhoneTxt,
            String delTitle, String delMsg, String delBtn, String cancelBtn,
            final ViewGroup dialogHost, final HapticSink haptic, final DetailCallback cb) {

        final BottomSheetOverlay sheet = new BottomSheetOverlay(ctx, dark, ur, titleStr, bottomInset,
                () -> { if (cb != null) cb.onClosed(); });
        float d = ctx.getResources().getDisplayMetrics().density;
        int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
        int muted = dark ? 0xFF94A1B0 : 0xFF575148;
        int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;
        int danger = dark ? 0xFFFFB4AB : 0xFFB42318;
        int surface = dark ? 0xFF1B222C : 0xFFFFFFFF;
        int border = dark ? 0x1AEEF3F8 : 0xFFE5DED2;

        // Book summary row (mini hardcover + title + author)
        LinearLayout sum = new LinearLayout(ctx);
        sum.setOrientation(LinearLayout.HORIZONTAL);
        sum.setGravity(Gravity.CENTER_VERTICAL);
        MuLibCover.CoverView cov = new MuLibCover.CoverView(ctx);
        cov.setFixedAspect(false);
        cov.configureMode(MuLibCover.CoverView.MODE_MINI, dark, ur);
        cov.bindItem(item, missing, Math.round(54 * d), null);
        sum.addView(cov, new LinearLayout.LayoutParams(Math.round(54 * d), Math.round(80 * d)));

        LinearLayout infoCol = new LinearLayout(ctx);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = new TextView(ctx);
        nameTv.setText(item.title);
        nameTv.setTextSize(15.5f);
        nameTv.setTextColor(ink);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameTv.setMaxLines(3);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        MuFonts.apply(nameTv, item.title, true);
        infoCol.addView(nameTv, new LinearLayout.LayoutParams(-1, -2));

        if (item.author != null && !item.author.isEmpty()) {
            TextView auTv = new TextView(ctx);
            auTv.setText(item.author);
            auTv.setTextSize(13f);
            auTv.setTextColor(muted);
            auTv.setMaxLines(2);
            auTv.setEllipsize(TextUtils.TruncateAt.END);
            MuFonts.apply(auTv, item.author, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = Math.round(3 * d);
            infoCol.addView(auTv, alp);
        }
        LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(0, -2, 1f);
        iclp.setMarginStart(Math.round(14 * d));
        sum.addView(infoCol, iclp);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.bottomMargin = Math.round(14 * d);
        sheet.body.addView(sum, slp);

        // Metadata group card
        LinearLayout group = new LinearLayout(ctx);
        group.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gbg = new GradientDrawable();
        gbg.setColor(surface);
        gbg.setCornerRadius(Math.round(20 * d));
        gbg.setStroke(Math.max(1, Math.round(d)), border);
        group.setBackground(gbg);

        addInfoRow(ctx, group, infoSize, "\u2066" + MuLibraryView.formatBytes(item.size) + "\u2069", ink, muted, border, false);
        if (item.pages > 0) {
            addInfoRow(ctx, group, infoPages, String.valueOf(item.pages), ink, muted, border, true);
        }
        String dateStr = formatDate(item.date, ur);
        if (!dateStr.isEmpty()) {
            addInfoRow(ctx, group, infoAdded, dateStr, ink, muted, border, true);
        }

        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.bottomMargin = Math.round(16 * d);
        sheet.body.addView(group, glp);

        // Action buttons
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.VERTICAL);

        TextView openBtn = makePillButton(ctx, openBookTxt, accent, onAccent, 0, null);
        openBtn.setOnClickListener(v -> {
            if (haptic != null) haptic.fire("light");
            sheet.dismiss();
            if (cb != null) cb.onOpen(item);
        });
        actions.addView(openBtn, new LinearLayout.LayoutParams(-1, Math.round(48 * d)));

        LinearLayout delRow = new LinearLayout(ctx);
        delRow.setOrientation(LinearLayout.HORIZONTAL);
        delRow.setGravity(Gravity.CENTER);
        delRow.setClickable(true);
        GradientDrawable dbg = new GradientDrawable();
        dbg.setColor(dark ? 0x22FFB4AB : 0x14B42318);
        dbg.setCornerRadius(Math.round(24 * d));
        delRow.setBackground(dbg);
        MuLibIcons.IconView trashIco = new MuLibIcons.IconView(ctx, MuLibIcons.TRASH);
        trashIco.setColor(danger);
        delRow.addView(trashIco, new LinearLayout.LayoutParams(Math.round(18 * d), Math.round(18 * d)));
        TextView delTv = new TextView(ctx);
        delTv.setText(deletePhoneTxt);
        delTv.setTextSize(14.5f);
        delTv.setTextColor(danger);
        delTv.setTypeface(Typeface.DEFAULT_BOLD);
        MuFonts.apply(delTv, deletePhoneTxt, true);
        LinearLayout.LayoutParams dtlp = new LinearLayout.LayoutParams(-2, -2);
        dtlp.setMarginStart(Math.round(8 * d));
        delRow.addView(delTv, dtlp);
        MuFx.pressable(delRow, 0.96f);
        delRow.setOnClickListener(v -> {
            if (haptic != null) haptic.fire("tick");
            sheet.dismiss();
            ConfirmOverlay dlg = createConfirmDialog(ctx, dark, ur, delTitle, delMsg, delBtn, cancelBtn, true, haptic,
                    new ConfirmCallback() {
                        @Override public void onConfirm() { if (cb != null) cb.onDeleteConfirmed(item); }
                        @Override public void onCancel() { }
                    });
            dialogHost.addView(dlg, new FrameLayout.LayoutParams(-1, -1));
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, Math.round(48 * d));
        dlp.topMargin = Math.round(10 * d);
        actions.addView(delRow, dlp);

        sheet.body.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        return sheet;
    }

    // ------------------------------------------------------------------
    // 4. Multi-Window Bottom Sheet
    // ------------------------------------------------------------------
    static BottomSheetOverlay createMultiWindowSheet(
            Context ctx, boolean dark, boolean ur, int bottomInset,
            String titleStr, String subStr, String lastLabel, List<String> mwTitles,
            String newBtnTxt, String resumeBtnTxt, final HapticSink haptic, final MultiCallback cb) {

        final BottomSheetOverlay sheet = new BottomSheetOverlay(ctx, dark, ur, titleStr, bottomInset,
                () -> { if (cb != null) cb.onClosed(); });
        float d = ctx.getResources().getDisplayMetrics().density;
        int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
        int muted = dark ? 0xFF94A1B0 : 0xFF575148;
        int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;
        int surface = dark ? 0xFF1B222C : 0xFFF4EFE5;

        TextView sub = new TextView(ctx);
        sub.setText(subStr);
        sub.setTextSize(14f);
        sub.setTextColor(muted);
        MuFonts.apply(sub, subStr, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.bottomMargin = Math.round(12 * d);
        sheet.body.addView(sub, slp);

        if (mwTitles != null && !mwTitles.isEmpty()) {
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < mwTitles.size(); i++) {
                if (i > 0) joined.append(" · ");
                joined.append(mwTitles.get(i));
            }
            LinearLayout lastCard = new LinearLayout(ctx);
            lastCard.setOrientation(LinearLayout.VERTICAL);
            lastCard.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));
            GradientDrawable lbg = new GradientDrawable();
            lbg.setColor(surface);
            lbg.setCornerRadius(Math.round(16 * d));
            lastCard.setBackground(lbg);

            TextView lk = new TextView(ctx);
            lk.setText(lastLabel);
            lk.setTextSize(11.5f);
            lk.setTextColor(accent);
            lk.setTypeface(Typeface.DEFAULT_BOLD);
            MuFonts.apply(lk, lastLabel, true);
            lastCard.addView(lk, new LinearLayout.LayoutParams(-1, -2));

            TextView lv = new TextView(ctx);
            lv.setText(joined.toString());
            lv.setTextSize(13.5f);
            lv.setTextColor(ink);
            lv.setMaxLines(2);
            lv.setEllipsize(TextUtils.TruncateAt.END);
            MuFonts.apply(lv, lv.getText(), false);
            LinearLayout.LayoutParams lvlp = new LinearLayout.LayoutParams(-1, -2);
            lvlp.topMargin = Math.round(3 * d);
            lastCard.addView(lv, lvlp);

            LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(-1, -2);
            lclp.bottomMargin = Math.round(14 * d);
            sheet.body.addView(lastCard, lclp);
        }

        TextView newBtn = makePillButton(ctx, newBtnTxt, accent, onAccent, 0, null);
        newBtn.setOnClickListener(v -> {
            if (haptic != null) haptic.fire("light");
            sheet.dismiss();
            if (cb != null) cb.onChoose("new");
        });
        sheet.body.addView(newBtn, new LinearLayout.LayoutParams(-1, Math.round(48 * d)));

        if (mwTitles != null && !mwTitles.isEmpty()) {
            String rLabel = resumeBtnTxt + " (" + mwTitles.size() + ")";
            TextView resBtn = makePillButton(ctx, rLabel, surface, ink, dark ? 0x1EEEF3F8 : 0xFFE0D8CA, null);
            resBtn.setOnClickListener(v -> {
                if (haptic != null) haptic.fire("light");
                sheet.dismiss();
                if (cb != null) cb.onChoose("resume");
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.round(48 * d));
            rlp.topMargin = Math.round(10 * d);
            sheet.body.addView(resBtn, rlp);
        }

        return sheet;
    }

    // ------------------------------------------------------------------
    // 5. Styled Confirmation Dialog (Delete / Missing File Re-download)
    // ------------------------------------------------------------------
    static final class ConfirmOverlay extends FrameLayout {
        private final View scrim;
        private final LinearLayout card;
        private boolean dismissing = false;

        ConfirmOverlay(Context ctx, boolean dark, boolean ur, String title, String msg,
                       String okText, String cancelText, boolean danger,
                       final HapticSink haptic, final ConfirmCallback cb) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
            int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;
            int errBg = dark ? 0xFFB42318 : 0xFFB42318;

            scrim = new View(ctx);
            scrim.setBackgroundColor(dark ? 0xAD000000 : 0x6614100A);
            scrim.setAlpha(0f);
            scrim.setOnClickListener(v -> {
                dismiss();
                if (cb != null) cb.onCancel();
            });
            addView(scrim, new LayoutParams(-1, -1));

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setClickable(true);
            card.setElevation(dp(24, d));
            card.setPadding(dp(22, d), dp(22, d), dp(22, d), dp(18, d));
            card.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setColor(dark ? 0xFF171E27 : 0xFFFAF7F1);
            cbg.setCornerRadius(dp(24, d));
            cbg.setStroke(Math.max(1, dp(1, d)), dark ? 0x1CEEF3F8 : 0xFFE5DED2);
            card.setBackground(cbg);

            TextView tvT = new TextView(ctx);
            tvT.setText(title);
            tvT.setTextSize(17.5f);
            tvT.setTextColor(ink);
            tvT.setTypeface(Typeface.DEFAULT_BOLD);
            MuFonts.apply(tvT, title, true);
            card.addView(tvT, new LinearLayout.LayoutParams(-1, -2));

            TextView tvM = new TextView(ctx);
            tvM.setText(msg);
            tvM.setTextSize(14f);
            tvM.setTextColor(muted);
            tvM.setLineSpacing(0f, ur ? 1.35f : 1.2f);
            MuFonts.apply(tvM, msg, false);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = dp(8, d);
            mlp.bottomMargin = dp(18, d);
            card.addView(tvM, mlp);

            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.END);

            TextView cancelBtn = makePillButton(ctx, cancelText,
                    dark ? 0xFF232B37 : 0xFFEDE6D8, ink, 0, null);
            cancelBtn.setPadding(dp(18, d), 0, dp(18, d), 0);
            cancelBtn.setOnClickListener(v -> {
                if (haptic != null) haptic.fire("tick");
                dismiss();
                if (cb != null) cb.onCancel();
            });
            btnRow.addView(cancelBtn, new LinearLayout.LayoutParams(-2, dp(42, d)));

            TextView okBtn = makePillButton(ctx, okText,
                    danger ? errBg : accent, danger ? 0xFFFFFFFF : onAccent, 0, null);
            okBtn.setPadding(dp(20, d), 0, dp(20, d), 0);
            okBtn.setOnClickListener(v -> {
                if (haptic != null) haptic.fire(danger ? "confirm" : "light");
                dismiss();
                if (cb != null) cb.onConfirm();
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, dp(42, d));
            olp.setMarginStart(dp(10, d));
            btnRow.addView(okBtn, olp);

            card.addView(btnRow, new LinearLayout.LayoutParams(-1, -2));

            int maxW = Math.min(ctx.getResources().getDisplayMetrics().widthPixels - dp(40, d), dp(380, d));
            addView(card, new LayoutParams(maxW, -2, Gravity.CENTER));

            card.setAlpha(0f);
            card.setScaleX(0.92f);
            card.setScaleY(0.92f);
            scrim.animate().alpha(1f).setDuration(180L).start();
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L)
                    .setInterpolator(new OvershootInterpolator(0.9f)).start();
        }

        void dismiss() {
            if (dismissing) return;
            dismissing = true;
            scrim.animate().alpha(0f).setDuration(150L).start();
            card.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(150L)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            ViewGroup p = (ViewGroup) getParent();
                            if (p != null) p.removeView(ConfirmOverlay.this);
                        }
                    }).start();
        }

        private static int dp(float v, float d) {
            return Math.round(v * d);
        }
    }

    static ConfirmOverlay createConfirmDialog(
            Context ctx, boolean dark, boolean ur, String title, String msg,
            String okText, String cancelText, boolean danger,
            HapticSink haptic, ConfirmCallback cb) {
        return new ConfirmOverlay(ctx, dark, ur, title, msg, okText, cancelText, danger, haptic, cb);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------
    private static void addInfoRow(Context ctx, LinearLayout parent, String k, String v,
                                   int ink, int muted, int border, boolean divider) {
        float d = ctx.getResources().getDisplayMetrics().density;
        if (divider) {
            View line = new View(ctx);
            line.setBackgroundColor(border);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(d * 0.8f)));
            llp.setMarginStart(Math.round(16 * d));
            llp.setMarginEnd(Math.round(16 * d));
            parent.addView(line, llp);
        }
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(16 * d), Math.round(12 * d), Math.round(16 * d), Math.round(12 * d));

        TextView tk = new TextView(ctx);
        tk.setText(k);
        tk.setTextSize(13.5f);
        tk.setTextColor(muted);
        MuFonts.apply(tk, k, false);
        row.addView(tk, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView tv = new TextView(ctx);
        tv.setText(v);
        tv.setTextSize(13.5f);
        tv.setTextColor(ink);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        MuFonts.apply(tv, v, true);
        row.addView(tv, new LinearLayout.LayoutParams(-2, -2));

        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private static TextView makePillButton(Context ctx, String text, int bg, int fg, int stroke, Typeface tf) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView b = new TextView(ctx);
        b.setText(text);
        b.setTextSize(14.5f);
        b.setTextColor(fg);
        b.setTypeface(tf != null ? tf : Typeface.DEFAULT_BOLD);
        MuFonts.apply(b, text, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(Math.round(24 * d));
        if (stroke != 0) g.setStroke(Math.max(1, Math.round(d)), stroke);
        b.setBackground(g);
        b.setClickable(true);
        MuFx.pressable(b, 0.96f);
        return b;
    }

    private static String formatDate(long ts, boolean ur) {
        if (ts <= 0) return "";
        try {
            Locale loc = ur ? new Locale("ur", "PK") : Locale.UK;
            return DateFormat.getDateInstance(DateFormat.MEDIUM, loc).format(new Date(ts));
        } catch (Throwable ignored) {
            return "";
        }
    }
}
