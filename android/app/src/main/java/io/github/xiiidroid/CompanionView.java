package io.github.xiiidroid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The second screen: the enemy and the paradigms in battle, the map outside it.
 * Sizes are for the AYN Thor's 1240x1080 and scale with the width. Parts the game does not tell
 * are left out and the rest moves up.
 */
final class CompanionView extends View {
    private static final float WIDTH = 1240;
    private static final int EDGE = 34, GAP = 18, PAD = 26;
    private static final int PANEL = 0xFF0C1D38, FRAME = 0xFF2A5E88, EMPTY = 0xFF030A16;
    private static final int GREEN = 0xFF72D28B, AMBER = 0xFFF2B44B, RED = 0xFFE2685C;
    /** How long a tapped paradigm stays marked while the game shifts to it. */
    private static final long ASKED_MS = 1500;

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint();
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final IntConsumer shift;
    private final Rect[] cards = { new Rect(), new Rect(), new Rect(), new Rect(), new Rect(), new Rect() };
    private CompanionState state = CompanionState.parse(null);
    private int asked = -1;
    private long askedAt;
    private int pressed = -1;
    private final CompanionMap map;
    private final Rect mapCard = new Rect();

    CompanionView(Context context, MapPieces pieces, IntConsumer shift) {
        super(context);
        map = new CompanionMap(pieces, this::invalidate);
        this.shift = shift;
        setBackgroundColor(Shapes.NIGHT);
        setKeepScreenOn(true);
    }

    /** No picture is read any more. */
    void close() {
        map.close();
    }

    void show(CompanionState next, long now) {
        boolean waited = asked >= 0 && (now - askedAt > ASKED_MS || active(next) == asked);
        if (waited) asked = -1;
        if (next.same(state) && !waited) return;
        state = next;
        map.follow(next);
        invalidate();
    }

    private static int active(CompanionState state) {
        for (int i = 0; i < state.paradigms.size(); ++i) if (state.paradigms.get(i).active()) return i;
        return -1;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (Rect card : cards) card.setEmpty();
        float scale = getWidth() / WIDTH;
        canvas.scale(scale, scale);
        int bottom = Math.round(getHeight() / scale) - EDGE;
        switch (state.mode) {
            case BATTLE -> battle(canvas, bottom);
            case FIELD -> field(canvas, bottom);
            default -> { }  // Title, movies, loading: dark.
        }
    }

    private void battle(Canvas canvas, int bottom) {
        int top = EDGE;
        if (state.enemy != null) top = enemy(canvas, state.enemy, top) + 28;
        if (state.paradigms.isEmpty()) {
            party(canvas, top);
            return;
        }
        paradigms(canvas, top, bottom);
    }

    private void paradigms(Canvas canvas, int top, int bottom) {
        write(canvas, state.canShift ? "PARADIGMS   tap to shift" : "PARADIGMS", EDGE, top + 26, 26, Shapes.SOFT_TEXT, false, 800);
        top += 44;
        int rows = (Math.min(state.paradigms.size(), cards.length) + 1) / 2;
        int height = Math.min(220, (bottom - top - GAP * (rows - 1)) / rows);
        int width = ((int) WIDTH - 2 * EDGE - GAP) / 2;
        for (int i = 0; i < state.paradigms.size() && i < cards.length; ++i) {
            int left = EDGE + (i % 2) * (width + GAP), y = top + (i / 2) * (height + GAP);
            cards[i].set(left, y, left + width, y + height);
            paradigm(canvas, state.paradigms.get(i), cards[i], i);
        }
    }

