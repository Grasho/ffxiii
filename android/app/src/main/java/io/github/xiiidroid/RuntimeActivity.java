// Adapted from ff13-lr-recomp's RuntimeActivity (GPL-3.0; originally Lost Odyssey Recomp).
package io.github.xiiidroid;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import java.io.File;
import org.libsdl.app.SDLActivity;

/** The game. SDL delivers the controller; the native contract is in android/README.md. */
public final class RuntimeActivity extends SDLActivity {
    /** Points the runtime's Vulkan loader at a driver (android/native/driver_loader.cpp). */
    private static native boolean nativeLoadDriver(String hookDir, String driverDir, String library);

    /** What the second screen shows, as CompanionState reads it (src/companion.cpp). */
    private static native String nativeCompanionState();

    /** Asks the game to shift to a paradigm of the deck. */
    private static native void nativeCompanionShift(int paradigm);

    /** Null unless the player turned Dual Screen on. */
    private SecondScreen secondScreen;

    /** The game started with the player's own driver, and it is not known yet whether that works. */
    private volatile boolean tryingDriver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Logs.installCrashHandler(this);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();
        if (SecondScreen.wanted(this)) secondScreen = new SecondScreen(this, new Companion());
    }

    private final class Companion implements SecondScreen.CompanionSource {
        /** For trying out the pictures: shown instead of the game's state while it exists. */
        private final File example = new File(Logs.root(RuntimeActivity.this), "companion.txt");

        @Override
        public String read() {
            try {
                if (example.isFile()) return new String(java.nio.file.Files.readAllBytes(example.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                return nativeCompanionState();
            } catch (java.io.IOException | UnsatisfiedLinkError e) {
                return null;  // The game's library is not loaded yet.
            }
        }

        @Override
        public void shift(int paradigm) {
            try {
                nativeCompanionShift(paradigm);
            } catch (UnsatisfiedLinkError e) {
                Log.w("xiii", "no paradigm shift", e);
            }
        }

        @Override
        public android.view.SurfaceView surface() {
            return mSurface;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (secondScreen != null) secondScreen.resume();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller == null) return;
            controller.hide(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // The native runtime cannot start twice in one process.
        if (isFinishing()) System.exit(0);
    }

    @Override
    protected String[] getLibraries() {
        // Built on this device (GameBuild), or in the APK (own use only).
        return builtHere() ? new String[] { "c++_shared", "SDL3", "rexruntime", "rexgpu-xenos" }
            : new String[] { "c++_shared", "SDL3", "rexruntime", "rexgpu-xenos", "main" };
    }

    private boolean builtHere() {
        return GameBuild.kitId(this) != null;
    }

    @Override
    @android.annotation.SuppressLint("UnsafeDynamicallyLoadedCode")
    public void loadLibraries() {
        super.loadLibraries();
        if (builtHere()) System.load(GameBuild.library(this).getAbsolutePath());
    }

    @Override
    protected String getMainSharedObject() {
        return builtHere() ? GameBuild.library(this).getAbsolutePath() : super.getMainSharedObject();
    }

    private boolean load(GpuDriver driver) {
        String flags = driver.turnipFlags();
        if (flags != null) nativeSetenv("TU_DEBUG", flags);
        try {
            return nativeLoadDriver(getApplicationInfo().nativeLibraryDir + "/",
                driver.directory.getAbsolutePath() + "/", driver.library);
        } catch (UnsatisfiedLinkError e) {
            Log.e("xiii", "libmain.so has no driver loader, using the system driver", e);
            return false;
        }
    }

    private void driverWorks() {
        if (tryingDriver) GpuDriver.setTrying(this, false);
        tryingDriver = false;
    }

    @Override
    protected void onPause() {
        // The player leaves the game: it did not crash.
        driverWorks();
        if (secondScreen != null) secondScreen.pause();
        super.onPause();
    }

    /** Runs on SDL's thread, after the libraries are loaded and before SDL_main. */
    @Override
    protected String[] getArguments() {
        File root = Logs.root(this);
        File logs = Logs.directory(this);
        File user = LauncherActivity.userDir(this);
        File cache = new File(root, "cache");
        File metadata = new File(root, "metadata");
        user.mkdirs();
        cache.mkdirs();
        metadata.mkdirs();

        // The runtime writes its config next to "the executable", which is read-only on Android.
        nativeSetenv("REX_ANDROID_APP_DIR", root.getAbsolutePath() + "/");
        nativeSetenv("MESA_SHADER_CACHE_DIR", new File(getCacheDir(), "mesa_shader_cache").getAbsolutePath());
        nativeSetenv("MESA_SHADER_CACHE_MAX_SIZE", "256M");
        // Mobile Vulkan settings from ff13-lr-recomp. As REX_<CVAR> variables, unknown names are ignored.
        nativeSetenv("REX_VULKAN_SPARSE_SHARED_MEMORY", "false");
        nativeSetenv("REX_VULKAN_ALLOW_PRESENT_MODE_MAILBOX", "false");
        nativeSetenv("REX_VULKAN_ALLOW_PRESENT_MODE_IMMEDIATE", "false");
        nativeSetenv("REX_VULKAN_ALLOW_PRESENT_MODE_FIFO_RELAXED", "false");
        // Screen resolution, edge smoothing, scaling up and texture filtering.
        GraphicsQuality.of(StartPicture.preferences(this).getString(GraphicsQuality.KEY, null)).settings()
            .forEach((setting, value) -> nativeSetenv(setting, value));
        // Copying the results of memexport draws back for the CPU froze the game for 3.5 s where the
        // party jumps across to the next area: 290 draws in one frame, each declaring 32 MB.
        nativeSetenv("REX_READBACK_MEMEXPORT", "false");
        // 5.3 ms each. With the default 8 the sound broke up after battles and saves; the longest
        // stall measured emptied 24.
        nativeSetenv("REX_AUDIO_MAXQFRAMES", "36");
        // The console's 0 * anything = 0. Plain multiplies need less GPU time, but characters' clothes and
        // shadows glitched as they moved.
        nativeSetenv("REX_VULKAN_SHADER_XENOS_MULTIPLY", "true");
        // Together 23% less GPU work per frame at 60 (9.7 to 7.5 million cycles, same spot), no glitches
        // seen in a walk and a battle. Page-state clearing off made characters flash in an early
        // version: only together with VERTEX_REQUEST_ALWAYS, which sends rewritten vertices again.
        nativeSetenv("REX_VULKAN_DIRECT_HOST_RESOLVE_2X", "true");
        nativeSetenv("REX_VULKAN_HOIST_UPLOADS", "true");
        nativeSetenv("REX_VULKAN_VERTEX_REQUEST_ALWAYS", "true");
        nativeSetenv("REX_CLEAR_MEMORY_PAGE_STATE", "false");
        // ff13-lr-recomp also turns off occlusion queries for speed. Not needed here.
        // Logging costs time on the render thread: warnings and errors only.
        nativeSetenv("REX_LOG_LEVEL", "warn");
        nativeSetenv("REX_VULKAN_SLOW_FRAME_MS", "0");
        nativeSetenv("REX_GPU_LOG_WAIT_REG_MEM", "false");
        // Face buttons do what is printed on them (pressing A is A).
        nativeSetenv("REX_GAMEPAD_FACE_BUTTONS_BY_POSITION", "false");

        // src/frame_rate.cpp. 30 is the console's rate.
        nativeSetenv("REX_FFXIII_FPS", LauncherActivity.sixty(this) ? "60" : "30");
        nativeSetenv("REX_USER_LANGUAGE", String.valueOf(GameLanguage.selected(this).id));

        GpuDriver driver = GpuDriver.selected(this);
        String driverName = "system";
        if (driver != null && driver.own) {
            GpuDriver.setTrying(this, true);
            if (load(driver)) {
                driverName = driver.name;
                // Still running after a minute: the driver works.
                new Handler(Looper.getMainLooper()).postDelayed(this::driverWorks, 60_000);
                tryingDriver = true;
            } else {
                // The start screen says so next time.
                driver = GpuDriver.bundled(this);
            }
        }
        if (driver != null && !driver.own && load(driver)) driverName = driver.name;
        Log.i("xiii", Logs.device() + ", GPU driver: " + driverName);

        String[] base = new String[] {
            "--game_data_root=" + LauncherActivity.gameDir(this).getAbsolutePath(),
            "--user_data_root=" + user.getAbsolutePath(),
            "--cache_root=" + cache.getAbsolutePath(),
            "--metadata_root=" + metadata.getAbsolutePath(),
            "--log_file=" + Logs.nativeLog(this).getAbsolutePath(),
            "--gpu_plugin=xenos",
        };
        java.util.ArrayList<String> all = new java.util.ArrayList<>(java.util.Arrays.asList(base));
        // Troubleshooting: one --setting=value or REX_NAME=value per line in <external files>/args.txt.
        File extra = new File(root, "args.txt");
        if (extra.isFile()) {
            try {
                for (String line : java.nio.file.Files.readAllLines(extra.toPath())) {
                    if (line.startsWith("--")) all.add(line.trim());
                    else if (line.startsWith("REX_") && line.contains("=")) {
                        int equals = line.indexOf('=');
                        nativeSetenv(line.substring(0, equals), line.substring(equals + 1).trim());
                    }
                }
            } catch (java.io.IOException e) {
                Log.w("xiii", "could not read args.txt", e);
            }
        }
        return all.toArray(new String[0]);
    }
}
