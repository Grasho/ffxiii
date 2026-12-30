package io.github.xiiidroid;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The pictures of the second screen's book, from the game and from the player's album. They are
 * read one at a time and behind everything else, so that the game does not notice.
 */
final class Pictures {
    /** About eight photos as large as the screen, or sixty small ones. */
    private static final int KEPT_BYTES = 64 << 20;

    private interface Reader {
        Bitmap read() throws IOException;
    }

    private final GameFiles files;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor(work -> new Thread(() -> {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        work.run();
    }, "second screen pictures"));
    private final Map<String, Bitmap> ready = new LinkedHashMap<>(16, .75f, true);
    private int bytes;
    /** Being read, or not there: asked for only once. */
    private final Set<String> asked = new HashSet<>();
    /** Still to be read. The latest goes first: it is on the screen, the others may be gone from it. */
    private final Deque<Runnable> waiting = new ConcurrentLinkedDeque<>();

    /** changed: called on the main thread when a picture has arrived. */
    Pictures(GameFiles files, Runnable changed) {
        this.files = files;
        this.changed = changed;
    }

    void close() {
        reader.shutdownNow();
    }

    /** Runs on the pictures' thread. */
    void run(Runnable work) {
        if (!reader.isShutdown()) reader.execute(work);
    }

    /** One of the game's; null until it has been read. */
    Bitmap game(String pair, String name) {
        return get(pair + ":" + name, () -> {
            GameFiles.Picture read = pair.equals(Shot.TITLE) ? files.lightning() : files.picture(pair, name);
            // The rest of the status screen's pictures is black.
            int width = pair.startsWith(Shot.SCENES) ? Math.min(read.width(), 910) : read.width();
            return Bitmap.createBitmap(read.argb(), 0, read.width(), width, read.height(), Bitmap.Config.ARGB_8888);
        });
    }

    /** One of the player's, no larger than the screen needs. */
    Bitmap file(File file) {
        return get(file.getPath(), () -> {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int longest = Math.max(options.outWidth, options.outHeight);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (longest / options.inSampleSize > 2560) options.inSampleSize *= 2;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
            if (bitmap == null) throw new IOException("not a picture");
            return bitmap;
        });
    }

    private Bitmap get(String key, Reader source) {
        Bitmap there = ready.get(key);
        if (there != null || reader.isShutdown() || !asked.add(key)) return there;
        waiting.addLast(() -> {
            Bitmap bitmap;
            try {
                bitmap = source.read();
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w("xiii", "no picture " + key, e);
                return;
            }
            main.post(() -> {
                asked.remove(key);
                bytes += bitmap.getByteCount();
                ready.put(key, bitmap);
                // The oldest go first; what is on the screen has just been used.
                for (var old = ready.entrySet().iterator(); bytes > KEPT_BYTES && ready.size() > 1 && old.hasNext(); ) {
                    bytes -= old.next().getValue().getByteCount();
                    old.remove();
                }
                changed.run();
            });
        });
        // One turn for each that waits.
        reader.execute(() -> waiting.removeLast().run());
        return null;
    }
}
