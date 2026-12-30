package io.github.xiiidroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The second screen: the enemy and the paradigms in battle, the map and the book (Pages) outside it.
 * Sizes are for the AYN Thor's 1240x1080 and scale with the width. Parts the game does not tell
 * are left out and the rest moves up.
 */
final class CompanionView extends View {
    private static final float WIDTH = Stage.WIDTH;
    private static final int EDGE = Stage.EDGE, GAP = Stage.GAP, PAD = Stage.PAD;
    private static final int PANEL = Stage.PANEL, FRAME = Stage.FRAME, EMPTY = Stage.EMPTY;
    private static final int GREEN = Stage.GREEN, AMBER = Stage.AMBER, RED = Stage.RED;
    /** How long a tapped paradigm stays marked while the game shifts to it. */
    private static final long ASKED_MS = 1500;

    private static final int CARDS = 6;

    private final Stage stage = new Stage(this::invalidate);
    private final Pages pages;
    private final Pictures pictures;
    private final IntConsumer shift;
    private CompanionState state = CompanionState.parse(null);
    private int asked = -1;
    private long askedAt;
    private final CompanionMap map;
    private static final String ZOOM = "map_zoom";
    private final SharedPreferences store;
    private final Rect mapCard = new Rect();
    /** The paradigms are shown in place of the map. */
    private boolean deck;

    /** language: of the game's texts, see GameBook. camera: null where there is none. */
    CompanionView(Context context, GameFiles files, String language, Album album, Pages.Shutter camera,
        SharedPreferences store, IntConsumer shift) {
        super(context);
        map = new CompanionMap(new MapPieces(files), this::invalidate);
        pictures = new Pictures(files, this::invalidate);
        pages = new Pages(stage, pictures, album, camera, store, this::invalidate);
        this.shift = shift;
        this.store = store;
        map.zoom(store.getInt(ZOOM, 1));
        Handler main = new Handler(Looper.getMainLooper());
        pictures.run(() -> {
            try {
                GameBook book = new GameBook(files, language);
                main.post(() -> pages.book(book));
            } catch (IOException | RuntimeException e) {
                Log.w("xiii", "no book", e);
            }
        });
        setBackgroundColor(Shapes.NIGHT);
        setKeepScreenOn(true);
    }

    /** No picture is read any more. */
    void close() {
        pages.close();
        map.close();
        pictures.close();
    }

    void show(CompanionState next, long now) {
        boolean waited = asked >= 0 && (now - askedAt > ASKED_MS || active(next) == asked);
        if (waited) asked = -1;
        pages.tick(now);
        pages.follow(next, now);
        if (next.same(state) && !waited) return;
        state = next;
        map.follow(next);
        pages.open(next.book);
        invalidate();
    }

    private static int active(CompanionState state) {
        for (int i = 0; i < state.paradigms.size(); ++i) if (state.paradigms.get(i).active()) return i;
        return -1;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float scale = getWidth() / WIDTH;
        canvas.scale(scale, scale);
        stage.begin(canvas, SystemClock.uptimeMillis());
        int bottom = Math.round(getHeight() / scale) - EDGE;
        if (state.mode == CompanionState.Mode.BATTLE) {
            deck = false;
            battle(bottom);
            pages.message();
            return;
        }
        boolean book = pages.ready();
        if (state.mode == CompanionState.Mode.FIELD && (!book || pages.map())) field(canvas, book ? Pages.NAV - GAP : bottom);
        // On the title and until the first game is loaded: dark.
        if (book) pages.draw(state.mode != CompanionState.Mode.FIELD);
    }

    private void battle(int bottom) {
        int top = EDGE;
        if (state.enemy != null) top = enemy(state.enemy, top) + 28;
        if (state.paradigms.isEmpty()) {
            party(top, bottom);
            return;
        }
        paradigms(top, bottom);
    }

