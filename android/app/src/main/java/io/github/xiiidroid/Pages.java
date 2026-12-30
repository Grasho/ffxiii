package io.github.xiiidroid;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The book on the second screen: people, story, world, enemies and photos, with the tabs below
 * them. The map is CompanionView's; here it is only a tab.
 */
final class Pages {
    private enum Tab { MAP, PEOPLE, STORY, WORLD, ENEMIES, PHOTOS }

    /** Takes a photo with these tags and hands it over, or null when it did not work. */
    interface Shutter {
        void take(Set<String> tags, Consumer<Album.Photo> done);
    }

    /** Something the book can open: for the list of what is new and for the cards. */
    private record Item(String id, String part, String title, Shot shot, Runnable open) {}

    /** Slides in at the top for a while. scenes: the pictures of the movie just watched, or null. */
    private record Card(String over, String title, Shot shot, Runnable open, List<Album.Photo> scenes) {}

    /** Where the tabs begin. */
    static final int NAV = 966;
    private static final int RIGHT = (int) Stage.WIDTH - Stage.EDGE, LEFT = Stage.EDGE, FOOT = 950;
    private static final int UNKNOWN = 0xFF6F8DAB, FADE = 0xFF061226, CLEAR = 0x00061226;
    private static final String[] TABS = {"Map", "People", "Story", "World", "Enemies", "Photos"};
    private static final String[] WORLDS = {"Places", "Society", "History and myth", "Thirteen days"};
    private static final int[][] WORLD_PARTS = {{GameBook.LOCALES}, {GameBook.SOCIETY, GameBook.FALCIE},
        {GameBook.HISTORY, GameBook.ANALECTS}, {GameBook.THIRTEEN_DAYS}};
    /** Whom a photo can be of, besides those the player has not met. */
    private static final String[] PARTY = {"Lightning", "Sazh", "Snow", "Vanille", "Hope", "Fang", "Serah"};
    private static final String SEEN = "book_seen", SCENES = "book_scenes";
    private static final long CARD_MS = 7000, SCENES_MS = 20000, SLIDE_IN_MS = 260;
    /** More at once are one card. */
    private static final int CARDS = 3;
    /** Pictures of a movie: a loading screen is over before the first; then one every so often, up to a number. */
    private static final long SCENE_AFTER_MS = 8000, SCENE_EVERY_MS = 20000;
    private static final int SCENE_MOST = 12, SCENES_KEPT = 300;
    private static final long SLIDE_MS = 12000, MESSAGE_MS = 4000;

    private final Stage stage;
    private final Pictures pictures;
    private final Album album;
    private final Shutter camera;
    private final SharedPreferences store;
    private final Diary diary;
    private final Runnable redraw;
    private final Set<String> seen;
    /** Nothing has been kept yet. */
    private boolean first;
    private GameBook book;
    private GameBook.Unlocked unlocked;
    private List<Shot> gameShots = List.of();
    /** Replaced as a whole, at first by the pictures' thread. */
    private volatile List<Shot> ownShots = List.of();
    private final Set<Tab> fresh = new HashSet<>();

    private Tab tab = Tab.MAP;
    private String person;
    private GameBook.Entry reading;
    private int chapter = -1, event, world, foe = -1;
    private GameBook.Entry article;
    private boolean mine, personMine;
    private String filter;
    /** The pictures being looked at one by one. */
    private List<Shot> viewed;
    private int view;
    /** Asks who is in this photo. */
    private Album.Photo asked;
    private final Set<String> tags = new LinkedHashSet<>();
    private boolean deleting, taking;
    private boolean slides;
    private int slide;
    private long slideSince, messageUntil, now;
    private String message;

    /** What was open at the last look, or null before the first. */
    private Set<String> open;
    private List<Item> unread = List.of();
    private boolean listing, recap;
    private final ArrayDeque<Card> cards = new ArrayDeque<>();
    private long cardSince;
    /** The app takes pictures of movies; off unless the player wants it. */
    private boolean scenes, capturing, wanted, wantedQuiet;
    private long sceneSince, sceneShot;
    private final List<Album.Photo> watched = new ArrayList<>();
    /** Pictures of movies to go through, or null, and those of them to delete. */
    private List<Album.Photo> sorted;
    private final Set<Album.Photo> bad = new HashSet<>();

    /** camera: takes a photo and hands it over, or null. */
    Pages(Stage stage, Pictures pictures, Album album, Shutter camera, SharedPreferences store, Runnable redraw) {
        this.stage = stage;
        this.pictures = pictures;
        this.album = album;
        this.camera = camera;
        this.store = store;
        this.redraw = redraw;
        diary = new Diary(store, System.currentTimeMillis());
        scenes = store.getBoolean(SCENES, false);
        Set<String> kept = store.getStringSet(SEEN, null);
        first = kept == null;
        seen = first ? new HashSet<>() : new HashSet<>(kept);
        pictures.run(this::own);
    }

    /** The game's texts have been read. */
    void book(GameBook book) {
        this.book = book;
        if (unlocked != null) refresh();
    }

    /** What the player has unlocked; null while no game is loaded, which leaves the pages as they are. */
    void open(GameBook.Unlocked now) {
        if (now == null || now.equals(unlocked)) return;
        unlocked = now;
        if (book != null) refresh();
    }

    boolean ready() {
        return book != null && unlocked != null;
    }

    boolean map() {
        return tab == Tab.MAP && asked == null && viewed == null && sorted == null && !slides && !listing && !recap;
    }

    /** Asks for another drawing when time alone changes the page. */
    void tick(long now) {
        this.now = now;
        if (slides && now - slideSince > SLIDE_MS) {
            ++slide;
            slideSince = now;
            redraw.run();
        }
        if (message != null && now > messageUntil) {
            message = null;
            redraw.run();
        }
        Card card = cards.peek();
        if (card != null && cardSince > 0 && now - cardSince > (card.scenes() == null ? CARD_MS : SCENES_MS)) dismiss();
    }

    /** For every look at the game, also when nothing changed. */
    void follow(CompanionState state, long now) {
        boolean battle = state.mode == CompanionState.Mode.BATTLE;
        diary.clock(state.book != null, now, System.currentTimeMillis());
        if (!ready()) return;
        if (battle) {
            // A card that was there is shown again afterwards.
            cardSince = 0;
            recap = false;
        }
        Set<Integer> ids = new LinkedHashSet<>(), known = new HashSet<>();
        if (battle) {
            for (String id : state.foes()) if (book.beast(id) != null) ids.add(book.beast(id));
            for (GameBook.Foe foe : book.foes) known.add(foe.number());
        }
        Diary.Fight fight = diary.battle(battle, state.enemy != null, ids, known, state.party, chapterNow(), now);
        if (fight != null) after(fight);
        movie(state.mode == CompanionState.Mode.SCENE && state.book != null, now);
    }

    /** The view goes away. */
    void close() {
        diary.keep(System.currentTimeMillis());
    }

