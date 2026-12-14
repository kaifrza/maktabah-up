package com.maktabah.kaif;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

/** One press feedback (ripple + small press-in scale) shared by the header buttons and the tray of both readers. */
final class MuFx {
    static final float ICON_SCALE = .84f;     // header icon buttons
    static final float ITEM_SCALE = .90f;     // tray items (icon + label)

    private MuFx() { }

    private static ColorStateList tint(int color) { return ColorStateList.valueOf((color & 0x00FFFFFF) | 0x40000000); }

    /** Round ripple for an icon button. */
    static RippleDrawable ovalRipple(int color) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(tint(color), null, mask);
    }

    /** Rounded background of `fill` that ripples in `rippleColor` while pressed. */
    static RippleDrawable roundRipple(int fill, int rippleColor, float radiusPx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(radiusPx);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(tint(rippleColor), bg, mask);
    }

    static void pressScale(View v, boolean pressed, float scale) {
        v.animate().scaleX(pressed ? scale : 1f).scaleY(pressed ? scale : 1f).setDuration(pressed ? 80 : 160).start();
    }

    /** Scale feedback for a view that keeps its own click listener (touch events still reach it). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void pressable(View v, final float scale) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) { if (x.isEnabled()) pressScale(x, true, scale); }
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) pressScale(x, false, scale);
            return false;
        });
    }
}
