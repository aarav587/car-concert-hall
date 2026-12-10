package com.carconcerthall.app;

import android.media.audiofx.EnvironmentalReverb;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;
import android.util.Log;

/**
 * The DSP chain for ONE music stream (for example, Spotify's).
 * It uses Android's built-in effects:
 *   Equalizer           -> bass and treble
 *   EnvironmentalReverb -> the concert hall (falls back to PresetReverb "Large hall")
 *   Virtualizer         -> spaciousness / stereo width
 */
class HallEffects {
    private static final String TAG = "CarHall";
    private static final int PRIORITY = 1000;

    // Per mode:            off, club, hall, stadium
    private static final int[] DECAY_MS       = {0, 1000, 2200, 3800}; // reverb time (RT60)
    private static final int[] REFLECT_DELAY  = {0,   10,   25,   60}; // ms before first echoes
    private static final int[] REVERB_DELAY   = {0,   20,   30,   60}; // ms before the tail

    final int session;
    private Equalizer eq;
    private EnvironmentalReverb reverb;
    private PresetReverb presetReverb;
    private Virtualizer virtualizer;
    private String reverbError = "";

    HallEffects(int session) {
        this.session = session;
        try { eq = new Equalizer(PRIORITY, session); }
        catch (Exception e) { Log.w(TAG, "Equalizer not available", e); }
        try { reverb = new EnvironmentalReverb(PRIORITY, session); }
        catch (Exception e) {
            Log.w(TAG, "EnvironmentalReverb not available, trying PresetReverb", e);
            try { presetReverb = new PresetReverb(PRIORITY, session); }
            catch (Exception e2) { Log.w(TAG, "PresetReverb not available", e2); reverbError = String.valueOf(e2.getMessage()); }
        }
        try { virtualizer = new Virtualizer(PRIORITY, session); }
        catch (Exception e) { Log.w(TAG, "Virtualizer not available", e); }
    }

    void apply(Settings s) {
        // 1) Bass and treble: boost the equalizer bands below 250 Hz and above 3 kHz.
        if (eq != null) {
            try {
                short bands = eq.getNumberOfBands();
                short[] range = eq.getBandLevelRange(); // in millibels (1 dB = 100 mB)
                for (short b = 0; b < bands; b++) {
                    int hz = eq.getCenterFreq(b) / 1000; // value is given in milli-hertz
                    int db = 0;
                    if (hz <= 250) db = s.bass;
                    else if (hz >= 3000) db = s.treble;
                    int mb = Math.max(range[0], Math.min(range[1], db * 100));
                    eq.setBandLevel(b, (short) mb);
                }
                eq.setEnabled(s.on);
            } catch (Exception e) { Log.w(TAG, "EQ apply failed", e); }
        }

        // 2) The concert hall reverb.
        boolean hallOn = s.on && s.mode > 0;
        if (reverb != null) {
            try {
                if (hallOn) {
                    reverb.setDecayTime(DECAY_MS[s.mode]);
                    reverb.setReflectionsDelay(REFLECT_DELAY[s.mode]);
                    reverb.setReverbDelay(REVERB_DELAY[s.mode]);
                    // Brightness: how fast high notes fade compared to low notes (300..1500 permille)
                    reverb.setDecayHFRatio((short) (300 + s.brightness * 12));
                    // Hall amount (stronger than version 1, which was too quiet):
                    // early echoes -2000..+500 mB, reverb tail -1500..+1500 mB
                    reverb.setRoomLevel((short) 0);
                    reverb.setRoomHFLevel((short) (-1500 + s.brightness * 15));
                    reverb.setReflectionsLevel((short) (-2000 + s.amount * 25));
                    reverb.setReverbLevel((short) (-1500 + s.amount * 30));
                    reverb.setDiffusion((short) 1000);
                    reverb.setDensity((short) 1000);
                }
                reverb.setEnabled(hallOn);
            } catch (Exception e) { Log.w(TAG, "Reverb apply failed", e); }
        }
        if (presetReverb != null) {
            try {
                short preset = s.mode == 1 ? PresetReverb.PRESET_MEDIUMROOM
                        : s.mode == 3 ? PresetReverb.PRESET_PLATE
                        : PresetReverb.PRESET_LARGEHALL;
                presetReverb.setPreset(preset);
                presetReverb.setEnabled(hallOn);
            } catch (Exception e) { Log.w(TAG, "Preset reverb apply failed", e); }
        }

        // 3) Spaciousness.
        if (virtualizer != null) {
            try {
                if (virtualizer.getStrengthSupported()) virtualizer.setStrength((short) (s.width * 10));
                virtualizer.setEnabled(s.on && s.width > 0);
            } catch (Exception e) { Log.w(TAG, "Virtualizer apply failed", e); }
        }
    }

    /** A plain-words report of which effects this phone allows, shown on screen. */
    String report() {
        String hall;
        if (reverb != null) hall = "Environmental reverb, " + state(reverb);
        else if (presetReverb != null) hall = "Preset reverb (Large hall), " + state(presetReverb);
        else hall = "NOT supported on this phone" + (reverbError.isEmpty() ? "" : " (" + reverbError + ")");
        return "Hall reverb: " + hall
                + "\nBass/treble: " + (eq == null ? "not supported" : state(eq))
                + "\nSpaciousness: " + (virtualizer == null ? "not supported" : state(virtualizer));
    }

    private static String state(android.media.audiofx.AudioEffect e) {
        try {
            if (!e.hasControl()) return "BLOCKED by another sound app (turn off Dolby / sound effects / other equalizers)";
            return e.getEnabled() ? "working" : "off";
        } catch (Exception x) { return "error"; }
    }

    void release() {
        if (eq != null) eq.release();
        if (reverb != null) reverb.release();
        if (presetReverb != null) presetReverb.release();
        if (virtualizer != null) virtualizer.release();
    }
}
