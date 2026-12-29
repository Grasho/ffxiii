// tools/discs.py in Java. Plain Java, so it is tested on the PC (tests/test_disc_setup.py).
package io.github.xiiidroid;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** An Xbox 360 disc image. Its content is untrusted: names are checked, nothing in it is run. */
final class DiscImage {
    static final int TITLE_ID = 0x535107E4;
    /** Disc 1 to 3 of the one supported release. */
    private static final int[] MEDIA_IDS = { 0x602A3E5A, 0x40E764B6, 0x0FE8E2F9 };
    static final int DISCS = MEDIA_IDS.length;
    static final String VARIANTS = "_discs";
    private static final int SECTOR = 2048;
    private static final long[] PARTITIONS = { 0, 0xFD90000, 0x2080000, 0x18300000 };
    private static final byte[] MAGIC = "MICROSOFT*XBOX*MEDIA".getBytes(StandardCharsets.US_ASCII);
    private static final int EXECUTION_INFO = 0x40006;
    private static final Pattern RESERVED =
        Pattern.compile("(?i)(con|prn|aux|nul|conin\\$|conout\\$|(com|lpt)[0-9])\\s*(\\..*)?");

    /** The file is not what the player should have picked, or it is damaged. */
    static final class BadDisc extends IOException {
        BadDisc(String message) { super(message); }
    }

    static final class Entry {
        final String path;
        final long offset;
        final long size;

        Entry(String path, long offset, long size) {
            this.path = path;
            this.offset = offset;
            this.size = size;
        }
    }

    final FileChannel channel;
    /** By lower-case path. */
    final Map<String, Entry> files = new TreeMap<>();
    final int title;
    final int media;
    final int number;
    private final long end;
    private long partition = -1;

    DiscImage(FileChannel channel) throws IOException {
        this.channel = channel;
        end = channel.size();
        ByteBuffer head = null;
        for (long start : PARTITIONS) {
            if (start + 33 * SECTOR > end) continue;
            head = read(start + 32 * SECTOR, 28);
            byte[] magic = new byte[MAGIC.length];
            head.get(magic);
            if (java.util.Arrays.equals(magic, MAGIC)) {
                partition = start;
                break;
            }
        }
        if (partition < 0) throw new BadDisc("not an Xbox 360 disc image");
        head.order(ByteOrder.LITTLE_ENDIAN);
        list(head.getInt(20) & 0xFFFFFFFFL, head.getInt(24) & 0xFFFFFFFFL);

        Entry xex = files.get("default.xex");
        if (xex == null) throw new BadDisc("no default.xex on this disc");
        int[] info = executionInfo(xex);
        title = info[0];
        media = info[1];
        number = info[2];
    }

    boolean isTheGame() {
        return title == TITLE_ID && number >= 1 && number <= DISCS;
    }

    boolean isSupported() {
        return isTheGame() && media == MEDIA_IDS[number - 1];
    }

    ByteBuffer read(long offset, int size) throws IOException {
        ByteBuffer data = ByteBuffer.allocate(size);
        while (data.hasRemaining()) {
            if (channel.read(data, offset + data.position()) <= 0) throw new BadDisc("the disc image is cut short");
        }
        data.flip();
        return data;
    }

    private long extent(long sector, long size) throws BadDisc {
        long offset = partition + sector * SECTOR;
        if (offset + size > end) throw new BadDisc("the disc image is cut short");
        return offset;
    }

    private void list(long rootSector, long rootSize) throws IOException {
        ArrayDeque<Entry> pending = new ArrayDeque<>();  // offset is a sector here
        pending.add(new Entry("", rootSector, rootSize));
        Set<Long> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            Entry directory = pending.remove();
            if (directory.size == 0) continue;
            if (directory.size > 16 << 20 || !seen.add(directory.offset)) throw new BadDisc("damaged directory");
            ByteBuffer table = read(extent(directory.offset, directory.size), (int) directory.size);
            table.order(ByteOrder.LITTLE_ENDIAN);
            ArrayDeque<Integer> nodes = new ArrayDeque<>();
            Set<Integer> visited = new HashSet<>();
            nodes.add(0);
            while (!nodes.isEmpty()) {
                int at = nodes.remove();
                if (at + 14 > table.limit() || !visited.add(at)) continue;
                int left = table.getShort(at) & 0xFFFF;
                int right = table.getShort(at + 2) & 0xFFFF;
                if (left == 0xFFFF) continue;
                if (left != 0) nodes.add(left * 4);
                if (right != 0 && right != 0xFFFF) nodes.add(right * 4);
                long start = table.getInt(at + 4) & 0xFFFFFFFFL;
                long size = table.getInt(at + 8) & 0xFFFFFFFFL;
                int length = table.get(at + 13) & 0xFF;
                if (at + 14 + length > table.limit()) throw new BadDisc("damaged directory");
                String name = new String(table.array(), at + 14, length, StandardCharsets.ISO_8859_1);
                checkName(name);
                String path = directory.path + name;
                if ((table.get(at + 12) & 0x10) != 0) {
                    pending.add(new Entry(path + "/", start, size));
                } else if (files.put(path.toLowerCase(Locale.ROOT), new Entry(path, extent(start, size), size)) != null) {
                    throw new BadDisc("two files with one name: " + path);
                }
            }
        }
    }

    private static void checkName(String name) throws BadDisc {
        boolean safe = !name.isEmpty() && !name.endsWith(".") && !name.endsWith(" ")
            && !RESERVED.matcher(name).matches() && !name.equalsIgnoreCase(VARIANTS);
        for (int i = 0; safe && i < name.length(); ++i) {
            safe = name.charAt(i) >= ' ' && "<>:\"/\\|?*".indexOf(name.charAt(i)) < 0;
        }
        if (!safe) throw new BadDisc("unsafe file name on the disc");
    }

    /** {title ID, media ID, disc number} from the XEX2 execution info header. */
    private int[] executionInfo(Entry xex) throws IOException {
        BadDisc bad = new BadDisc("default.xex cannot be read");
        if (xex.size < 24) throw bad;
        ByteBuffer head = read(xex.offset, 24);
        int size = head.getInt(8);
        if (head.getInt(0) != 0x58455832 || size < 24 || size > Math.min(xex.size, 1 << 20)) throw bad;
        head = read(xex.offset, size);
        int count = head.getInt(20);
        if (count < 0 || 24 + 8L * count > size) throw bad;
        for (int i = 0; i < count; ++i) {
            int at = head.getInt(28 + 8 * i);
            if (head.getInt(24 + 8 * i) == EXECUTION_INFO && at >= 0 && at <= size - 20) {
                return new int[] { head.getInt(at + 12), head.getInt(at), head.get(at + 18) & 0xFF };
            }
        }
        throw bad;
    }
}
