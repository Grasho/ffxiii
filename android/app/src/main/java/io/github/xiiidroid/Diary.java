package io.github.xiiidroid;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the second screen remembers by itself, because the game does not tell it: how long was played
 * here, what was new the last time, and the battles. It is told the state ten times a second.
 */
final class Diary {
    /** A longer pause than this makes it another time of playing. */
    private static final long PAUSE_MS = 30 * 60_000, KEEP_MS = 60_000;
    /** The game is out of a battle for a moment when it starts one again. */
    private static final long OVER_MS = 1500;
    private static final String PLAYED = "diary_played", LAST = "diary_last", NEW = "diary_new", BEFORE = "diary_before", FOES = "diary_foes";

    /** fastest in ms, 0 while no whole battle was seen; chapter -1 when the first meeting was not. */
    record Memory(int fights, long fastest, int chapter) {}

    /** time is 0 when its beginning was not seen or an enemy was left. */
    record Fight(List<Integer> foes, long time, boolean fastest, String weakest, float lowest) {}

    private final SharedPreferences store;
    private final Map<Integer, Memory> foes = new HashMap<>();
    private final Set<String> fresh;
    /** What was new the last time, and when that was; 0 when this is not the first look after a pause. */
    final Set<String> before;
    final long last;
    private long played, polled, kept;

    private boolean outside, whole, cleared;
    private long began = -1, seen, alive;
    private final Set<Integer> fought = new LinkedHashSet<>(), unknown = new HashSet<>();
    private String weakest;
    private float lowest;

    /** wall: the time of day in ms. */
    Diary(SharedPreferences store, long wall) {
        this.store = store;
        played = store.getLong(PLAYED, 0);
        long then = store.getLong(LAST, 0);
        boolean another = then > 0 && wall - then > PAUSE_MS;
        last = another ? then : 0;
        Set<String> news = store.getStringSet(NEW, Set.of());
        before = another ? new HashSet<>(news) : new HashSet<>(store.getStringSet(BEFORE, Set.of()));
        fresh = another ? new HashSet<>() : new HashSet<>(news);
        if (another) store.edit().putStringSet(BEFORE, new HashSet<>(before)).putStringSet(NEW, new HashSet<>()).apply();
        for (String line : store.getString(FOES, "").split("\n")) {
            String[] part = line.split("\t");
            try {
                if (part.length == 4) {
                    foes.put(Integer.parseInt(part[0]), new Memory(Integer.parseInt(part[1]), Long.parseLong(part[2]), Integer.parseInt(part[3])));
                }
            } catch (NumberFormatException ignored) {
                // A broken line.
            }
        }
    }

    long played() {
        return played;
    }

    Memory memory(int foe) {
        return foes.get(foe);
    }

    void add(Set<String> news) {
        if (fresh.addAll(news)) store.edit().putStringSet(NEW, new HashSet<>(fresh)).apply();
    }

    /** loaded: a game is running, not the title. now in ms of a clock that never jumps. */
    void clock(boolean loaded, long now, long wall) {
        long passed = polled == 0 ? 0 : now - polled;
        polled = now;
        if (!loaded) return;
        // More than a second between two looks: the app was asleep.
        if (passed > 0 && passed < 1000) played += passed;
        if (kept != 0 && now - kept < KEEP_MS) return;
        kept = now;
        keep(wall);
    }

    void keep(long wall) {
        if (kept != 0) store.edit().putLong(PLAYED, played).putLong(LAST, wall).apply();
    }

    /**
     * battle: one is running. ids: whom the party fights, by numbers of the enemy book; standing: one of them
     * is left. known: those the book has already. Returns the battle that has just ended, or null.
     */
    Fight battle(boolean battle, boolean standing, Set<Integer> ids, Set<Integer> known, List<CompanionState.Bar> party, int chapter, long now) {
        if (battle) {
            if (began < 0) {
                began = now;
                alive = now;
                // The screen may have been opened in the middle of it.
                whole = outside;
                fought.clear();
                unknown.clear();
                weakest = null;
                lowest = 1;
            }
            seen = now;
            if (standing) alive = now;
            cleared = !standing;
            for (int id : ids) if (fought.add(id) && whole && !known.contains(id)) unknown.add(id);
            for (CompanionState.Bar member : party) {
                if (member.full() > 0 && member.part() < lowest) {
                    lowest = member.part();
                    weakest = member.name();
                }
            }
            return null;
        }
        outside = true;
        if (began < 0 || now - seen < OVER_MS) return null;
        // Running away or starting it again is no time to beat.
        long time = whole && cleared ? Math.max(0, alive - began) : 0;
        began = -1;
        if (fought.isEmpty()) return null;
        boolean fastest = false;
        for (int id : fought) {
            Memory old = foes.get(id);
            long best = old == null ? 0 : old.fastest();
            if (time > 0 && best > 0 && time < best) fastest = true;
            foes.put(id, new Memory(old == null ? 1 : old.fights() + 1, time > 0 && (best == 0 || time < best) ? time : best,
                old != null ? old.chapter() : unknown.contains(id) ? chapter : -1));
        }
        StringBuilder text = new StringBuilder();
        foes.forEach((id, memory) -> text.append(id).append('\t').append(memory.fights()).append('\t').append(memory.fastest())
            .append('\t').append(memory.chapter()).append('\n'));
        store.edit().putString(FOES, text.toString()).apply();
        return new Fight(new ArrayList<>(fought), time, fastest, weakest, lowest);
    }

    /** "0:42". */
    static String minutes(long time) {
        return String.format(Locale.ROOT, "%d:%02d", time / 60_000, time / 1000 % 60);
    }

    /** "3 h 12 min". */
    static String hours(long time) {
        long minutes = time / 60_000;
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
    }
}
