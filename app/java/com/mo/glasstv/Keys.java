package com.mo.glasstv;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Remote buttons with two actions each, a press and a hold (half a second), anywhere on the box. The
 * accessibility service sees every key first; a button with nothing set here keeps its normal behaviour, so
 * this only steps in for the buttons the owner changed. "default" on a press that has a hold set replays the
 * original key through the shell bridge (marked so it passes this filter the second time).
 */
final class Keys {
    /** id, label, key codes the button may send (remotes and firmwares differ). */
    static final Object[][] BUTTONS = {
            {"home", "Home button", new int[]{KeyEvent.KEYCODE_HOME}},
            {"menu", "Menu button (≡)", new int[]{KeyEvent.KEYCODE_MENU}},
            {"back", "Back button", new int[]{KeyEvent.KEYCODE_BACK}},
            {"netflix", "Netflix button", new int[]{-393}}, // scan code: Android 9 has no NETFLIX key code, it arrives as "unknown"
            {"prime", "Prime Video button", new int[]{}},
            {"apps", "Apps button", new int[]{KeyEvent.KEYCODE_ALL_APPS}},
            {"mic", "Mic button", new int[]{KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_SEARCH}},
    };

    /** action id, label */
    static final String[][] ACTIONS = {
            {"default", "Default"}, {"home", "Home screen"}, {"control", "Control Center"}, {"playpause", "Play / Pause"},
            {"radio", "Quran radio (on / off)"}, {"standby", "StandBy"}, {"settings", "Settings"}, {"assistant", "Assistant"},
            {"recents", "Recent apps"}, {"sleep", "Turn off device"},
    };

    static final long HOLD_MS = 500;

    /** Learned codes for the brand buttons (written by "learn" in Settings, or found on this box). */
    static int[] codes(Context c, String id, int[] builtIn) {
        int learned = Prefs.get(c).sp.getInt("keyCode." + id, 0);
        if (learned == 0) return builtIn;
        int[] out = new int[builtIn.length + 1];
        System.arraycopy(builtIn, 0, out, 0, builtIn.length);
        out[builtIn.length] = learned;
        return out;
    }

    static String button(Context c, int code) {
        for (Object[] b : BUTTONS) for (int k : codes(c, (String) b[0], (int[]) b[2])) if (k == code) return (String) b[0];
        return null;
    }

    /** Press action; Menu and the mic keep their older settings keys (btnMenu / btnMic). */
    static String press(Prefs p, String id) {
        if ("menu".equals(id)) return p.str("btnMenu", "control");
        if ("mic".equals(id)) return p.str("btnMic", "assistant");
        if ("home".equals(id)) return "home";
        return p.str("press." + id, "default");
    }

    static String hold(Prefs p, String id) { return p.str("hold." + id, "default"); }

    static void setPress(Prefs p, String id, String act) {
        if ("menu".equals(id)) p.put("btnMenu", act);
        else if ("mic".equals(id)) p.put("btnMic", act);
        else p.put("press." + id, act);
    }