    private int chapterNow() {
        return book.chapters.isEmpty() ? -1 : book.chapters.lastKey();
    }

    private void after(Diary.Fight fight) {
        Set<String> names = new LinkedHashSet<>();
        for (int foe : fight.foes()) names.add(book.foe(foe));
        int first = fight.foes().get(0);
        GameBook.Foe known = null;
        for (GameBook.Foe each : book.foes) if (each.number() == first) known = each;
        List<String> parts = new ArrayList<>();
        if (fight.time() > 0) parts.add("Fight of " + Diary.minutes(fight.time()) + (fight.fastest() ? ", your fastest" : ""));
        if (fight.weakest() != null) parts.add("lowest health: " + fight.weakest() + " " + Math.round(fight.lowest() * 100) + "%");
        if (parts.isEmpty()) return;
        cards.add(new Card(String.join("  \u00B7  ", parts), String.join(", ", names), known == null ? null : Shot.foe(known), known == null ? null : () -> foe(first), null));
        redraw.run();
    }

    private void foe(int number) {
        go(Tab.ENEMIES);
        foe = number;
    }

    private void movie(boolean on, long now) {
        if (on && scenes && camera != null) {
            if (sceneSince == 0) sceneSince = now;
            if (capturing || taking || now - sceneSince < SCENE_AFTER_MS || sceneShot >= sceneSince && now - sceneShot < SCENE_EVERY_MS
                || watched.size() >= SCENE_MOST || tagged(ownShots, Shot.WATCHED).size() >= SCENES_KEPT) return;
            sceneShot = now;
            capturing = true;
            Set<String> tags = here();
            tags.add(Album.SCENE);
            camera.take(tags, photo -> {
                capturing = false;
                if (photo != null) {
                    own();
                    watched.add(photo);
                }
                if (wanted) take(wantedQuiet);
            });
        } else if (sceneSince != 0 && !capturing) {
            sceneSince = 0;
            if (watched.isEmpty()) return;
            cards.add(new Card("Scenes you watched", watched.size() == 1 ? "1 picture saved" : watched.size() + " pictures saved", null, sorting(List.copyOf(watched)), List.copyOf(watched)));
            watched.clear();
            redraw.run();
        }
    }

    /** The tags every photo gets by itself. */
    private Set<String> here() {
        Set<String> tags = new LinkedHashSet<>();
        if (ready() && chapterNow() >= 0) tags.add(Album.CHAPTER + chapterNow());
        return tags;
    }

    private void refresh() {
        String reader = article == null ? null : article.id();
        book.open(unlocked);
        gameShots = Shot.unlocked(book);
        // Another save may know less.
        if (person != null && book.person(person) == null) person = null;
        reading = null;
        article = null;
        for (int[] part : WORLD_PARTS) for (int category : part) {
            for (GameBook.Entry entry : book.entries(category)) if (entry.id().equals(reader)) article = entry;
        }
        if (!book.chapters.containsKey(chapter)) chapter = -1;
        if (viewed != null && !viewed.get(view).mine()) viewed = null;
        if (first) {
            // The first time everything would be new; only what opens from now on is.
            for (GameBook.Person person : book.met) seen.add(id(person));
            for (int i = 0; i <= GameBook.EVENTS; ++i) for (GameBook.Entry entry : book.entries(i)) seen.add(entry.id());
            for (GameBook.Foe foe : book.foes) seen.add(id(foe));
            first = false;
            keep();
        }
        opened();
        news();
        redraw.run();
    }

    /** Cards for what opened since the last look. Another save is no news. */
    private void opened() {
        List<Item> items = items();
        Set<String> ids = new HashSet<>();
        for (Item item : items) ids.add(item.id());
        if (open == null) {
            recap = diary.last > 0 && !book.chapters.isEmpty();
        } else {
            // A profile's next version takes the place of the last one, so people may go.
            boolean other = false;
            for (String id : open) other |= !id.startsWith("person.") && !ids.contains(id);
            if (other) {
                cards.clear();
                cardSince = 0;
            } else {
                List<Item> news = new ArrayList<>();
                Set<String> add = new HashSet<>();
                for (Item item : items) {
                    if (open.contains(item.id()) || seen.contains(item.id())) continue;
                    add.add(item.id());
                    // The card after the fight is theirs.
                    if (!item.id().startsWith("foe.")) news.add(item);
                }
                if (!add.isEmpty()) diary.add(add);
                if (news.size() > CARDS) {
                    cards.add(new Card("New in your Datalog", news.size() + " new entries", news.get(0).shot(), this::list, null));
                } else {
                    for (Item item : news) cards.add(new Card("New in your Datalog  \u00B7  " + item.part(), item.title(), item.shot(), item.open(), null));
                }
            }
        }
        open = ids;
    }

    /** Everything the book has, as the tabs have it. */
    private List<Item> items() {
        List<Item> items = new ArrayList<>();
        for (GameBook.Entry entry : book.entries(GameBook.EVENTS)) items.add(new Item(entry.id(), "Story", entry.title(), Shot.clip(entry), () -> event(entry)));
        for (GameBook.Person person : book.met) items.add(new Item(id(person), "People", person.name(), Shot.face(person), () -> person(person.key())));
        for (int i = 0; i < WORLDS.length; ++i) {
            int part = i;
            for (int category : WORLD_PARTS[i]) {
                for (GameBook.Entry entry : book.entries(category)) {
                    items.add(new Item(entry.id(), WORLDS[i], entry.title(), Shot.clip(entry), () -> {
                        go(Tab.WORLD);
                        world = part;
                        article = entry;
                        stage.rewind("article");
                    }));
                }
            }
        }
        for (GameBook.Foe foe : book.foes) items.add(new Item(id(foe), "Enemies", foe.name(), Shot.foe(foe), () -> foe(foe.number())));
        return items;
    }

    private void list() {
        listing = true;
        viewed = null;
        sorted = null;
        slides = false;
        stage.rewind("new");
        redraw.run();
    }

    private void dismiss() {
        cards.poll();
        cardSince = 0;
        redraw.run();
    }

    // ---- What is new

    private static String id(GameBook.Person person) {
        return "person." + person.key() + (person.profile() == null ? "" : "." + person.profile().bit());
    }

    private static String id(GameBook.Foe foe) {
        return "foe." + foe.number();
    }

    private void keep() {
        store.edit().putStringSet(SEEN, new HashSet<>(seen)).apply();
    }

    private void see(String id) {
        if (!seen.add(id)) return;
        keep();
        news();
        redraw.run();
    }

    private void news() {
        fresh.clear();
        List<Item> items = items();
        items.removeIf(item -> seen.contains(item.id()));
        unread = items;
        for (GameBook.Person person : book.met) if (!seen.contains(id(person))) fresh.add(Tab.PEOPLE);
        for (GameBook.Foe foe : book.foes) if (!seen.contains(id(foe))) fresh.add(Tab.ENEMIES);
        for (GameBook.Entry entry : book.entries(GameBook.EVENTS)) if (!seen.contains(entry.id())) fresh.add(Tab.STORY);
        for (int[] part : WORLD_PARTS) for (int category : part) {
            for (GameBook.Entry entry : book.entries(category)) if (!seen.contains(entry.id())) fresh.add(Tab.WORLD);
        }
    }

