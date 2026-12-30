package io.github.xiiidroid;

import java.io.File;
import java.io.IOException;
import java.util.Map;

/**
 * The pictures of the game's own maps, read from the player's copy of the game. Plain Java, so
 * that tests/MapPiecesTest.java can run it on a PC. Not for two threads at once.
 *
 * <p>A zone has an archive, white_zNNNu_img, and a list of what is in it, which is a file of the
 * main archive.
 */
final class MapPieces {
    /** A piece covers this many steps of the game's world each way. */
    static final int WORLD = 256;

    private final GameFiles files;
    private Map<String, GameFiles.Entry> zoneFiles;
    private int zone = -1;

    MapPieces(GameFiles files) {
        this.files = files;
    }

    /** name: "0000012_0000001", the map and the piece as the game writes them. */
    GameFiles.Picture read(int zone, String name) throws IOException {
        if (this.zone != zone) {
            zoneFiles = GameFiles.list(files.read(String.format("zone/filelist_z%03du.x360.bin", zone)), "scene/lay/");
            this.zone = zone;
        }
        String path = String.format("scene/lay/scene%05d/bin/scene%05d_%s_split_%s.x360.imgb", zone, zone, name.substring(5, 7), name.substring(13, 15));
        GameFiles.Entry entry = zoneFiles.get(path);
        if (entry == null) throw new IOException("no " + path);
        String archive = String.format("white_z%03du_img.x360.bin", zone);
        File file = new File(files.data, "zone/" + archive);
        byte[] raw = GameFiles.read(file.isFile() ? file : new File(files.data, "sys/" + archive), entry);
        int side = raw.length == 0x20000 ? 512 : raw.length == 0x8000 ? 256 : 0;
        if (side == 0) throw new IOException("not a map piece: " + raw.length);
        return GameFiles.picture(0x18, side, side, true, raw, 0);
    }
}
