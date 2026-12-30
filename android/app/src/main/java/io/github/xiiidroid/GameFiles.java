package io.github.xiiidroid;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Texts, tables and pictures out of the player's copy of the game. Plain Java, so that
 * tests/GameBookTest.java can run it on a PC. One thread at a time.
 *
 * <p>An archive has a list of what is in it. The list is compressed text:
 * "sector:size:compressed size:path", all in hex.
 */
final class GameFiles {
    private static final int LARGEST = 1 << 26;
    /** The other 15,000 files of the main archive are not needed here. */
    /** The people of the title screen's art. */
    private static final String TITLE = "event/schedule/ev_comn_100/DataSet/b00";
    private static final String[] NEEDED = {"zone/filelist_z", "db/resident/", "gui/resident/", "txtres/resident/", TITLE};
    private static final int DXT1 = 0x18, DXT3 = 0x19, DXT5 = 0x1A;

    /** Colours from the top left, not multiplied by their opacity. */
    record Picture(int width, int height, int[] argb) {}

    record Entry(long offset, int size, int packed) {}

    /** The rows of a table, each its numbers; the text a number points at is text(number). */
    record Table(Map<String, int[]> rows, byte[] strings) {
        String text(int at) {
            int end = at;
            while (end >= 0 && end < strings.length && strings[end] != 0) ++end;
            return at < 0 || at >= strings.length ? "" : new String(strings, at, end - at, StandardCharsets.ISO_8859_1);
        }
    }

    final File data;
    private Map<String, Entry> main;

    /** The game folder, the one with default.xex. */
    GameFiles(File game) {
        data = new File(game, "white_data");
    }

    /** A file of the main archive. */
    synchronized byte[] read(String path) throws IOException {
        if (main == null) main = list(bytes(new File(data, "sys/filelistu.x360.bin")), NEEDED);
        Entry entry = main.get(path);
        if (entry == null) throw new IOException("no " + path);
        return read(new File(data, "sys/white_imgu.x360.bin"), entry);
    }

    Table table(String name) throws IOException {
        Map<String, int[]> rows = new LinkedHashMap<>();
        byte[] strings = new byte[0];
        for (Map.Entry<String, byte[]> part : parts(read("db/resident/" + name + ".wdb")).entrySet()) {
            if (part.getKey().equals("!!string")) strings = part.getValue();
            if (part.getKey().startsWith("!")) continue;
            ByteBuffer raw = ByteBuffer.wrap(part.getValue());
            int[] row = new int[raw.remaining() / 4];
            for (int i = 0; i < row.length; ++i) row[i] = raw.getInt();
            rows.put(part.getKey(), row);
        }
        return new Table(rows, strings);
    }

    /** One picture of a pair of files, name.x360.xgr and name.x360.imgb. */
    Picture picture(String pair, String name) throws IOException {
        return picture(pair + ".x360.xgr", pair + ".x360.imgb", name);
    }

    /** Lightning, 1280x720; the disc has her in two pieces side by side. */
    Picture lightning() throws IOException {
        String names = TITLE + "_us.white.x360.bin", pixels = TITLE + ".white.x360.imgb";
        Picture left = picture(names, pixels, "vd2b7669422ce97"), right = picture(names, pixels, "v99fbfeff4596c9");
        if (left.width < 1024 || right.width < 560 || left.height < 720 || right.height < 720) throw new IOException("other pieces");
        int[] whole = new int[1280 * 720];
        for (int y = 0; y < 720; ++y) {
            System.arraycopy(left.argb, y * left.width + 304, whole, y * 1280, 720);
            System.arraycopy(right.argb, y * right.width, whole, y * 1280 + 720, 560);
        }
        return new Picture(1280, 720, whole);
    }

    private Picture picture(String names, String pixels, String name) throws IOException {
        byte[] raw = parts(read(names)).get(name);
        int at = raw == null ? -1 : new String(raw, StandardCharsets.ISO_8859_1).indexOf("GTEX");
        if (at < 0) throw new IOException("no " + name + " in " + names);
        try {
            ByteBuffer head = ByteBuffer.wrap(raw);
            return picture(raw[at + 6], head.getShort(at + 10) & 0xFFFF, head.getShort(at + 12) & 0xFFFF,
                (raw[at + 9] & 4) != 0, read(pixels), head.getInt(at + 24));
        } catch (IndexOutOfBoundsException e) {
            throw new IOException(e);
        }
    }

