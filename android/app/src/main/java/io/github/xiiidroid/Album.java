package io.github.xiiidroid;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The player's photos: taken in the game, or their own. One folder of pictures, their thumbnails, and a
 * text index: "p name time imported tags" and "c person name" lines, tab separated. Backup.java merges it.
 */
final class Album {
    /** The tag of the pictures the app took by itself during a movie, and how the chapter's begins. */
    static final String SCENE = "@Scene", CHAPTER = "@Chapter ";

    /** tags: person keys such as "Lightning", "Snow", or "Story", "Places", and those with an @. */
    record Photo(File file, File thumb, long time, Set<String> tags, boolean imported) {}

    private static final int MAX_SIDE = 3840;
    private static final int THUMB_WIDTH = 480;
    private static final long MAX_BYTES = 64L << 20;
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    /** Every Album writes the same folder. */
    private static final Object LOCK = new Object();

    /** What the index says about one picture. */
    private record Entry(long time, boolean imported, Set<String> tags) {}

    private static final class Index {
        final Map<String, Entry> photos = new LinkedHashMap<>();
        final Map<String, String> covers = new LinkedHashMap<>();
    }

    private final File folder;
    private final File thumbs;
    private volatile List<Photo> cache;
    private volatile Map<String, String> covers = Collections.emptyMap();

    Album(Context context) {
        folder = directory(context);
        thumbs = new File(folder, "thumbs");
    }

    /** Outside user/, which a restore moves away. */
    static File directory(Context context) {
        return new File(Logs.root(context), "album");
    }

    /** Newest first. The first call reads the folder. */
    List<Photo> photos() {
        List<Photo> now = cache;
        if (now != null) return now;
        synchronized (LOCK) {
            if (cache == null) read();
            return cache;
        }
    }

    void reload() {
        synchronized (LOCK) {
            read();
        }
    }

    /** A photo of the game, as it is. */
    Photo save(Bitmap picture, Set<String> tags) throws IOException {
        File part = part();
        try {
            write(picture, Bitmap.CompressFormat.JPEG, 95, part);
            return keep(part, ".jpg", picture, tags, false);
        } finally {
            part.delete();
        }
    }

    /**
     * A picture of the player's own. Its bytes are kept if they are an upright JPEG, PNG or WebP no larger
     * than needed; otherwise it is made into one. Not for the main thread.
     */
    Photo add(InputStream picture, Set<String> tags) throws IOException {
        File part = part(), made = part();
        try {
            long total = 0;
            try (FileOutputStream output = new FileOutputStream(part)) {
                byte[] buffer = new byte[64 << 10];
                for (int read; (read = picture.read(buffer)) >= 0; ) {
                    if ((total += read) > MAX_BYTES) throw new IOException("picture too large");
                    output.write(buffer, 0, read);
                }
                output.getFD().sync();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(part.getPath(), bounds);
            String type = String.valueOf(bounds.outMimeType);
            String end = type.equals("image/jpeg") ? ".jpg" : type.equals("image/png") ? ".png"
                : type.equals("image/webp") ? ".webp" : null;
            boolean asItIs = end != null && Math.max(bounds.outWidth, bounds.outHeight) <= MAX_SIDE
                && orientation(part) <= ExifInterface.ORIENTATION_NORMAL;
            // Decoding all of it is also the check that it is a whole picture.
            Bitmap bitmap = decode(part, MAX_SIDE);
            if (asItIs) return keep(part, end, bitmap, tags, true);
            boolean png = bitmap.hasAlpha() && !type.equals("image/jpeg");
            write(bitmap, png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 95, made);
            return keep(made, png ? ".png" : ".jpg", bitmap, tags, true);
        } catch (OutOfMemoryError e) {
            throw new IOException("picture too large", e);
        } finally {
            part.delete();
            made.delete();
        }
    }

    void tag(Photo photo, Set<String> tags) throws IOException {
        synchronized (LOCK) {
            if (!photo.file().isFile()) throw new IOException("the picture is gone");
            Index index = index();
            index.photos.put(photo.file().getName(), new Entry(photo.time(), photo.imported(), clean(tags)));
            write(index);
            read();
        }
    }

    void delete(Photo photo) {
        synchronized (LOCK) {
            String name = photo.file().getName();
            photo.file().delete();
            photo.thumb().delete();
            Index index = index();
            index.photos.remove(name);
            index.covers.values().removeIf(name::equals);
            try {
                write(index);
            } catch (IOException ignored) {
                // Lines about a missing picture are not used.
            }
            read();
        }
    }

    /** Null when none was chosen or its file is gone. */
    Photo cover(String person) {
        List<Photo> all = photos();
        String name = covers.get(person);
        if (name == null) return null;
        for (Photo photo : all) if (photo.file().getName().equals(name)) return photo.file().isFile() ? photo : null;
        return null;
    }

    void setCover(String person, Photo photoOrNull) throws IOException {
        synchronized (LOCK) {
            Index index = index();
            if (photoOrNull == null) index.covers.remove(field(person));
            else index.covers.put(field(person), photoOrNull.file().getName());
            write(index);
            read();
        }
    }

    private File part() throws IOException {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot make the album");
        return File.createTempFile("new", ".tmp", folder);
    }

    /** Names the finished file, makes its thumbnail and lists it. Nothing stays when one of these fails. */
    private Photo keep(File part, String end, Bitmap picture, Set<String> tags, boolean imported) throws IOException {
        synchronized (LOCK) {
            if (cache == null) read();
            long time = System.currentTimeMillis();
            String stem = LocalDateTime.now().format(NAME), free = stem;
            for (int i = 2; taken(free); ++i) free = stem + "-" + i;
            File file = new File(folder, free + end), thumb = new File(thumbs, free + ".jpg");
            boolean done = false;
            try {
                move(part, file);
                thumbnail(picture, thumb);
                Index index = index();
                index.photos.put(file.getName(), new Entry(time, imported, clean(tags)));
                write(index);
                done = true;
            } finally {
                if (!done) {
                    file.delete();
                    thumb.delete();
                }
            }
            read();
            return new Photo(file, thumb, time, clean(tags), imported);
        }
    }

    private boolean taken(String stem) {
        return new File(folder, stem + ".jpg").exists() || new File(folder, stem + ".png").exists()
            || new File(folder, stem + ".webp").exists();
    }

    private void read() {
        Index index = index();
        List<Photo> all = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) {
            String name = file.getName();
            if (name.endsWith(".tmp")) {
                // Left by an app that was stopped while writing.
                if (System.currentTimeMillis() - file.lastModified() > 86_400_000) file.delete();
                continue;
            }
            if (!file.isFile() || !name.matches("[A-Za-z0-9_-]+\\.(jpg|png|webp)")) continue;
            File thumb = new File(thumbs, name.substring(0, name.lastIndexOf('.')) + ".jpg");
            if (!thumb.isFile()) {
                try {
                    thumbnail(decode(file, THUMB_WIDTH * 2), thumb);
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    thumb = file;
                }
            }
            Entry entry = index.photos.get(name);
            if (entry == null) entry = new Entry(time(file), false, Collections.emptySet());
            all.add(new Photo(file, thumb, entry.time(), entry.tags(), entry.imported()));
        }
        all.sort((a, b) -> a.time() != b.time() ? Long.compare(b.time(), a.time())
            : b.file().getName().compareTo(a.file().getName()));
        covers = index.covers;
        cache = Collections.unmodifiableList(all);
    }

