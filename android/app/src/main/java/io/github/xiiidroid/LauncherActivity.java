package io.github.xiiidroid;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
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

/** The start screen: picture, start button, options. Works with a gamepad and by touch. */
public final class LauncherActivity extends Activity {
    private static final int PICK_PICTURE = 1;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int TEXT = Color.rgb(242, 245, 255);
    private static final int NIGHT = Color.rgb(10, 13, 42);

    private ImageView picture;
    private View shade;
    private LinearLayout menu;
    private View title;
    private TextView status;
    private Button start;
    private Button options;
    private View panel;
    private View panelFirst;
    private Button reset;
    private ObjectAnimator drift;
    private ObjectAnimator glow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Logs.installCrashHandler(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(NIGHT);

        picture = new ImageView(this);
        picture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> StartPicture.fill(picture, r - l, b - t));
        root.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH));
        shade = new View(this);
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));

        menu = buildMenu();
        root.addView(menu, new FrameLayout.LayoutParams(dp(300), WRAP));
        panel = buildPanel();
        panel.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        drift = ObjectAnimator.ofPropertyValuesHolder(picture, PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.045f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.045f));
        repeat(drift, 16000);
        glow = ObjectAnimator.ofFloat(start, View.TRANSLATION_Z, dp(3), dp(14));
        repeat(glow, 1600);
        showPicture();
    }

    private LinearLayout buildMenu() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(dp(8), dp(8), dp(8), dp(8));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(R.string.title, 68, TEXT);
        name.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        name.setLetterSpacing(.16f);
        name.setIncludeFontPadding(false);
        heading.addView(name);
        TextView subtitle = text(R.string.subtitle, 15, Color.rgb(255, 210, 180));
        subtitle.setLetterSpacing(.62f);
        subtitle.setPadding(dp(4), dp(4), 0, dp(22));
        heading.addView(subtitle);
        title = heading;
        column.addView(heading);

        start = button(R.string.start, 17, startShape(), v -> startGame());
        start.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        start.setLetterSpacing(.14f);
        // Lit from the first moment, so that the first D-pad press already moves on to the options.
        start.setFocusableInTouchMode(true);
        if (android.os.Build.VERSION.SDK_INT >= 28) start.setOutlineSpotShadowColor(Color.rgb(72, 196, 192));
        column.addView(start, row(54, 0));
        options = button(R.string.options, 14, plainShape(21), v -> openPanel(true));
        column.addView(options, row(42, 14));

        status = text(R.string.game_ok, 13, TEXT);
        status.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(WRAP, WRAP);
        under.topMargin = dp(14);
        column.addView(status, under);
        TextView notice = text(R.string.unofficial, 10, Color.rgb(213, 220, 245));
        notice.setPadding(dp(14), dp(5), dp(14), dp(5));
        notice.setBackground(pill(Color.argb(120, 10, 13, 42), 10));
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(WRAP, WRAP);
        last.topMargin = dp(10);
        column.addView(notice, last);
        return column;
    }

    private View buildPanel() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(28), dp(20), dp(28), dp(20));

        list.addView(heading(R.string.picture_title));
        Button choose = button(R.string.picture_choose, 14, plainShape(21), v -> pickPicture());
        panelFirst = choose;
        list.addView(choose, row(42, 6));
        reset = button(R.string.picture_reset, 14, plainShape(21), v -> {
            StartPicture.file(this).delete();
            showPicture();
            panelFirst.requestFocus();
        });
        list.addView(reset, row(42, 8));
        CheckBox side = new CheckBox(this);
        side.setText(R.string.picture_side);
        side.setTextColor(TEXT);
        side.setChecked(StartPicture.buttonsOnRight(this));
        side.setOnCheckedChangeListener((view, right) -> {
            StartPicture.preferences(this).edit().putBoolean("buttons_right", right).apply();
            showPicture();
        });
        list.addView(side, row(44, 4));

        list.addView(heading(R.string.fps_title));
        RadioGroup rates = new RadioGroup(this);
        RadioButton thirty = radio(R.string.fps_30);
        RadioButton sixty = radio(R.string.fps_60);
        rates.addView(thirty);
        rates.addView(sixty);
        rates.check((sixty(this) ? sixty : thirty).getId());
        rates.setOnCheckedChangeListener((group, id) ->
            StartPicture.preferences(this).edit().putBoolean("fps_60", id == sixty.getId()).apply());
        list.addView(rates);

        if (GpuDriver.turnipSupported()) {
            list.addView(heading(R.string.driver_title));
            RadioGroup drivers = new RadioGroup(this);
            RadioButton turnip = radio(R.string.driver_turnip);
            RadioButton system = radio(R.string.driver_system);
            drivers.addView(turnip);
            drivers.addView(system);
            drivers.check((GpuDriver.useSystem(this) ? system : turnip).getId());
            drivers.setOnCheckedChangeListener((group, id) -> GpuDriver.setUseSystem(this, id == system.getId()));
            list.addView(drivers);
        }
        list.addView(heading(R.string.folders_title));
        TextView folders = text(0, 11, Color.rgb(200, 208, 238));
        folders.setText(getString(R.string.folders, gameDir(this).getAbsolutePath(), Logs.directory(this).getAbsolutePath()));
        list.addView(folders);
        list.addView(button(R.string.back, 14, plainShape(21), v -> openPanel(false)), row(42, 16));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        scroll.setBackground(pill(Color.argb(244, 18, 22, 58), 20));
        FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(Color.argb(150, 5, 7, 24));
        cover.setClickable(true);
        cover.setOnClickListener(v -> openPanel(false));
        cover.setFocusable(false);
        FrameLayout.LayoutParams centre = new FrameLayout.LayoutParams(dp(460), WRAP, Gravity.CENTER);
        centre.topMargin = centre.bottomMargin = dp(20);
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
        GradientDrawable dark = new GradientDrawable(right ? GradientDrawable.Orientation.RIGHT_LEFT
            : GradientDrawable.Orientation.LEFT_RIGHT, new int[] { 0xE60A0D2A, 0x800A0D2A, 0x000A0D2A, 0x000A0D2A });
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
        Uri uri = request == PICK_PICTURE && result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) return;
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

    /** 60 frames a second chosen in the options; the default is the game's own 30. */
    static boolean sixty(Activity activity) {
        return StartPicture.preferences(activity).getBoolean("fps_60", false);
    }

    static File gameDir(Activity activity) {
        return new File(Logs.root(activity), "game");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Folders made by the app are readable by it after "adb push" or a USB copy.
        File game = gameDir(this);
        new File(game, "white_data").mkdirs();
        for (int disc = 1; disc <= 3; ++disc) new File(game, "_discs/" + disc + "/white_data").mkdirs();
        String problem = GameCheck.problem(game);
        status.setText(problem == null ? getString(R.string.game_ok) : problem);
        status.setTextColor(problem == null ? Color.rgb(143, 240, 207) : Color.rgb(255, 210, 120));
        status.setBackground(pill(Color.argb(problem == null ? 120 : 220, 10, 13, 42), 14));
        start.setEnabled(problem == null);
        start.setAlpha(problem == null ? 1f : .45f);
        if (!panelOpen()) (problem == null ? start : options).requestFocus();
        drift.start();
        if (problem == null) glow.start();
    }

    @Override
    protected void onPause() {
        drift.cancel();
        glow.cancel();
        super.onPause();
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
        if (GameCheck.problem(gameDir(this)) != null) {
            recreate();
            return;
        }
        startActivity(new Intent(this, RuntimeActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static void repeat(ObjectAnimator animator, long milliseconds) {
        animator.setDuration(milliseconds);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
    }

    private LinearLayout.LayoutParams row(int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(height));
        params.topMargin = dp(top);
        return params;
    }

    private TextView text(int value, float sizeSp, int color) {
        TextView view = new TextView(this);
        if (value != 0) view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        return view;
    }

    private TextView heading(int value) {
        TextView view = text(value, 15, Color.rgb(255, 210, 180));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setPadding(0, dp(12), 0, dp(4));
        return view;
    }

    private Button button(int label, float sizeSp, Drawable shape, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(sizeSp);
        view.setTextColor(Color.WHITE);
        view.setBackground(shape);
        view.setStateListAnimator(null);
        view.setOnClickListener(action);
        return view;
    }

    private RadioButton radio(int label) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        button.setText(label);
        button.setTextColor(TEXT);
        button.setMinHeight(dp(40));
        return button;
    }

    private GradientDrawable pill(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private Drawable startShape() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] { android.R.attr.state_pressed }, startShape(Color.WHITE, 0xFF0B6167, 0xFF44409A, 0xFF9C3B51));
        states.addState(new int[] { android.R.attr.state_focused }, startShape(Color.WHITE, 0xFF0F7F86, 0xFF5A55B9, 0xFFC2506A));
        states.addState(new int[] {}, startShape(0x66FFFFFF, 0xFF0F7F86, 0xFF5A55B9, 0xFFC2506A));
        return states;
    }

    private Drawable startShape(int edge, int... colors) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        shape.setCornerRadius(dp(27));
        shape.setStroke(dp(3), edge);
        return shape;
    }

    private Drawable plainShape(float radius) {
        GradientDrawable focused = pill(0xF0323A86, radius);
        focused.setStroke(dp(3), Color.WHITE);
        GradientDrawable idle = pill(0xB00A0D2A, radius);
        idle.setStroke(dp(1.5f), 0x80FFFFFF);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] { android.R.attr.state_pressed }, focused);
        states.addState(new int[] { android.R.attr.state_focused }, focused);
        states.addState(new int[] {}, idle);
        return states;
    }
}