    private void mark(String id, float x, float y) {
        if (!seen.contains(id)) stage.diamond(x, y, 14, Stage.AMBER);
    }

    // ---- Getting around

    private void go(Tab next) {
        // The tab that is already open leads back to its beginning.
        tab = next;
        listing = false;
        person = null;
        reading = null;
        viewed = null;
        sorted = null;
        slides = false;
        deleting = false;
        redraw.run();
    }

    private void person(String key) {
        go(Tab.PEOPLE);
        person = key;
        personMine = false;
        stage.rewind("photos of");
        stage.rewind("story of");
    }

    private void event(GameBook.Entry entry) {
        go(Tab.STORY);
        chapter = entry.chapter();
        event = book.chapters.get(chapter).indexOf(entry);
        stage.rewind("event");
    }

    private void view(List<Shot> shots, int at) {
        viewed = shots;
        view = at;
        deleting = false;
        redraw.run();
    }

    void say(String what) {
        message = what;
        messageUntil = now + MESSAGE_MS;
        redraw.run();
    }

    // ---- Photos

    /** Reads the album; on the pictures' thread or after a change. */
    private void own() {
        List<Shot> shots = new ArrayList<>();
        for (Album.Photo photo : album.photos()) shots.add(Shot.of(photo));
        ownShots = shots;
    }

    /** quiet: during a battle nothing may hide it, so the photo is only kept. */
    void take(boolean quiet) {
        if (taking || camera == null) return;
        // The camera takes one at a time.
        wanted = capturing;
        wantedQuiet = quiet;
        if (wanted) return;
        taking = true;
        redraw.run();
        camera.take(here(), photo -> {
            taking = false;
            if (photo == null) {
                say("The photo did not work");
                return;
            }
            own();
            if (quiet) say("Saved in Photos");
            else ask(photo);
        });
    }

    private void ask(Album.Photo photo) {
        asked = photo;
        deleting = false;
        tags.clear();
        tags.addAll(photo.tags());
        redraw.run();
    }

    private void tag() {
        Album.Photo photo = asked;
        Set<String> chosen = new LinkedHashSet<>(tags);
        change(() -> album.tag(photo, chosen), "Saved");
    }

    private void delete(Album.Photo photo) {
        if (!deleting) {
            deleting = true;
            redraw.run();
            return;
        }
        change(() -> album.delete(photo), "Deleted");
    }

    private interface Change {
        void run() throws IOException;
    }

    /** Closes what was open: the album is another one now. */
    private void change(Change what, String done) {
        asked = null;
        viewed = null;
        deleting = false;
        try {
            what.run();
            say(done);
        } catch (IOException e) {
            say("That could not be saved");
        }
        own();
        redraw.run();
    }

    // ---- Drawing

    /** quiet: a movie or loading; the tabs are there but do not draw the eye. */
    void draw(boolean quiet) {
        if (asked != null) {
            who();
        } else if (viewed != null) {
            viewer();
        } else if (sorted != null) {
            sort();
        } else if (slides) {
            slideshow();
        } else if (recap && !quiet) {
            recap();
            return;
        } else {
            if (listing) newest();
            else switch (tab) {
                case PEOPLE -> {
                    if (person == null) people();
                    else if (reading != null) reader();
                    else person();
                }
                case STORY -> story();
                case WORLD -> world();
                case ENEMIES -> enemies();
                case PHOTOS -> photos();
                default -> { }
            }
            nav(quiet && tab == Tab.MAP);
        }
        message();
        // Not over a picture, nor over a movie nobody reads next to.
        if (asked == null && viewed == null && sorted == null && !slides && !(quiet && map())) card();
        else cardSince = 0;
    }

    private void card() {
        Card card = cards.peek();
        if (card == null) return;
        long time = SystemClock.uptimeMillis();
        if (cardSince == 0) cardSince = time;
        float left = 1 - Math.min(1, (time - cardSince) / (float) SLIDE_IN_MS);
        if (left > 0) redraw.run();
        int t = 24 - Math.round(left * left * 320), b = t + (card.scenes() == null ? 150 : 262);
        stage.rect(LEFT - 8, t - 8, RIGHT + 8, b + 8, Shapes.NIGHT);
        stage.plate(LEFT, t, RIGHT, b, false, stage.down("card"));
        stage.rect(LEFT, t + 24, LEFT + 6, b, Stage.AMBER);
        stage.tap("card", LEFT, t, RIGHT, b, () -> {
            dismiss();
            if (card.open() != null) card.open().run();
        });
        int x = 62;
        if (card.shot() != null) {
            stage.whole(small(card.shot()), 56, t + 12, 256, b - 12);
            x = 276;
        }
        stage.write(card.over(), x, t + 52, 25, Stage.AMBER, false, 1160 - x);
        stage.write(card.title(), x, t + 108, 40, Shapes.TEXT, true, (card.open() == null ? 1160 : 1010) - x);
        if (card.open() != null && card.scenes() == null) stage.writeRight("Tap to read", 1178, t + 106, 24, Shapes.SOFT_TEXT);
        if (card.scenes() == null) return;
        x = 62;
        for (int i = 0; i < card.scenes().size() && i < 4; ++i, x += 176) {
            stage.picture(small(Shot.of(card.scenes().get(i))), x, t + 134, x + 164, t + 226, .4f);
        }
        stage.button("choose", "Choose", 782, t + 140, 962, t + 220, true, 28, () -> {
            dismiss();
            card.open().run();
        });
        stage.button("keep", "Keep all", 978, t + 140, 1178, t + 220, false, 28, this::dismiss);
    }

    private Runnable sorting(List<Album.Photo> photos) {
        return () -> {
            sorted = photos;
            bad.clear();
            stage.rewind("sort");
            redraw.run();
        };
    }

