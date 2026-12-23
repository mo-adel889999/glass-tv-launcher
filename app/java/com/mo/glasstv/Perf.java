package com.mo.glasstv;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;
import android.view.Choreographer;

/**
 * Frame monitor that runs only for ~2 s after each key press (when animations happen).
 * Shows a HUD if enabled and falls back to Solid mode if glass keeps the UI under 35 fps.
 */
final class Perf implements Choreographer.FrameCallback {
    private final MainActivity a;
    private long until, windowStart;
    private int frames, slowWindows;
    private boolean running;

    Perf(MainActivity a) { this.a = a; }

    void kick() {
        until = SystemClock.uptimeMillis() + 2000;
        if (!running) {
            running = true;
            windowStart = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override public void doFrame(long ns) {
        long ms = ns / 1_000_000;
        if (windowStart == 0) { windowStart = ms; frames = 0; }
        frames++;
        if (ms - windowStart >= 1000) {
            report((int) (frames * 1000 / (ms - windowStart)));
            windowStart = ms;
            frames = 0;
        }
        if (SystemClock.uptimeMillis() < until) Choreographer.getInstance().postFrameCallback(this);
        else running = false;
    }

    private void report(int fps) {
        if (a.P.bool("hud", false)) {
            ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            Runtime rt = Runtime.getRuntime();
            a.hud.setText(fps + " fps · heap " + (rt.totalMemory() - rt.freeMemory()) / 1048576 + "MB · free " + mi.availMem / 1048576 + "MB"
                    + (Glass.enabled ? " · glass" : " · solid"));
        }
        if (!Glass.enabled || !a.P.bool("autoSolid", true)) return;
        slowWindows = fps < 35 ? slowWindows + 1 : 0;
        if (slowWindows >= 3) {
            slowWindows = 0;
            Glass.enabled = false;
            a.P.put("glass", false);
            Glass.invalidateAll();
            a.toast("Switched to Solid mode because animations were slow. You can switch back from Control Center");
        }
    }
}
