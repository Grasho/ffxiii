// tools/discs.py in Java. Plain Java, so it is tested on the PC (tests/test_disc_setup.py).
package io.github.xiiidroid;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Merges the three discs into one game folder. A file on several discs is written once, except
 * those that differ between discs: they are also saved as _discs/(disc)/(path), for disc swapping.
 */
final class DiscCopy {
    interface Progress {
        /** Throws to stop. */
        void copied(long done, long total) throws IOException;
    }

    /** The one file of the supported release that differs between discs (compared by tools/discs.py). */
    private static final String DIFFERS = "white_data/img.key";

    private static final class Item {
        final String path;
        final DiscImage disc;
        final DiscImage.Entry source;

        Item(String path, DiscImage disc, DiscImage.Entry source) {
            this.path = path;
            this.disc = disc;
            this.source = source;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final File game;
    private long total;

    /** discs: disc 1 first. */
    DiscCopy(DiscImage[] discs, File game) {
        this.game = game;
        Map<String, List<Item>> merged = new TreeMap<>();
        for (DiscImage disc : discs) {
            for (Map.Entry<String, DiscImage.Entry> file : disc.files.entrySet()) {
                if (file.getKey().startsWith("$systemupdate/")) continue;
                merged.computeIfAbsent(file.getKey(), key -> new ArrayList<>())
                    .add(new Item(file.getValue().path, disc, file.getValue()));
            }
        }
        // default.xex goes last: a folder that has it is a finished copy.
        List<Item> executable = merged.remove("default.xex");
        for (Map.Entry<String, List<Item>> file : merged.entrySet()) {
            List<Item> sources = file.getValue();
            Item first = sources.get(0);
            items.add(first);
            boolean differs = file.getKey().equals(DIFFERS);
            for (Item other : sources) differs |= other.source.size != first.source.size;
            if (!differs) continue;
            for (Item each : sources) {
                items.add(new Item(DiscImage.VARIANTS + "/" + each.disc.number + "/" + first.path, each.disc, each.source));
            }
        }
        items.add(executable.get(0));
        for (Item item : items) total += item.source.size;
    }

    /** Bytes that still have to be written. */
    long missing() {
        long bytes = 0;
        for (Item item : items) if (!complete(item)) bytes += item.source.size;
        return bytes;
    }

    private boolean complete(Item item) {
        File target = new File(game, item.path);
        return target.isFile() && target.length() == item.source.size;
    }

    void run(Progress progress) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocateDirect(4 << 20);
        long done = 0;
        for (Item item : items) {
            if (complete(item)) {
                done += item.source.size;
                progress.copied(done, total);
                continue;
            }
            File target = new File(game, item.path);
            File folder = target.getParentFile();
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot make the folder " + folder);
            // Under its real name a file is always complete.
            File part = new File(folder, target.getName() + ".part");
            try (FileOutputStream stream = new FileOutputStream(part)) {
                FileChannel out = stream.getChannel();
                for (long at = 0; at < item.source.size; ) {
                    buffer.clear();
                    buffer.limit((int) Math.min(buffer.capacity(), item.source.size - at));
                    int count = item.disc.channel.read(buffer, item.source.offset + at);
                    if (count <= 0) throw new DiscImage.BadDisc("disc " + item.disc.number + " cannot be read to the end");
                    buffer.flip();
                    while (buffer.hasRemaining()) out.write(buffer);
                    at += count;
                    done += count;
                    progress.copied(done, total);
                }
                out.force(true);
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