    private void paradigms(int top, int bottom) {
        boolean battle = state.mode == CompanionState.Mode.BATTLE;
        stage.write(state.canShift ? "PARADIGMS   tap to shift" : "PARADIGMS", EDGE, top + (battle ? 40 : 26), 26, Shapes.SOFT_TEXT, false, 800);
        if (battle) pages.cameraButton((int) WIDTH - EDGE - 152, top - 8, (int) WIDTH - EDGE, top + 60, false, true);
        top += battle ? 76 : 44;
        int rows = (Math.min(state.paradigms.size(), CARDS) + 1) / 2;
        int height = Math.min(220, (bottom - top - GAP * (rows - 1)) / rows);
        int width = ((int) WIDTH - 2 * EDGE - GAP) / 2;
        for (int i = 0; i < state.paradigms.size() && i < CARDS; ++i) {
            int left = EDGE + (i % 2) * (width + GAP), y = top + (i / 2) * (height + GAP);
            paradigm(state.paradigms.get(i), left, y, left + width, y + height, i);
        }
    }

    private int enemy(CompanionState.Enemy enemy, int top) {
        List<String> effects = effects();
        int bottom = top + (effects.isEmpty() ? 268 : 354);
        stage.plate(EDGE, top, (int) WIDTH - EDGE, bottom, false, false);
        int left = EDGE + PAD, right = (int) WIDTH - EDGE - PAD;
        Bitmap picture = pages.foe(state.foes(), enemy.health().name());
        int chips = left;
        if (picture != null) {
            stage.shade(EDGE + 2, top + 24, EDGE + 232, top + 254, 0xFF1D4767, PANEL);
            stage.whole(picture, EDGE + 10, top + 18, EDGE + 228, top + 254);
            stage.cut(EDGE, top, (int) WIDTH - EDGE, bottom, false);
            left += 226;
        }
        stage.write(enemy.health().name(), left, top + 74, 46, Shapes.TEXT, true, right - left - 260);
        stage.writeRight("Health " + percent(enemy.health().part()), right, top + 68, 27, Shapes.SOFT_TEXT);
        stage.bar(left, top + 98, right, 26, enemy.health().part(), GREEN);

        String chain = whole(enemy.chain()) + "%";
        stage.write("Chain", left, top + 194, 32, Shapes.TEXT, false, 120);
        stage.write(chain, left + 92, top + 194, 46, enemy.staggered() ? AMBER : Shapes.TEXT, true, 300);
        String goal = enemy.staggered() ? "STAGGERED" : "Staggers at "
            + (Float.isNaN(enemy.stagger()) ? "???" : whole(enemy.stagger()) + "%");
        stage.writeRight(goal, right, top + 188, 27, enemy.staggered() ? AMBER : Shapes.SOFT_TEXT);
        // The chain starts at 100%. How far it has to go is not told before the game tells it.
        float way = enemy.staggered() ? 1 : Float.isNaN(enemy.stagger()) ? 0 : (enemy.chain() - 100) / Math.max(1, enemy.stagger() - 100);
        stage.bar(left, top + 218, right, 26, way, AMBER);

        float wide = 0;
        for (String effect : effects) wide += stage.measure(effect, 27, true);
        left = chips;
        int size = (int) (27 * Math.min(1, (right - left - 58 * effects.size()) / Math.max(1, wide)));
        int x = left;
        for (String effect : effects) {
            boolean weak = effect.startsWith("Weak");
            int width = (int) Math.ceil(stage.measure(effect, size, true)) + 40;
            stage.rect(x, top + 268, x + width, top + 328, weak ? Shapes.LINE : FRAME);
            if (!weak) stage.rect(x + 2, top + 270, x + width - 2, top + 326, PANEL);
            stage.write(effect, x + 20, top + 308, size, weak ? Shapes.INK : Shapes.TEXT, true, width);
            x += width + 18;
        }
        return bottom;
    }

    /** What the elements do, one text for each effect. Normal damage is left out: nothing to tell. */
    private List<String> effects() {
        List<String> texts = new ArrayList<>();
        for (String[] effect : new String[][] {{"weak", "Weak: "}, {"halves", "Halves: "}, {"resists", "Resists: "},
            {"immune", "Immune: "}, {"absorbs", "Absorbs: "}, {"unknown", "???: "}}) {
            List<String> names = new ArrayList<>();
            for (CompanionState.Element element : state.elements) {
                if (element.effect().equals(effect[0])) names.add(element.name());
            }
            if (!names.isEmpty()) texts.add(effect[1] + String.join(", ", names));
        }
        return texts;
    }

