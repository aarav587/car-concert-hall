package com.carconcerthall.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** The screen with the big buttons and sliders. The actual sound work happens in EffectService. */
public class MainActivity extends Activity {
    private static final int BG = Color.parseColor("#0F1113");
    private static final int PANEL = Color.parseColor("#22262A");
    private static final int RED = Color.parseColor("#E0344B");
    private static final int SOFT = Color.parseColor("#9CA5AD");

    private Settings s;
    private TextView status;
    private Button power;
    private final Button[] modeButtons = new Button[4];

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        s = Settings.load(this);

        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        startForegroundService(new Intent(this, EffectService.class));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(28), dp(18), dp(40));
        col.setBackgroundColor(BG);

        col.addView(text("Car Concert Hall", 30, Color.WHITE, true));
        status = text("", 15, SOFT, false);
        status.setPadding(0, dp(6), 0, dp(14));
        col.addView(status);

        power = bigButton("");
        power.setOnClickListener(v -> { s.on = !s.on; changed(); });
        col.addView(power);

        col.addView(heading("Sound mode"));
        LinearLayout row1 = row(), row2 = row();
        for (int i = 0; i < 4; i++) {
            final int m = i;
            Button b = bigButton(Settings.MODE_NAMES[i]);
            b.setOnClickListener(v -> { s.mode = m; changed(); });
            modeButtons[i] = b;
            (i < 2 ? row1 : row2).addView(b, weight());
        }
        col.addView(row1);
        col.addView(row2);

        slider(col, "Hall amount", 0, 100, s.amount, "%", v -> s.amount = v);
        slider(col, "Brightness of echoes", 0, 100, s.brightness, "%", v -> s.brightness = v);

        col.addView(heading("Tone"));
        slider(col, "Bass", -6, 12, s.bass, " dB", v -> s.bass = v);
        slider(col, "Treble", -6, 8, s.treble, " dB", v -> s.treble = v);
        slider(col, "Spaciousness", 0, 100, s.width, "%", v -> s.width = v);

        CheckBox legacy = new CheckBox(this);
        legacy.setText("Legacy mode: try this only if nothing changes");
        legacy.setTextColor(Color.WHITE);
        legacy.setTextSize(15);
        legacy.setChecked(s.legacy);
        legacy.setPadding(0, dp(12), 0, dp(12));
        legacy.setOnCheckedChangeListener((b, c) -> { s.legacy = c; changed(); });
        col.addView(legacy);

        TextView tips = text("How to use:\n"
                + "1. Leave this app open once, then open Spotify and play a song.\n"
                + "2. The top line says \"Connected\" when the effect is working.\n"
                + "3. Turn off your car's own surround/bass boost so effects don't stack.\n"
                + "4. Set everything before you drive.", 14, SOFT, false);
        tips.setPadding(0, dp(16), 0, 0);
        col.addView(tips);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(col);
        setContentView(scroll);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        EffectService.uiListener = () -> runOnUiThread(this::refresh);
        refresh();
    }

    @Override protected void onPause() {
        EffectService.uiListener = null;
        super.onPause();
    }

    /** Save the settings, tell the background service, and redraw the buttons. */
    private void changed() {
        s.save(this);
        EffectService svc = EffectService.instance;
        if (svc != null) svc.applyAll();
        refresh();
    }

    private void refresh() {
        power.setText(s.on ? "EFFECT: ON" : "EFFECT: OFF");
        paint(power, s.on);
        for (int i = 0; i < 4; i++) paint(modeButtons[i], s.mode == i);
        EffectService svc = EffectService.instance;
        int n = svc == null ? 0 : svc.connectedCount();
        if (n > 0) status.setText("Connected to " + niceName(EffectService.lastApp) + " · " + Settings.MODE_NAMES[s.mode]);
        else if (s.legacy) status.setText("Legacy mode: applying to the whole phone");
        else status.setText("Waiting for music… open Spotify and press play");
    }

    private static String niceName(String pkg) {
        if (pkg == null) return "music";
        if (pkg.contains("spotify")) return "Spotify";
        if (pkg.contains("youtube")) return "YouTube Music";
        return pkg;
    }

    // ---------- small helpers that build the screen ----------

    private void slider(LinearLayout parent, String label, int min, int max, int value, String unit, IntConsumer onChange) {
        TextView t = text("", 16, Color.WHITE, true);
        t.setPadding(0, dp(14), 0, 0);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setPadding(dp(8), dp(14), dp(8), dp(14));
        t.setText(label + ":  " + (value > 0 && unit.equals(" dB") ? "+" : "") + value + unit);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int v, boolean fromUser) {
                t.setText(label + ":  " + (v > 0 && unit.equals(" dB") ? "+" : "") + v + unit);
                if (fromUser) { onChange.accept(v); changed(); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        parent.addView(t);
        parent.addView(bar);
    }

    private TextView text(String str, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(str);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView heading(String str) {
        TextView t = text(str, 20, Color.WHITE, true);
        t.setPadding(0, dp(24), 0, dp(8));
        return t;
    }

    private Button bigButton(String str) {
        Button b = new Button(this);
        b.setText(str);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setMinHeight(dp(64));
        b.setStateListAnimator(null);
        return b;
    }

    private void paint(Button b, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(selected ? RED : PANEL);
        b.setBackground(g);
        b.setTextColor(Color.WHITE);
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER);
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        return p;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
