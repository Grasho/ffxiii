package io.github.xiiidroid;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.PowerManager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Makes libmain.so on the device from the player's default.xex, with the compiler and the prebuilt
 * parts that tools/android_kit.py puts in the APK. The work is kept, so a stopped build carries on.
 */
final class GameBuild {
    interface Progress {
        void translating() throws IOException;
        /** Throws to stop. */
        void compiled(int done, int total) throws IOException;
    }

    /** The compiler or the translator failed. */
    static final class Failed extends IOException {
        Failed(String message) { super(message); }
    }

    private static final String DEFAULT_XEX_SHA256 = "7ddbd7c6df64475cb2a9995b1a6b667f3a1fbc83519dabe8f326eae05d75dacc";
    private static final int MAX_JOBS = 6;
    /** One compiler was measured at 220 to 390 MB. */
    private static final long JOB_BYTES = 600L << 20;

    private final Context context;
    private final File game;
    private final File work;
    private final File log;
    private final String libraries;
    private final List<Process> running = Collections.synchronizedList(new ArrayList<>());

    GameBuild(Context context, File game) {
        this.context = context;
        this.game = game;
        work = new File(context.getFilesDir(), "build");
        log = new File(Logs.directory(context), "setup.log");
        libraries = context.getApplicationInfo().nativeLibraryDir;
    }

    /** The kit in this APK, or null in an APK that has the game code built in (own use only). */
    static String kitId(Context context) {
        try (InputStream in = context.getAssets().open("kit.id")) {
            byte[] id = new byte[64];
            return new String(id, 0, in.read(id), StandardCharsets.US_ASCII).trim();
        } catch (IOException e) {
            return null;
        }
    }

    /** Where the game code made with this kit is or will be. Another version of the app makes its own. */
    static File library(Context context) {
        return new File(context.getFilesDir(), "code/" + kitId(context) + "/libmain.so");
    }

    static boolean needed(Context context) {
        return kitId(context) != null && !library(context).isFile();
    }

    void run(Progress progress) throws IOException, InterruptedException {
        progress.translating();
        log.delete();
        unpack();
        translate();
        compile(progress);
        link();
        delete(work);
    }