    private static long time(File file) {
        String name = file.getName();
        if (name.length() >= 15) {
            try {
                return LocalDateTime.parse(name.substring(0, 15), NAME).atZone(ZoneId.systemDefault())
                    .toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
                // Not one of our names.
            }
        }
        return file.lastModified();
    }

    private Index index() {
        Index index = new Index();
        String text;
        try {
            text = new String(Files.readAllBytes(new File(folder, "index.txt").toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return index;
        }
        for (String line : text.split("\n")) {
            String[] part = line.split("\t", -1);
            if (part.length == 3 && part[0].equals("c")) {
                index.covers.put(part[1], part[2]);
            } else if (part.length == 5 && part[0].equals("p")) {
                try {
                    Set<String> tags = clean(java.util.Arrays.asList(part[4].split(",")));
                    index.photos.put(part[1], new Entry(Long.parseLong(part[2]), part[3].equals("1"), tags));
                } catch (NumberFormatException ignored) {
                    // A broken line.
                }
            }
        }
        return index;
    }

    private void write(Index index) throws IOException {
        StringBuilder text = new StringBuilder();
        index.photos.forEach((name, entry) -> text.append("p\t").append(name).append('\t').append(entry.time())
            .append('\t').append(entry.imported() ? 1 : 0).append('\t').append(String.join(",", entry.tags())).append('\n'));
        index.covers.forEach((person, name) -> text.append("c\t").append(person).append('\t').append(name).append('\n'));
        File part = part();
        try {
            try (FileOutputStream output = new FileOutputStream(part)) {
                output.write(text.toString().getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            move(part, new File(folder, "index.txt"));
        } finally {
            part.delete();
        }
    }

    private static String field(String value) {
        return value.replaceAll("[\t\r\n,]", " ").trim();
    }

    private static Set<String> clean(java.util.Collection<String> tags) {
        Set<String> clean = new LinkedHashSet<>();
        for (String tag : tags) if (!field(tag).isEmpty()) clean.add(field(tag));
        return Collections.unmodifiableSet(clean);
    }

    private static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void write(Bitmap bitmap, Bitmap.CompressFormat format, int quality, File file) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            if (!bitmap.compress(format, quality, output)) throw new IOException("cannot save the picture");
            output.getFD().sync();
        }
    }

    private void thumbnail(Bitmap picture, File thumb) throws IOException {
        if (!thumbs.isDirectory() && !thumbs.mkdirs()) throw new IOException("cannot make the thumbnails");
        float scale = Math.min(1f, Math.min((float) THUMB_WIDTH / picture.getWidth(),
            THUMB_WIDTH * 2f / picture.getHeight()));
        Bitmap small = Bitmap.createScaledBitmap(picture, Math.max(1, Math.round(picture.getWidth() * scale)),
            Math.max(1, Math.round(picture.getHeight() * scale)), true);
        File part = part();
        try {
            write(small, Bitmap.CompressFormat.JPEG, 85, part);
            move(part, thumb);
        } finally {
            part.delete();
        }
    }

    private static int orientation(File file) {
        try (InputStream input = new FileInputStream(file)) {
            return new ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    /** Upright, with the longest side no more than {@code most}. */
    private static Bitmap decode(File file, int most) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            // Turns the picture by its EXIF note itself, and refuses one that is cut short.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                int side = Math.max(width, height);
                if (side > most) {
                    decoder.setTargetSize(Math.max(1, width * most / side), Math.max(1, height * most / side));
                }
            });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        int side = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (side / options.inSampleSize > most * 2) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
        if (bitmap == null) throw new IOException("not a picture");
        float scale = Math.min(1f, (float) most / Math.max(bitmap.getWidth(), bitmap.getHeight()));
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        switch (orientation(file)) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: matrix.postRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: matrix.postRotate(90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: matrix.postRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: matrix.postRotate(-90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: matrix.postRotate(-90); break;
            default: break;
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }
}
