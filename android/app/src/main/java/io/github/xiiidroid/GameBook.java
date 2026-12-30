package io.github.xiiidroid;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The game's own datalog, for the book on the second screen: people, the story so far, the world
 * and the enemies. It tells no more than the player has unlocked (Unlocked). Plain Java.
 */
final class GameBook {
    /** The datalog's categories. */
    static final int HISTORY = 0, LOCALES = 1, SOCIETY = 2, FALCIE = 3, THIRTEEN_DAYS = 4, ANALECTS = 5, PEOPLE = 6, EVENTS = 7;
    private static final int CATEGORIES = 8, HIDDEN = 63;
    private static final String[] ELEMENTS = {"Fire", "Ice", "Lightning", "Water", "Wind", "Earth"};

    /** An article: the picture is a name under gui/resident/autoclip, or empty. */
    record Entry(int category, int bit, int chapter, String key, String title, List<String> pages, String picture) {
        /** What the player's list of seen entries calls it. */
        String id() {
            return category + "." + chapter + "." + bit;
        }
    }

    /**
     * Somebody with a profile: from and to are the numbers in the keys of its versions, face the
     * portrait in gui/resident/system or null. The key is how the story's texts call them.
     */
    private record Role(String key, int from, int to, String face) {}

    private static final Role[] ROLES = {
        new Role("Lightning", 0, 2, "face_lightning"), new Role("Sazh", 20, 22, "face_sazh"), new Role("Snow", 10, 11, "face_snow"),
        new Role("Vanille", 40, 44, "face_vannile"), new Role("Hope", 30, 32, "face_hope"), new Role("Fang", 50, 52, "face_fang"),
        new Role("Serah", 60, 61, null), new Role("Dajh", 70, 71, null), new Role("Nora", 80, 80, null),
        new Role("Bartholomew", 90, 91, null), new Role("Dysley", 100, 110, null), new Role("Raines", 120, 123, null),
        new Role("Rosch", 130, 131, null), new Role("Nabaat", 140, 141, null), new Role("Rygdea", 150, 151, null),
        new Role("Amodar", 160, 160, null), new Role("Gadot", 170, 170, null), new Role("Lebreau", 180, 180, null),
        new Role("Maqui", 190, 190, null), new Role("Yuj", 200, 200, null), new Role("Chocobo", 210, 211, null)};

    /** profile is null until the game opens it; story has the unlocked events that name them. */
    record Person(String key, String name, String face, String picture, Entry profile, List<Entry> story) {}

    /** The weak points and the rest are only there once Libra or the fights have shown them. */
    record Foe(int number, String name, int picture, int health, int stagger, List<String> weak, boolean allElements) {}

    private record Beast(int number, String name, int picture, int health, int stagger, int elements) {}

    /** The bits of the save, as src/companion_state.cpp writes them. */
    static final class Unlocked {
        final String entries, foes;

        Unlocked(String entries, String foes) {
            this.entries = entries == null ? "" : entries;
            this.foes = foes == null ? "" : foes;
        }

        boolean has(int category, int bit) {
            int at = (2 * category + (bit >> 5)) * 8;
            return at + 8 <= entries.length() && (Long.parseLong(entries.substring(at, at + 8), 16) >> (bit & 31) & 1) != 0;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Unlocked book && entries.equals(book.entries) && foes.equals(book.foes);
        }

        @Override
        public int hashCode() {
            return entries.hashCode();
        }
    }

    private final List<Entry> all = new ArrayList<>();
    private final Map<Integer, Beast> beasts = new HashMap<>();
    private final Map<String, Integer> numbers = new HashMap<>();
    private final Map<String, String> texts = new HashMap<>();
    private Unlocked unlocked = new Unlocked("", "");

    /** What is open now. Replaced as a whole by open(). */
    final List<Person> met = new ArrayList<>();
    int notMet;
    final TreeMap<Integer, List<Entry>> chapters = new TreeMap<>();
    final List<Foe> foes = new ArrayList<>();
    private final Map<Integer, List<Entry>> open = new HashMap<>();

    /** language: how the game's text files end, "us", "fr", "gr", "it" or "sp". */
    GameBook(GameFiles files, String language) throws IOException {
        for (String part : new String[] {"system", "book", "review"}) {
            texts.putAll(files.texts("txtres/resident/" + part + "/txtres_" + language + ".ztr"));
        }
        GameFiles.Table clips = files.table("auto_clip");
        for (int[] row : clips.rows().values()) {
            if (row.length < 6) continue;
            int category = row[5] & 15, bit = row[5] >> 4, chapter = 0;
            if (category >= CATEGORIES) continue;
            if (category == EVENTS) {
                chapter = row[5] >> 11;
                bit &= 127;
            }
            String first = clips.text(row[3]);
            List<String> pages = new ArrayList<>();
            // The first page's key ends in p0, the next one's in p1.
            if (!first.endsWith("p0")) continue;
            String stem = first.substring(0, first.length() - 1);
            for (int i = 0; texts.containsKey(stem + i); ++i) pages.add(texts.get(stem + i));
            String title = texts.get(clips.text(row[0]));
            if (title == null || pages.isEmpty()) continue;
            all.add(new Entry(category, bit, chapter, stem, title, pages, clips.text(row[4])));
        }
        GameFiles.Table spec = files.table("bt_chara_spec");
        int number = 0;
        for (Map.Entry<String, int[]> row : files.table("monster_book").rows().entrySet()) {
            int[] foe = spec.rows().get(row.getKey());
            int look = row.getValue()[0], own = number++;
            if ((look & 63) == HIDDEN || foe == null || foe.length < 76) continue;
            String name = texts.get(spec.text(foe[2]));
            if (name == null || name.isEmpty()) continue;
            numbers.put(row.getKey(), own);
            beasts.put(own, new Beast(own, name, look >> 15 & 0x1FF, foe[4], foe[73] & 0xFFFF, foe[74] >>> 28 | foe[75] << 4));
        }
        texts.keySet().removeIf(key -> !key.startsWith("$atar_chpt_"));
    }