    private void paradigm(CompanionState.Paradigm paradigm, int l, int t, int r, int b, int index) {
        boolean lit = asked >= 0 ? asked == index : paradigm.active();
        String id = "paradigm" + index;
        stage.plate(l, t, r, b, lit, stage.down(id));
        int middle = (t + b) / 2, x = l + PAD;
        stage.write(paradigm.name(), x, middle - 18, 34, lit ? Shapes.INK : Shapes.TEXT, true, r - l - 2 * PAD);
        for (String role : paradigm.roles()) {
            stage.rect(x, middle + 8, x + 92, middle + 54, color(role));
            stage.writeMiddle(role, x + 46, middle + 40, 25, 0xFFFFFFFF, true, 92);
            x += 100;
        }
        if (state.canShift && !paradigm.active()) {
            stage.tap(id, l, t, r, b, () -> {
                asked = index;
                askedAt = SystemClock.uptimeMillis();
                shift.accept(paradigm.number());
            });
        }
    }

    private static int color(String role) {
        return switch (role) {
            case "COM" -> 0xFF2F61B5;
            case "RAV" -> 0xFFA83A3A;
            case "SEN" -> 0xFF8C6B1C;
            case "MED" -> 0xFF2F7F4C;
            case "SAB" -> 0xFF7B3E9C;
            default -> 0xFF4A5D78;  // SYN
        };
    }

    private void field(Canvas canvas, int bottom) {
        int top = EDGE;
        if (state.area != null) {
            stage.plate(EDGE, top, (int) WIDTH - EDGE, top + 104, false, false);
            stage.write(state.part == null ? state.area : state.part, EDGE + PAD, top + 68, 44, Shapes.TEXT, true, 660);
            if (state.part != null) stage.writeRight(state.area, WIDTH - EDGE - PAD, top + 66, 30, Shapes.SOFT_TEXT);
            top += 104 + GAP;
        }
        if (state.place == null) {
            if (!state.paradigms.isEmpty()) deck(top, bottom, false);
            return;
        }
        if (deck && !state.paradigms.isEmpty()) {
            deck(top, bottom, true);
            return;
        }
        stage.rect(EDGE, top, WIDTH - EDGE, bottom, FRAME);
        mapCard.set(EDGE + 2, top + 2, (int) WIDTH - EDGE - 2, bottom - 2);
        stage.rect(mapCard.left, mapCard.top, mapCard.right, mapCard.bottom, EMPTY);
        map.draw(canvas, mapCard, state);
        legend(canvas, bottom - 32);
        zoom("\u2212", mapCard.right - 160, map.zoom() - 1, map.zoom() > 0);
        zoom("+", mapCard.right - 82, map.zoom() + 1, map.zoom() < 2);
        if (!state.paradigms.isEmpty()) {
            int right = mapCard.right - 14, y = mapCard.top + 14;
            stage.button("deck", "Paradigms", right - 210, y, right, y + 64, false, 27, () -> {
                deck = true;
                invalidate();
            });
        }
    }

    private void zoom(String what, int l, int to, boolean there) {
        int t = mapCard.bottom - 78;
        if (!there) {
            stage.plate(l, t, l + 68, t + 64, false, false);
            stage.writeMiddle(what, l + 34, t + 45, 38, FRAME, true, 60);
            return;
        }
        stage.button("zoom" + what, what, l, t, l + 68, t + 64, false, 38, () -> {
            map.zoom(to);
            store.edit().putInt(ZOOM, to).apply();
            invalidate();
        });
    }

