package com.mo.glasstv;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Not part of the app's UI: AdbBridge starts this with app_process under the shell user (like scrcpy's server),
 * which may inject input into any app. It reads one command per line on stdin and stays alive, so a key costs
 * a line of text instead of a new process:
 *   k CODE  - press (down + up)
 *   l CODE  - long press (down, long-press repeat after 500 ms, up)
 *   z ZONE  - set the box's time zone (EgyptTime keeps an old tzdata box right across summer time)
 *   s PKG   - force-stop an app (the adhan closing a player that refused to pause)
 *   c 1     - pm trim-caches: free every app's cache, as Android's own Storage page does
 */
public final class Injector {
    private static final String TAG = "GlassSh";
    private static Object im;
    private static Method inject;

    public static void main(String[] args) throws Exception {
        Class<?> c = Class.forName("android.hardware.input.InputManager");
        im = c.getMethod("getInstance").invoke(null);
        inject = c.getMethod("injectInputEvent", InputEvent.class, int.class);
        System.out.println("ready");
        System.out.flush();
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = r.readLine()) != null) {
            String[] p = line.trim().split(" ");
            if (p.length < 2) continue;
            try {
                if ("z".equals(p[0])) { setZone(p[1]); continue; }
                if ("t".equals(p[0]) && p.length >= 3) { tap(Float.parseFloat(p[1]), Float.parseFloat(p[2])); continue; }
                if ("s".equals(p[0])) { close(p[1]); continue; } // the adhan closing an app that would not pause
                if ("c".equals(p[0])) { exec("/system/bin/pm", "trim-caches", "5G"); continue; } // free app caches
                int code = Integer.parseInt(p[1]);
                if ("k".equals(p[0])) press(code);
                else if ("l".equals(p[0])) longPress(code);
            } catch (Exception ignored) { }
        }
    }

    /** am force-stop as the shell user: the app itself may only kill processes Android already treats as background. */
    private static void close(String pkg) {
        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "activity");
            Object am = Class.forName("android.app.IActivityManager$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
            am.getClass().getMethod("forceStopPackage", String.class, int.class).invoke(am, pkg, 0);
            android.util.Log.i(TAG, "closed " + pkg);
        } catch (Throwable t) { // hidden API refused: the am command does the same thing, a little slower
            exec("/system/bin/am", "force-stop", pkg);
        }
    }

    private static void exec(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
            android.util.Log.i(TAG, "ran " + String.join(" ", cmd));
        } catch (Throwable t) {
            android.util.Log.w(TAG, "exec failed: " + t);
        }
    }

    /** AlarmManager.setTimeZone as the shell user (which holds SET_TIME_ZONE). */
    private static void setZone(String id) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "alarm");
        Object am = Class.forName("android.app.IAlarmManager$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, b);
        am.getClass().getMethod("setTimeZone", String.class).invoke(am, id);
    }

    private static int source(int code) {
        return code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER ? InputDevice.SOURCE_DPAD : InputDevice.SOURCE_KEYBOARD;
    }

    private static void send(long down, long at, int action, int code, int repeat, int flags) throws Exception {
        KeyEvent e = new KeyEvent(down, at, action, code, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                flags | KeyEvent.FLAG_FROM_SYSTEM, source(code));
        inject.invoke(im, e, 0 /* async */);
    }

    /** A real finger tap at pixel (x, y): the system's own touch, which TV players that ignore gestures do accept. */
    private static void tap(float x, float y) throws Exception {
        long t = SystemClock.uptimeMillis();
        android.view.MotionEvent d = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject.invoke(im, d, 0);
        d.recycle();
        Thread.sleep(40);
        android.view.MotionEvent u = android.view.MotionEvent.obtain(t, SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0);
        u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject.invoke(im, u, 0);
        u.recycle();
    }

    private static void press(int code) throws Exception {
        long t = SystemClock.uptimeMillis();
        send(t, t, KeyEvent.ACTION_DOWN, code, 0, 0);
        send(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0);
    }

    private static void longPress(int code) throws Exception {
        long t = SystemClock.uptimeMillis();
        send(t, t, KeyEvent.ACTION_DOWN, code, 0, 0);
        Thread.sleep(500);
        send(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, 1, KeyEvent.FLAG_LONG_PRESS);
        Thread.sleep(60);
        send(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0);
    }
}
