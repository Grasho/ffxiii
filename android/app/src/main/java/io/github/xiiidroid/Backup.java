package io.github.xiiidroid;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Saves, with the player's pictures, and logs as one .zip file. Plain Java, so it is tested on the PC (tests/test_backup.py). */
final class Backup {
    private static final String SAVES = "saves/";
    private static final String ALBUM = "album/";
    /** The album's list of tags and covers (Album.java). */
    private static final String INDEX = "index.txt";
    /** A picture of the album; its thumbnail is not kept, it is made again. */
    private static final String PICTURE = "[A-Za-z0-9_-]+\\.(jpg|png|webp)";
    /** The last entry, with the number of files: a file that was cut short does not have it. */
    private static final String END = "xiii-droid-saves.txt";
    /** The folder of the game's own saves, under the profile's. */
    private static final String GAME_SAVES = "/535107E4/00000001/";
    private static final long MAX_BYTES = 2L << 30;
    private static final long MAX_ALBUM_BYTES = 8L << 30;
    private static final int MAX_FILES = 20000;

    private Backup() {}

    /** The file is not a complete backup made by this app. */
    static final class BadBackup extends IOException {
        BadBackup(String message) { super(message); }
    }

    /** True when the game has saved something. */
    static boolean hasSaves(File user) {
        File[] profiles = user.listFiles();
        if (profiles == null) return false;
        for (File profile : profiles) if (hasFile(new File(profile, GAME_SAVES))) return true;
        return false;
    }

    static boolean hasPictures(File album) {
        String[] names = album.list();
        if (names != null) for (String name : names) if (name.matches(PICTURE)) return true;
        return false;
    }

    private static boolean hasFile(File file) {
        if (file.isFile()) return true;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (hasFile(child)) return true;
        return false;
    }

