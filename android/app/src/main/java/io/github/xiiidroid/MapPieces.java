package io.github.xiiidroid;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * The pictures of the game's own maps, read from the player's copy of the game. Plain Java, so
 * that tests/MapPiecesTest.java can run it on a PC. Not for two threads at once.
 *
 * <p>A zone has an archive, white_zNNNu_img, and a list of what is in it, which is a file of the
 * main archive. A list is compressed text: "sector:size:compressed size:path", all in hex.
 */
final class MapPieces {
    /** A piece covers this many steps of the game's world each way. */
    static final int WORLD = 256;
    private static final int LARGEST = 1 << 26;

    /** Colours from the top left, side times side of them. */
    record Picture(int side, int[] argb) {}

    private record Entry(long offset, int size, int packed) {}

    private final File data;
    private Map<String, Entry> main;
    private Map<String, Entry> zoneFiles;
    private int zone = -1;

    /** The game folder, the one with default.xex. */
    MapPieces(File game) {
        data = new File(game, "white_data");
    }

    /** name: "0000012_0000001", the map and the piece as the game writes them. */
    Picture read(int zone, String name) throws IOException {
        if (this.zone != zone) {
            if (main == null) main = list(bytes(new File(data, "sys/filelistu.x360.bin")), "zone/filelist_z");
            Entry entry = main.get(String.format("zone/filelist_z%03du.x360.bin", zone));
            if (entry == null) throw new IOException("no list for zone " + zone);
            zoneFiles = list(read(new File(data, "sys/white_imgu.x360.bin"), entry), "scene/lay/");
            this.zone = zone;
        }
        String path = String.format("scene/lay/scene%05d/bin/scene%05d_%s_split_%s.x360.imgb", zone, zone, name.substring(5, 7), name.substring(13, 15));
        Entry entry = zoneFiles.get(path);
        if (entry == null) throw new IOException("no " + path);
        String archive = String.format("white_z%03du_img.x360.bin", zone);
        File file = new File(data, "zone/" + archive);
        return picture(read(file.isFile() ? file : new File(data, "sys/" + archive), entry));
    }

    private static byte[] bytes(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] all = new byte[Math.toIntExact(Math.min(in.length(), LARGEST))];
            in.readFully(all);
            return all;
        }
    }

    private static byte[] read(File archive, Entry entry) throws IOException {
        byte[] packed = new byte[entry.packed];
        try (RandomAccessFile in = new RandomAccessFile(archive, "r")) {
            in.seek(entry.offset);
            in.readFully(packed);
        }
        return entry.size == entry.packed ? packed : inflate(packed, 0, packed.length, entry.size);
    }

    private static byte[] inflate(byte[] from, int at, int length, int size) throws IOException {
        if (size < 0 || size > LARGEST || at < 0 || length < 0 || at > from.length - length) throw new IOException("bad size");
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(from, at, length);
            byte[] out = new byte[size];
            int done = 0;
            while (done < size) {
                int more = inflater.inflate(out, done, size - done);
                if (more == 0) throw new IOException("short data");
                done += more;
            }
            return out;
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            inflater.end();
        }
    }

    /** Only the paths that start so: the main list has 16,000 others. */
    private static Map<String, Entry> list(byte[] file, String start) throws IOException {
        Map<String, Entry> entries = new HashMap<>();
        try {
            ByteBuffer head = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
            int chunks = head.getInt(0), data = head.getInt(4);
            for (int at = chunks; at + 12 <= data; at += 12) {
                byte[] text = inflate(file, data + head.getInt(at + 8), head.getInt(at + 4), head.getInt(at));
                for (String line : new String(text, StandardCharsets.ISO_8859_1).split("\0")) {
                    String[] part = line.split(":");
                    if (part.length != 4 || !part[3].startsWith(start)) continue;
                    int size = Integer.parseInt(part[1], 16), packed = Integer.parseInt(part[2], 16);
                    if (size > LARGEST || packed > LARGEST || size < 0 || packed < 0) continue;
                    entries.put(part[3], new Entry(Long.parseLong(part[0], 16) * 2048, size, packed));
                }
            }
        } catch (IndexOutOfBoundsException | NumberFormatException e) {
            throw new IOException(e);
        }
        return entries;
    }

    /** DXT1 in the console's tiled order, its 16-bit words big-endian. */
    static Picture picture(byte[] raw) throws IOException {
        int side = raw.length == 0x20000 ? 512 : raw.length == 0x8000 ? 256 : 0;
        if (side == 0) throw new IOException("not a map piece: " + raw.length);
        int[] out = new int[side * side], colors = new int[4];
        int blocks = side / 4;
        for (int by = 0; by < blocks; ++by) {
            for (int bx = 0; bx < blocks; ++bx) {
                int at = tiled(bx, by, blocks);
                int a = word(raw, at), b = word(raw, at + 2), bits = word(raw, at + 4) | word(raw, at + 6) << 16;
                colors[0] = color(a);
                colors[1] = color(b);
                colors[2] = a > b ? mix(colors[0], colors[1], 2, 1) : mix(colors[0], colors[1], 1, 1);
                colors[3] = a > b ? mix(colors[0], colors[1], 1, 2) : 0;
                for (int i = 0; i < 16; ++i) {
                    out[(by * 4 + i / 4) * side + bx * 4 + i % 4] = colors[bits >>> (2 * i) & 3];
                }
            }
        }
        return new Picture(side, out);
    }

    /** Where a block of 8 bytes is; the width is a multiple of 32 blocks. */
    private static int tiled(int x, int y, int width) {
        int macro = ((x >> 5) + (y >> 5) * (width >> 5)) << 10;
        int micro = ((x & 7) + ((y & 14) << 2)) << 3;
        int at = macro + ((micro & ~15) << 1) + (micro & 15) + ((y & 1) << 4);
        return ((at & ~0x1FF) << 3) + ((y & 16) << 7) + ((at & 0x1C0) << 2) + (((((y & 8) >> 2) + (x >> 3)) & 3) << 6) + (at & 0x3F);
    }

    private static int word(byte[] raw, int at) {
        return (raw[at] & 255) << 8 | raw[at + 1] & 255;
    }

    private static int color(int c) {
        return 0xFF000000 | (c >> 11) * 255 / 31 << 16 | (c >> 5 & 63) * 255 / 63 << 8 | (c & 31) * 255 / 31;
    }

    private static int mix(int a, int b, int x, int y) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) {
            out = out << 8 | ((a >> shift & 255) * x + (b >> shift & 255) * y) / (x + y);
        }
        return out;
    }
}
