// Adapted from ff13-lr-recomp's GpuDriverStore (GPL-3.0; originally Lost Odyssey Recomp).
package io.github.xiiidroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONException;
import org.json.JSONObject;

/** The choice between the bundled Turnip driver, one the player added and the device's own Vulkan driver. */
final class GpuDriver {
    enum Choice { BUNDLED, SYSTEM, OWN }

    private static final String ASSET = "gpu_driver/turnip.zip";
    private static final String KEY_SYSTEM = "use_system_driver";
    private static final String KEY_OWN = "use_own_driver";
    /** Set while the game starts with the player's driver: still there afterwards = it did not start. */
    private static final String KEY_TRYING = "trying_own_driver";
    private static final String OWN = "own";

    final File directory;
    final String library;
    final String name;
    final boolean own;
    private final boolean turnip;

    private GpuDriver(File directory, JSONObject meta, boolean own) throws JSONException {
        this.directory = directory;
        this.own = own;
        library = meta.getString("libraryName").trim();
        String title = meta.optString("name").trim();
        name = title.isEmpty() ? library : title;
        turnip = "Mesa".equalsIgnoreCase(meta.optString("vendor").trim())
            || name.toLowerCase(java.util.Locale.ROOT).contains("turnip");
    }

    /** Turnip needs an Adreno GPU and Android 9 (libadrenotools). */
    static boolean turnipSupported() {
        return Build.VERSION.SDK_INT >= 28 && new File("/dev/kgsl-3d0").exists();
    }

    /** Such as "Adreno740v2", or an empty text. */
    static String gpuModel() {
        try {
            return new String(Files.readAllBytes(new File("/sys/class/kgsl/kgsl-3d0/gpu_model").toPath()),
                StandardCharsets.UTF_8).trim();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** The value of TU_DEBUG for this driver on this device, or null. */
    String turnipFlags() {
        return turnip ? DriverPackage.turnipFlags(gpuModel()) : null;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("gpu_driver", Context.MODE_PRIVATE);
    }

    static Choice choice(Context context) {
        SharedPreferences preferences = preferences(context);
        if (!turnipSupported() || preferences.getBoolean(KEY_SYSTEM, false)) return Choice.SYSTEM;
        return preferences.getBoolean(KEY_OWN, false) && own(context) != null ? Choice.OWN : Choice.BUNDLED;
    }

    static void choose(Context context, Choice choice) {
        preferences(context).edit().putBoolean(KEY_SYSTEM, choice == Choice.SYSTEM)
            .putBoolean(KEY_OWN, choice == Choice.OWN).apply();
    }

    /** The driver to load, or null when the system driver is to be used. */
    static GpuDriver selected(Context context) {
        Choice choice = choice(context);
        if (choice == Choice.SYSTEM) return null;
        return choice == Choice.OWN ? own(context) : bundled(context);
    }

    private static File root(Context context) {
        return new File(context.getFilesDir(), "gpu_driver");
    }

    /** The driver the player added, or null. */
    static GpuDriver own(Context context) {
        File directory = new File(root(context), OWN);
        if (!new File(directory, DriverPackage.META).isFile()) return null;
        try {
            return read(directory, true);
        } catch (IOException | JSONException | RuntimeException e) {
            Log.w("xiii", "the added driver cannot be used", e);
            return null;
        }
    }

    /** Checks the package and puts it in the place of the one added before, which stays if this fails. */
    static void add(Context context, InputStream input) throws IOException {
        File part = new File(root(context), OWN + ".part");
        DriverPackage.delete(part);
        try {
            String text = DriverPackage.unpack(input, part);
            JSONObject meta = new JSONObject(text);
            DriverPackage.checkLibrary(part, meta.getString("libraryName").trim());
            if (meta.optInt("minApi", 0) > Build.VERSION.SDK_INT) {
                throw new DriverPackage.BadPackage("needs Android API " + meta.optInt("minApi"));
            }
            DriverPackage.writeMeta(part, text);
            File directory = new File(root(context), OWN);
            DriverPackage.delete(directory);
            if (!part.renameTo(directory)) throw new IOException("cannot rename " + part);
        } catch (JSONException e) {
            throw new DriverPackage.BadPackage("meta.json: " + e.getMessage());
        } finally {
            DriverPackage.delete(part);
        }
    }

    /** At once on disk: the next moment may be a crash. */
    static void setTrying(Context context, boolean trying) {
        preferences(context).edit().putBoolean(KEY_TRYING, trying).commit();
    }

    /** Whether the game did not start with the player's driver last time. Then the bundled one is chosen. */
    static boolean takeFailure(Context context) {
        if (!preferences(context).getBoolean(KEY_TRYING, false)) return false;
        setTrying(context, false);
        if (choice(context) != Choice.OWN) return false;
        choose(context, Choice.BUNDLED);
        return true;
    }

    private static GpuDriver read(File directory, boolean own) throws IOException, JSONException {
        String json = new String(Files.readAllBytes(new File(directory, DriverPackage.META).toPath()),
            StandardCharsets.UTF_8);
        GpuDriver driver = new GpuDriver(directory, new JSONObject(json), own);
        DriverPackage.checkLibrary(directory, driver.library);
        return driver;
    }

    /** The unpacked bundled driver, or null if that fails. */
    static GpuDriver bundled(Context context) {
        // A new app version may carry a new driver: one directory per install.
        File root = root(context);
        try {
            long installed = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            File directory = new File(root, Long.toString(installed));
            if (!new File(directory, DriverPackage.META).isFile()) {
                // meta.json is written last, so a partial unpack is redone.
                DriverPackage.writeMeta(directory,
                    DriverPackage.unpack(context.getAssets().open(ASSET), directory));
            }
            GpuDriver driver = read(directory, false);
            deleteOthers(root, directory);
            return driver;
        } catch (Exception e) {
            Log.e("xiii", "bundled Turnip unavailable, using the system driver", e);
            return null;
        }
    }

    /** The copies earlier installs unpacked: about 14 MB each. */
    private static void deleteOthers(File root, File keep) {
        File[] copies = root.listFiles(File::isDirectory);
        if (copies == null) return;
        for (File copy : copies) {
            if (!copy.equals(keep) && !copy.getName().startsWith(OWN)) DriverPackage.delete(copy);
        }
    }
}
