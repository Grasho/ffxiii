package io.github.xiiidroid;

import java.util.ArrayList;
import java.util.List;

/**
 * What the second screen shows, read from the text that src/companion.cpp writes: one thing per
 * line, its parts separated by tabs. What the game does not tell is missing and is not drawn.
 * <pre>
 * mode      battle | field | scene (neither, such as a movie)
 * enemy     name, health, full health, chain (percent), stagger point (percent, empty
 *           while the player does not know it), 1 while staggered
 * element   name, weak | normal | halves | resists | immune | absorbs | unknown
 * paradigm  number, name, roles separated by commas, 1 for the one in use
 * member    name, health, full health
 * shift     1 when a tap can change the paradigm
 * area      name, name of the part of it
 * map       zone, x, z of the player, the way they face in degrees (0 to the right, 90 down)
 * piece     name of its picture, x, z of its corner (MapPieces)
 * mark      goal | foe | party | save, x, z
 * book      the bits of the unlocked articles (GameBook.Unlocked)
 * known     what the player knows of the enemies, number:bits for each
 * </pre>
 */
final class CompanionState {
    enum Mode { NONE, BATTLE, FIELD, SCENE }

    record Bar(String name, long now, long full) {
        float part() {
            return full <= 0 ? 0 : Math.max(0f, Math.min(1f, (float) now / full));
        }
    }

    record Enemy(Bar health, float chain, float stagger, boolean staggered) {}

    record Element(String name, String effect) {}

    record Place(int zone, float x, float z, Float facing) {}

    record Piece(String name, int x, int z) {}

    record Mark(String what, int x, int z) {}

    record Paradigm(int number, String name, List<String> roles, boolean active) {}

    final Mode mode;
    final Enemy enemy;
    final List<Element> elements = new ArrayList<>();
    final List<Paradigm> paradigms = new ArrayList<>();
    /** Who plays the roles of the paradigms, in their order; empty when not known. */
    private List<String> team = List.of();
    /** Whom the party fights, by the ids of the game's enemy book. */
    private List<String> foes = List.of();
    final List<Bar> party = new ArrayList<>();
    final boolean canShift;
    final String area;
    final String part;
    final Place place;
    final List<Piece> pieces = new ArrayList<>();
    final List<Mark> marks = new ArrayList<>();
    /** Null while no game is loaded. */
    final GameBook.Unlocked book;
    private final String source;

    static CompanionState parse(String text) {
        return new CompanionState(text == null ? "" : text);
    }

    private CompanionState(String text) {
        source = text;
        Mode mode = Mode.NONE;
        Enemy enemy = null;
        boolean canShift = false;
        String area = null, areaPart = null, book = null, known = null;
        Place place = null;
        for (String line : text.split("\n")) {
            String[] part = line.split("\t", -1);
            // A line that does not make sense is left out, not shown wrong.
            try {
                switch (part[0]) {
                    case "mode" -> mode = switch (part[1]) {
                        case "battle" -> Mode.BATTLE;
                        case "field" -> Mode.FIELD;
                        case "scene" -> Mode.SCENE;
                        default -> Mode.NONE;
                    };
                    case "enemy" -> enemy = new Enemy(new Bar(part[1], Long.parseLong(part[2]), Long.parseLong(part[3])),
                        Float.parseFloat(part[4]), part[5].isEmpty() ? Float.NaN : Float.parseFloat(part[5]), part[6].equals("1"));
                    case "element" -> elements.add(new Element(part[1], part[2]));
                    case "paradigm" -> paradigms.add(new Paradigm(Integer.parseInt(part[1]), part[2],
                        List.of(part[3].split(",")), part[4].equals("1")));
                    case "member" -> party.add(new Bar(part[1], Long.parseLong(part[2]), Long.parseLong(part[3])));
                    case "team" -> team = List.of(part).subList(1, part.length);
                    case "foes" -> foes = List.of(part).subList(1, part.length);
                    case "shift" -> canShift = part[1].equals("1");
                    case "area" -> {
                        area = part[1];
                        areaPart = part[2];
                    }
                    case "map" -> place = new Place(Integer.parseInt(part[1]), Float.parseFloat(part[2]),
                        Float.parseFloat(part[3]), part[4].isEmpty() ? null : Float.valueOf(part[4]));
                    case "piece" -> pieces.add(new Piece(part[1], Integer.parseInt(part[2]), Integer.parseInt(part[3])));
                    case "mark" -> marks.add(new Mark(part[1], Integer.parseInt(part[2]), Integer.parseInt(part[3])));
                    case "book" -> book = part[1];
                    case "known" -> known = line.substring(6);
                    default -> { }
                }
            } catch (ArrayIndexOutOfBoundsException | NumberFormatException ignored) {
                // Next line.
            }
        }
        this.mode = mode;
        this.enemy = enemy;
        this.canShift = canShift;
        this.area = area;
        this.part = areaPart == null || areaPart.isEmpty() ? null : areaPart;
        // While a save loads, the map is there before the leader and the name of the place are.
        this.place = place != null && place.facing() == null && area == null ? null : place;
        this.book = book == null ? null : new GameBook.Unlocked(book, known);
    }

    List<String> team() {
        return team;
    }

    List<String> foes() {
        return foes;
    }

    boolean same(CompanionState other) {
        return other != null && source.equals(other.source);
    }
}