    /** The pictures of a movie, to be rid of the bad ones. Nothing goes before the player says so. */
    private void sort() {
        stage.plate(LEFT, 34, RIGHT, 130, false, false);
        stage.write("Tap the bad ones", 60, 97, 44, Shapes.TEXT, true, 700);
        back(1012, 52, () -> {
            sorted = null;
            redraw.run();
        });
        stage.scroll("sort", 0, 148, Stage.WIDTH, 936, false);
        int y = 150;
        for (int i = 0; i < sorted.size(); ++i) {
            Album.Photo photo = sorted.get(i);
            int left = LEFT + i % 3 * 397, top = y + i / 3 * 220, right = left + 378, bottom = top + 208;
            if (stage.visible(left, top, right, bottom)) {
                stage.picture(small(Shot.of(photo)), left, top, right, bottom, .4f);
                boolean goes = bad.contains(photo);
                if (goes) {
                    stage.rect(left, top, right, bottom, 0xB0061226);
                    stage.writeMiddle("Delete", left + 189, top + 118, 34, 0xFFFF8A7A, true, 340);
                }
                stage.cut(left, top, right, bottom, stage.down("sort" + i), goes ? 0xFFD9705F : Stage.AMBER, 5);
            }
            stage.tap("sort" + i, left, top, right, bottom, () -> {
                if (!bad.remove(photo)) bad.add(photo);
                redraw.run();
            });
        }
        stage.endScroll(y + (sorted.size() + 2) / 3 * 220);
        boolean every = bad.size() == sorted.size();
        stage.button("every", every ? "Mark none" : "Mark all", LEFT, NAV - 14, 412, 1046, false, 28, () -> {
            if (every) bad.clear();
            else bad.addAll(sorted);
            redraw.run();
        });
        String what = bad.isEmpty() ? "Keep all " + sorted.size() : every ? "Delete all " + sorted.size() : "Delete " + bad.size() + ", keep " + (sorted.size() - bad.size());
        stage.button("sorted", what, 431, NAV - 14, RIGHT, 1046, true, 30, () -> {
            List<Album.Photo> gone = List.copyOf(bad);
            sorted = null;
            bad.clear();
            if (gone.isEmpty()) {
                redraw.run();
                return;
            }
            change(() -> {
                for (Album.Photo photo : gone) album.delete(photo);
            }, gone.size() == 1 ? "1 picture deleted" : gone.size() + " pictures deleted");
        });
    }

    /** Where the story was, for a player who comes back to it. */
    private void recap() {
        GameBook.Entry entry = null;
        for (GameBook.Entry each : book.chapters.lastEntry().getValue()) entry = each;
        GameBook.Entry event = entry;
        Shot shot = ownShots.isEmpty() ? Shot.clip(event) : ownShots.get(0);
        stage.picture(shot == null ? null : shot.large(pictures), LEFT, 34, RIGHT, 500, .4f);
        stage.shade(LEFT, 250, RIGHT, 500, CLEAR, FADE);
        stage.cut(LEFT, 34, RIGHT, 500, false);
        if (shot != null) stage.origin(shot.mine(), LEFT + 26, 80);
        stage.write("Previously\u2026", 62, 424, 58, Shapes.TEXT, true, 700);
        stage.write("Last played " + new SimpleDateFormat("d MMMM", Locale.ENGLISH).format(new Date(diary.last)) + "  \u00B7  "
            + Diary.hours(diary.played()) + " played with this screen", 62, 470, 26, Shapes.SOFT_TEXT, false, 1100);
        stage.write(chapter(event.chapter()), 36, 556, 27, Stage.AMBER, false, 700);
        stage.write(event.title(), 36, 606, 40, Shapes.TEXT, true, 1160);
        stage.paragraph(join(event).replace("\n\n", " "), 36, 656, 28, 40, Shapes.TEXT, 1140, 5);
        List<String> news = new ArrayList<>();
        for (Item item : items()) if (diary.before.contains(item.id())) news.add(item.title());
        if (!news.isEmpty()) {
            stage.write("New last time", 36, 880, 26, Stage.AMBER, false, 300);
            stage.paragraph(String.join(", ", news), 36, 918, 26, 36, Shapes.SOFT_TEXT, 1140, 1);
        }
        stage.button("read on", "Read it all", LEFT, 956, 420, 1046, false, 30, () -> {
            recap = false;
            event(event);
        });
        stage.button("continue", "Continue", 438, 956, RIGHT, 1046, true, 34, () -> {
            recap = false;
            redraw.run();
        });
    }

    /** What has opened and has not been looked at. */
    private void newest() {
        List<Item> items = unread;
        head("New", items.size() + (items.size() == 1 ? " entry" : " entries"));
        if (items.isEmpty()) stage.writeMiddle("You have seen everything.", Stage.WIDTH / 2, 560, 30, Shapes.SOFT_TEXT, false, 1100);
        stage.scroll("new", LEFT, 148, RIGHT, 876, false);
        int y = 148;
        for (int i = 0; i < items.size(); ++i, y += 104) {
            Item item = items.get(i);
            if (stage.visible(LEFT, y, RIGHT, y + 94)) {
                stage.plate(LEFT, y, RIGHT, y + 94, false, stage.down("new" + i));
                stage.whole(small(item.shot()), 60, y + 5, 210, y + 89);
                stage.write(item.title(), 234, y + 59, 31, Shapes.TEXT, true, 660);
                stage.writeRight(item.part(), 1166, y + 58, 26, Shapes.SOFT_TEXT);
            }
            stage.tap("new" + i, LEFT, y, RIGHT, y + 94, item.open());
        }
        stage.endScroll(y - 10);
        if (items.isEmpty()) return;
        stage.button("all seen", "Mark all as seen", LEFT, 888, RIGHT, 952, false, 26, () -> {
            for (Item item : items) seen.add(item.id());
            keep();
            news();
            redraw.run();
        });
    }

    void message() {
        if (message == null) return;
        float wide = stage.measure(message, 28, true) / 2 + 40, middle = Stage.WIDTH / 2;
        stage.plate((int) (middle - wide), 796, (int) (middle + wide), 866, false, false);
        stage.writeMiddle(message, middle, 841, 28, Shapes.TEXT, true, 1100);
    }

    private void nav(boolean dim) {
        for (int i = 0; i < TABS.length; ++i) {
            Tab next = Tab.values()[i];
            int x = LEFT + i * 170;
            boolean lit = next == tab && !dim;
            if (dim) stage.writeMiddle(TABS[i], x + 80, NAV + 50, 27, 0xFF38526E, false, 150);
            else stage.plate(x, NAV, x + 160, NAV + 80, lit, stage.down(TABS[i]));
            if (!dim) stage.writeMiddle(TABS[i], x + 80, NAV + 50, 27, lit ? Shapes.INK : Shapes.SOFT_TEXT, lit, 150);
            if (!dim && fresh.contains(next)) stage.diamond(x + 142, NAV + 18, 9, Stage.AMBER);
            stage.tap(TABS[i], x, NAV, x + 160, NAV + 80, () -> go(next));
        }
        cameraButton(1054, NAV, RIGHT, NAV + 80, dim, false);
    }

    void cameraButton(int l, int t, int r, int b, boolean dim, boolean quiet) {
        if (camera == null) return;
        if (!dim) stage.plate(l, t, r, b, false, stage.down("camera") || taking);
        stage.camera((l + r) / 2f, (t + b) / 2f, dim ? 0xFF4A6A8A : Shapes.ACCENT);
        stage.tap("camera", l, t, r, b, () -> take(quiet));
    }

