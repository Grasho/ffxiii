// Adapted from ff13-lr-recomp's PlayerLogs (GPL-3.0; originally Lost Odyssey Recomp).
package io.github.xiiidroid;

import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.PrintWriter;

/** Logs in Android/data/io.github.xiiidroid/files/logs, readable by tools/logs.py. */
final class Logs {
    private static final long MAX_LOG_BYTES = 16L << 20;

    private Logs() {}

    /** The app's external files folder, which holds game/, logs/ and the saves. */
    static File root(Context context) {
        File external = context.getExternalFilesDir(null);
        return external != null ? external : context.getFilesDir();
    }

    static File directory(Context context) {
        File directory = new File(root(context), "logs");
        directory.mkdirs();
        return directory;
    }

    static String device() {
        return Build.MANUFACTURER + " " + Build.MODEL + " android=" + Build.VERSION.RELEASE
            + " sdk=" + Build.VERSION.SDK_INT + " board=" + Build.HARDWARE
            + " gpu=" + GpuDriver.gpuModel();
    }

    /** The native log, moved aside once it grows large. */
    static File nativeLog(Context context) {
        File log = new File(directory(context), "xiii.log");
        if (log.length() > MAX_LOG_BYTES) log.renameTo(new File(log.getParentFile(), "xiii.previous.log"));
        return log;
    }

    /** Writes uncaught Java exceptions to java-crash.txt, then lets Android handle them. */
    static void installCrashHandler(Context context) {
        File report = new File(directory(context), "java-crash.txt");
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try (PrintWriter writer = new PrintWriter(report, "UTF-8")) {
                writer.println(device());
                writer.println("thread: " + thread.getName());
                error.printStackTrace(writer);
            } catch (Exception ignored) {
                // Android's own handling must still run.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }
}
