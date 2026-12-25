package io.github.xiiidroid;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

/** The only page before the game: game folder state, GPU driver, start. Usable with a gamepad. */
public final class LauncherActivity extends Activity {
    private TextView status;
    private Button start;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Logs.installCrashHandler(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        page.setPadding(padding, padding, padding, padding);

        page.addView(text(getString(R.string.app_name), 24));
        page.addView(text(getString(R.string.unofficial), 13));
        status = text("", 16);
        page.addView(status);

        start = new Button(this);
        start.setText(R.string.start);
        start.setOnClickListener(v -> startGame());
        page.addView(start, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        if (GpuDriver.turnipSupported()) {
            page.addView(text(getString(R.string.driver_title), 18));
            RadioGroup drivers = new RadioGroup(this);
            RadioButton turnip = radio(R.string.driver_turnip);
            RadioButton system = radio(R.string.driver_system);
            drivers.addView(turnip);
            drivers.addView(system);
            (GpuDriver.useSystem(this) ? system : turnip).setChecked(true);
            drivers.setOnCheckedChangeListener((group, id) -> GpuDriver.setUseSystem(this, id == system.getId()));
            page.addView(drivers);
        }
        page.addView(text(getString(R.string.folders, gameDir(this).getAbsolutePath(),
            Logs.directory(this).getAbsolutePath()), 12));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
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
        status.setTextColor(problem == null ? Color.rgb(140, 220, 160) : Color.rgb(255, 196, 80));
        start.setEnabled(problem == null);
        if (problem == null) start.requestFocus();
    }

    private void startGame() {
        if (GameCheck.problem(gameDir(this)) != null) {
            recreate();
            return;
        }
        startActivity(new Intent(this, RuntimeActivity.class));
        finish();
    }

    private TextView text(String value, float sizeSp) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setPadding(0, 8, 0, 8);
        return view;
    }

    private RadioButton radio(int label) {
        RadioButton button = new RadioButton(this);
        button.setId(android.view.View.generateViewId());
        button.setText(label);
        return button;
    }
}