    private void head(String title, String right) {
        stage.plate(LEFT, 34, RIGHT, 130, false, false);
        stage.write(title, 60, 97, 44, Shapes.TEXT, true, 700);
        stage.writeRight(right, 1178, 93, 28, Shapes.SOFT_TEXT);
        if (listing || reading != null || unread.isEmpty()) return;
        stage.button("list", unread.size() + " new", 628, 50, 800, 114, false, 27, this::list);
        stage.diamond(784, 66, 9, Stage.AMBER);
    }

    private void back(int l, int t, Runnable action) {
        stage.button("back", "\u2039  Back", l, t, l + 150, t + 60, false, 26, action);
    }

    private void unknown(int l, int t, int r, int b, String what) {
        stage.plate(l, t, r, b, false, false);
        float middle = (t + b) / 2f;
        stage.writeMiddle("???", (l + r) / 2f, middle + (what == null ? 15 : -4), 42, UNKNOWN, false, r - l);
        if (what != null) stage.writeMiddle(what, (l + r) / 2f, middle + 38, 23, Stage.DIM, false, r - l);
    }

    private Bitmap small(Shot shot) {
        return shot == null ? null : shot.small(pictures);
    }

    /** The player's own choice, or the game's portrait. */
    private Shot portrait(GameBook.Person who) {
        Album.Photo cover = album.cover(who.key());
        return cover == null ? Shot.face(who) : Shot.of(cover);
    }

    private void people() {
        head("People", book.met.size() + " met");
        stage.scroll("people", 0, 140, Stage.WIDTH, FOOT, false);
        int y = 148;
        for (int i = 0; i < book.met.size(); ++i) {
            GameBook.Person who = book.met.get(i);
            int x = LEFT + i % 3 * 397, top = y + i / 3 * 330;
            if (!stage.visible(x, top, x + 378, top + 312)) continue;
            stage.shade(x, top, x + 378, top + 312, 0xFF1D4767, Stage.PANEL);
            Shot shot = portrait(who);
            Bitmap bitmap = shot == null ? null : shot.mine() ? shot.large(pictures) : small(shot);
            if (bitmap != null) stage.picture(bitmap, x, top, x + 378, top + 312, .1f);
            stage.shade(x, top + 200, x + 378, top + 312, CLEAR, FADE);
            stage.write(who.name(), x + 24, top + 288, 32, Shapes.TEXT, true, 330);
            stage.cut(x, top, x + 378, top + 312, stage.down("person" + i));
            mark(id(who), x + 346, top + 34);
            stage.tap("person" + i, x, top, x + 378, top + 312, () -> person(who.key()));
        }
        y += (book.met.size() + 2) / 3 * 330;
        for (int i = 0; i < book.notMet; ++i) {
            int x = LEFT + i % 4 * 297, top = y + i / 4 * 158;
            if (stage.visible(x, top, x + 281, top + 140)) unknown(x, top, x + 281, top + 140, "Not met yet");
        }
        stage.endScroll(y + (book.notMet + 3) / 4 * 158);
    }

    private static String join(GameBook.Entry entry) {
        return String.join("\n\n", entry.pages());
    }

    private String chapter(int number) {
        return book.text(String.format(java.util.Locale.ROOT, "$atar_chpt_%02d", number), "Chapter " + number);
    }

    private void person() {
        GameBook.Person who = book.person(person);
        see(id(who));
        stage.shadeAcross(LEFT, 34, 468, 454, Stage.PANEL, 0xFF173857);
        stage.shadeAcross(468, 34, RIGHT, 454, 0xFF173857, 0xFF24587C);
        Shot shot = album.cover(who.key()) == null ? Shot.scene(who) : portrait(who);
        if (shot == null) shot = portrait(who);
        Bitmap large = shot == null ? null : shot.large(pictures);
        if (large != null) {
            stage.picture(large, 468, 34, RIGHT, 454, .3f);
            stage.shadeAcross(468, 34, 800, 454, 0xFF173857, 0x00173857);
        }
        stage.cut(LEFT, 34, RIGHT, 454, false);
        stage.write(who.name(), 62, 106, 56, Shapes.TEXT, true, 660);
        if (!who.story().isEmpty()) stage.write("First seen in " + chapter(who.story().get(0).chapter()), 62, 154, 25, Shapes.SOFT_TEXT, false, 620);
        if (who.profile() == null) {
            stage.paragraph("The game has not opened this profile yet. It appears here as soon as it does.", 62, 212, 28, 41, Shapes.TEXT, 620, 4);
        } else {
            stage.paragraph(join(who.profile()), 62, 212, 28, 41, Shapes.TEXT, 620, 4);
            stage.button("read", "Read more", 62, 380, 262, 436, false, 26, () -> {
                reading = who.profile();
                stage.rewind("reader");
                redraw.run();
            });
        }
        back(1034, 54, () -> go(Tab.PEOPLE));

        List<Shot> game = tagged(gameShots, who.key()), own = tagged(ownShots, who.key());
        stage.write("Photos", 36, 508, 32, Shapes.TEXT, true, 300);
        origins("of", 646, 466, 270, 54, personMine, game.size(), own.size(), value -> {
            personMine = value;
            stage.rewind("photos of");
        });
        List<Shot> shots = personMine ? own : game;
        stage.scroll("photos of", LEFT, 534, RIGHT, 676, true);
        int x = LEFT;
        for (int i = 0; i < shots.size(); ++i, x += 238) {
            int at = i;
            if (stage.visible(x, 534, x + 224, 674)) shot("of" + i, shots.get(i), x, 534, x + 224, 674);
            stage.tap("of" + i, x, 534, x + 224, 674, () -> view(shots, at));
        }
        if (personMine) {
            stage.plate(x, 534, x + 224, 674, false, stage.down("add"));
            stage.writeMiddle("+", x + 112, 602, 58, Shapes.ACCENT, false, 200);
            stage.writeMiddle("Add a photo", x + 112, 650, 24, Shapes.SOFT_TEXT, false, 210);
            stage.tap("add", x, 534, x + 224, 674, this::add);
            x += 238;
        }
        stage.endScroll(x - 14);

        stage.write("In the story", 36, 722, 32, Shapes.TEXT, true, 500);
        stage.scroll("story of", LEFT, 740, RIGHT, FOOT, false);
        int y = 740;
        for (int i = 0; i < who.story().size(); ++i, y += 72) {
            GameBook.Entry entry = who.story().get(i);
            if (stage.visible(LEFT, y, RIGHT, y + 64)) {
                stage.plate(LEFT, y, RIGHT, y + 64, false, stage.down("in" + i));
                stage.picture(small(Shot.clip(entry)), LEFT + 26, y + 3, LEFT + 134, y + 61, .5f);
                stage.write(entry.title(), 188, y + 42, 28, Shapes.TEXT, false, 660);
                stage.writeRight(chapter(entry.chapter()), 1166, y + 41, 25, Shapes.SOFT_TEXT);
            }
            stage.tap("in" + i, LEFT, y, RIGHT, y + 64, () -> event(entry));
        }
        stage.endScroll(y - 8);
    }

    private void add() {
        say("Leave the game: Options, My pictures adds your own");
    }

