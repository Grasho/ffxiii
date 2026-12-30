package io.github.xiiidroid;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the second screen's pages and knows what was drawn where, for touches: a page says with
 * tap() what a part of it does, and with scroll() that it is longer than its place.
 * Sizes are for the AYN Thor's 1240x1080 and scale with the width.
 */
final class Stage {
    static final float WIDTH = 1240;
    static final int EDGE = 34, GAP = 18, PAD = 26;
    static final int PANEL = 0xFF0C1D38, FRAME = 0xFF2A5E88, EMPTY = 0xFF030A16, DOWN = 0xFF1C4A6C, DIM = 0xFF8FA9C4;
    static final int GREEN = 0xFF72D28B, AMBER = 0xFFF2B44B, RED = 0xFFE2685C;
    /** A finger that moved this far scrolls and does not tap. */
    private static final float SLOP = 18;
    private static final float FADING = 64;
    private static final float SLOWING_MS = 325, SLOWEST = .04f;

    private record Tap(String id, RectF place, Runnable action) {}

    private static final class Scroll {
        final RectF place = new RectF();
        boolean across, drawn;
        float at, most, speed;

        void move(float by) {
            at = Math.max(0, Math.min(most, at + by));
        }
    }

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Path shape = new Path();
    private final Runnable redraw;
    private final List<Tap> taps = new ArrayList<>();
    private final Map<String, Scroll> scrolls = new HashMap<>();
    /** Breaking a long text into lines takes a while and gives the same lines each time. */
    private final Map<String, List<String>> broken = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
            return size() > 60;
        }
    };
    private Canvas canvas;
    private Scroll inside;
    private float offsetX, offsetY;
    private long lastFrame;

    private Tap pressed;
    private Scroll held;
    private boolean moving;
    private float downX, downY, lastX, lastY;
    private long lastMove;

    Stage(Runnable redraw) {
        this.redraw = redraw;
    }

    /** Nothing drawn before counts any more. */
    void begin(Canvas canvas, long now) {
        this.canvas = canvas;
        taps.clear();
        long passed = Math.min(50, now - lastFrame);
        lastFrame = now;
        boolean more = false;
        for (Scroll scroll : scrolls.values()) {
            if (!scroll.drawn) scroll.speed = 0;
            scroll.drawn = false;
            if (scroll == held || scroll.speed == 0) continue;
            float before = scroll.at;
            scroll.move(scroll.speed * passed);
            scroll.speed *= (float) Math.exp(-passed / SLOWING_MS);
            if (Math.abs(scroll.speed) < SLOWEST || (passed > 0 && scroll.at == before)) scroll.speed = 0;
            more |= scroll.speed != 0;
        }
        if (more) redraw.run();
    }

    // ---- Touch

    void tap(String id, float l, float t, float r, float b, Runnable action) {
        RectF place = new RectF(l + offsetX, t + offsetY, r + offsetX, b + offsetY);
        if (inside != null && !place.intersect(inside.place)) return;
        taps.add(new Tap(id, place, action));
    }

    /** True while a finger is on it. */
    boolean down(String id) {
        return pressed != null && pressed.id.equals(id);
    }

    /** Between scroll and endScroll things are drawn as if there was room for all of them. */
    void scroll(String id, float l, float t, float r, float b, boolean across) {
        inside = scrolls.computeIfAbsent(id, key -> new Scroll());
        inside.place.set(l, t, r, b);
        inside.across = across;
        inside.drawn = true;
        offsetX = across ? -inside.at : 0;
        offsetY = across ? 0 : -inside.at;
        canvas.save();
        canvas.clipRect(l, t, r, b);
        canvas.translate(offsetX, offsetY);
    }

    /** end: where the last thing in it ends, as drawn. */
    void endScroll(float end) {
        canvas.restore();
        Scroll scroll = inside;
        inside = null;
        offsetX = offsetY = 0;
        RectF place = scroll.place;
        scroll.most = Math.max(0, end - (scroll.across ? place.right : place.bottom));
        scroll.move(0);
        if (scroll.most <= 0) return;
        // It fades out where there is more, so that nothing looks cut off.
        float before = Math.min(1, scroll.at / FADING), after = Math.min(1, (scroll.most - scroll.at) / FADING);
        int none = Shapes.NIGHT & 0xFFFFFF;
        if (scroll.across) {
            if (before > 0) shadeAcross(place.left, place.top, place.left + FADING * before, place.bottom, Shapes.NIGHT, none);
            if (after > 0) shadeAcross(place.right - FADING * after, place.top, place.right, place.bottom, none, Shapes.NIGHT);
            return;
        }
        if (before > 0) shade(place.left, place.top, place.right, place.top + FADING * before / 2, Shapes.NIGHT, none);
        if (after > 0) shade(place.left, place.bottom - FADING * after, place.right, place.bottom, none, Shapes.NIGHT);
        // How far down it is.
        float room = place.height(), size = Math.max(40, room * room / (room + scroll.most));
        float from = (room - size) * scroll.at / scroll.most;
        rect(place.right - 5, place.top + from, place.right, place.top + from + size, 0x998FD0EC);
    }

    /** Back to the start, for another content in the same place. */
    void rewind(String id) {
        scrolls.remove(id);
    }

    /** Whether something in the place given shows, so that pictures far away are not read. */
    boolean visible(float l, float t, float r, float b) {
        return inside == null || (l + offsetX < inside.place.right && r + offsetX > inside.place.left
            && t + offsetY < inside.place.bottom && b + offsetY > inside.place.top);
    }

    void touchDown(float x, float y, long now) {
        pressed = null;
        held = null;
        moving = false;
        downX = lastX = x;
        downY = lastY = y;
        lastMove = now;
        for (Tap tap : taps) if (tap.place.contains(x, y)) pressed = tap;
        for (Scroll scroll : scrolls.values()) {
            if (scroll.drawn && scroll.place.contains(x, y)) {
                held = scroll;
                scroll.speed = 0;
            }
        }
        redraw.run();
    }

    void touchMove(float x, float y, long now) {
        if (!moving && Math.hypot(x - downX, y - downY) > SLOP) {
            moving = true;
            pressed = null;
        }
        if (moving && held != null) {
            float by = held.across ? lastX - x : lastY - y;
            held.move(by);
            if (now > lastMove) held.speed = .6f * by / (now - lastMove) + .4f * held.speed;
        }
        lastX = x;
        lastY = y;
        lastMove = now;
        if (moving) redraw.run();
    }

    /** True when something was tapped. */
    boolean touchUp(float x, float y, long now, boolean cancelled) {
        Tap tap = cancelled || moving || pressed == null || !pressed.place.contains(x, y) ? null : pressed;
        if (held != null && (cancelled || now - lastMove > 60)) held.speed = 0;
        pressed = null;
        held = null;
        lastFrame = now;
        redraw.run();
        if (tap == null) return false;
        tap.action.run();
        return true;
    }

    // ---- Drawing

    void rect(float l, float t, float r, float b, int color) {
        fill.setColor(color);
        canvas.drawRect(l, t, r, b, fill);
    }

    void circle(float x, float y, float radius, int color) {
        fill.setColor(color);
        canvas.drawCircle(x, y, radius, fill);
    }

    void ring(float x, float y, float radius, float width, int color) {
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(width);
        canvas.drawCircle(x, y, radius, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    void diamond(float x, float y, float size, int color) {
        shape.rewind();
        shape.moveTo(x, y - size);
        shape.lineTo(x + size, y);
        shape.lineTo(x, y + size);
        shape.lineTo(x - size, y);
        shape.close();
        fill.setColor(color);
        canvas.drawPath(shape, fill);
    }

    void plate(int l, int t, int r, int b, boolean lit, boolean down) {
        Shapes.Plate plate = lit ? new Shapes.Plate(24, 0, 0, Shapes.ICE, Shapes.ICE_END)
            : new Shapes.Plate(24, 2, down ? Shapes.ACCENT : FRAME, down ? DOWN : PANEL, down ? DOWN : PANEL);
        plate.setBounds(l, t, r, b);
        plate.draw(canvas);
    }

    /** A plate with its text in the middle, for a tap. */
    void button(String id, String what, int l, int t, int r, int b, boolean lit, int size, Runnable action) {
        plate(l, t, r, b, lit, down(id));
        text.setTextAlign(Paint.Align.CENTER);
        write(what, (l + r) / 2f, (t + b) / 2f + size * .36f, size, lit ? Shapes.INK : Shapes.TEXT, true, r - l - 20);
        text.setTextAlign(Paint.Align.LEFT);
        tap(id, l, t, r, b, action);
    }

    void bar(int left, int top, int right, int height, float part, int color) {
        rect(left, top, right, top + height, EMPTY);
        rect(left, top, left + (right - left) * Math.max(0, Math.min(1, part)), top + height, color);
    }

    void write(String what, float x, float y, int size, int color, boolean strong, int width) {
        style(size, strong);
        text.setColor(color);
        canvas.drawText(TextUtils.ellipsize(what, text, width, TextUtils.TruncateAt.END).toString(), x, y, text);
    }

    void writeRight(String what, float x, float y, int size, int color) {
        text.setTextAlign(Paint.Align.RIGHT);
        write(what, x, y, size, color, false, 600);
        text.setTextAlign(Paint.Align.LEFT);
    }

    void writeMiddle(String what, float x, float y, int size, int color, boolean strong, int width) {
        text.setTextAlign(Paint.Align.CENTER);
        write(what, x, y, size, color, strong, width);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void style(int size, boolean strong) {
        text.setTextSize(size);
        text.setTypeface(strong ? medium : Typeface.DEFAULT);
    }

    float measure(String what, int size, boolean strong) {
        style(size, strong);
        return text.measureText(what);
    }

    /** Lines of a text, at most so many; returns where the next line would be. y: of the first line's foot. */
    float paragraph(String what, float x, float y, int size, int step, int color, int width, int most) {
        List<String> lines = lines(what, size, width);
        for (int i = 0; i < lines.size() && i < most; ++i, y += step) {
            boolean cut = i == most - 1 && lines.size() > most;
            if (!lines.get(i).isEmpty()) write(cut ? lines.get(i) + " \u2026" : lines.get(i), x, y, size, color, false, width + 40);
        }
        return y;
    }

    private List<String> lines(String what, int size, int width) {
        return broken.computeIfAbsent(size + "/" + width + "/" + what, key -> {
            style(size, false);
            List<String> lines = new ArrayList<>();
            float space = text.measureText(" ");
            for (String part : what.split("\n", -1)) {
                StringBuilder line = new StringBuilder();
                float used = 0;
                for (String word : part.split(" ")) {
                    float wide = text.measureText(word);
                    if (line.length() > 0 && used + space + wide > width) {
                        lines.add(line.toString());
                        line.setLength(0);
                        used = 0;
                    }
                    if (line.length() > 0) {
                        line.append(' ');
                        used += space;
                    }
                    line.append(word);
                    used += wide;
                }
                lines.add(line.toString());
            }
            return lines;
        });
    }

    /** Fills the place; what does not fit is cut off, above and below by where: 0 keeps the top. */
    void picture(Bitmap bitmap, float l, float t, float r, float b, float where) {
        if (bitmap == null) {
            shade(l, t, r, b, 0xFF1D4767, PANEL);
            return;
        }
        float wide = bitmap.getWidth(), high = bitmap.getHeight(), scale = Math.max((r - l) / wide, (b - t) / high);
        float w = (r - l) / scale, h = (b - t) / scale, x = (wide - w) / 2, y = (high - h) * where;
        canvas.drawBitmap(bitmap, new Rect(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h)), new RectF(l, t, r, b), image);
    }

    /** All of it, in the middle of the place. */
    void whole(Bitmap bitmap, float l, float t, float r, float b) {
        if (bitmap == null) return;
        float scale = Math.min((r - l) / bitmap.getWidth(), (b - t) / bitmap.getHeight());
        float w = bitmap.getWidth() * scale / 2, h = bitmap.getHeight() * scale / 2, x = (l + r) / 2, y = (t + b) / 2;
        canvas.drawBitmap(bitmap, null, new RectF(x - w, y - h, x + w, y + h), image);
    }

    /** A picture in the shape of a plate, with its frame. */
    void tile(Bitmap bitmap, float l, float t, float r, float b, float where, boolean down) {
        picture(bitmap, l, t, r, b, where);
        cut(l, t, r, b, down);
    }

    /** The frame and the two missing corners of a plate, over a picture that filled it. */
    void cut(float l, float t, float r, float b, boolean down) {
        cut(l, t, r, b, down, FRAME, 2);
    }

    void cut(float l, float t, float r, float b, boolean down, int color, float width) {
        corner(l, t, 24);
        corner(r, b, -24);
        shape.rewind();
        shape.moveTo(l + 24, t + 1);
        shape.lineTo(r - 1, t + 1);
        shape.lineTo(r - 1, b - 24);
        shape.lineTo(r - 24, b - 1);
        shape.lineTo(l + 1, b - 1);
        shape.lineTo(l + 1, t + 24);
        shape.close();
        fill.setColor(down ? Shapes.ACCENT : color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(down ? 5 : width);
        canvas.drawPath(shape, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    private void corner(float x, float y, float size) {
        shape.rewind();
        shape.moveTo(x, y);
        shape.lineTo(x + size, y);
        shape.lineTo(x, y + size);
        shape.close();
        fill.setColor(Shapes.NIGHT);
        canvas.drawPath(shape, fill);
    }

    /** The camera on its button. */
    void camera(float x, float y, int color) {
        shape.rewind();
        shape.moveTo(x - 23, y - 11);
        shape.lineTo(x - 12, y - 11);
        shape.lineTo(x - 7, y - 18);
        shape.lineTo(x + 7, y - 18);
        shape.lineTo(x + 12, y - 11);
        shape.lineTo(x + 23, y - 11);
        shape.lineTo(x + 23, y + 18);
        shape.lineTo(x - 23, y + 18);
        shape.close();
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(4);
        canvas.drawPath(shape, fill);
        fill.setStyle(Paint.Style.FILL);
        ring(x, y + 2, 9, 4, color);
    }

    /** From the top's colour to the bottom's. */
    void shade(float l, float t, float r, float b, int from, int to) {
        shade(l, t, r, b, new LinearGradient(0, t, 0, b, from, to, Shader.TileMode.CLAMP));
    }

    void shadeAcross(float l, float t, float r, float b, int from, int to) {
        shade(l, t, r, b, new LinearGradient(l, 0, r, 0, from, to, Shader.TileMode.CLAMP));
    }

    private void shade(float l, float t, float r, float b, Shader shader) {
        fill.setColor(0xFFFFFFFF);
        fill.setShader(shader);
        canvas.drawRect(l, t, r, b, fill);
        fill.setShader(null);
    }

    void frame(float l, float t, float r, float b, int color) {
        rect(l, t, r, t + 2, color);
        rect(l, b - 2, r, b, color);
        rect(l, t, l + 2, b, color);
        rect(r - 2, t, r, b, color);
    }

    /** Where a picture comes from, in its corner. */
    void origin(boolean mine, float l, float b) {
        String what = mine ? "Mine" : "Game";
        float wide = measure(what, 21, true) + 24;
        rect(l, b - 34, l + wide, b, mine ? AMBER : 0xD0061226);
        write(what, l + 12, b - 10, 21, mine ? Shapes.INK : Shapes.TEXT, true, 200);
    }
}
