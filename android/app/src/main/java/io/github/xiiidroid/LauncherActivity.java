package io.github.xiiidroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The start screen: picture, start button, options. Works with a gamepad and by touch. */
public final class LauncherActivity extends ScreenActivity {
    private static final int PICK_PICTURE = 1;
    private static final int SAVE_BACKUP = 2;
    private static final int PICK_BACKUP = 3;
    private static final int SAVE_LOGS = 4;
    private static final int PICK_DRIVER = 5;
    private static final int PICK_PHOTOS = 6;
    /** Who a picture shows, as the album stores it; R.array.photo_people has the same order. */
    private static final String[] PEOPLE = {
        "Lightning", "Sazh", "Snow", "Vanille", "Hope", "Fang", "Serah", "Story", "Places" };

    /** Saves or logs are being copied. Static: the screen may be closed and opened again meanwhile. */
    private static volatile boolean copying;

    private ImageView picture;
    private View shade;
    private LinearLayout menu;
    private View title;
    private TextView status;
    private TextView notice;
    private Button start;
    private Button options;
    private View panel;
    private View panelFirst;
    private Button reset;
    private RadioGroup drivers;
    private RadioButton ownDriver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Logs.installCrashHandler(this);
        if (SetupService.needed(this)) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Shapes.NIGHT);

        picture = new ImageView(this);
        picture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> StartPicture.fill(picture, r - l, b - t));
        root.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH));
        shade = new View(this);
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));

        menu = buildMenu();
        root.addView(menu, new FrameLayout.LayoutParams(dp(316), WRAP));
        panel = buildPanel();
        panel.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        if (GpuDriver.takeFailure(this)) {
            showDriver();
            say(R.string.driver_failed);
        }
        showPicture();
        // One short entrance, then nothing moves: a still screen costs no GPU work and no heat.
        picture.setAlpha(0f);
        picture.animate().alpha(1f).setDuration(500);
        menu.setTranslationY(dp(10));
        menu.animate().translationY(0).setDuration(500).setInterpolator(new DecelerateInterpolator());
    }

    private LinearLayout buildMenu() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(dp(8), dp(8), dp(8), dp(8));

        boolean two = SecondScreen.available(this);
        // The extra button needs room: on a low screen the title and the gaps give some up.
        boolean low = two && getResources().getConfiguration().screenHeightDp < 400;
        int gap = low ? 8 : 12;

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        ImageView name = new ImageView(this);
        name.setImageResource(R.drawable.title);
        name.setContentDescription(getString(R.string.title));
        name.setAdjustViewBounds(true);
        heading.addView(name, new LinearLayout.LayoutParams(WRAP, low ? dp(58) : WRAP));
        TextView subtitle = text(R.string.subtitle, 14.5f, Shapes.SOFT_TEXT);
        subtitle.setLetterSpacing(.66f);
        subtitle.setPadding(dp(3), dp(low ? 4 : 7), 0, dp(low ? 10 : 22));
        heading.addView(subtitle);
        title = heading;
        column.addView(heading);

        start = button(R.string.start, 17, true, v -> startGame());
        start.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        start.setLetterSpacing(.2f);
        // Lit from the first moment, so that the first D-pad press already moves on to the options.
        start.setFocusableInTouchMode(true);
        column.addView(start, row(54, 0));
        options = button(R.string.options, 14, false, v -> openPanel(true));
        column.addView(options, row(42, gap));
        if (two) {
            Button dual = button(0, 14, false, null);
            dual.setText(dualLabel());
            dual.setOnClickListener(v -> {
                StartPicture.preferences(this).edit().putBoolean(SecondScreen.KEY, !SecondScreen.wanted(this)).apply();
                dual.setText(dualLabel());
            });
            column.addView(dual, row(42, gap));
        }

        status = text(R.string.game_ok, 13, Shapes.TEXT);
        status.setCompoundDrawablePadding(dp(8));
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(WRAP, WRAP);
        under.topMargin = dp(gap);
        column.addView(status, under);
        notice = text(R.string.unofficial, 10, Shapes.SOFT_TEXT);
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(WRAP, WRAP);
        last.topMargin = dp(4);
        column.addView(notice, last);
        return column;
    }

    private int dualLabel() {
        return SecondScreen.wanted(this) ? R.string.dual_on : R.string.dual_off;
    }

    private View buildPanel() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(28), dp(14), dp(28), dp(16));

        list.addView(heading(R.string.picture_title));
        Button choose = button(R.string.picture_choose, 14, false, v -> pickPicture());
        panelFirst = choose;
        list.addView(choose, row(42, 6));
        reset = button(R.string.picture_reset, 14, false, v -> {
            StartPicture.file(this).delete();
            showPicture();
            panelFirst.requestFocus();
        });
        list.addView(reset, row(42, 8));
        CheckBox side = new CheckBox(this);
        side.setText(R.string.picture_side);
        dress(side);
        side.setChecked(StartPicture.buttonsOnRight(this));
        side.setOnCheckedChangeListener((view, right) -> {
            StartPicture.preferences(this).edit().putBoolean("buttons_right", right).apply();
            showPicture();
        });
        list.addView(side, row(34, 6));

        list.addView(heading(R.string.fps_title));
        RadioGroup rates = new RadioGroup(this);
        RadioButton sixty = radio(R.string.fps_60);
        RadioButton thirty = radio(R.string.fps_30);
        rates.addView(sixty, row(34, 0));
        rates.addView(thirty, row(34, 0));
        rates.check((sixty(this) ? sixty : thirty).getId());
        rates.setOnCheckedChangeListener((group, id) ->
            StartPicture.preferences(this).edit().putBoolean("fps_60", id == sixty.getId()).apply());
        list.addView(rates);

        list.addView(heading(R.string.graphics_title));
        RadioGroup qualities = new RadioGroup(this);
        GraphicsQuality now = GraphicsQuality.of(StartPicture.preferences(this).getString(GraphicsQuality.KEY, null));
        int[] labels = { R.string.graphics_lighter, R.string.graphics_standard, R.string.graphics_sharper,
            R.string.graphics_double };
        for (GraphicsQuality quality : GraphicsQuality.values()) {
            RadioButton choice = radio(labels[quality.ordinal()]);
            choice.setTag(quality);
            qualities.addView(choice, row(34, 0));
            if (quality == now) qualities.check(choice.getId());
        }
        qualities.setOnCheckedChangeListener((group, id) -> StartPicture.preferences(this).edit()
            .putString(GraphicsQuality.KEY, ((GraphicsQuality) group.findViewById(id).getTag()).name()).apply());
        list.addView(qualities);
        list.addView(text(R.string.graphics_note, 11, Shapes.SOFT_TEXT));

        list.addView(heading(R.string.language_title));
        RadioGroup languages = new RadioGroup(this);
        for (GameLanguage language : GameLanguage.values()) {
            RadioButton choice = radio(0);
            choice.setText(language.label);
            choice.setTag(language);
            languages.addView(choice, row(34, 0));
            if (language == GameLanguage.selected(this)) languages.check(choice.getId());
        }
        languages.setOnCheckedChangeListener((group, id) ->
            GameLanguage.select(this, (GameLanguage) group.findViewById(id).getTag()));
        list.addView(languages);
        list.addView(text(R.string.language_note, 11, Shapes.SOFT_TEXT));

        if (GpuDriver.turnipSupported()) {
            list.addView(heading(R.string.driver_title));
            drivers = new RadioGroup(this);
            RadioButton turnip = radio(R.string.driver_turnip);
            RadioButton system = radio(R.string.driver_system);
            ownDriver = radio(0);
            turnip.setTag(GpuDriver.Choice.BUNDLED);
            system.setTag(GpuDriver.Choice.SYSTEM);
            ownDriver.setTag(GpuDriver.Choice.OWN);
            drivers.addView(turnip, row(34, 0));
            drivers.addView(system, row(34, 0));
            ownDriver.setSingleLine(true);
            ownDriver.setEllipsize(android.text.TextUtils.TruncateAt.END);
            drivers.addView(ownDriver, row(34, 0));
            showDriver();
            drivers.setOnCheckedChangeListener((group, id) ->
                GpuDriver.choose(this, (GpuDriver.Choice) group.findViewById(id).getTag()));
            list.addView(drivers);
            list.addView(button(R.string.driver_add, 14, false, v -> pickFile(PICK_DRIVER)), row(42, 6));
            list.addView(text(R.string.driver_note, 11, Shapes.SOFT_TEXT));
        }
        list.addView(heading(R.string.saves_title));
        LinearLayout saves = new LinearLayout(this);
        saves.addView(button(R.string.saves_backup, 14, false, v -> backUp()), new LinearLayout.LayoutParams(0, MATCH, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, MATCH, 1);
        second.leftMargin = dp(8);
        saves.addView(button(R.string.saves_restore, 14, false, v -> pickFile(PICK_BACKUP)), second);
        list.addView(saves, row(42, 6));

        list.addView(heading(R.string.photos_title));
        list.addView(button(R.string.photos_add, 14, false, v -> pickPhotos()), row(42, 6));

        list.addView(heading(R.string.report_title));
        list.addView(button(R.string.report_logs, 14, false, v -> create(SAVE_LOGS, "logs")), row(42, 6));

        list.addView(heading(R.string.folders_title));
        TextView folders = text(0, 11, Shapes.SOFT_TEXT);
        folders.setText(getString(R.string.folders, gameDir(this).getAbsolutePath(),
            Logs.directory(this).getAbsolutePath(), userDir(this).getAbsolutePath(), version()));
        list.addView(folders);
        list.addView(button(R.string.back, 14, false, v -> openPanel(false)), row(42, 12));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        scroll.setBackground(new Shapes.Plate(dp(25), dp(1.2f), Shapes.LINE, 0xF5071226, 0xF5071226));
        FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(0x6B030C1C);
        cover.setClickable(true);
        cover.setOnClickListener(v -> openPanel(false));
        cover.setFocusable(false);
        FrameLayout.LayoutParams centre = new FrameLayout.LayoutParams(dp(460), WRAP, Gravity.CENTER);
        centre.topMargin = centre.bottomMargin = dp(12);
        cover.addView(scroll, centre);
        return cover;
    }

    private void openPanel(boolean open) {
        panel.setVisibility(open ? View.VISIBLE : View.GONE);
        // Otherwise the D-pad wanders off to the buttons underneath.
        menu.setDescendantFocusability(open ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        (open ? panelFirst : options).requestFocus();
    }

    private boolean panelOpen() {
        return panel.getVisibility() == View.VISIBLE;
    }

    private void showPicture() {
        Bitmap own = StartPicture.load(this);
        if (own != null) picture.setImageBitmap(own);
        else picture.setImageResource(R.drawable.start_scene);
        StartPicture.fill(picture, picture.getWidth(), picture.getHeight());
        boolean right = StartPicture.buttonsOnRight(this);
        // The player's picture is shown as it is; the name keeps its place so that nothing moves.
        title.setVisibility(own == null ? View.VISIBLE : View.INVISIBLE);
        reset.setVisibility(own == null ? View.GONE : View.VISIBLE);
        shade.setVisibility(own == null ? View.VISIBLE : View.GONE);
        // The world is on the right of the scene; it changes sides with the buttons.
        picture.setScaleX(own == null && right ? -1f : 1f);
        // On the player's picture the small texts need something dark behind them.
        for (TextView small : new TextView[] { status, notice }) {
            small.setBackground(own == null ? null : new Shapes.Plate(dp(7), 0, 0, 0xC0051426, 0xC0051426));
            small.setPadding(dp(own == null ? 3 : 10), dp(5), dp(own == null ? 3 : 10), dp(5));
        }
        GradientDrawable dark = new GradientDrawable(right ? GradientDrawable.Orientation.RIGHT_LEFT
            : GradientDrawable.Orientation.LEFT_RIGHT, new int[] { 0xDB051426, 0x99051426, 0x00051426, 0x00051426 });
        shade.setBackground(dark);
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) menu.getLayoutParams();
        place.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.RIGHT : Gravity.LEFT);
        place.leftMargin = place.rightMargin = dp(40);
        menu.setLayoutParams(place);
    }

    private void pickPicture() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try {
            startActivityForResult(pick, PICK_PICTURE);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, R.string.picture_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_PHOTOS) {
            if (result == RESULT_OK && data != null) askWho(data);
            return;
        }
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) return;
        if (request == PICK_BACKUP) confirmRestore(uri);
        else if (request == PICK_DRIVER) addDriver(uri);
        else if (request == SAVE_BACKUP || request == SAVE_LOGS) write(uri, request == SAVE_BACKUP);
        if (request != PICK_PICTURE) return;
        new Thread(() -> {
            boolean saved = false;
            try {
                StartPicture.choose(this, uri);
                saved = true;
            } catch (IOException | RuntimeException e) {
                Log.w("xiii", "cannot use the chosen picture", e);
            }
            boolean ok = saved;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (ok) showPicture();
                else Toast.makeText(this, R.string.picture_failed, Toast.LENGTH_LONG).show();
            });
        }, "start picture").start();
    }

    private void pickPhotos() {
        if (copying) return;
        ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK_PHOTOS);
    }

    private void askWho(Intent data) {
        List<Uri> pictures = new ArrayList<>();
        ClipData many = data.getClipData();
        if (many != null) for (int i = 0; i < many.getItemCount(); ++i) pictures.add(many.getItemAt(i).getUri());
        else if (data.getData() != null) pictures.add(data.getData());
        if (pictures.isEmpty()) return;
        boolean[] chosen = new boolean[PEOPLE.length];
        new AlertDialog.Builder(this).setTitle(R.string.photos_who)
            .setMultiChoiceItems(R.array.photo_people, chosen, (dialog, which, on) -> chosen[which] = on)
            .setPositiveButton(R.string.photos_import, (dialog, which) -> {
                Set<String> tags = new LinkedHashSet<>();
                for (int i = 0; i < PEOPLE.length; ++i) if (chosen[i]) tags.add(PEOPLE[i]);
                addPhotos(pictures, tags);
            })
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void addPhotos(List<Uri> pictures, Set<String> tags) {
        if (copying) return;
        copying = true;
        Context app = getApplicationContext();
        new Thread(() -> {
            int added = 0;
            try {
                Album album = new Album(app);
                for (Uri uri : pictures) {
                    try (InputStream input = app.getContentResolver().openInputStream(uri)) {
                        if (input == null) throw new IOException("cannot read " + uri);
                        album.add(input, tags);
                        ++added;
                    } catch (IOException | RuntimeException e) {
                        Log.w("xiii", "cannot add a picture", e);
                    }
                }
            } finally {
                copying = false;
            }
            String message = app.getString(R.string.photos_added, added, pictures.size());
            runOnUiThread(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
        }, "add pictures").start();
    }

    private void backUp() {
        if (Backup.hasSaves(userDir(this)) || Backup.hasPictures(Album.directory(this))) create(SAVE_BACKUP, "saves");
        else say(R.string.saves_none);
    }

    /** The player chooses where the .zip goes, so the app needs no access to other files. */
    private void create(int request, String what) {
        if (copying) return;
        String name = "xiii-droid-" + what + "-" + time() + ".zip";
        ask(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE, name), request);
    }

    private void pickFile(int request) {
        if (copying) return;
        // Some file managers do not know a .zip by its type.
        ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), request);
    }

    private void ask(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
        } catch (android.content.ActivityNotFoundException e) {
            say(R.string.setup_no_picker);
        }
    }

    private void write(Uri uri, boolean saves) {
        copy(saves ? R.string.saves_backup_done : R.string.report_done, saves ? R.string.saves_backup_failed : R.string.report_failed, () -> {
            try {
                OutputStream output = getContentResolver().openOutputStream(uri);
                if (output == null) throw new IOException("cannot write " + uri);
                if (saves) Backup.saves(userDir(this), Album.directory(this), output);
                else Backup.logs(Logs.directory(this), "XIII Droid " + version() + ", " + Logs.device() + "\n", output);
            } catch (IOException | RuntimeException e) {
                // Half a file must not look like a backup.
                try {
                    DocumentsContract.deleteDocument(getContentResolver(), uri);
                } catch (IOException | RuntimeException ignored) {
                    // The message says that it failed.
                }
                throw e;
            }
        });
    }

    private void confirmRestore(Uri uri) {
        new AlertDialog.Builder(this).setTitle(R.string.saves_restore_title).setMessage(R.string.saves_restore_text)
            .setPositiveButton(R.string.saves_restore, (dialog, which) -> restore(uri))
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void restore(Uri uri) {
        copy(R.string.saves_restore_done, R.string.saves_restore_failed, () -> {
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("cannot read " + uri);
                File user = userDir(this);
                Backup.restore(input, user, new File(user.getParentFile(), "user.before-" + time()),
                    Album.directory(this));
            }
        });
    }

    /** Checks the player's driver and chooses it. */
    private void addDriver(Uri uri) {
        copy(R.string.driver_added, R.string.driver_bad, () -> {
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("cannot read " + uri);
                GpuDriver.add(getApplicationContext(), input);
            }
            GpuDriver.choose(this, GpuDriver.Choice.OWN);
            runOnUiThread(this::showDriver);
        });
    }

    /** Marks the chosen driver; the player's own one is only listed when there is one. */
    private void showDriver() {
        if (drivers == null) return;
        GpuDriver own = GpuDriver.own(this);
        ownDriver.setVisibility(own == null ? View.GONE : View.VISIBLE);
        if (own != null) ownDriver.setText(getString(R.string.driver_own, own.name));
        drivers.check(drivers.findViewWithTag(GpuDriver.choice(this)).getId());
    }

    private interface Work {
        void run() throws IOException;
    }

    private void copy(int done, int failed, Work work) {
        if (copying) return;
        copying = true;
        new Thread(() -> {
            int message = failed;
            try {
                work.run();
                message = done;
            } catch (Backup.BadBackup e) {
                Log.w("xiii", "backup", e);
                message = R.string.saves_bad;
            } catch (IOException | RuntimeException e) {
                Log.w("xiii", "backup", e);
            } finally {
                copying = false;
            }
            int result = message;
            runOnUiThread(() -> say(result));
        }, "backup").start();
    }

    private void say(int message) {
        Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show();
    }

    private static String time() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.ROOT));
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    /** 60 frames a second unless the player chose the console's 30 in the options. */
    static boolean sixty(Activity activity) {
        return StartPicture.preferences(activity).getBoolean("fps_60", true);
    }

    static File gameDir(Context context) {
        return new File(Logs.root(context), "game");
    }

    /** The saves. */
    static File userDir(Context context) {
        return new File(Logs.root(context), "user");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        // Folders made by the app are readable by it after "adb push" or a USB copy.
        File game = gameDir(this);
        new File(game, "white_data").mkdirs();
        for (int disc = 1; disc <= 3; ++disc) new File(game, "_discs/" + disc + "/white_data").mkdirs();
        String problem = GameCheck.problem(game);
        status.setText(problem == null ? getString(R.string.game_ok) : problem);
        int color = problem == null ? Shapes.TEXT : Color.rgb(255, 210, 120);
        status.setTextColor(color);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(
            Shapes.mark(getResources().getDisplayMetrics().density, problem == null ? Shapes.ACCENT : color), null, null, null);
        start.setEnabled(problem == null);
        start.setAlpha(problem == null ? 1f : .45f);
        if (!panelOpen()) (problem == null ? start : options).requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_START && !panelOpen()) {
            if (event.getAction() == KeyEvent.ACTION_UP && start.isEnabled()) startGame();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (panelOpen()) openPanel(false);
        else super.onBackPressed();
    }

    private void startGame() {
        // Not while the saves are being read or replaced.
        if (copying) {
            say(R.string.saves_wait);
            return;
        }
        if (GameCheck.problem(gameDir(this)) != null) {
            recreate();
            return;
        }
        startActivity(new Intent(this, RuntimeActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private View heading(int value) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(9), 0, dp(2));
        TextView view = text(value, 11, Shapes.ACCENT);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setAllCaps(true);
        view.setLetterSpacing(.16f);
        line.addView(view);
        View rule = new View(this);
        rule.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[] { Shapes.LINE, Shapes.LINE & 0xFFFFFF }));
        LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(0, dp(1), 1);
        rest.leftMargin = dp(9);
        line.addView(rule, rest);
        return line;
    }

    private RadioButton radio(int label) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        if (label != 0) button.setText(label);
        dress(button);
        return button;
    }

    private void dress(CompoundButton button) {
        float density = getResources().getDisplayMetrics().density;
        button.setTextSize(14);
        button.setTextColor(Shapes.TEXT);
        button.setButtonDrawable(new InsetDrawable(Shapes.check(density), dp(8), 0, 0, 0));
        button.setBackground(Shapes.row(density));
        button.setPadding(dp(10), 0, dp(8), 0);
    }
}
