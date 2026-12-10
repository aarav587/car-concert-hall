package com.carconcerthall.app;

import android.content.Context;
import android.content.SharedPreferences;

/** All the knobs the user can turn, saved on the phone so they survive a restart. */
class Settings {
    static final String[] MODE_NAMES = {"Off", "Small club", "Concert hall", "Stadium"};

    boolean on = true;   // master switch
    int mode = 2;        // 0 off, 1 small club, 2 concert hall, 3 stadium
    int amount = 40;     // hall amount, 0..100 %
    int brightness = 50; // 0 = dark echoes, 100 = bright echoes
    int bass = 4;        // dB, -6..+12
    int treble = 2;      // dB, -6..+8
    int width = 30;      // spaciousness, 0..100 %
    boolean legacy = false; // apply to the whole phone's output (older method)

    static Settings load(Context c) {
        SharedPreferences p = c.getSharedPreferences("hall", Context.MODE_PRIVATE);
        Settings s = new Settings();
        s.on = p.getBoolean("on", s.on);
        s.mode = p.getInt("mode", s.mode);
        s.amount = p.getInt("amount", s.amount);
        s.brightness = p.getInt("brightness", s.brightness);
        s.bass = p.getInt("bass", s.bass);
        s.treble = p.getInt("treble", s.treble);
        s.width = p.getInt("width", s.width);
        s.legacy = p.getBoolean("legacy", s.legacy);
        return s;
    }

    void save(Context c) {
        c.getSharedPreferences("hall", Context.MODE_PRIVATE).edit()
                .putBoolean("on", on).putInt("mode", mode).putInt("amount", amount)
                .putInt("brightness", brightness).putInt("bass", bass).putInt("treble", treble)
                .putInt("width", width).putBoolean("legacy", legacy).apply();
    }
}
