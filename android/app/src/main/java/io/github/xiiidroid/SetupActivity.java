package io.github.xiiidroid;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The first start: takes the player's three discs, then shows how SetupService gets on. */
public final class SetupActivity extends ScreenActivity {
    private static final int PICK_DISCS = 1;
    private static final int WARNING = 0xFFFFD278;
    private static final int DIM = 0xFF7D98B5;

    private enum Disc { MISSING, CHECKING, READY, WRONG }

    private final Disc[] discs = { Disc.MISSING, Disc.MISSING, Disc.MISSING };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService checks = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::refresh;
    private LinearLayout column;
    private Button button;
    /** What the column shows now: made again only when that changes. */
    private String shown = "";
    private View fill;
    private TextView[] steps;
    /** Why a chosen file was not taken. */
    private String note;
    private boolean checking;
    /** The failure after which the files were looked at again. */
    private SetupService.State checkedAfter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Logs.installCrashHandler(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Shapes.NIGHT);
        ImageView picture = new ImageView(this);
        Bitmap own = StartPicture.load(this);
        if (own != null) picture.setImageBitmap(own);
        else picture.setImageResource(R.drawable.start_scene);
        picture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> StartPicture.fill(picture, r - l, b - t));
        root.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[] { 0xEE051426, 0xD0051426, 0x80051426, 0x00051426 }));
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        column.setPadding(0, dp(12), 0, dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFocusable(false);
        scroll.addView(column);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(dp(410), MATCH);
        place.leftMargin = dp(44);
        root.addView(scroll, place);
        setContentView(root);

        if (SetupService.running() || SetupService.state.stage == SetupService.Stage.DONE) return;
        if (!SetupService.discsNeeded(this)) return;
        checkedAfter = SetupService.state;
        checkKept();
    }

    /** Looks at the files chosen earlier: they may have been moved since. */
    private void checkKept() {
        List<Uri> kept = new ArrayList<>();
        for (int number = 1; number <= DiscImage.DISCS; ++number) {
            Uri uri = Discs.chosen(this, number);
            if (uri != null) kept.add(uri);
        }
        if (!kept.isEmpty()) check(kept, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        SetupService.State state = SetupService.state;
        boolean ready = true;
        for (Disc disc : discs) ready &= disc == Disc.READY;
        // Everything needed is there: carry on, or build again after an update of the app.
        if (state.stage == SetupService.Stage.IDLE && SetupService.needed(this)
            && (ready || !SetupService.discsNeeded(this))) {
            SetupService.start(this);
        }
        refresh();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        checks.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        handler.removeCallbacks(refresh);
        SetupService.State state = SetupService.state;
        boolean running = SetupService.running();
        if (state.stage == SetupService.Stage.FAILED && state.discs && state != checkedAfter && !checking) {
            checkedAfter = state;
            java.util.Arrays.fill(discs, Disc.MISSING);
            checkKept();
        }
        if (running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (state.stage == SetupService.Stage.DONE || !running && !SetupService.needed(this)) {
            showDone();
        } else if (running || state.stage == SetupService.Stage.FAILED && !state.discs) {
            showProgress(state);
        } else {
            showDiscs(state);
        }
        if (running) handler.postDelayed(refresh, 500);
    }

    /** False when the page is there already. */
    private boolean page(String what, int title, int text) {
        if (shown.equals(what)) return false;
        shown = what;
        column.removeAllViews();
        ImageView name = new ImageView(this);
        name.setImageResource(R.drawable.title);
        name.setContentDescription(getString(R.string.title));
        column.addView(name, new LinearLayout.LayoutParams(dp(150), dp(70)));
        TextView heading = text(title, 23, Shapes.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPadding(0, dp(16), 0, dp(6));
        column.addView(heading);
        column.addView(text(text, 14, Shapes.SOFT_TEXT));
        return true;
    }

    private void bigButton(CharSequence label, View.OnClickListener action) {
        button = button(R.string.start, 17, true, action);
        button.setText(label);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        // The only thing to press on these pages, so it is always lit.
        button.setFocusableInTouchMode(true);
        button.setBackground(Shapes.lit(getResources().getDisplayMetrics().density));
        button.setTextColor(Shapes.INK);
        column.addView(button, row(54, 16));
        button.requestFocus();
    }

    private void small(CharSequence value, boolean warning) {
        TextView view = text(0, 12.5f, warning ? WARNING : Shapes.SOFT_TEXT);
        view.setText(value);
        view.setPadding(0, dp(13), 0, 0);
        column.addView(view);
    }

    private void showDiscs(SetupService.State state) {
        int wrong = 0;
        for (int i = 0; i < discs.length; ++i) if (discs[i] == Disc.WRONG && wrong == 0) wrong = i + 1;
        String problem = note != null ? note : state.stage == SetupService.Stage.FAILED ? state.problem : null;
        if (!page("discs" + java.util.Arrays.toString(discs) + problem, R.string.setup_discs, R.string.setup_discs_text)) return;
        for (int i = 0; i < discs.length; ++i) {
            Disc disc = discs[i];
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(16), 0, dp(16), 0);
            line.setBackground(new Shapes.Plate(dp(13), dp(1.2f), Shapes.LINE, 0xF00A1A32, 0xF00A1A32));
            TextView name = text(0, 14, Shapes.TEXT);
            name.setText(getString(R.string.setup_disc, i + 1));
            mark(name, disc == Disc.READY ? Shapes.ACCENT : disc == Disc.WRONG ? WARNING : 0);
            line.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
            line.addView(text(disc == Disc.READY ? R.string.setup_disc_ready : disc == Disc.WRONG ? R.string.setup_disc_wrong
                : disc == Disc.CHECKING ? R.string.setup_disc_checking : R.string.setup_disc_missing,
                13, disc == Disc.WRONG ? WARNING : Shapes.SOFT_TEXT));
            column.addView(line, row(44, i == 0 ? 14 : 9));
        }
        bigButton(wrong == 0 ? getString(R.string.setup_choose) : getString(R.string.setup_choose_again, wrong), v -> pick());
        if (problem != null) small(problem, true);
        else small(getString(R.string.setup_needs), false);
    }

    private void mark(TextView view, int core) {
        view.setCompoundDrawablePadding(dp(12));
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(
            Shapes.step(getResources().getDisplayMetrics().density, core), null, null, null);
    }

    private void showProgress(SetupService.State state) {
        boolean failed = state.stage == SetupService.Stage.FAILED;
        if (page(failed ? "failed" + state.problem : "progress",
                failed ? R.string.setup_stopped : R.string.setup_title, R.string.setup_text)) {
            FrameLayout track = new FrameLayout(this);
            track.setBackgroundColor(0xFF17324F);
            fill = new View(this);
            fill.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { Shapes.ICE_END, Shapes.ICE }));
            fill.setPivotX(0);
            track.addView(fill, new FrameLayout.LayoutParams(MATCH, MATCH));
            LinearLayout.LayoutParams bar = row(8, 18);
            bar.bottomMargin = dp(8);
            column.addView(track, bar);
            int[] labels = { R.string.setup_copy, R.string.setup_translate, R.string.setup_build };
            steps = new TextView[labels.length];
            for (int i = 0; i < labels.length; ++i) {
                steps[i] = text(labels[i], 14, Shapes.TEXT);
                steps[i].setGravity(Gravity.CENTER_VERTICAL);
                column.addView(steps[i], row(32, 0));
            }
            if (failed) {
                small(state.problem, true);
                bigButton(getString(R.string.setup_again), v -> {
                    SetupService.start(this);
                    refresh();
                });
            } else {
                small(getString(R.string.setup_carries_on), false);
            }
        }
        fill.setScaleX(state.fraction);
        int at = state.fraction < SetupService.COPIED ? 0 : state.total == 0 ? 1 : 2;
        for (int i = 0; i < steps.length; ++i) {
            steps[i].setTextColor(i > at ? DIM : Shapes.TEXT);
            mark(steps[i], i < at ? Shapes.ACCENT : 0);
        }
        if (state.total != 0) steps[2].setText(getString(R.string.setup_build_count, state.done, state.total));
    }

    private void showDone() {
        if (!page("done", R.string.setup_done, R.string.setup_done_text)) return;
        bigButton(getString(R.string.start), v -> play());
    }

    private void play() {
        startActivity(new Intent(this, RuntimeActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    // The button says "Press Start", so the gamepad's Start has to do it too.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_START && shown.equals("done")) {
            if (event.getAction() == KeyEvent.ACTION_UP) play();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void pick() {
        if (checking) return;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            // The picker's own Downloads shortcut hides files copied over a cable; the storage's folder shows them.
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:" + Environment.DIRECTORY_DOWNLOADS));
        try {
            startActivityForResult(pick, PICK_DISCS);
        } catch (android.content.ActivityNotFoundException e) {
            note = getString(R.string.setup_no_picker);
            refresh();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_DISCS || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); ++i) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (!uris.isEmpty()) check(uris, true);
    }

    /** Reads what the files are; with all three discs there, the setup starts by itself. */
    private void check(List<Uri> uris, boolean chosen) {
        checking = true;
        note = null;
        for (int i = 0; i < discs.length; ++i) if (discs[i] != Disc.READY) discs[i] = Disc.CHECKING;
        refresh();
        checks.execute(() -> {
            Disc[] found = new Disc[discs.length];
            String problem = null;
            for (Uri uri : uris) {
                try (Discs.Opened disc = new Discs.Opened(this, uri)) {
                    if (!disc.image.isTheGame()) throw new DiscImage.BadDisc(getString(R.string.setup_other_game));
                    int index = disc.image.number - 1;
                    if (disc.image.isSupported()) {
                        if (chosen) Discs.keep(this, index + 1, uri);
                        found[index] = Disc.READY;
                    } else if (found[index] == null) {
                        found[index] = Disc.WRONG;
                    }
                } catch (IOException | RuntimeException e) {
                    Log.w("xiii", "cannot use " + uri, e);
                    if (chosen) problem = getString(R.string.setup_bad_file, name(uri));
                }
            }
            String why = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                checking = false;
                note = why;
                boolean all = true;
                for (int i = 0; i < discs.length; ++i) {
                    if (discs[i] != Disc.READY) discs[i] = found[i] == null ? Disc.MISSING : found[i];
                    all &= discs[i] == Disc.READY;
                }
                // Not after a failure, before the player has done something about it.
                if (all && (chosen || SetupService.state.stage == SetupService.Stage.IDLE)) SetupService.start(this);
                refresh();
            });
        });
    }

    private String name(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) return cursor.getString(0);
        } catch (RuntimeException e) {
            Log.w("xiii", "no name for " + uri, e);
        }
        return String.valueOf(uri.getLastPathSegment());
    }
}