    /** Outside a battle: who plays what in each paradigm. Only to look at. */
    private void deck(int top, int bottom, boolean map) {
        stage.write("PARADIGMS   change them in the game's menu", EDGE, top + 42, 26, Shapes.SOFT_TEXT, false, 900);
        if (map) {
            stage.button("map again", "Map", (int) WIDTH - EDGE - 170, top, (int) WIDTH - EDGE, top + 62, false, 27, () -> {
                deck = false;
                invalidate();
            });
        }
        top += 76;
        int height = Math.min(262, (bottom - top - GAP * 2) / 3), width = ((int) WIDTH - 2 * EDGE - GAP) / 2;
        for (int i = 0; i < state.paradigms.size() && i < CARDS; ++i) {
            CompanionState.Paradigm paradigm = state.paradigms.get(i);
            int l = EDGE + i % 2 * (width + GAP), t = top + i / 2 * (height + GAP), r = l + width, b = t + height;
            stage.plate(l, t, r, b, false, false);
            if (paradigm.active()) {
                stage.cut(l, t, r, b, false, AMBER, 4);
                stage.writeRight("In use", r - PAD, t + 50, 24, AMBER);
            }
            stage.write(paradigm.name(), l + PAD, t + 54, 33, Shapes.TEXT, true, width - 2 * PAD - (paradigm.active() ? 90 : 0));
            int each = (width - 2 * PAD + 10) / Math.max(1, paradigm.roles().size());
            for (int k = 0; k < paradigm.roles().size(); ++k) {
                int x = l + PAD + k * each, y = b - 116;
                String role = paradigm.roles().get(k);
                stage.rect(x, y, x + each - 10, y + 52, color(role));
                stage.writeMiddle(role, x + (each - 10) / 2f, y + 37, 29, 0xFFFFFFFF, true, each - 10);
                if (k < state.team().size()) stage.writeMiddle(state.team().get(k), x + (each - 10) / 2f, y + 88, 26, Shapes.SOFT_TEXT, false, each - 10);
            }
        }
    }

    /** What the marks are, for those there are now. */
    private void legend(Canvas canvas, int y) {
        boolean goal = false, save = false, foe = false, party = false;
        for (CompanionState.Mark mark : state.marks) {
            goal |= mark.what().equals("goal");
            save |= mark.what().equals("save");
            foe |= mark.what().equals("foe");
            party |= mark.what().equals("party");
        }
        if (!goal && !save && !foe && !party) return;
        stage.rect(mapCard.left, y - 32, mapCard.right, mapCard.bottom, 0xE0030A16);
        int x = EDGE + PAD + 8;
        if (goal) {
            map.diamond(canvas, x, y, 13);
            x = label("Destination", x, y);
        }
        if (save) {
            map.save(canvas, x, y, 13);
            x = label("Save point", x, y);
        }
        if (foe) {
            map.dot(canvas, x, y, CompanionMap.FOE);
            x = label("Enemies", x, y);
        }
        if (party) {
            map.dot(canvas, x, y, CompanionMap.PARTY);
            label("Party", x, y);
        }
    }

    private int label(String what, int x, int y) {
        stage.write(what, x + 26, y + 9, 26, Shapes.SOFT_TEXT, false, 300);
        return x + 26 + Math.round(stage.measure(what, 26, false)) + 44;
    }

    /** One wide row each: there is room to read them from a distance. */
    private void party(int top, int bottom) {
        if (state.party.isEmpty()) return;
        int count = state.party.size(), high = Math.max(150, Math.min(325, (bottom - top - GAP * (count - 1)) / count));
        for (CompanionState.Bar member : state.party) {
            Bitmap face = pages.face(member.name());
            stage.plate(EDGE, top, (int) WIDTH - EDGE, top + high, false, false);
            int left = EDGE + PAD, right = (int) WIDTH - EDGE - PAD, middle = top + high / 2;
            if (face != null) {
                stage.picture(face, EDGE, top, EDGE + high, top + high, .1f);
                stage.cut(EDGE, top, (int) WIDTH - EDGE, top + high, false);
                left += high;
            }
            boolean low = member.part() < .25f;
            stage.write(member.name(), left, middle - 14, 42, Shapes.TEXT, true, right - left - 280);
            stage.writeRight(String.format(Locale.ROOT, "%d / %d", member.now(), member.full()), right, middle - 16, 36, low ? RED : Shapes.TEXT);
            stage.bar(left, middle + 16, right, 30, member.part(), low ? RED : GREEN);
            top += high + GAP;
        }
    }

    /** Never 0% while there is something left. */
    private static String percent(float part) {
        return (part > 0 ? Math.max(1, Math.round(part * 100)) : 0) + "%";
    }

    private static String whole(float value) {
        return String.valueOf((int) value);
    }

    @Override
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        float scale = getWidth() / WIDTH, x = event.getX() / scale, y = event.getY() / scale;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> stage.touchDown(x, y, event.getEventTime());
            case MotionEvent.ACTION_MOVE -> stage.touchMove(x, y, event.getEventTime());
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                boolean cancelled = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                if (stage.touchUp(x, y, event.getEventTime(), cancelled)) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
            default -> { }
        }
        return true;
    }
}
