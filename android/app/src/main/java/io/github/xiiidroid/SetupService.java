package io.github.xiiidroid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import java.io.File;
import java.io.IOException;

/** Sets the game up once: copies the discs, translates the game, builds it. Runs with the screen off. */
public final class SetupService extends Service {
    enum Stage { IDLE, COPY, TRANSLATE, BUILD, DONE, FAILED }

    /** What the setup screen shows. */
    static final class State {
        final Stage stage;
        final float fraction;
        final int done;
        final int total;
        final String problem;
        /** The player has to choose the disc files again. */
        final boolean discs;

        State(Stage stage, float fraction, int done, int total, String problem, boolean discs) {
            this.stage = stage;
            this.fraction = fraction;
            this.done = done;
            this.total = total;
            this.problem = problem;
            this.discs = discs;
        }
    }

    // Copying and building take about equally long; translating is short.
    static final float COPIED = .5f;
    private static final float TRANSLATED = .56f;
    /** The unpacked compiler parts, the translated game and its objects. */
    private static final long BUILD_BYTES = 600L << 20;
    private static final String CHANNEL = "setup";

    static volatile State state = new State(Stage.IDLE, 0, 0, 0, null, false);
    private Thread thread;

    static boolean needed(Context context) {
        return GameBuild.kitId(context) != null
            && (GameBuild.needed(context) || GameCheck.problem(LauncherActivity.gameDir(context)) != null);
    }

    static boolean discsNeeded(Context context) {
        return GameCheck.problem(LauncherActivity.gameDir(context)) != null;
    }

    static boolean running() {
        Stage stage = state.stage;
        return stage == Stage.COPY || stage == Stage.TRANSLATE || stage == Stage.BUILD;
    }

    /** Only while the app is on screen: Android does not allow it from the background. */
    static void start(Context context) {
        if (running()) return;
        State before = state;
        state = discsNeeded(context) ? new State(Stage.COPY, 0, 0, 0, null, false)
            : new State(Stage.TRANSLATE, COPIED, 0, 0, null, false);
        try {
            context.startForegroundService(new Intent(context, SetupService.class));
        } catch (IllegalStateException e) {
            // The player has just left the app: SetupActivity tries again when it is back.
            Log.w("xiii", "setup not started", e);
            state = before;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
            getString(R.string.setup_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SetupActivity.class),
            PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.title).setContentTitle(getString(R.string.setup_title))
            .setContentIntent(open).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, notification);
        if (thread == null) {
            thread = new Thread(this::work, "setup");
            thread.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (thread != null) thread.interrupt();
        super.onDestroy();
    }

    private void work() {
        PowerManager.WakeLock awake = getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xiii:setup");
        awake.acquire(6 * 60 * 60 * 1000L);
        State end;
        try {
            File game = LauncherActivity.gameDir(this);
            if (discsNeeded(this)) copy(game);
            if (GameBuild.needed(this)) build(game);
            String problem = GameCheck.problem(game);
            if (problem == null) Discs.release(this);
            end = problem == null ? new State(Stage.DONE, 1, 0, 0, null, false) : failed(problem, true);
        } catch (DiscMissing e) {
            Log.w("xiii", "setup", e);
            end = failed(e.getMessage(), true);
        } catch (DiscImage.BadDisc e) {
            Log.w("xiii", "setup", e);
            end = failed(getString(R.string.setup_disc_failed, e.getMessage()), true);
        } catch (GameBuild.Failed | NoSpace e) {
            Log.w("xiii", "setup", e);
            end = failed(e.getMessage(), false);
        } catch (InterruptedException e) {
            end = new State(Stage.IDLE, 0, 0, 0, null, false);
        } catch (IOException | RuntimeException e) {
            Log.w("xiii", "setup", e);
            end = failed(getString(R.string.setup_failed, String.valueOf(e.getMessage())), false);
        } finally {
            awake.release();
        }
        State result = end;
        // Together on the main thread, so that "Try again" always gets a new service.
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            thread = null;
            state = result;
            stopSelf();
        });
    }

    private static State failed(String problem, boolean discs) {
        return new State(Stage.FAILED, state.fraction, state.done, state.total, problem, discs);
    }

    /** A disc file is not where it was: choosing it again is all that is needed. */
    private static final class DiscMissing extends IOException {
        DiscMissing(String message, Throwable cause) { super(message, cause); }
    }

    private static final class NoSpace extends IOException {
        NoSpace(String message) { super(message); }
    }

    private void needSpace(File folder, long bytes) throws NoSpace {
        long free = folder.getUsableSpace();
        // Leave Android some room to work.
        if (free < bytes + (200L << 20)) {
            throw new NoSpace(getString(R.string.setup_space, (bytes + (200L << 20)) / 1e9, free / 1e9));
        }
    }

    private void copy(File game) throws IOException {
        // Not complete, or not from the supported release.
        new File(game, "default.xex").delete();
        Discs.Opened[] discs = new Discs.Opened[DiscImage.DISCS];
        try {
            DiscImage[] images = new DiscImage[discs.length];
            for (int i = 0; i < discs.length; ++i) {
                Uri uri = Discs.chosen(this, i + 1);
                if (uri == null) throw new DiscMissing(getString(R.string.setup_disc_moved, i + 1), null);
                try {
                    discs[i] = new Discs.Opened(this, uri);
                } catch (java.io.FileNotFoundException e) {
                    throw new DiscMissing(getString(R.string.setup_disc_moved, i + 1), e);
                }
                images[i] = discs[i].image;
                if (!images[i].isSupported() || images[i].number != i + 1) throw new DiscImage.BadDisc("disc " + (i + 1));
            }
            DiscCopy copy = new DiscCopy(images, game);
            game.mkdirs();
            needSpace(game, copy.missing() + (GameBuild.needed(this) ? BUILD_BYTES : 0));
            copy.run((done, total) -> {
                if (Thread.interrupted()) throw new java.io.InterruptedIOException("stopped");
                state = new State(Stage.COPY, COPIED * done / total, 0, 0, null, false);
            });
        } finally {
            for (Discs.Opened disc : discs) if (disc != null) disc.close();
        }
    }

    private void build(File game) throws IOException, InterruptedException {
        // Counts what a stopped build left as if it had to be written again: only a little too careful.
        needSpace(getFilesDir(), BUILD_BYTES);
        new GameBuild(this, game).run(new GameBuild.Progress() {
            @Override
            public void translating() {
                state = new State(Stage.TRANSLATE, COPIED, 0, 0, null, false);
            }

            @Override
            public synchronized void compiled(int done, int total) {
                if (state.stage == Stage.BUILD && done < state.done) return;
                state = new State(Stage.BUILD, TRANSLATED + (1 - TRANSLATED) * done / total, done, total, null, false);
            }
        });
    }
}
