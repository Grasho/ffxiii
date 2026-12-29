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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Saves and logs as one .zip file. Plain Java, so it is tested on the PC (tests/test_backup.py). */
final class Backup {
    private static final String SAVES = "saves/";
    /** The last entry, with the number of files: a file that was cut short does not have it. */
    private static final String END = "xiii-droid-saves.txt";
    /** The folder of the game's own saves, under the profile's. */
    private static final String GAME_SAVES = "/535107E4/00000001/";
    private static final long MAX_BYTES = 2L << 30;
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

    private static boolean hasFile(File file) {
        if (file.isFile()) return true;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (hasFile(child)) return true;
        return false;
    }

    static void saves(File user, OutputStream output) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(output))) {
            int count = add(zip, user, SAVES);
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
            ZipEntry entry = new ZipEntry(path + file.getName());
            entry.setTime(file.lastModified());
            try (InputStream input = new FileInputStream(file)) {
                zip.putNextEntry(entry);
                copy(input, zip, Long.MAX_VALUE);
                zip.closeEntry();
            }
            ++count;
        }
        return count;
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
     */
    static void restore(InputStream input, File user, File before) throws IOException {
        File fresh = new File(user.getParentFile(), user.getName() + ".new");
        delete(fresh);
        try {
            unpack(input, fresh);
            if (!hasSaves(fresh)) throw new BadBackup("no saves");
            if (before.exists()) throw new IOException(before.getName() + " exists");
            boolean moved = user.exists();
            if (moved && !user.renameTo(before)) throw new IOException("cannot move the present saves");
            if (!fresh.renameTo(user)) {
                if (moved) before.renameTo(user);
                throw new IOException("cannot put the saves in place");
            }
        } finally {
            delete(fresh);
        }
    }

    private static void unpack(InputStream input, File fresh) throws IOException {
        String root = fresh.getCanonicalPath() + File.separator;
        int count = 0;
        long left = MAX_BYTES;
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
                File file = new File(fresh, name.startsWith(SAVES) ? name.substring(SAVES.length()) : "");
                // Never outside the folder, whatever the file says.
                if (!name.startsWith(SAVES) || !file.getCanonicalPath().startsWith(root)) throw new BadBackup("not a backup of saves");
                if (++count > MAX_FILES) throw new BadBackup("too many files");
                File folder = file.getParentFile();
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot make " + folder.getName());
                try (FileOutputStream output = new FileOutputStream(file)) {
                    left -= copy(zip, output, left);
                    output.getFD().sync();
                }
                if (entry.getTime() > 0) file.setLastModified(entry.getTime());
            }
        } catch (java.util.zip.ZipException | java.io.EOFException | IllegalArgumentException e) {
            throw new BadBackup("damaged");
        }
        throw new BadBackup("not complete");
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
