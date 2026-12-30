package io.github.xiiidroid;

import android.graphics.Bitmap;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A picture of the gallery: one of the game's (pair and name) or one of the player's (photo). */
record Shot(String pair, String name, Album.Photo photo, String title, Set<String> tags) {
    static final String STORY = "Story", PLACES = "Places", ENEMIES = "Enemies", WATCHED = "Movie scenes";
    private static final String CLIPS = "gui/resident/autoclip/", CLIP = "snap_p01_0", FACES = "gui/resident/system";
    /** The status screen's close-ups, and the art of the title screen. */
    static final String SCENES = "gui/resident/status/status", TITLE = "title";
    private static final Map<String, String> SCENE = Map.of("Lightning", "01", "Snow", "02", "Sazh", "03", "Fang", "04", "Vanille", "05", "Hope", "06");
    /** The clips that the disc also has at 1280x720. */
    private static final Map<String, String> HD = Map.of(CLIPS + "autoclip011", "01", CLIPS + "autoclip030", "03", CLIPS + "autoclip041", "04",
        CLIPS + "autoclip047", "07", CLIPS + "autoclip084", "16", CLIPS + "autoclip095", "18", CLIPS + "autoclip089", "20",
        CLIPS + "autoclip039", "22", CLIPS + "autoclip036", "26");

    /** The status screen's picture of an Eidolon, once the event (its bit) that brings it in is open. */
    private record Eidolon(int event, String name, String person, String picture) {}

    private static final Eidolon[] EIDOLONS = {
        new Eidolon(21, "Shiva", "Snow", "st_bg18"), new Eidolon(21, "Shiva", "Snow", "st_bg16"), new Eidolon(21, "Shiva", "Snow", "st_bg17"),
        new Eidolon(28, "Odin", "Lightning", "st_bg16"), new Eidolon(60, "Brynhildr", "Sazh", "st_bg16"), new Eidolon(69, "Bahamut", "Fang", "st_bg16"),
        new Eidolon(72, "Alexander", "Hope", "st_bg16"), new Eidolon(73, "Hecatoncheir", "Vanille", "st_bg16")};

    boolean mine() {
        return photo != null;
    }

    Bitmap small(Pictures pictures) {
        return mine() ? pictures.file(photo.thumb()) : pictures.game(pair, name);
    }

    Bitmap large(Pictures pictures) {
        String hd = mine() ? null : HD.get(pair);
        Bitmap large = mine() ? pictures.file(photo.file()) : hd == null ? null : pictures.game("gui/resident/review/review" + hd, "summary_bg");
        // The small one until the large one has been read.
        return large == null ? small(pictures) : large;
    }

    static Shot of(Album.Photo photo) {
        Set<String> tags = new LinkedHashSet<>(photo.tags());
        tags.removeIf(tag -> tag.startsWith("@"));
        String title = String.join(", ", tags);
        boolean watched = photo.tags().contains(Album.SCENE);
        if (watched) tags.add(WATCHED);
        return new Shot(null, null, photo, title.isEmpty() && watched ? "From a movie" : title, tags);
    }

    boolean watched() {
        return tags.contains(WATCHED);
    }

    /** Below the picture: the day and the chapter of the player's own, the title of the game's. */
    String caption() {
        if (!mine()) return title;
        String day = new SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(new Date(photo.time()));
        for (String tag : photo.tags()) if (tag.startsWith(Album.CHAPTER)) return day + "  \u00B7  Chapter " + tag.substring(Album.CHAPTER.length());
        return photo.imported() ? "Added " + day : day;
    }

    static Shot clip(GameBook.Entry entry) {
        return clip(entry.picture(), entry.title(), Set.of());
    }

    private static Shot clip(String picture, String title, Set<String> tags) {
        return picture == null || picture.isEmpty() ? null : new Shot(CLIPS + picture, CLIP, null, title, tags);
    }

    static Shot face(GameBook.Person person) {
        return person.face() == null ? clip(person.picture(), person.name(), Set.of(person.key()))
            : new Shot(FACES, person.face(), null, person.name(), Set.of(person.key()));
    }

    /** The large picture of somebody of the party; null for the others. */
    static Shot scene(GameBook.Person person) {
        String number = SCENE.get(person.key());
        return number == null ? null : new Shot(SCENES + number, "st_bg01", null, person.name(), Set.of(person.key()));
    }

    static Shot foe(GameBook.Foe foe) {
        return new Shot(String.format(Locale.ROOT, "gui/resident/monster/monster%03d", foe.picture()), "monster", null, foe.name(), Set.of(ENEMIES));
    }

    /** Every picture of the game that belongs to something the player has unlocked, each once. */
    static List<Shot> unlocked(GameBook book) {
        Map<String, Shot> shots = new LinkedHashMap<>();
        for (GameBook.Person person : book.met) {
            add(shots, scene(person));
            if (person.key().equals("Lightning")) {
                add(shots, new Shot(SCENES + "07", "st_bg15", null, person.name(), Set.of(person.key())));
                add(shots, new Shot(TITLE, "", null, person.name(), Set.of(person.key())));
            }
            for (Eidolon each : EIDOLONS) {
                boolean there = false;
                for (GameBook.Entry entry : person.story()) there |= entry.bit() == each.event;
                if (there && each.person.equals(person.key())) {
                    add(shots, new Shot(SCENES + SCENE.get(each.person), each.picture, null, each.name, Set.of(person.key(), STORY)));
                }
            }
            add(shots, face(person));
            add(shots, clip(person.picture(), person.name(), Set.of(person.key())));
        }
        for (int category = 0; category <= GameBook.EVENTS; ++category) {
            for (GameBook.Entry entry : book.entries(category)) {
                Set<String> tags = new LinkedHashSet<>();
                tags.add(category == GameBook.LOCALES ? PLACES : STORY);
                if (category == GameBook.EVENTS) for (GameBook.Person person : book.people(entry)) tags.add(person.key());
                if (category != GameBook.PEOPLE) add(shots, clip(entry.picture(), entry.title(), tags));
            }
        }
        for (GameBook.Foe foe : book.foes) add(shots, foe(foe));
        return new ArrayList<>(shots.values());
    }

    private static void add(Map<String, Shot> shots, Shot shot) {
        if (shot == null) return;
        shots.merge(shot.pair + ":" + shot.name, shot, (there, more) -> {
            Set<String> tags = new LinkedHashSet<>(there.tags);
            tags.addAll(more.tags);
            return new Shot(there.pair, there.name, null, there.title, tags);
        });
    }
}
