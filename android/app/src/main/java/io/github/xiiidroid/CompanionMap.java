package io.github.xiiidroid;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The map on the second screen: the game's own pictures around the player, who stays in the
 * middle. It does not turn with the camera as the game's does, so that it is easy to read.
 */
final class CompanionMap {
    static final int FOE = 0xFFFF6A5C, PARTY = 0xFF6FA8FF, GOAL = 0xFFFFD257, SAVE = 0xFF6FE3C4;
    private static final int TRAIL = 0xCCF0F6FF, OUTLINE = 0xFF02060D;
    /** Of the view's units for one step of the game's world. */
    private static final float[] SCALES = {4, 6, 9};
    /** A few more than fit in the view; each takes 1 MB. */
    private static final int KEPT = 12;
    private static final int TRAIL_POINTS = 400;
    private static final float TRAIL_STEP = 3, TRAIL_JUMP = 40;

    private final MapPieces files;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Map<String, Bitmap> pictures = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > KEPT;
        }
    };
    /** Being read, or not there: asked for only once. */
    private final Set<String> asked = new HashSet<>();

    private static final float BESIDE = 44;
    private int zoom = 1;

    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final RectF to = new RectF();
    private final ArrayDeque<float[]> trail = new ArrayDeque<>();
    private String trailMap = "";

    /** changed: called on the main thread when a picture has arrived. */
    CompanionMap(MapPieces files, Runnable changed) {
        this.files = files;
        this.changed = changed;
        // The game draws its map dark, over the picture of the world.
        ColorMatrix bright = new ColorMatrix();
        bright.setScale(1.2f, 1.2f, 1.2f, 1);
        picture.setColorFilter(new ColorMatrixColorFilter(bright));
    }

    /** 0 shows the most, 2 the closest. */
    int zoom() {
        return zoom;
    }

    void zoom(int to) {
        zoom = Math.max(0, Math.min(SCALES.length - 1, to));
    }

    void close() {
        reader.shutdownNow();
    }

    /** Adds the player's place to the trail. */
    void follow(CompanionState state) {
        if (state.place == null || state.pieces.isEmpty()) return;
        String map = state.place.zone() + state.pieces.get(0).name().substring(0, 7);
        float x = state.place.x(), z = state.place.z();
        float[] last = trail.peekLast();
        boolean jumped = last != null && Math.hypot(x - last[0], z - last[1]) > TRAIL_JUMP;
        if (!map.equals(trailMap) || jumped) {
            trail.clear();
            last = null;
            trailMap = map;
        }
        if (last != null && Math.hypot(x - last[0], z - last[1]) < TRAIL_STEP) return;
        trail.add(new float[] { x, z });
        if (trail.size() > TRAIL_POINTS) trail.remove();
    }

    void draw(Canvas canvas, Rect card, CompanionState state) {
        CompanionState.Place place = state.place;
        float scale = SCALES[zoom];
        float left = card.exactCenterX() - place.x() * scale, top = card.exactCenterY() - place.z() * scale;
        canvas.save();
        canvas.clipRect(card);
        for (CompanionState.Piece piece : state.pieces) {
            float x = left + piece.x() * scale, y = top + piece.z() * scale, side = MapPieces.WORLD * scale;
            if (x >= card.right || y >= card.bottom || x + side <= card.left || y + side <= card.top) continue;
            Bitmap bitmap = get(place.zone(), piece.name());
            if (bitmap == null) continue;
            to.set(x, y, x + side, y + side);
            canvas.drawBitmap(bitmap, null, to, picture);
        }
        trail(canvas, left, top, card);
        for (CompanionState.Mark mark : state.marks) {
            float x = left + mark.x() * scale, y = top + mark.z() * scale;
            if (mark.what().equals("save")) {
                // Beside the player who stands on it, so that both can be seen.
                float dx = x - card.exactCenterX(), dy = y - card.exactCenterY(), away = (float) Math.hypot(dx, dy);
                if (away < BESIDE) {
                    x = card.exactCenterX() + (away < 1 ? BESIDE : dx / away * BESIDE);
                    y = card.exactCenterY() + (away < 1 ? 0 : dy / away * BESIDE);
                }
                save(canvas, x, y, 17);
            }
            else if (!mark.what().equals("goal")) dot(canvas, x, y, mark.what().equals("foe") ? FOE : PARTY);
        }
        for (CompanionState.Mark mark : state.marks) {
            if (mark.what().equals("goal")) goal(canvas, left + mark.x() * scale, top + mark.z() * scale, card);
        }
        if (place.facing() == null) dot(canvas, card.exactCenterX(), card.exactCenterY(), Shapes.ICE);
        else arrow(canvas, card.exactCenterX(), card.exactCenterY(), place.facing(), 25, Shapes.ICE);
        canvas.restore();
    }

    private void trail(Canvas canvas, float left, float top, Rect card) {
        float scale = SCALES[zoom];
        if (trail.isEmpty()) return;
        shape.rewind();
        boolean first = true;
        for (float[] point : trail) {
            if (first) shape.moveTo(left + point[0] * scale, top + point[1] * scale);
            else shape.lineTo(left + point[0] * scale, top + point[1] * scale);
            first = false;
        }
        shape.lineTo(card.exactCenterX(), card.exactCenterY());
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(5);
        fill.setColor(TRAIL);
        canvas.drawPath(shape, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    void dot(Canvas canvas, float x, float y, int color) {
        fill.setColor(OUTLINE);
        canvas.drawCircle(x, y, 13, fill);
        fill.setColor(color);
        canvas.drawCircle(x, y, 10, fill);
    }

    /** A square with an S, as the game marks a save point. */
    void save(Canvas canvas, float x, float y, int size) {
        fill.setColor(OUTLINE);
        canvas.drawRect(x - size - 3, y - size - 3, x + size + 3, y + size + 3, fill);
        fill.setColor(SAVE);
        canvas.drawRect(x - size, y - size, x + size, y + size, fill);
        fill.setColor(OUTLINE);
        fill.setTypeface(Typeface.DEFAULT_BOLD);
        fill.setTextSize(size * 1.7f);
        canvas.drawText("S", x - fill.measureText("S") / 2, y + size * .62f, fill);
    }

    void diamond(Canvas canvas, float x, float y, int size) {
        diamond(canvas, x, y, size + 4, OUTLINE);
        diamond(canvas, x, y, size, GOAL);
    }

    private void diamond(Canvas canvas, float x, float y, int size, int color) {
        shape.rewind();
        shape.moveTo(x, y - size);
        shape.lineTo(x + size, y);
        shape.lineTo(x, y + size);
        shape.lineTo(x - size, y);
        shape.close();
        fill.setColor(color);
        canvas.drawPath(shape, fill);
    }

    /** At its place, or an arrow at the edge that points to it. */
    private void goal(Canvas canvas, float x, float y, Rect card) {
        float dx = x - card.exactCenterX(), dy = y - card.exactCenterY();
        float over = Math.max(Math.abs(dx) / (card.width() / 2f - 44), Math.abs(dy) / (card.height() / 2f - 104));
        if (over <= 1) diamond(canvas, x, y, 20);
        else arrow(canvas, card.exactCenterX() + dx / over, card.exactCenterY() + dy / over,
            (float) Math.toDegrees(Math.atan2(dy, dx)), 30, GOAL);
    }

    private void arrow(Canvas canvas, float x, float y, float degrees, float size, int color) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(degrees);
        arrow(canvas, size + 9, OUTLINE);
        arrow(canvas, size, color);
        canvas.restore();
    }

    /** Points to the right. */
    private void arrow(Canvas canvas, float size, int color) {
        shape.rewind();
        shape.moveTo(size, 0);
        shape.lineTo(-size * .75f, size * .7f);
        shape.lineTo(-size * .35f, 0);
        shape.lineTo(-size * .75f, -size * .7f);
        shape.close();
        fill.setColor(color);
        canvas.drawPath(shape, fill);
    }

    private Bitmap get(int zone, String name) {
        String key = zone + ":" + name;
        Bitmap ready = pictures.get(key);
        if (ready != null || reader.isShutdown() || !asked.add(key)) return ready;
        reader.execute(() -> {
            Bitmap bitmap;
            try {
                GameFiles.Picture read = files.read(zone, name);
                bitmap = Bitmap.createBitmap(read.argb(), read.width(), read.height(), Bitmap.Config.ARGB_8888);
            } catch (IOException | RuntimeException e) {
                Log.w("xiii", "no map piece " + key, e);
                return;
            }
            main.post(() -> {
                pictures.put(key, bitmap);
                asked.remove(key);
                changed.run();
            });
        });
        return null;
    }
}
