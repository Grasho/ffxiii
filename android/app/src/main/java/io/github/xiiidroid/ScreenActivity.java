package io.github.xiiidroid;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** What the start screen and the setup screen are made of. */
abstract class ScreenActivity extends Activity {
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    final int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    final LinearLayout.LayoutParams row(int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(height));
        params.topMargin = dp(top);
        return params;
    }

    final TextView text(int value, float sizeSp, int color) {
        TextView view = new TextView(this);
        if (value != 0) view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        return view;
    }

    final Button button(int label, float sizeSp, boolean main, View.OnClickListener action) {
        Button view = new Button(this);
        if (label != 0) view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(sizeSp);
        view.setLetterSpacing(.1f);
        view.setTextColor(Shapes.buttonText());
        view.setBackground(Shapes.button(getResources().getDisplayMetrics().density, main));
        view.setStateListAnimator(null);
        view.setOnClickListener(action);
        return view;
    }
}