    private void unpack() throws IOException {
        File done = new File(work, "kit.id");
        String id = kitId(context);
        if (done.isFile() && new String(Files.readAllBytes(done.toPath()), StandardCharsets.US_ASCII).equals(id)) return;
        delete(work);
        byte[] buffer = new byte[1 << 16];
        try (ZipInputStream zip = new ZipInputStream(context.getAssets().open("kit.zip", AssetManager.ACCESS_STREAMING))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                File file = new File(work, entry.getName());
                file.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(file)) {
                    for (int count; (count = zip.read(buffer)) > 0; ) out.write(buffer, 0, count);
                }
            }
        }
        for (String folder : new String[] { "game", "objects", "tmp" }) new File(work, folder).mkdirs();
        Files.write(done.toPath(), id.getBytes(StandardCharsets.US_ASCII));
    }

    private void translate() throws IOException, InterruptedException {
        File done = new File(work, "translated");
        if (done.isFile()) return;
        File xex = new File(work, "game/default.xex");
        Files.copy(new File(game, "default.xex").toPath(), xex.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!sha256(xex).equals(DEFAULT_XEX_SHA256)) {
            // Copied again from disc 1 next time.
            new File(game, "default.xex").delete();
            throw new DiscImage.BadDisc("default.xex on disc 1 is damaged or changed");
        }
        delete(new File(work, "generated"));
        String problem = run("libxrexglue.so", "codegen", "--force", "ffxiii_manifest.toml");
        if (problem != null) throw new Failed("The game could not be translated: " + problem);
        if (!done.createNewFile()) throw new IOException("cannot write in " + work);
    }

    private void compile(Progress progress) throws IOException, InterruptedException {
        // Left by a build that was killed; its compilers may even be running still, so names are never reused.
        File objects = new File(work, "objects");
        for (File file : objects.listFiles()) if (file.getName().endsWith(".part")) file.delete();
        String part = "." + Long.toHexString(System.nanoTime()) + ".part";

        File header = new File(objects, "pch.pch");
        if (!header.isFile()) {
            File target = new File(objects, header.getName() + part);
            String problem = run("libxclang.so", "--driver-mode=g++", "@compile.rsp", "-fpch-instantiate-templates",
                "-x", "c++-header", "generated/default/ffxiii_pch.h", "-o", target.getPath());
            if (problem != null) throw new Failed("The compiler does not work on this device: " + problem);
            move(target, header);
        }

        File[] sources = new File(work, "generated/default").listFiles((folder, name) -> name.endsWith(".cpp"));
        if (sources == null || sources.length == 0) throw new Failed("The translated game is missing.");
        // Longest first, so that they do not end up alone at the end.
        Arrays.sort(sources, (a, b) -> Long.compare(b.length(), a.length()));
        AtomicInteger next = new AtomicInteger();
        AtomicInteger done = new AtomicInteger();
        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread[] workers = new Thread[jobs()];
        progress.compiled(0, sources.length);
        for (int i = 0; i < workers.length; ++i) {
            int worker = i;
            workers[i] = new Thread(() -> {
                try {
                    for (int at; failure.get() == null && (at = next.getAndIncrement()) < sources.length; ) {
                        File source = sources[at];
                        File object = new File(objects, source.getName() + ".o");
                        if (!object.isFile()) {
                            coolDown(worker);
                            compileOne(source, object, part);
                        }
                        progress.compiled(done.incrementAndGet(), sources.length);
                    }
                } catch (IOException | InterruptedException | RuntimeException e) {
                    failure.compareAndSet(null, e);
                }
            }, "compile " + i);
            workers[i].start();
        }
        try {
            for (Thread worker : workers) worker.join();
        } catch (InterruptedException e) {
            failure.compareAndSet(null, e);
            stop();
            for (Thread worker : workers) worker.interrupt();
            throw e;
        }
        Exception e = failure.get();
        if (e instanceof IOException) throw (IOException) e;
        if (e instanceof InterruptedException) throw (InterruptedException) e;
        if (e != null) throw new Failed(String.valueOf(e));
    }

    private void compileOne(File source, File object, String part) throws IOException, InterruptedException {
        File target = new File(object.getPath() + part);
        String problem = null;
        // Android may kill a compiler when memory is short: try again before giving up.
        for (int attempt = 0; attempt < 3; ++attempt) {
            problem = run("libxclang.so", "--driver-mode=g++", "@compile.rsp", "-include-pch", "objects/pch.pch",
                "-c", "generated/default/" + source.getName(), "-o", target.getPath());
            if (problem == null) {
                move(target, object);
                return;
            }
            Thread.sleep(2000);
        }
        throw new Failed(source.getName() + " could not be built: " + problem);
    }

    private void link() throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(Arrays.asList("libxlld.so", "-flavor", "gnu", "@link.rsp"));
        String[] objects = new File(work, "objects").list((folder, name) -> name.endsWith(".cpp.o"));
        Arrays.sort(objects);
        for (String object : objects) command.add("objects/" + object);
        command.addAll(Arrays.asList("-L" + libraries, "@link_end.rsp", "-o", "libmain.so"));
        String problem = run(command.toArray(new String[0]));
        if (problem != null) throw new Failed("The game could not be put together: " + problem);
        File result = new File(work, "libmain.so");
        // Android 14 and later load code from the app's folder only when it is read-only.
        if (!result.setReadOnly()) throw new IOException("cannot protect " + result);
        File target = library(context);
        delete(target.getParentFile().getParentFile());
        target.getParentFile().mkdirs();
        move(result, target);
    }

    private int jobs() {
        android.app.ActivityManager.MemoryInfo memory = new android.app.ActivityManager.MemoryInfo();
        context.getSystemService(android.app.ActivityManager.class).getMemoryInfo(memory);
        int cores = Runtime.getRuntime().availableProcessors() - 2;
        return (int) Math.max(1, Math.min(Math.min(MAX_JOBS, cores), memory.availMem / JOB_BYTES));
    }

    /** Fewer compilers at once while the device is hot; none while it is very hot. */
    private void coolDown(int worker) throws InterruptedException {
        if (android.os.Build.VERSION.SDK_INT < 29) return;
        PowerManager power = context.getSystemService(PowerManager.class);
        while (true) {
            int heat = power.getCurrentThermalStatus();
            boolean pause = heat >= PowerManager.THERMAL_STATUS_CRITICAL
                || heat >= PowerManager.THERMAL_STATUS_SEVERE && worker >= 1
                || heat >= PowerManager.THERMAL_STATUS_MODERATE && worker >= 3;
            if (!pause) return;
            Thread.sleep(3000);
        }
    }

    /** Runs a program of the APK in the work folder. Null when it succeeds, else what went wrong. */
    private String run(String... command) throws IOException, InterruptedException {
        command[0] = libraries + "/" + command[0];
        ProcessBuilder builder = new ProcessBuilder(command).directory(work).redirectErrorStream(true);
        builder.environment().put("LD_LIBRARY_PATH", libraries);
        builder.environment().put("TMPDIR", new File(work, "tmp").getPath());
        Process process = builder.start();
        running.add(process);
        String error = null;
        String last = "";
        StringBuilder output = new StringBuilder();
        try {
            process.getOutputStream().close();
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                for (String line; (line = lines.readLine()) != null; ) {
                    if (output.length() < 1 << 16) output.append(line).append('\n');
                    if (error == null && line.contains("error")) error = line;
                    if (!line.trim().isEmpty()) last = line;
                }
            }
            int code = process.waitFor();
            if (code == 0) return null;
            synchronized (this) {
                try (FileOutputStream out = new FileOutputStream(log, true)) {
                    out.write((String.join(" ", command) + "\nexit code " + code + "\n" + output + "\n")
                        .getBytes(StandardCharsets.UTF_8));
                }
            }
            return (error != null ? error : last) + " (" + code + ")";
        } finally {
            process.destroy();
            running.remove(process);
        }
    }

    private void stop() {
        synchronized (running) {
            for (Process process : running) process.destroy();
        }
    }

    private static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void delete(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    private static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            for (int count; (count = in.read(buffer)) > 0; ) digest.update(buffer, 0, count);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
