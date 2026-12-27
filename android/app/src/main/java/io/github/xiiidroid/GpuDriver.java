// Adapted from ff13-lr-recomp's GpuDriverStore (GPL-3.0; originally Lost Odyssey Recomp).
package io.github.xiiidroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** The choice between the bundled Turnip driver and the device's own Vulkan driver. */
final class GpuDriver {
    private static final String ASSET = "gpu_driver/turnip.zip";
    private static final String KEY_SYSTEM = "use_system_driver";

    final File directory;
    final String library;

    private GpuDriver(File directory, String library) {
        this.directory = directory;
        this.library = library;
    }

    /** Turnip needs an Adreno GPU and Android 9 (libadrenotools). */
    static boolean turnipSupported() {
        return Build.VERSION.SDK_INT >= 28 && new File("/dev/kgsl-3d0").exists();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("gpu_driver", Context.MODE_PRIVATE);
    }

    static boolean useSystem(Context context) {
        return !turnipSupported() || preferences(context).getBoolean(KEY_SYSTEM, false);
    }

    static void setUseSystem(Context context, boolean system) {
        preferences(context).edit().putBoolean(KEY_SYSTEM, system).apply();
    }

    /** The unpacked bundled driver, or null when the system driver is to be used. */
    static GpuDriver selected(Context context) {
        if (useSystem(context)) return null;
        // A new app version may carry a new driver: one directory per install.
        File root = new File(context.getFilesDir(), "gpu_driver");
        try {
            long installed = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            File directory = new File(root, Long.toString(installed));
            File meta = new File(directory, "meta.json");
            if (!meta.isFile()) unpack(context, directory);
            String json = new String(Files.readAllBytes(meta.toPath()), StandardCharsets.UTF_8);
            String library = new JSONObject(json).getString("libraryName");
            if (library.contains("/") || !new File(directory, library).isFile()) {
                throw new IOException("driver library missing: " + library);
            }
            deleteOthers(root, directory);
            return new GpuDriver(directory, library);
        } catch (Exception e) {
            Log.e("xiii", "bundled Turnip unavailable, using the system driver", e);
            return null;
        }
    }

    /** The copies earlier installs unpacked: flat directories of about 14 MB each. */
    private static void deleteOthers(File root, File keep) {
        File[] copies = root.listFiles(File::isDirectory);
        if (copies == null) return;
        for (File copy : copies) {
            if (copy.equals(keep)) continue;
            File[] files = copy.listFiles();
            if (files != null) for (File file : files) file.delete();
            copy.delete();
        }
    }

    /** meta.json is renamed into place last, so a partial unpack is redone. */
    private static void unpack(Context context, File directory) throws IOException, JSONException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("cannot create " + directory);
        File metaPart = new File(directory, "meta.json.part");
        boolean meta = false;
        try (InputStream input = context.getAssets().open(ASSET); ZipInputStream zip = new ZipInputStream(input)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (name.contains("/") || name.contains("\\") || name.startsWith(".")) {
                    throw new IOException("unexpected entry " + name);
                }
                boolean isMeta = name.equals("meta.json");
                meta |= isMeta;
                try (OutputStream output = new FileOutputStream(isMeta ? metaPart : new File(directory, name))) {
                    byte[] buffer = new byte[1 << 16];
                    for (int n; (n = zip.read(buffer)) > 0; ) output.write(buffer, 0, n);
                }
            }
        }
        if (!meta || !metaPart.renameTo(new File(directory, "meta.json"))) {
            throw new IOException("no meta.json in the driver package");
        }
    }
}
