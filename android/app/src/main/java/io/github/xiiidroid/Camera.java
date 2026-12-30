package io.github.xiiidroid;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.PixelCopy;
import android.view.SurfaceView;
import java.io.IOException;
import java.util.Set;
import java.util.function.Consumer;

/** Takes a photo of the game's surface into the album, off the main thread and one at a time. */
final class Camera {
    private final SurfaceView game;
    private final Album album;
    private final HandlerThread thread = new HandlerThread("photo", Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Kept for the next photo; only the worker touches it. */
    private Bitmap bitmap;
    private boolean busy;
    private boolean closed;

    Camera(SurfaceView game, Album album) {
        this.game = game;
        this.album = album;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    /**
     * For the main thread. {@code done} runs there, with null when it failed. A tap while the last photo is
     * still being saved is ignored.
     */
    synchronized void take(Set<String> tags, Consumer<Album.Photo> done) {
        if (busy || closed) return;
        busy = true;
        Rect size = game.getHolder().getSurfaceFrame();
        int width = size.width(), height = size.height();
        worker.post(() -> {
            try {
                if (bitmap == null || bitmap.getWidth() != width || bitmap.getHeight() != height) {
                    bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                }
                PixelCopy.request(game, bitmap, result -> save(result, tags, done), worker);
            } catch (RuntimeException | OutOfMemoryError e) {
                // No surface just now (size 0, or the screen is off).
                Log.w("xiii", "cannot take a photo", e);
                finish(null, done);
            }
        });
    }

    private void save(int result, Set<String> tags, Consumer<Album.Photo> done) {
        Album.Photo photo = null;
        if (result == PixelCopy.SUCCESS) {
            try {
                // A movie fades in and out: nobody wants the black in between.
                if (!tags.contains(Album.SCENE) || !plain(bitmap)) photo = album.save(bitmap, tags);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w("xiii", "cannot save the photo", e);
            }
        } else {
            Log.w("xiii", "cannot take a photo: " + result);
        }
        finish(photo, done);
    }

    /** One colour, or nearly. */
    private static boolean plain(Bitmap picture) {
        int least = 255, most = 0;
        for (int y = 1; y < 12; ++y) {
            for (int x = 1; x < 20; ++x) {
                int green = picture.getPixel(picture.getWidth() * x / 20, picture.getHeight() * y / 12) >> 8 & 255;
                least = Math.min(least, green);
                most = Math.max(most, green);
            }
        }
        return most - least < 32;
    }

    private synchronized void finish(Album.Photo photo, Consumer<Album.Photo> done) {
        busy = false;
        if (closed) thread.quitSafely();
        main.post(() -> done.accept(photo));
    }

    /** A photo being taken is still finished. */
    synchronized void close() {
        closed = true;
        if (!busy) thread.quitSafely();
    }
}
