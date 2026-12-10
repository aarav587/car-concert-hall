package com.carconcerthall.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.IBinder;

import java.util.HashMap;
import java.util.Map;

/**
 * Runs in the background. When Spotify (or YouTube Music, etc.) starts playing,
 * it announces its audio "session ID". We catch that announcement and attach our effects.
 */
public class EffectService extends Service {
    static EffectService instance;          // so the screen can talk to the running service
    static Runnable uiListener;             // the screen sets this to hear about changes
    static String lastApp = "";
    private HallEffects lastFx;             // the most recently connected music stream

    private static final String CHANNEL = "hall";
    private final Map<Integer, HallEffects> sessions = new HashMap<>();
    private HallEffects global;             // used only in legacy mode

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int sid = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
            String pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            if (sid <= 0) return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(i.getAction())) {
                if (!sessions.containsKey(sid)) {
                    HallEffects h = new HallEffects(sid);
                    sessions.put(sid, h);
                    h.apply(Settings.load(EffectService.this));
                }
                lastFx = sessions.get(sid);
                lastApp = pkg == null ? "a music app" : pkg;
            } else {
                HallEffects h = sessions.remove(sid);
                if (h != null) h.release();
                if (h == lastFx) lastFx = null;
            }
            tellUi();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Sound effects",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Car Concert Hall is on")
                .setContentText("Your sound effects are applied to music apps")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }

        IntentFilter f = new IntentFilter();
        f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, f);
        }
        applyAll();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    /** Called whenever a slider moves: re-applies settings to every connected music stream. */
    void applyAll() {
        Settings s = Settings.load(this);
        for (HallEffects h : sessions.values()) h.apply(s);
        if (s.legacy && global == null) global = new HallEffects(0);
        if (!s.legacy && global != null) { global.release(); global = null; }
        if (global != null) global.apply(s);
    }

    int connectedCount() { return sessions.size(); }

    /** Which effects are really working on the music app's sound. */
    String report() {
        if (lastFx != null) return lastFx.report();
        if (global != null) return global.report();
        return "";
    }

    private void tellUi() { Runnable r = uiListener; if (r != null) r.run(); }

    @Override public void onDestroy() {
        unregisterReceiver(receiver);
        for (HallEffects h : sessions.values()) h.release();
        sessions.clear();
        if (global != null) global.release();
        instance = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