    /** The switch between the game's pictures and the player's. */
    private void origins(String id, int x, int y, int width, int height, boolean mine, int game, int own, Consumer<Boolean> chosen) {
        stage.button(id + " game", "From the game  " + game, x, y, x + width, y + height, !mine, 26, () -> chosen.accept(false));
        stage.button(id + " mine", "Mine  " + own, x + width + 14, y, x + 2 * width + 14, y + height, mine, 26, () -> chosen.accept(true));
    }

    private void shot(String id, Shot shot, int l, int t, int r, int b) {
        Bitmap bitmap = small(shot);
        // Portraits and enemies stand free: all of them shows.
        boolean free = !shot.mine() && bitmap != null && bitmap.getHeight() * 10 > bitmap.getWidth() * 8;
        if (free) {
            stage.shade(l, t, r, b, 0xFF1D4767, Stage.PANEL);
            stage.whole(bitmap, l, t + 4, r, b);
        } else {
            stage.picture(bitmap, l, t, r, b, .4f);
        }
        stage.origin(shot.mine(), l + 2, b - 2);
        if (r - l > 300) {
            // Told at a glance: gold with the day for the player's own, blue with the title for the game's.
            stage.shade(l, b - 84, r, b, CLEAR, 0xF0061226);
            float x = l + (shot.mine() ? 84 : 92);
            stage.write(shot.caption(), x, b - 12, 22, Shapes.TEXT, false, (int) (r - x - 30));
        }
        stage.origin(shot.mine(), l + 2, b - 2);
        stage.cut(l, t, r, b, stage.down(id), shot.mine() ? Stage.AMBER : 0xFF3F86B8, shot.mine() ? 5 : 2);
    }

    private static List<Shot> tagged(List<Shot> shots, String tag) {
        List<Shot> found = new ArrayList<>();
        for (Shot shot : shots) if (tag == null || shot.tags().contains(tag)) found.add(shot);
        return found;
    }

    private void reader() {
        head(reading.title(), "");
        back(1034, 52, () -> {
            reading = null;
            redraw.run();
        });
        stage.plate(LEFT, 148, RIGHT, FOOT, false, false);
        stage.scroll("reader", LEFT + 8, 156, RIGHT - 8, FOOT - 8, false);
        stage.endScroll(stage.paragraph(join(reading), 66, 212, 31, 47, Shapes.TEXT, 1100, 999));
    }

    private void story() {
        if (chapter < 0 && !book.chapters.isEmpty()) {
            chapter = book.chapters.lastKey();
            event = book.chapters.get(chapter).size() - 1;
        }
        head("Story so far", chapter < 0 ? "" : chapter(chapter));
        int y = 148, hidden = Math.min(3, book.hiddenChapters());
        int foot = hidden > 0 ? 840 : FOOT;
        stage.scroll("chapters", LEFT, 148, 340, foot, false);
        for (int number : book.chapters.keySet()) {
            boolean fresh = false;
            for (GameBook.Entry entry : book.chapters.get(number)) fresh |= !seen.contains(entry.id());
            stage.plate(LEFT, y, 334, y + 80, number == chapter, stage.down("chapter" + number));
            stage.write(chapter(number), 60, y + 50, 29, number == chapter ? Shapes.INK : Shapes.TEXT, true, 220);
            if (fresh) stage.diamond(308, y + 24, 11, Stage.AMBER);
            stage.tap("chapter" + number, LEFT, y, 334, y + 80, () -> {
                chapter = number;
                event = 0;
                stage.rewind("event");
                redraw.run();
            });
            y += 92;
        }
        for (int i = 0; i < hidden; ++i, y += 92) unknown(LEFT, y, 334, y + 80, null);
        stage.endScroll(y - 12);
        if (hidden > 0) stage.paragraph("Later chapters open as you play. Titles stay hidden too.", 38, 878, 23, 32, Shapes.SOFT_TEXT, 290, 3);
        if (chapter < 0) {
            stage.write("The story appears here as you play.", 380, 210, 28, Shapes.SOFT_TEXT, false, 800);
            return;
        }
        List<GameBook.Entry> events = book.chapters.get(chapter);
        event = Math.min(event, events.size() - 1);
        GameBook.Entry entry = events.get(event);
        see(entry.id());
        article(entry, 352, 148, RIGHT, FOOT, 400, "event", 854);
        List<GameBook.Person> people = book.people(entry);
        int x = 380;
        for (int i = 0; i < people.size() && i < 5; ++i, x += 84) {
            GameBook.Person who = people.get(i);
            stage.tile(small(portrait(who)), x, 866, x + 72, 938, .1f, stage.down("face" + i));
            stage.tap("face" + i, x - 4, 862, x + 78, 942, () -> person(who.key()));
        }
        step("earlier", "\u2039", 908, event > 0, -1);
        stage.writeMiddle((event + 1) + " of " + events.size(), 1044, 912, 27, Shapes.SOFT_TEXT, false, 120);
        step("later", "\u203A", 1104, event + 1 < events.size(), 1);
    }

    private void step(String id, String what, int x, boolean there, int by) {
        if (!there) return;
        int wide = by > 0 ? 88 : 64;
        stage.button(id, what, x, 868, x + wide, 936, false, 34, () -> {
            event += by;
            stage.rewind("event");
            redraw.run();
        });
    }

    /** Its picture with the title below it, then the text, which scrolls. */
    private void article(GameBook.Entry entry, int l, int t, int r, int b, int high, String id, int foot) {
        stage.plate(l, t, r, b, false, false);
        Shot shot = Shot.clip(entry);
        stage.picture(small(shot), l, t, r, t + high, .4f);
        stage.shade(l, t + high - 130, r, t + high + 1, 0x000C1D38, Stage.PANEL);
        stage.cut(l, t, r, b, false);
        if (shot != null) stage.tap(id + " picture", l, t, r, t + high - 40, () -> view(List.of(shot), 0));
        stage.write(entry.title(), l + 28, t + high + 16, 42, Shapes.TEXT, true, r - l - 56);
        stage.scroll(id, l + 2, t + high + 38, r - 8, foot, false);
        stage.endScroll(stage.paragraph(join(entry), l + 28, t + high + 72, 28, 41, Shapes.TEXT, r - l - 64, 999) - 28);
    }

