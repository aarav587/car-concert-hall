package com.carconcerthall.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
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
    private TextView report, testReport;
    private AudioTrack testTrack;
    private HallEffects testFx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hallOnStep = () -> { if (testFx != null) { testFx.apply(s); testReport.setText("Now WITH the hall:\n" + testFx.report()); } };
    private final Runnable stopStep = this::stopTest;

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
        report = text("", 13, SOFT, false);
        report.setPadding(0, 0, 0, dp(14));
        col.addView(report);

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

        col.addView(heading("Test on this phone"));
        col.addView(text("Plays a short tune twice: first plain, then with the hall. "
                + "If you hear echoes the second time, your phone supports the effect.", 14, SOFT, false));
        Button test = bigButton("▶ Play test sound");
        paint(test, false);
        test.setOnClickListener(v -> runTest());
        col.addView(test);
        testReport = text("", 13, SOFT, false);
        testReport.setPadding(0, dp(8), 0, 0);
        col.addView(testReport);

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
        String r = svc == null ? "" : svc.report();
        report.setText(r);
        if (n > 0) status.setText("Connected to " + niceName(EffectService.lastApp) + " · " + Settings.MODE_NAMES[s.mode]);
        else if (s.legacy) status.setText("Legacy mode: applying to the whole phone");
        else status.setText("Waiting for music… open Spotify and press play");
    }

    @Override protected void onDestroy() {
        stopTest();
        super.onDestroy();
    }

    // ---------- the test sound: plays a phrase plain, then with the hall ----------

    private void runTest() {
        stopTest();
        try {
            int sr = 44100;
            short[] pcm = makeTestSound(sr);
            testTrack = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            testTrack.write(pcm, 0, pcm.length);
            testFx = new HallEffects(testTrack.getAudioSessionId());
            Settings plain = Settings.load(this);
            plain.on = false;
            testFx.apply(plain);
            testReport.setText("Playing PLAIN first…");
            testTrack.play();
            handler.postDelayed(hallOnStep, 3800);
            handler.postDelayed(stopStep, 10000);
        } catch (Exception e) {
            testReport.setText("Test could not play: " + e.getMessage());
            stopTest();
        }
    }

    private void stopTest() {
        handler.removeCallbacks(hallOnStep);
        handler.removeCallbacks(stopStep);
        if (testTrack != null) { try { testTrack.stop(); } catch (Exception ignored) {} testTrack.release(); testTrack = null; }
        if (testFx != null) { testFx.release(); testFx = null; }
    }

    /** Four piano-like notes and a hand clap, repeated twice (at 0 s and 4 s), in stereo. */
    private static short[] makeTestSound(int sr) {
        int total = sr * 10;
        float[] mono = new float[total];
        double[][] notes = {{0, 261.63}, {0.3, 329.63}, {0.6, 392.0}, {0.9, 523.25}};
        for (int rep = 0; rep < 2; rep++) {
            double base = rep * 4.0;
            for (double[] n : notes) {
                int s0 = (int) ((base + n[0]) * sr);
                for (int i = 0; i < sr * 0.5 && s0 + i < total; i++) {
                    double t = (double) i / sr;
                    double env = Math.min(1, t / 0.005) * Math.exp(-t * 8);
                    double f = n[1];
                    mono[s0 + i] += (float) (0.22 * env * (Math.sin(2 * Math.PI * f * t)
                            + 0.5 * Math.sin(4 * Math.PI * f * t) + 0.25 * Math.sin(6 * Math.PI * f * t)));
                }
            }
            int c0 = (int) ((base + 1.6) * sr);
            java.util.Random rnd = new java.util.Random(7);
            for (int i = 0; i < sr * 0.05; i++) {
                mono[c0 + i] += (float) ((rnd.nextDouble() * 2 - 1) * 0.7 * Math.exp(-(double) i / sr * 90));
            }
        }
        short[] out = new short[total * 2];
        for (int i = 0; i < total; i++) {
            float v = Math.max(-1f, Math.min(1f, mono[i]));
            out[2 * i] = out[2 * i + 1] = (short) (v * 32000);
        }
        return out;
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
