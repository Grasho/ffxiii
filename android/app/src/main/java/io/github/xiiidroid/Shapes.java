package io.github.xiiidroid;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;

/** The shapes of the start screen: plates with two cut corners, and diamond marks. */
final class Shapes {
    static final int TEXT = 0xFFF0F6FF;
    static final int SOFT_TEXT = 0xFFB9D2EA;
    static final int INK = 0xFF06203A;
    static final int NIGHT = 0xFF051426;
    static final int LINE = 0xFF8FD0EC;
    static final int ACCENT = 0xFF7FDCF5;
    static final int ICE = 0xFFD9F3FF;
    static final int ICE_END = 0xFF8CCBE8;

    private static final int[] PRESSED = { android.R.attr.state_pressed };
    private static final int[] FOCUSED = { android.R.attr.state_focused };
    private static final int[] CHECKED = { android.R.attr.state_checked };
    private static final int[] ANY = {};

    private Shapes() {}

    /** Bright ice while focused, so the selected button is plain to see from a distance. */
    static Drawable button(float density, boolean main) {
        float cut = (main ? 13 : 10) * density;
        StateListDrawable states = new StateListDrawable();
        states.addState(PRESSED, new Plate(cut, 0, 0, 0xFFA9DDF2, 0xFF63AED2));
        states.addState(FOCUSED, new Plate(cut, 0, 0, ICE, ICE_END));
        states.addState(ANY, main ? new Plate(cut, 1.2f * density, LINE, 0xFF2F7096, 0xFF1C4A6C)
            : new Plate(cut, 1.2f * density, LINE, 0xB80A1A32, 0xB80A1A32));
        return states;
    }

    /** A main button that is always bright, for a page with only one. */
    static Drawable lit(float density) {
        StateListDrawable states = new StateListDrawable();
        states.addState(PRESSED, new Plate(13 * density, 0, 0, 0xFFA9DDF2, 0xFF63AED2));
        states.addState(ANY, new Plate(13 * density, 0, 0, ICE, ICE_END));
        return states;
    }

    static ColorStateList buttonText() {
        return new ColorStateList(new int[][] { PRESSED, FOCUSED, ANY }, new int[] { INK, INK, TEXT });
    }

    /** Behind a check box or radio button. */
    static Drawable row(float density) {
        StateListDrawable states = new StateListDrawable();
        states.addState(PRESSED, new Plate(8 * density, 1.2f * density, ACCENT, 0x557FDCF5, 0x337FDCF5));
        states.addState(FOCUSED, new Plate(8 * density, 1.2f * density, ACCENT, 0x407FDCF5, 0x207FDCF5));
        states.addState(ANY, new Plate(0, 0, 0, 0, 0));
        return states;
    }

    static Drawable check(float density) {
        StateListDrawable states = new StateListDrawable();
        states.addState(CHECKED, new Diamond(Math.round(20 * density), 1.4f * density, LINE, ACCENT));
        states.addState(ANY, new Diamond(Math.round(20 * density), 1.4f * density, LINE, 0));
        return states;
    }

    /** Before a disc or a step: outlined, filled with core once it is there (0: not yet). */
    static Drawable step(float density, int core) {
        return core == 0 ? new Diamond(Math.round(15 * density), 1.4f * density, LINE, 0)
            : new Diamond(Math.round(15 * density), 0, 0, core);
    }

    static Drawable mark(float density, int color) {
        return new Diamond(Math.round(9 * density), 0, 0, color);
    }

    private abstract static class Shape extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A rectangle without its top left and bottom right corners. */
    static final class Plate extends Shape {
        private final float cut;
        private final float width;
        private final int edge;
        private final int from;
        private final int to;
        private Shader fill;

        Plate(float cut, float width, int edge, int from, int to) {
            this.cut = cut;
            this.width = width;
            this.edge = edge;
            this.from = from;
            this.to = to;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            float half = width / 2;
            float l = bounds.left + half, t = bounds.top + half, r = bounds.right - half, b = bounds.bottom - half;
            path.reset();
            path.moveTo(l + cut, t);
            path.lineTo(r, t);
            path.lineTo(r, b - cut);
            path.lineTo(r - cut, b);
            path.lineTo(l, b);
            path.lineTo(l, t + cut);
            path.close();
            fill = new LinearGradient(l, 0, Math.max(r, l + 1), 0, from, to, Shader.TileMode.CLAMP);
        }

        @Override
        public void draw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setShader(fill);
            canvas.drawPath(path, paint);
            if (width == 0) return;
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            paint.setColor(edge);
            canvas.drawPath(path, paint);
        }
    }

    /** An outlined diamond with a filled one inside; either may be left out (0). */
    private static final class Diamond extends Shape {
        private final int size;
        private final float width;
        private final int edge;
        private final int core;

        Diamond(int size, float width, int edge, int core) {
            this.size = size;
            this.width = width;
            this.edge = edge;
            this.core = core;
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }

        private void diamond(Canvas canvas, float radius) {
            float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
            path.reset();
            path.moveTo(x, y - radius);
            path.lineTo(x + radius, y);
            path.lineTo(x, y + radius);
            path.lineTo(x - radius, y);
            path.close();
            canvas.drawPath(path, paint);
        }

        @Override
        public void draw(Canvas canvas) {
            if (core != 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(core);
                diamond(canvas, edge == 0 ? size / 2f : size * .24f);
            }
            if (edge != 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(width);
                paint.setColor(edge);
                diamond(canvas, size / 2f - width);
            }
        }
    }
}