    /** The parts of a "WPD" file by their names. */
    static Map<String, byte[]> parts(byte[] file) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try {
            ByteBuffer raw = ByteBuffer.wrap(file);
            if (raw.getInt(0) != 0x57504400) throw new IOException("not a WPD file");
            int count = raw.getInt(4);
            for (int i = 0, at = 16; i < count; ++i, at += 32) {
                int length = 0;
                while (length < 16 && file[at + length] != 0) ++length;
                int start = raw.getInt(at + 16), size = raw.getInt(at + 20);
                if (start < 0 || size < 0 || start > file.length - size) throw new IOException("bad part");
                byte[] part = new byte[size];
                System.arraycopy(file, start, part, 0, size);
                parts.put(new String(file, at, length, StandardCharsets.ISO_8859_1), part);
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException(e);
        }
        return parts;
    }

    /**
     * A text file (.ztr) of the game: its keys and what they stand for. After fnxf_xiii's
     * tools/ztr_to_texts.py (GPL-3.0). Both halves are compressed with pairs: a byte stands for
     * two others, which can be pairs themselves.
     */
    Map<String, String> texts(String path) throws IOException {
        byte[] file = read(path);
        Map<String, String> texts = new HashMap<>();
        try {
            ByteBuffer raw = ByteBuffer.wrap(file);
            if (raw.getLong(0) != 1) throw new IOException("not a text file");
            int lines = raw.getInt(8), keyBytes = raw.getInt(12), chunks = raw.getInt(16);
            int at = 20 + 4 * chunks + 4 * lines;
            ByteArrayOutputStream keys = new ByteArrayOutputStream(), all = new ByteArrayOutputStream();
            int[] pairs = new int[256];
            while (keys.size() < keyBytes) {
                at = pairs(raw, at, pairs);
                int end = Math.min(keys.size() + 4096, keyBytes);
                while (keys.size() < end) expand(keys, pairs, file[at++] & 255, 0);
            }
            for (int i = 0; i < chunks; ++i) {
                int from = at + raw.getInt(20 + 4 * i);
                int to = i + 1 < chunks ? at + raw.getInt(24 + 4 * i) : file.length;
                if (from >= to) continue;
                for (int k = pairs(raw, from, pairs); k < to; ++k) expand(all, pairs, file[k] & 255, 0);
            }
            String[] names = keys.toString("ISO-8859-1").split("\0", -1);
            byte[] text = all.toByteArray();
            for (int i = 0, start = 0; i < lines && i < names.length && start < text.length; ++i) {
                int end = start;
                while (end + 1 < text.length && (text[end] != 0 || text[end + 1] != 0)) ++end;
                texts.put(names[i], readable(text, start, end));
                start = end + 2;
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException(e);
        }
        return texts;
    }

    private static int pairs(ByteBuffer raw, int at, int[] pairs) {
        java.util.Arrays.fill(pairs, -1);
        int size = raw.getInt(at);
        at += 4;
        for (int i = 0; i + 3 <= size; i += 3) {
            pairs[raw.get(at + i) & 255] = (raw.get(at + i + 1) & 255) << 8 | raw.get(at + i + 2) & 255;
        }
        return at + size;
    }

    private static void expand(ByteArrayOutputStream out, int[] pairs, int code, int depth) {
        if (pairs[code] < 0 || depth > 63) {
            out.write(code);
            return;
        }
        expand(out, pairs, pairs[code] >> 8, depth + 1);
        expand(out, pairs, pairs[code] & 255, depth + 1);
    }

    private static final Charset WINDOWS = Charset.forName("windows-1252");

    /** The game's icons and colours are left out, and so are a name's other forms, after a zero. */
    private static String readable(byte[] text, int start, int end) {
        StringBuilder out = new StringBuilder();
        for (int i = start; i < end && text[i] != 0; ++i) {
            int c = text[i] & 255;
            if (c >= 0x80) {
                if (++i >= end) break;
                int x = text[i] & 255;
                if (c != 0x85) continue;
                int code = x >= 0x9F ? x + 0x21 : x == 0x80 ? 0xBF : x + 0x40;
                out.append(new String(new byte[] {(byte) code}, WINDOWS));
            } else if (c == '@' && i + 1 < end && (text[i + 1] == 'r' || text[i + 1] == 'p')) {
                out.append(text[++i] == 'r' ? "\n" : "\n\n");
            } else if (c >= ' ') {
                out.append((char) c);
            }
        }
        return out.toString().trim();
    }

    static byte[] bytes(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] all = new byte[Math.toIntExact(Math.min(in.length(), LARGEST))];
            in.readFully(all);
            return all;
        }
    }

    static byte[] read(File archive, Entry entry) throws IOException {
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

    /** Only the paths that start so. */
    static Map<String, Entry> list(byte[] file, String... starts) throws IOException {
        Map<String, Entry> entries = new HashMap<>();
        try {
            ByteBuffer head = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
            int chunks = head.getInt(0), data = head.getInt(4);
            for (int at = chunks; at + 12 <= data; at += 12) {
                byte[] text = inflate(file, data + head.getInt(at + 8), head.getInt(at + 4), head.getInt(at));
                for (String line : new String(text, StandardCharsets.ISO_8859_1).split("\0")) {
                    String[] part = line.split(":");
                    if (part.length != 4 || !starts(part[3], starts)) continue;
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

    private static boolean starts(String path, String[] starts) {
        for (String start : starts) if (path.startsWith(start)) return true;
        return false;
    }

    /** DXT1, DXT3 or DXT5, its 16-bit words big-endian, in rows or in the console's tiled order. */
    static Picture picture(int format, int width, int height, boolean tiled, byte[] raw, int start) throws IOException {
        if (format < DXT1 || format > DXT5 || width < 1 || height < 1 || width > 4096 || height > 4096) throw new IOException("picture " + format);
        int[] out = new int[width * height], colors = new int[4], alpha = new int[8];
        int size = format == DXT1 ? 8 : 16, pitch = (width + 3) / 4 + 31 & ~31;
        for (int by = 0; by * 4 < height; ++by) {
            for (int bx = 0; bx * 4 < width; ++bx) {
                int at = start + (tiled ? tiled(bx, by, pitch, format == DXT1 ? 3 : 4) : (by * pitch + bx) * size);
                int c = at + size - 8;
                if (at < 0 || at > raw.length - size) throw new IOException("short picture");
                int a = word(raw, c), b = word(raw, c + 2), bits = word(raw, c + 4) | word(raw, c + 6) << 16;
                boolean four = a > b || format != DXT1;
                colors[0] = color(a);
                colors[1] = color(b);
                colors[2] = four ? mix(colors[0], colors[1], 2, 1) : mix(colors[0], colors[1], 1, 1);
                colors[3] = four ? mix(colors[0], colors[1], 1, 2) : 0;
                long clear = 0;
                if (format != DXT1) {
                    for (int i = 3; i >= 0; --i) clear = clear << 16 | word(raw, at + 2 * i);
                }
                if (format == DXT5) {
                    int from = alpha[0] = (int) clear & 255, to = alpha[1] = (int) (clear >> 8) & 255, steps = from > to ? 7 : 5;
                    for (int i = 1; i < steps; ++i) alpha[i + 1] = ((steps - i) * from + i * to) / steps;
                    if (steps == 5) {
                        alpha[6] = 0;
                        alpha[7] = 255;
                    }
                }
                for (int i = 0; i < 16; ++i) {
                    int x = bx * 4 + i % 4, y = by * 4 + i / 4;
                    if (x >= width || y >= height) continue;
                    int color = colors[bits >>> (2 * i) & 3];
                    if (format == DXT3) color = color & 0xFFFFFF | (int) (clear >>> (4 * i) & 15) * 17 << 24;
                    if (format == DXT5) color = color & 0xFFFFFF | alpha[(int) (clear >>> (16 + 3 * i) & 7)] << 24;
                    out[y * width + x] = color;
                }
            }
        }
        return new Picture(width, height, out);
    }

    /** Where a block of 1 << log bytes is; the width is a multiple of 32 blocks. */
    private static int tiled(int x, int y, int width, int log) {
        int macro = ((x >> 5) + (y >> 5) * (width >> 5)) << (log + 7);
        int micro = ((x & 7) + ((y & 14) << 2)) << log;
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