    private void world() {
        int count = 0;
        for (int[] part : WORLD_PARTS) for (int category : part) count += book.entries(category).size();
        head("World", count + " unlocked");
        List<GameBook.Entry> entries = new ArrayList<>();
        boolean more = false;
        for (int i = 0; i < WORLDS.length; ++i) {
            int number = i, x = LEFT + i * 297;
            boolean fresh = false;
            for (int category : WORLD_PARTS[i]) {
                for (GameBook.Entry entry : book.entries(category)) fresh |= !seen.contains(entry.id());
                if (i != world) continue;
                entries.addAll(book.entries(category));
                more |= book.more(category);
            }
            stage.button("world" + i, WORLDS[i], x, 148, x + 281, 218, i == world, 26, () -> {
                world = number;
                article = null;
                stage.rewind("articles");
                stage.rewind("article");
                redraw.run();
            });
            if (fresh) stage.diamond(x + 258, 170, 10, Stage.AMBER);
        }
        if (!entries.contains(article)) article = entries.isEmpty() ? null : entries.get(0);
        stage.scroll("articles", LEFT, 236, 400, FOOT, false);
        int y = 236;
        for (int i = 0; i < entries.size(); ++i, y += 180) {
            GameBook.Entry entry = entries.get(i);
            if (stage.visible(LEFT, y, 394, y + 166)) {
                stage.picture(small(Shot.clip(entry)), LEFT, y, 394, y + 166, .4f);
                stage.shade(LEFT, y + 76, 394, y + 166, CLEAR, FADE);
                stage.write(entry.title(), 54, y + 144, 28, Shapes.TEXT, true, 320);
                stage.cut(LEFT, y, 394, y + 166, entry == article || stage.down("article" + i));
                mark(entry.id(), 366, y + 30);
            }
            stage.tap("article" + i, LEFT, y, 394, y + 166, () -> {
                article = entry;
                stage.rewind("article");
                redraw.run();
            });
        }
        if (more) {
            unknown(LEFT, y, 394, y + 166, "Opens as you play");
            y += 180;
        }
        stage.endScroll(y - 14);
        if (article == null) return;
        see(article.id());
        article(article, 412, 236, RIGHT, FOOT, 380, "article", FOOT - 16);
    }

    private void enemies() {
        head("Enemies", book.foes.size() + " known");
        if (book.foes.isEmpty()) {
            stage.write("Enemies appear here once you have fought them.", 60, 210, 28, Shapes.SOFT_TEXT, false, 1100);
            return;
        }
        GameBook.Foe chosen = null;
        for (GameBook.Foe each : book.foes) if (each.number() == foe) chosen = each;
        if (chosen == null) chosen = book.foes.get(0);
        stage.scroll("foes", LEFT, 148, 482, FOOT, false);
        int y = 148;
        for (int i = 0; i < book.foes.size(); ++i, y += 134) {
            GameBook.Foe each = book.foes.get(i);
            boolean lit = each == chosen;
            if (stage.visible(LEFT, y, 474, y + 122)) {
                stage.plate(LEFT, y, 474, y + 122, lit, stage.down("foe" + i));
                stage.whole(small(Shot.foe(each)), 48, y + 9, 168, y + 113);
                stage.write(each.name(), 186, y + 71, 28, lit ? Shapes.INK : Shapes.TEXT, true, 250);
                mark(id(each), 448, y + 26);
            }
            stage.tap("foe" + i, LEFT, y, 474, y + 122, () -> {
                foe = each.number();
                redraw.run();
            });
        }
        stage.endScroll(y - 12);
        see(id(chosen));
        stage.plate(492, 148, RIGHT, FOOT - 2, false, false);
        stage.shade(516, 150, RIGHT - 2, 540, 0xFF24587C, Stage.PANEL);
        Shot shot = Shot.foe(chosen);
        stage.whole(small(shot), 569, 166, 1129, 536);
        stage.tap("foe picture", 492, 148, RIGHT, 536, () -> view(List.of(shot), 0));
        stage.cut(492, 148, RIGHT, FOOT - 2, false);
        stage.write(chosen.name(), 520, 600, 44, Shapes.TEXT, true, 650);
        stage.write("Health", 520, 662, 27, Shapes.SOFT_TEXT, false, 200);
        stage.write(String.valueOf(chosen.health()), 520, 706, 38, Shapes.TEXT, true, 260);
        stage.write("Staggers at", 800, 662, 27, Shapes.SOFT_TEXT, false, 260);
        stage.write(chosen.stagger() > 0 ? chosen.stagger() + "%" : "???", 800, 706, 38, Stage.AMBER, true, 260);
        stage.write("Weak to", 520, 766, 27, Shapes.SOFT_TEXT, false, 300);
        float x = 520;
        for (String element : chosen.weak()) {
            float wide = stage.measure(element, 26, true) + 36;
            stage.rect(x, 784, x + wide, 836, Shapes.LINE);
            stage.write(element, x + 18, 819, 26, Shapes.INK, true, 300);
            x += wide + 12;
        }
        Diary.Memory memory = diary.memory(chosen.number());
        if (memory != null) {
            String fought = "Fought " + (memory.fights() == 1 ? "once" : memory.fights() + " times");
            if (memory.fastest() > 0) fought += "  \u00B7  fastest " + Diary.minutes(memory.fastest());
            if (memory.chapter() >= 0) fought += "  \u00B7  first met in " + chapter(memory.chapter());
            stage.write(fought, 520, 876, 25, Stage.AMBER, false, 660);
        }
        if (chosen.weak().isEmpty()) stage.write(chosen.allElements() ? "Nothing" : "Not found out yet", 520, 818, 28, Shapes.TEXT, false, 600);
        stage.write("Shows only what your party has found out.", 520, 922, 24, Stage.DIM, false, 660);
    }

    private void photos() {
        head("Photos", taking ? "One moment" : "");
        origins("photos", LEFT, 148, 579, 72, mine, gameShots.size(), ownShots.size(), value -> {
            mine = value;
            filter = null;
            stage.rewind("grid");
            stage.rewind("filters");
        });
        List<Shot> all = mine ? ownShots : gameShots;
        // What the app took by itself is apart from the player's own.
        List<Shot> chosen = new ArrayList<>(all);
        chosen.removeIf(Shot::watched);
        Set<String> filters = new LinkedHashSet<>();
        for (GameBook.Person who : book.met) if (!tagged(all, who.key()).isEmpty()) filters.add(who.key());
        for (String other : new String[] {Shot.WATCHED, Shot.PLACES, Shot.STORY, Shot.ENEMIES}) if (!tagged(all, other).isEmpty()) filters.add(other);
        if (filter != null && !filters.contains(filter)) filter = null;
        stage.scroll("filters", LEFT, 236, RIGHT, 304, true);
        int x = LEFT;
        x = filter(x, null, "All");
        for (String each : filters) x = filter(x, each, book.person(each) == null ? each : book.person(each).name());
        stage.endScroll(x - 12);

        List<Shot> shots = filter == null ? chosen : tagged(all, filter);
        stage.scroll("grid", 0, 318, Stage.WIDTH, 876, false);
        int y = 320;
        for (int i = 0; i < shots.size(); ++i) {
            int at = i, left = LEFT + i % 3 * 397, top = y + i / 3 * 220;
            if (stage.visible(left, top, left + 378, top + 208)) shot("shot" + i, shots.get(i), left, top, left + 378, top + 208);
            stage.tap("shot" + i, left, top, left + 378, top + 208, () -> view(shots, at));
        }
        stage.endScroll(y + (shots.size() + 2) / 3 * 220);
        if (shots.isEmpty()) {
            stage.writeMiddle(mine ? "No photos of yours yet. The camera below takes one, during movies too." : "Pictures appear here as you play.",
                Stage.WIDTH / 2, 580, 30, Shapes.SOFT_TEXT, false, 1150);
        }
        stage.button("slides", "Slideshow", LEFT, 888, camera == null ? 612 : 412, 952, false, 26, () -> {
            slides = !(ownShots.isEmpty() && gameShots.isEmpty());
            slide = 0;
            slideSince = now;
            redraw.run();
        });
        if (mine && Shot.WATCHED.equals(filter)) stage.button("own", "Delete bad ones", camera == null ? 628 : 431, 888, camera == null ? RIGHT : 809, 952, false, 26, () -> {
            List<Album.Photo> photos = new ArrayList<>();
            for (Shot each : shots) photos.add(each.photo());
            sorting(photos).run();
        });
        else stage.button("own", "Add my own", camera == null ? 628 : 431, 888, camera == null ? RIGHT : 809, 952, false, 26, this::add);
        if (camera != null) stage.button("scenes", "Movie photos: " + (scenes ? "on" : "off"), 828, 888, RIGHT, 952, scenes, 26, () -> {
            scenes = !scenes;
            store.edit().putBoolean(SCENES, scenes).apply();
            say(scenes ? "Takes photos during movies. You delete the bad ones after." : "No more pictures of movies");
        });
    }

