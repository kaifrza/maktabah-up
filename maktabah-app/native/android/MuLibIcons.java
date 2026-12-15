package ak.maktabah.com;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/**
 * Crisp 24x24 vector icons rendered directly to Canvas with zero per-frame allocations.
 * Matches the Maktabah web SVG icon set across the Library header, source chips, view switcher,
 * empty states, sheets, and floating bottom navigation dock.
 */
final class MuLibIcons {

    static final int SEARCH = 1;
    static final int LAYERS = 2;
    static final int DOWNLOAD = 3;
    static final int CLOSE = 4;
    static final int MORE_VERT = 5;
    static final int GRID_2 = 6;
    static final int GRID_3 = 7;
    static final int LIST = 8;
    static final int CHEV_DOWN = 9;
    static final int CHECK = 10;
    static final int ALERT = 11;
    static final int TRASH = 12;
    static final int REFRESH = 13;
    static final int ARROW = 14;
    static final int FOLDER = 15;
    static final int PDF_DOC = 16;
    static final int BOOK_OPEN = 17;
    static final int CHIP_WHATSAPP = 18;
    static final int CHIP_TELEGRAM = 19;
    static final int CHIP_DOC = 20;

    // Bottom navigation dock icons
    static final int NAV_HOME = 30;
    static final int NAV_CLASSES = 31;
    static final int NAV_CATEGORIES = 32;
    static final int NAV_LIBRARY = 33;
    static final int NAV_MORE = 34;

    private MuLibIcons() { }

    static final class IconView extends View {
        private int kind;
        private int color = 0xFF1C1915;
        private boolean filled = false;
        private boolean rtlMirror = false;
        private float scale = 1f;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rf = new RectF();
        private ObjectAnimator bobAnim;

        IconView(Context ctx, int kind) {
            super(ctx);
            this.kind = kind;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
        }

        void setKind(int kind) {
            if (this.kind == kind) return;
            this.kind = kind;
            invalidate();
        }

        int getKind() {
            return kind;
        }

        void setColor(int color) {
            if (this.color == color) return;
            this.color = color;
            invalidate();
        }

        void setFilled(boolean filled) {
            if (this.filled == filled) return;
            this.filled = filled;
            invalidate();
        }

        void setRtlMirror(boolean mirror) {
            if (this.rtlMirror == mirror) return;
            this.rtlMirror = mirror;
            invalidate();
        }

        void setIconScale(float scale) {
            this.scale = scale;
            invalidate();
        }

