// Adapted from ff13-lr-recomp's GpuDriverStore (GPL-3.0; originally Lost Odyssey Recomp).
package io.github.xiiidroid;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A driver .zip in the AdrenoTools form: meta.json and the library it names. Plain Java, for the tests. */
final class DriverPackage {
    static final String META = "meta.json";
    private static final long MAX_META = 500_000;
    private static final long MAX_BYTES = 256L << 20;
    private static final int MAX_FILES = 64;

    /** The file is not a driver package. */
    static final class BadPackage extends IOException {
        BadPackage(String message) {
            super(message);
        }
    }

    private DriverPackage() {}

    /** Puts the files flat into the directory and returns the text of meta.json, which is not written. */
    static String unpack(InputStream input, File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("cannot create " + directory);
        String meta = null;
        long left = MAX_BYTES;
        int files = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                // Only the last part of the name counts: no entry can leave the directory.
                String name = entry.getName().replace('\\', '/');
                boolean folder = entry.isDirectory() || name.endsWith("/");
                name = name.substring(name.lastIndexOf('/') + 1);
                if (folder || name.isEmpty() || name.startsWith(".")) continue;
                if (++files > MAX_FILES) throw new BadPackage("too many files");
                if (name.equalsIgnoreCase(META)) {
                    ByteArrayOutputStream text = new ByteArrayOutputStream();
                    copy(zip, text, MAX_META);
                    meta = text.toString("UTF-8");
                    continue;
                }
                try (OutputStream output = new FileOutputStream(new File(directory, name))) {
                    left -= copy(zip, output, left);
                }
            }
        } catch (IllegalArgumentException e) {  // a name that is not text
            throw new BadPackage(e.toString());
        }
        if (meta == null) throw new BadPackage("no meta.json");
        return meta;
    }

    /** The library must be in the package and made for 64-bit ARM. */
    static void checkLibrary(File directory, String library) throws IOException {
        if (library.isEmpty() || library.contains("/") || library.contains("\\") || library.startsWith(".")) {
            throw new BadPackage("invalid library name");
        }
        File file = new File(directory, library);
        if (!file.isFile() || file.length() < 64) throw new BadPackage("no " + library);
        byte[] head = new byte[20];
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            input.readFully(head);
        }
        boolean elf = head[0] == 0x7F && head[1] == 'E' && head[2] == 'L' && head[3] == 'F';
        if (!elf || head[4] != 2 || (head[18] & 0xFF) != 183 || head[19] != 0) {
            throw new BadPackage(library + " is not a 64-bit ARM library");
        }
    }

    static void writeMeta(File directory, String meta) throws IOException {
        try (OutputStream output = new FileOutputStream(new File(directory, META))) {
            output.write(meta.getBytes(StandardCharsets.UTF_8));
        }
    }

    static void delete(File directory) {
        File[] files = directory.listFiles();
        if (files != null) for (File file : files) delete(file);
        directory.delete();
    }

    /**
     * What Turnip needs on some chips, as TU_DEBUG, or null. From ff13-lr-recomp, not tested with this
     * game: the bundled Turnip knows the 710, 720 and 722 without tiles only, tiles broke the picture on
     * the 8xx, and the 650 hung without ordered draws.
     */
    static String turnipFlags(String gpuModel) {
        Matcher number = Pattern.compile("(?i)adreno\\D*(\\d{3})").matcher(gpuModel == null ? "" : gpuModel);
        if (!number.find()) return null;
        int model = Integer.parseInt(number.group(1));
        if (model == 650) return "syncdraw";
        return model == 710 || model == 720 || model == 722 || model >= 800 ? "sysmem" : null;
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[1 << 16];
        long total = 0;
        for (int n; (n = input.read(buffer)) > 0; ) {
            total += n;
            if (total > limit) throw new BadPackage("too large");
            output.write(buffer, 0, n);
        }
        return total;
    }
}