    static String label(Context c, String act) {
        if (act.startsWith("app:")) {
            Apps.App a = Apps.byPkg.get(act.substring(4));
            if (a != null) return a.label;
            try {
                android.content.pm.PackageManager pm = c.getPackageManager();
                return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(act.substring(4), 0)));
            } catch (Exception e) { return act.substring(4); }
        }
        for (String[] a : ACTIONS) if (a[0].equals(act)) return a[1];
        return act;
    }

    // ---------------- the filter ----------------

    /** "Learn a button": the next key pressed is reported here instead of acting. */
    static volatile java.util.function.IntConsumer learner;
    private static int passCode;
    private static long passUntil;
    private static final Map<Integer, Runnable> holdTimers = new HashMap<>();
    private static final Map<Integer, Boolean> held = new HashMap<>();

    /** True when the key was handled (consumed) here. */
    static boolean filter(HomeKeyService s, KeyEvent e) {
        // a button Android has no name for arrives as KEYCODE_UNKNOWN: it is told apart by its scan code (stored negative)
        int code = e.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN ? e.getKeyCode() : -e.getScanCode();
        if (learner != null && code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER
                && code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN && code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                java.util.function.IntConsumer l = learner;
                learner = null;
                Ui.post(() -> l.accept(code));
            }
            return true;
        }
        if (code == passCode && SystemClock.uptimeMillis() < passUntil) {
            if (e.getAction() == KeyEvent.ACTION_UP) passUntil = 0;
            return false; // our own replay of the original key
        }
        String id = button(s, code);
        if (id == null) return false;
        Prefs p = Prefs.get(s);
        String hold = hold(p, id), press = press(p, id);
        boolean pressChanged = "home".equals(id) ? false : "menu".equals(id) ? !"control".equals(press)
                : "mic".equals(id) ? !"assistant".equals(press) && !"default".equals(press) : !"default".equals(press);
        boolean custom = !"default".equals(hold) || pressChanged;
        if (!custom) return false; // untouched button: the usual paths (HomeKeyService, MainActivity) handle it
        if (PowerMenu.showing() || CcOverlay.showing() || AdhanActivity.running) return false; // panels own their keys
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() > 0) { // the remote repeats a held key: that is the hold, no need to wait for the timer
                Runnable t = holdTimers.get(code);
                if (t != null && !Boolean.TRUE.equals(held.get(code))) { Ui.main.removeCallbacks(t); t.run(); }
                return true;
            }
            held.put(code, false);
            Runnable t = () -> { held.put(code, true); run(s, id, hold, code, true); };
            Runnable old = holdTimers.put(code, t);
            if (old != null) Ui.main.removeCallbacks(old);
            if (!"default".equals(hold)) Ui.main.postDelayed(t, HOLD_MS);
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP) {
            Runnable t = holdTimers.remove(code);
            if (t != null) Ui.main.removeCallbacks(t);
            if (!Boolean.TRUE.equals(held.remove(code))) run(s, id, press, code, false);
            return true;
        }
        return true;
    }

    /** Does what the button is set to; "default" plays the button's usual job. */
    static void run(HomeKeyService s, String id, String act, int code, boolean isHold) {
        if ("mic".equals(id) && "assistant".equals(act) && !MainActivity.inFront) act = "default"; // the system's voice search over apps
        if ("default".equals(act)) {
            if (isHold) return;
            if ("home".equals(id)) act = "home";
            else if ("back".equals(id)) { s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); return; }
            else if ("menu".equals(id) && MainActivity.inFront && MainActivity.live != null) { MainActivity.live.buttonAction("control"); return; }
            else if ("netflix".equals(id) || "prime".equals(id)) { // the brand button's own job: open its app
                String app = installed(s, "netflix".equals(id) ? new String[]{"com.netflix.ninja", "com.netflix.mediaclient"}
                        : new String[]{"com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"});
                if (app != null) { perform(s, "app:" + app); return; }
                replay(s, code);
                return;
            }
            else { replay(s, code); return; }
        }
        perform(s, act);
    }

    static void perform(Context s, String act) {
        if (act.startsWith("app:")) {
            Intent i = s.getPackageManager().getLeanbackLaunchIntentForPackage(act.substring(4));
            if (i == null) i = s.getPackageManager().getLaunchIntentForPackage(act.substring(4));
            if (i != null) s.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else ControlCenter.say(s, "App isn't installed");
            return;
        }
        switch (act) {
            case "home": launcher(s, null); break;
            case "control":
                if (MainActivity.inFront && MainActivity.live != null) MainActivity.live.openControlCenter();
                else if (HomeKeyService.inst != null) CcOverlay.toggle(HomeKeyService.inst);
                break;
            case "playpause": Media.playPause(s); break;
            case "radio":
                QuranRadio.toggle(s);
                ControlCenter.say(s, QuranRadio.on() ? "Quran radio: " + QuranRadio.name(s) : "Quran radio turned off");
                break;
            case "standby": launcher(s, "standby"); break;
            case "settings": launcher(s, "settings"); break;
            case "assistant": launcher(s, "assistant"); break;
            case "recents":
                if (HomeKeyService.inst != null) HomeKeyService.inst.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS);
                break;
            case "sleep": ControlCenter.turnOff(s); break;
            default: break;
        }
    }

    private static String installed(Context c, String[] pkgs) {
        for (String p : pkgs) {
            try { c.getPackageManager().getPackageInfo(p, 0); return p; } catch (Exception ignored) { }
        }
        return null;
    }

    private static void launcher(Context s, String open) {
        Intent i = new Intent(s, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (open != null) i.putExtra("open", open);
        s.startActivity(i);
    }

    /** The original key, once more, past this filter (shell bridge; the launcher can't inject into other apps). */
    private static void replay(Context s, int code) {
        if (code <= 0) return; // nameless keys can't be replayed: the owner gave this button its own job anyway
        passCode = code;
        passUntil = SystemClock.uptimeMillis() + 1500;
        if (!AdbBridge.send(s, "k " + code)) passUntil = 0;
    }
}