        void setBobbing(boolean active) {
            if (active) {
                if (bobAnim != null && bobAnim.isRunning()) return;
                float d = getResources().getDisplayMetrics().density;
                bobAnim = ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, 0f, 2.5f * d, 0f);
                bobAnim.setDuration(1100L);
                bobAnim.setRepeatCount(ValueAnimator.INFINITE);
                bobAnim.setInterpolator(new AccelerateDecelerateInterpolator());
                bobAnim.start();
            } else if (bobAnim != null) {
                bobAnim.cancel();
                bobAnim = null;
                setTranslationY(0f);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (bobAnim != null) {
                bobAnim.cancel();
                bobAnim = null;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth() - getPaddingLeft() - getPaddingRight();
            int h = getHeight() - getPaddingTop() - getPaddingBottom();
            int side = Math.min(w, h);
            if (side <= 0) return;

            float s = (side / 24f) * scale;
            float cx = getPaddingLeft() + w * 0.5f;
            float cy = getPaddingTop() + h * 0.5f;

            c.save();
            c.translate(cx, cy);
            if (rtlMirror) c.scale(-1f, 1f);
            c.scale(s, s);
            c.translate(-12f, -12f);

            stroke.setColor(color);
            stroke.setStrokeWidth(1.9f);
            fill.setColor(color);
            path.reset();

            switch (kind) {
                case SEARCH:
                    c.drawCircle(10.8f, 10.8f, 6.6f, stroke);
                    c.drawLine(15.8f, 15.8f, 20.2f, 20.2f, stroke);
                    break;

                case LAYERS:
                    // Multi-window split panes icon
                    rf.set(3.4f, 4.4f, 20.6f, 19.6f);
                    c.drawRoundRect(rf, 2.8f, 2.8f, stroke);
                    c.drawLine(12f, 4.4f, 12f, 19.6f, stroke);
                    break;

                case DOWNLOAD:
                    c.drawLine(12f, 4.2f, 12f, 15.2f, stroke);
                    path.moveTo(7.8f, 11.4f);
                    path.lineTo(12f, 15.6f);
                    path.lineTo(16.2f, 11.4f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(4.5f, 17.4f);
                    path.lineTo(4.5f, 18.6f);
                    path.quadTo(4.5f, 20f, 5.9f, 20f);
                    path.lineTo(18.1f, 20f);
                    path.quadTo(19.5f, 20f, 19.5f, 18.6f);
                    path.lineTo(19.5f, 17.4f);
                    c.drawPath(path, stroke);
                    break;

                case CLOSE:
                    stroke.setStrokeWidth(2.1f);
                    c.drawLine(6.2f, 6.2f, 17.8f, 17.8f, stroke);
                    c.drawLine(17.8f, 6.2f, 6.2f, 17.8f, stroke);
                    break;

                case MORE_VERT:
                    c.drawCircle(12f, 5.8f, 1.65f, fill);
                    c.drawCircle(12f, 12f, 1.65f, fill);
                    c.drawCircle(12f, 18.2f, 1.65f, fill);
                    break;

                case GRID_2:
                    stroke.setStrokeWidth(1.85f);
                    rf.set(3.6f, 3.6f, 10.6f, 10.6f);
                    c.drawRoundRect(rf, 2.1f, 2.1f, stroke);
                    rf.set(13.4f, 3.6f, 20.4f, 10.6f);
                    c.drawRoundRect(rf, 2.1f, 2.1f, stroke);
                    rf.set(3.6f, 13.4f, 10.6f, 20.4f);
                    c.drawRoundRect(rf, 2.1f, 2.1f, stroke);
                    rf.set(13.4f, 13.4f, 20.4f, 20.4f);
                    c.drawRoundRect(rf, 2.1f, 2.1f, stroke);
                    break;

                case GRID_3:
                    // 3x3 scholarly shelf grid
                    for (int r = 0; r < 3; r++) {
                        for (int col = 0; col < 3; col++) {
                            float x = 3.6f + col * 6.2f;
                            float y = 3.6f + r * 6.2f;
                            rf.set(x, y, x + 4.2f, y + 4.2f);
                            c.drawRoundRect(rf, 1.15f, 1.15f, fill);
                        }
                    }
                    break;

                case LIST:
                    stroke.setStrokeWidth(2.0f);
                    c.drawCircle(4.8f, 6.4f, 1.25f, fill);
                    c.drawLine(8.8f, 6.4f, 20.2f, 6.4f, stroke);
                    c.drawCircle(4.8f, 12f, 1.25f, fill);
                    c.drawLine(8.8f, 12f, 20.2f, 12f, stroke);
                    c.drawCircle(4.8f, 17.6f, 1.25f, fill);
                    c.drawLine(8.8f, 17.6f, 20.2f, 17.6f, stroke);
                    break;

                case CHEV_DOWN:
                    stroke.setStrokeWidth(2.0f);
                    path.moveTo(6.5f, 9.2f);
                    path.lineTo(12f, 14.8f);
                    path.lineTo(17.5f, 9.2f);
                    c.drawPath(path, stroke);
                    break;

                case CHECK:
                    stroke.setStrokeWidth(2.3f);
                    path.moveTo(5.2f, 12.6f);
                    path.lineTo(9.8f, 17.2f);
                    path.lineTo(18.8f, 7.6f);
                    c.drawPath(path, stroke);
                    break;

                case ALERT:
                    c.drawCircle(12f, 12f, 8.8f, stroke);
                    c.drawLine(12f, 7.8f, 12f, 12.6f, stroke);
                    c.drawCircle(12f, 16.0f, 1.15f, fill);
                    break;

                case TRASH:
                    c.drawLine(4.2f, 6.5f, 19.8f, 6.5f, stroke);
                    path.moveTo(9.2f, 6.5f);
                    path.lineTo(9.2f, 4.6f);
                    path.quadTo(9.2f, 3.6f, 10.2f, 3.6f);
                    path.lineTo(13.8f, 3.6f);
                    path.quadTo(14.8f, 3.6f, 14.8f, 4.6f);
                    path.lineTo(14.8f, 6.5f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(6.2f, 6.5f);
                    path.lineTo(7.1f, 18.8f);
                    path.quadTo(7.2f, 20.2f, 8.6f, 20.2f);
                    path.lineTo(15.4f, 20.2f);
                    path.quadTo(16.8f, 20.2f, 16.9f, 18.8f);
                    path.lineTo(17.8f, 6.5f);
                    c.drawPath(path, stroke);
                    c.drawLine(10.2f, 10.2f, 10.5f, 16.6f, stroke);
                    c.drawLine(13.8f, 10.2f, 13.5f, 16.6f, stroke);
                    break;

                case REFRESH:
                    rf.set(4.5f, 4.5f, 19.5f, 19.5f);
                    c.drawArc(rf, -55f, 290f, false, stroke);
                    path.moveTo(19.6f, 5.4f);
                    path.lineTo(19.6f, 9.6f);
                    path.lineTo(15.4f, 9.6f);
                    c.drawPath(path, stroke);
                    break;

                case ARROW:
                    stroke.setStrokeWidth(2.0f);
                    c.drawLine(5.5f, 12f, 18.5f, 12f, stroke);
                    path.moveTo(13.2f, 6.8f);
                    path.lineTo(18.6f, 12f);
                    path.lineTo(13.2f, 17.2f);
                    c.drawPath(path, stroke);
                    break;

                case FOLDER:
                    path.moveTo(3.5f, 7.2f);
                    path.quadTo(3.5f, 5.4f, 5.3f, 5.4f);
                    path.lineTo(9.4f, 5.4f);
                    path.lineTo(11.3f, 7.6f);
                    path.lineTo(18.7f, 7.6f);
                    path.quadTo(20.5f, 7.6f, 20.5f, 9.4f);
                    path.lineTo(20.5f, 17.2f);
                    path.quadTo(20.5f, 19.0f, 18.7f, 19.0f);
                    path.lineTo(5.3f, 19.0f);
                    path.quadTo(3.5f, 19.0f, 3.5f, 17.2f);
                    path.close();
                    c.drawPath(path, stroke);
                    break;

                case PDF_DOC:
                case CHIP_DOC:
                    path.moveTo(6.2f, 3.4f);
                    path.lineTo(14.2f, 3.4f);
                    path.lineTo(18.4f, 7.6f);
                    path.lineTo(18.4f, 19.0f);
                    path.quadTo(18.4f, 20.6f, 16.8f, 20.6f);
                    path.lineTo(6.2f, 20.6f);
                    path.quadTo(4.6f, 20.6f, 4.6f, 19.0f);
                    path.lineTo(4.6f, 5.0f);
                    path.quadTo(4.6f, 3.4f, 6.2f, 3.4f);
                    path.close();
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(13.8f, 3.5f);
                    path.lineTo(13.8f, 8.0f);
                    path.lineTo(18.3f, 8.0f);
                    c.drawPath(path, stroke);
                    c.drawLine(8.2f, 12.2f, 14.8f, 12.2f, stroke);
                    c.drawLine(8.2f, 15.8f, 13.0f, 15.8f, stroke);
                    break;

                case BOOK_OPEN:
                    path.moveTo(3.2f, 5.6f);
                    path.quadTo(7.6f, 5.6f, 12f, 7.7f);
                    path.lineTo(12f, 19.4f);
                    path.quadTo(7.8f, 17.5f, 3.2f, 17.5f);
                    path.close();
                    if (filled) c.drawPath(path, fill); else c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(20.8f, 5.6f);
                    path.quadTo(16.4f, 5.6f, 12f, 7.7f);
                    path.lineTo(12f, 19.4f);
                    path.quadTo(16.2f, 17.5f, 20.8f, 17.5f);
                    path.close();
                    if (filled) c.drawPath(path, fill); else c.drawPath(path, stroke);
                    break;

                case CHIP_WHATSAPP:
                    rf.set(4.0f, 3.8f, 20.0f, 19.6f);
                    c.drawArc(rf, 142f, 308f, false, stroke);
                    path.moveTo(6.2f, 16.8f);
                    path.lineTo(4.4f, 20.4f);
                    path.lineTo(8.5f, 19.0f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(9.2f, 8.8f);
                    path.quadTo(9.2f, 14.2f, 15.2f, 14.8f);
                    c.drawPath(path, stroke);
                    break;

                case CHIP_TELEGRAM:
                    path.moveTo(20.4f, 4.4f);
                    path.lineTo(3.4f, 11.1f);
                    path.lineTo(9.8f, 13.4f);
                    path.lineTo(17.2f, 20.0f);
                    path.close();
                    c.drawPath(path, stroke);
                    c.drawLine(9.8f, 13.4f, 20.2f, 4.6f, stroke);
                    break;

                case NAV_HOME:
                    stroke.setStrokeWidth(1.85f);
                    path.moveTo(4.2f, 10.8f);
                    path.lineTo(11.3f, 4.4f);
                    path.quadTo(12f, 3.8f, 12.7f, 4.4f);
                    path.lineTo(19.8f, 10.8f);
                    path.lineTo(19.8f, 18.8f);
                    path.quadTo(19.8f, 20.3f, 18.3f, 20.3f);
                    path.lineTo(14.8f, 20.3f);
                    path.lineTo(14.8f, 15.2f);
                    path.quadTo(14.8f, 14.2f, 13.8f, 14.2f);
                    path.lineTo(10.2f, 14.2f);
                    path.quadTo(9.2f, 14.2f, 9.2f, 15.2f);
                    path.lineTo(9.2f, 20.3f);
                    path.lineTo(5.7f, 20.3f);
                    path.quadTo(4.2f, 20.3f, 4.2f, 18.8f);
                    path.close();
                    if (filled) c.drawPath(path, fill);
                    c.drawPath(path, stroke);
                    break;

                case NAV_CLASSES:
                    stroke.setStrokeWidth(1.85f);
                    path.moveTo(12f, 4.4f);
                    path.lineTo(3.0f, 9.1f);
                    path.lineTo(12f, 13.8f);
                    path.lineTo(21.0f, 9.1f);
                    path.close();
                    if (filled) c.drawPath(path, fill);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(6.6f, 11.7f);
                    path.lineTo(6.6f, 16.0f);
                    path.cubicTo(6.6f, 17.6f, 9.1f, 18.8f, 12f, 18.8f);
                    path.cubicTo(14.9f, 18.8f, 17.4f, 17.6f, 17.4f, 16.0f);
                    path.lineTo(17.4f, 11.7f);
                    c.drawPath(path, stroke);
                    c.drawLine(21.0f, 9.1f, 21.0f, 14.6f, stroke);
                    break;

                case NAV_CATEGORIES:
                    stroke.setStrokeWidth(1.85f);
                    path.moveTo(12f, 3.8f);
                    path.lineTo(3.5f, 8.3f);
                    path.lineTo(12f, 12.8f);
                    path.lineTo(20.5f, 8.3f);
                    path.close();
                    if (filled) c.drawPath(path, fill);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(3.5f, 12.1f);
                    path.lineTo(12f, 16.6f);
                    path.lineTo(20.5f, 12.1f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(3.5f, 15.9f);
                    path.lineTo(12f, 20.4f);
                    path.lineTo(20.5f, 15.9f);
                    c.drawPath(path, stroke);
                    break;

                case NAV_LIBRARY:
                    stroke.setStrokeWidth(1.75f);
                    rf.set(4.0f, 4.5f, 8.6f, 19.5f);
                    if (filled) c.drawRoundRect(rf, 1.2f, 1.2f, fill);
                    c.drawRoundRect(rf, 1.2f, 1.2f, stroke);
                    rf.set(10.0f, 4.5f, 14.6f, 19.5f);
                    if (filled) c.drawRoundRect(rf, 1.2f, 1.2f, fill);
                    c.drawRoundRect(rf, 1.2f, 1.2f, stroke);
                    c.save();
                    c.rotate(-13f, 17.9f, 12.5f);
                    rf.set(15.6f, 5.2f, 20.2f, 19.8f);
                    if (filled) c.drawRoundRect(rf, 1.2f, 1.2f, fill);
                    c.drawRoundRect(rf, 1.2f, 1.2f, stroke);
                    c.restore();
                    break;

                case NAV_MORE:
                    c.drawCircle(5.5f, 12f, 1.85f, fill);
                    c.drawCircle(12f, 12f, 1.85f, fill);
                    c.drawCircle(18.5f, 12f, 1.85f, fill);
                    break;

                default:
                    break;
            }
            c.restore();
        }
    }

    static int chipIconFor(String src) {
        if ("maktabah".equals(src)) return BOOK_OPEN;
        if ("whatsapp".equals(src)) return CHIP_WHATSAPP;
        if ("telegram".equals(src)) return CHIP_TELEGRAM;
        if ("download".equals(src)) return DOWNLOAD;
        if ("documents".equals(src)) return CHIP_DOC;
        return FOLDER;
    }
}