    static void saves(File user, File album, OutputStream output) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(output))) {
            // Without saves there may still be pictures; with neither, the failure is reported.
            int count = user.exists() || !hasPictures(album) ? add(zip, user, SAVES) : 0;
            File[] files = album.listFiles();
            if (files != null) for (File file : files) {
                if (!file.getName().equals(INDEX) && !file.getName().matches(PICTURE)) continue;
                entry(zip, file, ALBUM + file.getName());
                ++count;
            }
            text(zip, END, String.valueOf(count));
        }
    }

    /** The log folder, and a line about the device. */
    static void logs(File logs, String about, OutputStream output) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(output))) {
            text(zip, "device.txt", about);
            add(zip, logs, "logs/");
        }
    }

    private static void text(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(value.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static int add(ZipOutputStream zip, File folder, String path) throws IOException {
        File[] files = folder.listFiles();
        if (files == null) throw new IOException("cannot read " + folder.getName());
        int count = 0;
        for (File file : files) {
            if (file.isDirectory()) {
                count += add(zip, file, path + file.getName() + "/");
                continue;
            }
            entry(zip, file, path + file.getName());
            ++count;
        }
        return count;
    }

    private static void entry(ZipOutputStream zip, File file, String name) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(file.lastModified());
        try (InputStream input = new FileInputStream(file)) {
            zip.putNextEntry(entry);
            copy(input, zip, Long.MAX_VALUE);
            zip.closeEntry();
        }
    }

    private static long copy(InputStream input, OutputStream output, long most) throws IOException {
        byte[] buffer = new byte[64 << 10];
        long total = 0;
        for (int read; (read = input.read(buffer)) >= 0; total += read) {
            if (total + read > most) throw new BadBackup("too large");
            output.write(buffer, 0, read);
        }
        return total;
    }

    /**
     * Puts the saves of a backup in place of those in {@code user}. The present ones stay as they are until
     * the whole backup has been read and checked; after that they are kept beside it in {@code before}.
     * Pictures of the backup are added to those in {@code album}; none there is removed or replaced.
     */
    static void restore(InputStream input, File user, File before, File album) throws IOException {
        File fresh = new File(user.getParentFile(), user.getName() + ".new");
        File pictures = new File(album.getParentFile(), album.getName() + ".new");
        delete(fresh);
        delete(pictures);
        try {
            unpack(input, fresh, pictures);
            // A backup of pictures alone leaves the saves as they are.
            boolean saves = fresh.exists() || !hasPictures(pictures);
            if (saves && !hasSaves(fresh)) throw new BadBackup("no saves");
            if (saves && before.exists()) throw new IOException(before.getName() + " exists");
            // Before the saves: if this fails, they have not been touched.
            merge(pictures, album);
            if (!saves) return;
            boolean moved = user.exists();
            if (moved && !user.renameTo(before)) throw new IOException("cannot move the present saves");
            if (!fresh.renameTo(user)) {
                if (moved) before.renameTo(user);
                throw new IOException("cannot put the saves in place");
            }
        } finally {
            delete(fresh);
            delete(pictures);
        }
    }

    private static void unpack(InputStream input, File fresh, File pictures) throws IOException {
        String root = fresh.getCanonicalPath() + File.separator;
        int count = 0;
        long left = MAX_BYTES, leftPictures = MAX_ALBUM_BYTES;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (name.equals(END)) {
                    java.io.ByteArrayOutputStream value = new java.io.ByteArrayOutputStream();
                    copy(zip, value, 16);
                    if (!value.toString("UTF-8").equals(String.valueOf(count))) throw new BadBackup("files are missing");
                    return;
                }
                if (entry.isDirectory()) continue;
                boolean picture = name.startsWith(ALBUM);
                File file;
                if (picture) {
                    // Only plain names, so never outside the folder.
                    String plain = name.substring(ALBUM.length());
                    if (!plain.equals(INDEX) && !plain.matches(PICTURE)) throw new BadBackup("not a backup of saves");
                    file = new File(pictures, plain);
                } else {
                    file = new File(fresh, name.startsWith(SAVES) ? name.substring(SAVES.length()) : "");
                    // Never outside the folder, whatever the file says.
                    if (!name.startsWith(SAVES) || !file.getCanonicalPath().startsWith(root)) throw new BadBackup("not a backup of saves");
                }
                if (++count > MAX_FILES) throw new BadBackup("too many files");
                File folder = file.getParentFile();
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot make " + folder.getName());
                try (FileOutputStream output = new FileOutputStream(file)) {
                    if (picture) leftPictures -= copy(zip, output, leftPictures);
                    else left -= copy(zip, output, left);
                    output.getFD().sync();
                }
                if (entry.getTime() > 0) file.setLastModified(entry.getTime());
            }
        } catch (java.util.zip.ZipException | java.io.EOFException | IllegalArgumentException e) {
            throw new BadBackup("damaged");
        }
        throw new BadBackup("not complete");
    }

    /** Moves the restored pictures into the album, then adds what the index says about them. */
    private static void merge(File pictures, File album) throws IOException {
        File[] files = pictures.listFiles();
        if (files == null) return;
        if (!album.isDirectory() && !album.mkdirs()) throw new IOException("cannot make " + album.getName());
        Map<String, String> names = new HashMap<>();
        for (File file : files) {
            String name = file.getName();
            if (!name.matches(PICTURE)) continue;
            int dot = name.lastIndexOf('.');
            String stem = name.substring(0, dot), end = name.substring(dot), free = stem;
            // The same picture is not added twice; another of the same name gets a new one.
            for (int i = 2; ; ++i) {
                File there = new File(album, free + end);
                if (there.isFile() && same(there, file)) break;
                if (!new File(album, free + ".jpg").exists() && !new File(album, free + ".png").exists()
                        && !new File(album, free + ".webp").exists()) {
                    if (!file.renameTo(there)) throw new IOException("cannot add " + name);
                    new File(album, "thumbs/" + free + ".jpg").delete();
                    break;
                }
                free = stem + "-" + i;
            }
            names.put(name, free + end);
        }
        File index = new File(album, INDEX);
        List<String> lines = lines(index);
        // What is known here already wins over the backup.
        Set<String> known = new HashSet<>();
        for (String line : lines) known.add(key(line));
        for (String line : lines(new File(pictures, INDEX))) {
            String[] part = line.split("\t", -1);
            int at = part.length == 5 && part[0].equals("p") ? 1 : part.length == 3 && part[0].equals("c") ? 2 : 0;
            if (at == 0 || !names.containsKey(part[at])) continue;
            part[at] = names.get(part[at]);
            String renamed = String.join("\t", part);
            if (known.add(key(renamed))) lines.add(renamed);
        }
        File next = new File(album, "index.tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(next)) {
                for (String line : lines) output.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            Files.move(next.toPath(), index.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            next.delete();
        }
    }

    /** What a line of the index is about: a picture, or a person's cover. */
    private static String key(String line) {
        String[] part = line.split("\t", 3);
        return part.length < 2 ? line : part[0] + "\t" + part[1];
    }

    private static List<String> lines(File file) throws IOException {
        List<String> lines = new ArrayList<>();
        if (!file.isFile()) return lines;
        for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n")) {
            if (!line.isEmpty()) lines.add(line);
        }
        return lines;
    }

    private static boolean same(File a, File b) throws IOException {
        return a.length() == b.length() && Arrays.equals(Files.readAllBytes(a.toPath()), Files.readAllBytes(b.toPath()));
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
