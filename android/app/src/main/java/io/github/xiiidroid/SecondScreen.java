// Adapted from ff13-lr-recomp's CompanionScreen (GPL-3.0).
package io.github.xiiidroid;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * The second screen of devices such as the AYN Thor: a window on it while the game is in front.
 * It never takes the focus (FLAG_NOT_FOCUSABLE). There is one focus for all screens, so a touch on
 * the second one would otherwise take the controller away from the game.
 */
final class SecondScreen implements DisplayManager.DisplayListener {
    static final String KEY = "dual_screen";
    private static final long POLL_MS = 100;

    private final Activity activity;
    private final DisplayManager displays;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CompanionSource source;
    private Presentation window;
    private CompanionView view;
    private Camera camera;
    private boolean resumed;

    /** Where the game's state comes from; the native half of the game, or an example. */
    interface CompanionSource {
        /** See CompanionState; null while there is nothing to tell. */
        String read();

        void shift(int paradigm);

        /** Where the game draws, for photos of it; null if there is none. */
        SurfaceView surface();
    }

    SecondScreen(Activity activity, CompanionSource source) {
        this.activity = activity;
        this.source = source;
        displays = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
    }

    /** Also while that screen is asleep, so that the button does not come and go. */
    static boolean available(Activity activity) {
        DisplayManager displays = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
        return target(activity, displays, true) != null;
    }

    static boolean wanted(Context context) {
        return StartPicture.preferences(context).getBoolean(KEY, false);
    }

    private static Display target(Activity activity, DisplayManager displays, boolean asleep) {
        int own = activity.getWindowManager().getDefaultDisplay().getDisplayId();
        for (Display display : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            int id = display.getDisplayId();
            if (id == Display.DEFAULT_DISPLAY || id == own) continue;
            if (asleep || display.getState() != Display.STATE_OFF) return display;
        }
        return null;
    }

    void resume() {
        resumed = true;
        displays.registerDisplayListener(this, handler);
        update();
    }

    /** The second screen is free again as soon as the player leaves the game. */
    void pause() {
        resumed = false;
        displays.unregisterDisplayListener(this);
        close();
    }

    private void update() {
        Display display = resumed ? target(activity, displays, false) : null;
        if (display == null) {
            close();
            return;
        }
        if (window != null && window.getDisplay().getDisplayId() == display.getDisplayId()) return;
        close();
        Album album = new Album(activity);
        SurfaceView game = source.surface();
        if (game != null) camera = new Camera(game, album);
        view = new CompanionView(activity, new GameFiles(LauncherActivity.gameDir(activity)), GameLanguage.selected(activity).files,
            album, camera == null ? null : camera::take, StartPicture.preferences(activity), source::shift);
        window = new Screen(activity, display, view);
        try {
            window.show();
        } catch (WindowManager.InvalidDisplayException e) {
            Log.w("xiii", "second screen went away", e);
            close();
            return;
        }
        Log.i("xiii", "second screen: display " + display.getDisplayId());
        handler.post(poll);
    }

    private void close() {
        handler.removeCallbacks(poll);
        if (window != null) window.dismiss();
        if (view != null) view.close();
        if (camera != null) camera.close();
        camera = null;
        window = null;
        view = null;
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (view == null) return;
            // Draws only when something changed: a still screen costs next to nothing.
            view.show(CompanionState.parse(source.read()), SystemClock.uptimeMillis());
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override public void onDisplayAdded(int id) { update(); }
    @Override public void onDisplayRemoved(int id) { update(); }
    @Override public void onDisplayChanged(int id) { update(); }

    private static final class Screen extends Presentation {
        private final View content;

        Screen(Context owner, Display display, View content) {
            super(owner, display);
            this.content = content;
        }

        @Override
        @SuppressWarnings("deprecation")
        protected void onCreate(Bundle state) {
            super.onCreate(state);
            Window window = getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            setContentView(content);
        }
    }
}