    /** A text of the game, or the other one where it has none. */
    String text(String key, String otherwise) {
        String text = texts.get(key);
        return text == null || text.isEmpty() ? otherwise : text;
    }

    /** False when nothing changed. */
    boolean open(Unlocked now) {
        if (now.equals(unlocked)) return false;
        unlocked = now;
        met.clear();
        chapters.clear();
        foes.clear();
        open.clear();
        for (Entry entry : all) {
            if (!now.has(entry.category, entry.bit)) continue;
            open.computeIfAbsent(entry.category, key -> new ArrayList<>()).add(entry);
            if (entry.category == EVENTS) chapters.computeIfAbsent(entry.chapter, key -> new ArrayList<>()).add(entry);
        }
        for (Role role : ROLES) {
            Entry profile = null, last = null;
            for (Entry entry : all) {
                int version = entry.category == PEOPLE ? number(entry.key) : -1;
                if (version < role.from || version > role.to) continue;
                last = entry;
                if (now.has(PEOPLE, entry.bit)) profile = entry;
            }
            List<Entry> story = new ArrayList<>();
            for (Entry event : entries(EVENTS)) if (names(event, role.key)) story.add(event);
            if (last == null) continue;
            if (profile == null && story.isEmpty()) {
                continue;
            }
            met.add(new Person(role.key, profile != null ? profile.title : role.key, role.face, last.picture, profile, story));
        }
        notMet = ROLES.length - met.size();
        for (String part : now.foes.split("\t")) {
            String[] known = part.split(":");
            Beast beast = known.length == 2 ? beasts.get(Integer.parseInt(known[0])) : null;
            if (beast == null) continue;
            long lines = Long.parseUnsignedLong(known[1], 16);
            foes.add(foe(beast, lines));
        }
        return true;
    }

    private static Foe foe(Beast beast, long lines) {
        List<String> weak = new ArrayList<>();
        boolean every = true;
        for (int i = 0; i < ELEMENTS.length; ++i) {
            if ((lines >> (10 + i) & 1) == 0) every = false;
            else if ((beast.elements >>> (4 * i) & 15) == 1) weak.add(ELEMENTS[i]);
        }
        return new Foe(beast.number, beast.name, beast.picture, beast.health, (lines >> 6 & 1) != 0 ? beast.stagger : 0, weak, every);
    }

    /** Of an enemy, by the id the game has for it; null for those without a page, such as the parts of others. */
    Integer beast(String id) {
        return numbers.get(id);
    }

    String foe(int number) {
        Beast beast = beasts.get(number);
        return beast == null ? "" : beast.name;
    }

    /** Anybody the party fights, without what it has not found out; null if unknown. */
    Foe fought(int number) {
        Beast beast = beasts.get(number);
        return beast == null ? null : foe(beast, 0);
    }

    /** The unlocked articles of a category, in the game's order. */
    List<Entry> entries(int category) {
        return open.getOrDefault(category, List.of());
    }

    /** Whether a category has more than the player has opened. */
    boolean more(int category) {
        int count = 0;
        for (Entry entry : all) if (entry.category == category) ++count;
        return count > entries(category).size();
    }

    int hiddenChapters() {
        Set<Integer> every = new HashSet<>();
        for (Entry entry : all) if (entry.category == EVENTS) every.add(entry.chapter);
        return every.size() - chapters.size();
    }

    List<Person> people(Entry event) {
        List<Person> people = new ArrayList<>();
        for (Person person : met) if (person.story.contains(event)) people.add(person);
        return people;
    }

    Person person(String key) {
        for (Person person : met) if (person.key.equals(key)) return person;
        return null;
    }

    /** "$atch_exp_052p" is version 52. */
    private static int number(String key) {
        String digits = key.replaceAll("\\D", "");
        return digits.isEmpty() ? -1 : Integer.parseInt(digits);
    }

    /** As a word with its capital: "Hope", not "hope". */
    private static boolean names(Entry entry, String name) {
        for (String page : entry.pages) {
            for (int at = page.indexOf(name); at >= 0; at = page.indexOf(name, at + 1)) {
                int end = at + name.length();
                if ((at == 0 || !Character.isLetter(page.charAt(at - 1))) && (end == page.length() || !Character.isLetter(page.charAt(end)))) return true;
            }
        }
        return false;
    }
}
