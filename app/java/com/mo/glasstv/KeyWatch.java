package com.mo.glasstv;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The box's input policy logs every key the moment it arrives ("interceptKeyTq keycode=26 interactive=true"),
 * before the system reacts to it. Power and volume never reach apps on Android TV, so this is the earliest
 * signal Glass TV can get: the volume pill comes up on the press itself, and a held Power key opens the Glass
 * menu just before the system's long-press timer (500 ms) would show its own dialog. Needs READ_LOGS, which
 * is granted once over adb; without it nothing changes and the later fallbacks still work.
 */
final class KeyWatch {
    private static final Pattern KEY = Pattern.compile("interceptKeyTq keycode=(\\d+) interactive=(\\w+)");
    private static final long POWER_EARLY_MS = 360; // show ours before the 500 ms long-press dialog
    private static volatile Thread thread;
    private static long powerDown;
    private static boolean powerHeld;

    static void start(HomeKeyService s) {
        if (thread != null || s.checkSelfPermission("android.permission.READ_LOGS") != PackageManager.PERMISSION_GRANTED) return;
        Thread t = new Thread(() -> {
            Process p = null;
            try {
                // only new lines, only the policy's own tag
                p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1", "WindowManager:D", "*:S").redirectErrorStream(true).start();
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null && thread == Thread.currentThread()) {
                    Matcher m = KEY.matcher(line);
                    if (m.find()) onKey(s, Integer.parseInt(m.group(1)), "true".equals(m.group(2)));
                }
            } catch (Exception ignored) {
            } finally {
                if (p != null) p.destroy();
            }
        }, "key-watch");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    static void stop() { thread = null; }

    /** Each key logs once on press and once on release; only Power needs to tell them apart (by timing). */
    private static void onKey(HomeKeyService s, int code, boolean interactive) {
        if (!interactive) return;
        if (code == 24 || code == 25 || code == 164) { // volume up / down / mute
            if (s.getSharedPreferences("glass", Context.MODE_PRIVATE).getBoolean("glassVolume", true)) Ui.post(() -> VolumeHud.show(s));
            return;
        }
        if (code != 26) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (!powerHeld || now - powerDown > 3000) { // press
            powerHeld = true;
            powerDown = now;
            Ui.main.postDelayed(() -> {
                if (powerHeld && powerDown == now && !PowerMenu.showing()) PowerMenu.show(s);
            }, POWER_EARLY_MS);
        } else powerHeld = false; // release: a short press (sleep) never opens the menu
    }
}