    private int enemy(Canvas canvas, CompanionState.Enemy enemy, int top) {
        List<String> effects = effects();
        int bottom = top + (effects.isEmpty() ? 268 : 354);
        plate(canvas, EDGE, top, (int) WIDTH - EDGE, bottom, false, false);
        int left = EDGE + PAD, right = (int) WIDTH - EDGE - PAD;
        write(canvas, enemy.health().name(), left, top + 74, 46, Shapes.TEXT, true, 760);
        writeRight(canvas, "Health " + percent(enemy.health().part()), right, top + 68, 27, Shapes.SOFT_TEXT);
        bar(canvas, left, top + 98, right, 26, enemy.health().part(), GREEN);

        String chain = whole(enemy.chain()) + "%";
        write(canvas, "Chain", left, top + 194, 32, Shapes.TEXT, false, 120);
        write(canvas, chain, left + 92, top + 194, 46, enemy.staggered() ? AMBER : Shapes.TEXT, true, 300);
        String goal = enemy.staggered() ? "STAGGERED" : "Staggers at "
            + (Float.isNaN(enemy.stagger()) ? "???" : whole(enemy.stagger()) + "%");
        writeRight(canvas, goal, right, top + 188, 27, enemy.staggered() ? AMBER : Shapes.SOFT_TEXT);
        // The chain starts at 100%. How far it has to go is not told before the game tells it.
        float way = enemy.staggered() ? 1 : Float.isNaN(enemy.stagger()) ? 0 : (enemy.chain() - 100) / Math.max(1, enemy.stagger() - 100);
        bar(canvas, left, top + 218, right, 26, way, AMBER);

        text.setTypeface(medium);
        text.setTextSize(27);
        float wide = 0;
        for (String effect : effects) wide += text.measureText(effect);
        int size = (int) (27 * Math.min(1, (right - left - 58 * effects.size()) / Math.max(1, wide)));
        int x = left;
        for (String effect : effects) {
            boolean weak = effect.startsWith("Weak");
            text.setTextSize(size);
            int width = (int) Math.ceil(text.measureText(effect)) + 40;
            fill.setColor(weak ? 0xFF8FD0EC : FRAME);
            canvas.drawRect(x, top + 268, x + width, top + 328, fill);
            if (!weak) {
                fill.setColor(PANEL);
                canvas.drawRect(x + 2, top + 270, x + width - 2, top + 326, fill);
            }
            write(canvas, effect, x + 20, top + 308, size, weak ? Shapes.INK : Shapes.TEXT, true, width);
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

    private void paradigm(Canvas canvas, CompanionState.Paradigm paradigm, Rect card, int index) {
        boolean lit = asked >= 0 ? asked == index : paradigm.active();
        plate(canvas, card.left, card.top, card.right, card.bottom, lit, pressed == index);
        int middle = card.centerY(), x = card.left + PAD;
        write(canvas, paradigm.name(), x, middle - 18, 34, lit ? Shapes.INK : Shapes.TEXT, true, card.width() - 2 * PAD);
        for (String role : paradigm.roles()) {
            fill.setColor(color(role));
            canvas.drawRect(x, middle + 8, x + 92, middle + 54, fill);
            text.setTextAlign(Paint.Align.CENTER);
            write(canvas, role, x + 46, middle + 40, 25, 0xFFFFFFFF, true, 92);
            text.setTextAlign(Paint.Align.LEFT);
            x += 100;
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
            plate(canvas, EDGE, top, (int) WIDTH - EDGE, top + 104, false, false);
            write(canvas, state.part == null ? state.area : state.part, EDGE + PAD, top + 68, 44, Shapes.TEXT, true, 660);
            if (state.part != null) writeRight(canvas, state.area, WIDTH - EDGE - PAD, top + 66, 30, Shapes.SOFT_TEXT);
            top += 104 + GAP;
        }
        if (state.place == null) {
            if (!state.paradigms.isEmpty()) paradigms(canvas, top, bottom);
            return;
        }
        fill.setColor(FRAME);
        canvas.drawRect(EDGE, top, WIDTH - EDGE, bottom, fill);
        mapCard.set(EDGE + 2, top + 2, (int) WIDTH - EDGE - 2, bottom - 2);
        fill.setColor(EMPTY);
        canvas.drawRect(mapCard, fill);
        map.draw(canvas, mapCard, state);
        legend(canvas, bottom - 32);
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
        fill.setColor(0xE0030A16);
        canvas.drawRect(mapCard.left, y - 32, mapCard.right, mapCard.bottom, fill);
        int x = EDGE + PAD + 8;
        if (goal) {
            map.diamond(canvas, x, y, 13);
            x = label(canvas, "Destination", x, y);
        }
        if (save) {
            map.save(canvas, x, y, 13);
            x = label(canvas, "Save point", x, y);
        }
        if (foe) {
            map.dot(canvas, x, y, CompanionMap.FOE);
            x = label(canvas, "Enemies", x, y);
        }
        if (party) {
            map.dot(canvas, x, y, CompanionMap.PARTY);
            label(canvas, "Party", x, y);
        }
    }

    private int label(Canvas canvas, String what, int x, int y) {
        write(canvas, what, x + 26, y + 9, 26, Shapes.SOFT_TEXT, false, 300);
        return x + 26 + Math.round(text.measureText(what)) + 44;
    }

    /** One wide row each: there is room to read them from a distance. */
    private void party(Canvas canvas, int top) {
        for (CompanionState.Bar member : state.party) {
            plate(canvas, EDGE, top, (int) WIDTH - EDGE, top + 150, false, false);
            int left = EDGE + PAD, right = (int) WIDTH - EDGE - PAD;
            write(canvas, member.name(), left, top + 62, 38, Shapes.TEXT, true, 700);
            writeRight(canvas, String.format(Locale.ROOT, "%d / %d", member.now(), member.full()), right, top + 60, 32, Shapes.TEXT);
            bar(canvas, left, top + 92, right, 26, member.part(), member.part() < .25f ? RED : GREEN);
            top += 150 + GAP;
        }
    }

    private void plate(Canvas canvas, int l, int t, int r, int b, boolean lit, boolean down) {
        Shapes.Plate plate = lit ? new Shapes.Plate(24, 0, 0, Shapes.ICE, Shapes.ICE_END)
            : new Shapes.Plate(24, 2, down ? Shapes.ACCENT : FRAME, down ? 0xFF1C4A6C : PANEL, down ? 0xFF1C4A6C : PANEL);
        plate.setBounds(l, t, r, b);
        plate.draw(canvas);
    }

    private void bar(Canvas canvas, int left, int top, int right, int height, float part, int color) {
        fill.setColor(EMPTY);
        canvas.drawRect(left, top, right, top + height, fill);
        fill.setColor(color);
        canvas.drawRect(left, top, left + (right - left) * Math.max(0, Math.min(1, part)), top + height, fill);
    }

    private void write(Canvas canvas, String what, float x, float y, int size, int color, boolean strong, int width) {
        text.setTextSize(size);
        text.setTypeface(strong ? medium : Typeface.DEFAULT);
        text.setColor(color);
        canvas.drawText(TextUtils.ellipsize(what, text, width, TextUtils.TruncateAt.END).toString(), x, y, text);
    }

    private void writeRight(Canvas canvas, String what, float x, float y, int size, int color) {
        text.setTextAlign(Paint.Align.RIGHT);
        write(canvas, what, x, y, size, color, false, 600);
        text.setTextAlign(Paint.Align.LEFT);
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
        float scale = getWidth() / WIDTH;
        int over = -1;
        for (int i = 0; state.canShift && i < cards.length; ++i) {
            if (cards[i].contains((int) (event.getX() / scale), (int) (event.getY() / scale))) over = i;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressed = over;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            List<CompanionState.Paradigm> deck = state.paradigms;
            if (action == MotionEvent.ACTION_UP && over >= 0 && over == pressed && over < deck.size() && !deck.get(over).active()) {
                asked = over;
                askedAt = event.getEventTime();
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                shift.accept(deck.get(over).number());
            }
            pressed = -1;
        } else {
            return true;
        }
        invalidate();
        return true;
    }
}