    private int filter(int x, String tag, String name) {
        int wide = Math.max(110, (int) stage.measure(name, 26, true) + 56);
        stage.button("filter" + tag, name, x, 238, x + wide, 300, java.util.Objects.equals(tag, filter), 26, () -> {
            filter = tag;
            stage.rewind("grid");
            redraw.run();
        });
        return x + wide + 12;
    }

    private void viewer() {
        Shot shot = viewed.get(view);
        stage.rect(0, 0, Stage.WIDTH, 1080, Stage.EMPTY);
        Bitmap large = shot.large(pictures);
        stage.whole(large, 4, 124, Stage.WIDTH - 4, 850);
        if (large != null) {
            float scale = Math.min((Stage.WIDTH - 8) / large.getWidth(), 726f / large.getHeight());
            float w = large.getWidth() * scale / 2, h = large.getHeight() * scale / 2, x = Stage.WIDTH / 2;
            stage.frame(x - w, 487 - h, x + w, 487 + h, shot.mine() ? Stage.AMBER : 0xFF3F86B8);
        }
        if (shot.mine()) stage.writeMiddle(shot.caption(), Stage.WIDTH / 2, 890, 27, Stage.AMBER, false, 900);
        stage.origin(shot.mine(), LEFT, 92);
        stage.write(shot.title(), 140, 86, 34, Shapes.TEXT, true, 850);
        back(1056, 38, () -> {
            viewed = null;
            redraw.run();
        });
        if (viewed.size() > 1) {
            int size = viewed.size();
            stage.button("previous", "\u2039", LEFT, NAV - 14, 154, 1046, false, 44, () -> view(viewed, (view + size - 1) % size));
            stage.button("next", "\u203A", 1086, NAV - 14, RIGHT, 1046, false, 44, () -> view(viewed, (view + 1) % size));
            stage.writeMiddle((view + 1) + " of " + size, Stage.WIDTH / 2, 930, 25, Shapes.SOFT_TEXT, false, 300);
        }
        if (!shot.mine()) return;
        stage.button("who", "Who is in it?", 172, NAV - 14, 452, 1046, false, 27, () -> ask(shot.photo()));
        String whose = person != null ? person : whose(shot);
        if (whose != null) {
            stage.button("cover", "Main picture", 466, NAV - 14, 746, 1046, false, 27, () -> {
                Album.Photo now = album.cover(whose);
                boolean same = now != null && now.file().equals(shot.photo().file());
                change(() -> album.setCover(whose, same ? null : shot.photo()), same ? whose + " has the game's picture again" : "Main picture of " + whose);
            });
        }
        stage.button("delete", deleting ? "Tap again to delete" : "Delete", 760, NAV - 14, 1072, 1046, deleting, 27, () -> delete(shot.photo()));
    }

    /** The one person a photo is of, or null. */
    private String whose(Shot shot) {
        String only = null;
        for (String tag : shot.tags()) {
            if (book.person(tag) == null) continue;
            if (only != null) return null;
            only = tag;
        }
        return only;
    }

    private void who() {
        stage.rect(0, 0, Stage.WIDTH, 1080, Stage.EMPTY);
        stage.picture(Shot.of(asked).large(pictures), LEFT, 34, RIGHT, 696, .5f);
        stage.cut(LEFT, 34, RIGHT, 696, false);
        stage.write("Who is in it?", 36, 746, 32, Shapes.TEXT, true, 600);
        stage.writeRight("Pick one or more", RIGHT, 744, 25, Shapes.SOFT_TEXT);
        List<String> choices = new ArrayList<>();
        for (String name : PARTY) if (book.person(name) != null) choices.add(name);
        choices.add(Shot.STORY);
        choices.add(Shot.PLACES);
        stage.scroll("who", LEFT, 764, RIGHT, 942, true);
        int x = LEFT;
        for (String choice : choices) {
            boolean lit = tags.contains(choice);
            stage.plate(x, 764, x + 158, 940, lit, stage.down("who" + choice));
            GameBook.Person who = book.person(choice);
            if (who != null) stage.picture(small(Shot.face(who)), x + 14, 774, x + 144, 892, .1f);
            else stage.diamond(x + 79, 834, 32, lit ? Shapes.INK : Shapes.LINE);
            stage.writeMiddle(choice, x + 79, 925, 25, lit ? Shapes.INK : Shapes.TEXT, lit, 150);
            stage.tap("who" + choice, x, 764, x + 158, 940, () -> {
                if (!tags.remove(choice)) tags.add(choice);
                redraw.run();
            });
            x += 169;
        }
        stage.endScroll(x - 11);
        stage.button("save", "Save", LEFT, 960, 794, 1046, true, 32, this::tag);
        stage.button("delete", deleting ? "Tap again to delete" : "Delete", 812, 960, RIGHT, 1046, false, 28, () -> delete(asked));
    }

    private void slideshow() {
        List<Shot> shots = ownShots.isEmpty() ? gameShots : ownShots;
        stage.rect(0, 0, Stage.WIDTH, 1080, Stage.EMPTY);
        if (shots.isEmpty()) return;
        Shot shot = shots.get(slide % shots.size());
        stage.whole(shot.large(pictures), 0, 0, Stage.WIDTH, 1000);
        stage.write(shot.title(), LEFT, 1050, 26, Shapes.SOFT_TEXT, false, 800);
        stage.writeRight("Tap to end", RIGHT, 1050, 24, Stage.DIM);
        stage.tap("slide", 0, 0, Stage.WIDTH, 1080, () -> {
            slides = false;
            redraw.run();
        });
    }
}
