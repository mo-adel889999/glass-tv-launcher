package com.mo.glasstv;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Control Center (Menu key), macOS layout trimmed to what a TV needs: a connectivity module (Wi-Fi, Bluetooth,
 * Screen Share), Sleep Timer with StandBy and Turn Off beside it, Sound, and Now Playing. Everything else lives in Settings.
 */
final class ControlCenter extends FrameLayout {
    /** Where the panel lives: inside Glass TV, or as a system-wide overlay over any app (CcOverlay). */
    interface Host {
        void close();
        void toast(String s);
        void confirm(String title, String message, String ok, Runnable onOk);
        /** "settings", "settings:wifi", "settings:bluetooth" or "standby": things that live in the launcher. */
        void launcher(String what);
    }

    private final Context a;
    private final Host host;
    private final Prefs P;
    private final TextView clock;
    private final CcParts.Toggle wifi, bt, share, sleep, radio;
    private final CcParts.NowPlaying np;
    static Runnable sleepTask;
    static int sleepMinutes;
    static long sleepAt;
    // strict grid, dp: two equal columns of COL with GAP between; the top block is TOP tall
    private static final int GAP = 8, COL = 146, INNER = COL * 2 + GAP, PAD = 14, TOP = COL, MOD_H = 64; // TOP = COL keeps the two squares square

    ControlCenter(MainActivity m) { this(m, m.ccHost()); }

    ControlCenter(Context a, Host host) {
        super(a);
        this.a = a;
        this.host = host;
        this.P = Prefs.get(a);
        setBackgroundColor(0x33000000);
        setClickable(true);
        setFocusable(false);
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(PAD), Ui.dp(PAD - 2), Ui.dp(PAD), Ui.dp(PAD));
        Glass.Pane pane = new Glass.Pane(panel, false, 26);
        pane.tint = 0xE61C1C1E; // near-opaque graphite: legible over any wallpaper
        pane.solid = 0xF51C1C1E;
        pane.noBlur = !(a instanceof MainActivity);
        panel.setBackground(pane);

        // header: time · date, settings
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        clock = Ui.text(a, 15, 0xFFFFFFFF, android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        clock.setShadowLayer(0, 0, 0, 0);
        head.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
        CcParts.Round set = new CcParts.Round(a, "gear");
        head.addView(set, new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        panel.addView(head, new LinearLayout.LayoutParams(Ui.dp(INNER), Ui.dp(32)));

        // top block: connectivity group | sleep timer over two squares
        LinearLayout top = row();
        LinearLayout conn = column();
        conn.setBackground(CcParts.group());
        conn.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        wifi = new CcParts.Toggle(a, "wifi", "Wi-Fi", CcParts.BLUE, false);
        bt = new CcParts.Toggle(a, "bt", "Bluetooth", CcParts.BLUE, false);
        share = new CcParts.Toggle(a, "screen", "Screen Share", CcParts.BLUE, false);
        for (View v : new View[]{wifi, bt, share}) conn.addView(v, new LinearLayout.LayoutParams(-1, 0, 1));
        top.addView(conn, new LinearLayout.LayoutParams(Ui.dp(COL), -1));

        LinearLayout right = column();
        int half = (TOP - GAP) / 2;
        sleep = new CcParts.Toggle(a, "timer", "Sleep Timer", CcParts.INDIGO, true);
        right.addView(sleep, new LinearLayout.LayoutParams(-1, Ui.dp(half)));
        LinearLayout squares = row();
        CcParts.Square standby = new CcParts.Square(a, "clock", "StandBy"), off = new CcParts.Square(a, "power", "Power");
        squares.addView(standby, new LinearLayout.LayoutParams(Ui.dp(half), -1));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(Ui.dp(half), -1);
        olp.leftMargin = Ui.dp(GAP);
        squares.addView(off, olp);
        LinearLayout.LayoutParams sqp = new LinearLayout.LayoutParams(-1, Ui.dp(half));
        sqp.topMargin = Ui.dp(GAP);
        right.addView(squares, sqp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Ui.dp(COL), -1);
        rp.leftMargin = Ui.dp(GAP);
        top.addView(right, rp);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Ui.dp(INNER), Ui.dp(TOP));
        tp.topMargin = Ui.dp(10);
        panel.addView(top, tp);

        panel.addView(new CcParts.Sound(a), full());
        radio = new CcParts.Toggle(a, "moon", "Quran radio", 0xFF30D158, true);
        panel.addView(radio, full());
        np = new CcParts.NowPlaying(a);
        panel.addView(np, full());

        // actions
        wifi.setOnClickListener(v -> toggleWifi());
        wifi.setOnLongClickListener(v -> { host.launcher("settings:wifi"); return true; });
        bt.setOnClickListener(v -> toggleBt());
        bt.setOnLongClickListener(v -> { host.launcher("settings:bluetooth"); return true; });
        share.setOnClickListener(v -> {
            boolean on = !P.bool("castEnabled", true);
            P.put("castEnabled", on);
            if (!on) ScreenCast.disable();
            host.toast(on ? "Screen sharing with phone turned on" : "Screen sharing turned off");
            refresh();
        });
        sleep.setOnClickListener(v -> {
            int[] steps = {0, 15, 30, 45, 60, 90, 120};
            int i = 0;
            while (i < steps.length && steps[i] != sleepMinutes) i++;
            setSleep(a, steps[(i + 1) % steps.length]);
            refresh();
        });
        standby.setOnClickListener(v -> host.launcher("standby"));
        off.setOnClickListener(v -> {
            host.close();
            if (HomeKeyService.inst != null) PowerMenu.show(HomeKeyService.inst); else turnOff(a);
        });
        set.setOnClickListener(v -> host.launcher("settings"));
        radio.setOnClickListener(v -> { QuranRadio.toggle(a); refresh(); postDelayed(this::refresh, 1500); });
        radio.setOnLongClickListener(v -> { host.launcher("settings:radio"); return true; }); // pick a station
        np.onPlay = () -> { Media.playPause(a); postDelayed(this::refreshMedia, 400); };
        np.onBack = () -> { Ui.io.execute(() -> Media.seek(a, -10000)); postDelayed(this::refreshMedia, 400); };
        np.onFwd = () -> { Ui.io.execute(() -> Media.seek(a, 10000)); postDelayed(this::refreshMedia, 400); };

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        lp.setMargins(0, Ui.dp(20), Ui.dp(24), 0);
        addView(panel, lp);
        refresh();
        refreshMedia();
        post(wifi::requestFocus);
        panel.setTranslationY(-Ui.dp(14));
        panel.setAlpha(0f);
        panel.animate().translationY(0).alpha(1).setDuration(300).setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)).start();
    }

    private LinearLayout row() { LinearLayout r = new LinearLayout(a); r.setOrientation(LinearLayout.HORIZONTAL); return r; }
    private LinearLayout column() { LinearLayout r = new LinearLayout(a); r.setOrientation(LinearLayout.VERTICAL); return r; }
    private LinearLayout.LayoutParams full() { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(INNER), Ui.dp(MOD_H)); p.topMargin = Ui.dp(GAP); return p; }

    private void refreshMedia() {
        org.json.JSONObject m = Media.now(a);
        String pkg = Media.activePkg(a);
        Apps.App app = Apps.byPkg.get(pkg);
        String title = m.optString("title", "");
        np.active = !title.isEmpty();
        np.title = title.isEmpty() ? "Not Playing" : title;
        np.app = app != null ? app.label : "";
        np.icon = app != null ? (app.icon != null ? app.icon : app.banner) : null;
        if (app == null && !pkg.isEmpty()) { // over another app the launcher's app list may not be loaded: ask the system
            try {
                android.content.pm.PackageManager pm = a.getPackageManager();
                np.app = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
                np.icon = pm.getApplicationIcon(pkg);
            } catch (Exception ignored) { }
        }
        np.playing = m.optBoolean("playing", false);
        np.invalidate();
    }

    private void refresh() {
        Date now = new Date();
        String t = new SimpleDateFormat("h:mm a", Locale.US).format(now).toLowerCase(Locale.ROOT);
        android.text.SpannableString s = new android.text.SpannableString(t + "   " + new SimpleDateFormat("EEE d MMM", Locale.US).format(now));
        s.setSpan(new android.text.style.ForegroundColorSpan(CcParts.SUB), t.length(), s.length(), 0);
        clock.setText(s);
        WifiManager wm = (WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        ConnectivityManager cm = (ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        boolean wOn = wm != null && wm.isWifiEnabled();
        boolean wConn = ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_WIFI;
        boolean eth = ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_ETHERNET;
        String d = wOn ? "Not Connected" : "Off";
        if (wConn && wm != null) {
            WifiInfo wi = wm.getConnectionInfo();
            String ssid = wi.getSSID() == null ? "" : wi.getSSID().replace("\"", "");
            d = ssid.isEmpty() || ssid.contains("unknown") ? "Connected" : ssid;
        } else if (eth) d = "Ethernet";
        wifi.set(wOn || eth, d);
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        boolean bOn = ba != null && ba.isEnabled();
        String dev = bOn ? connectedDevices(ba) : "";
        bt.set(bOn, ba == null ? "Unavailable" : !bOn ? "Off" : dev.isEmpty() ? "On" : dev);
        boolean cast = P.bool("castEnabled", true);
        share.set(cast, cast ? "Phone can view" : "Off");
        long left = sleepMinutes == 0 ? 0 : Math.max(0, (sleepAt - System.currentTimeMillis()) / 60000 + 1);
        radio.set(QuranRadio.on(), QuranRadio.on() ? (QuranRadio.connecting() ? "Connecting… " : "") + QuranRadio.name(a) : "OK to play · hold for stations");
        sleep.set(sleepMinutes != 0, sleepMinutes == 0 ? "Off" : left + " min left");
    }

    /** Names of connected Bluetooth devices (remote, headphones); "isConnected" is hidden API, so reflect. */
    private static String connectedDevices(BluetoothAdapter ba) {
        StringBuilder sb = new StringBuilder();
        try {
            for (BluetoothDevice d : ba.getBondedDevices()) {
                boolean c = false;
                try { c = (Boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d); } catch (Exception ignored) { }
                if (c && d.getName() != null) { if (sb.length() > 0) sb.append(", "); sb.append(d.getName()); }
            }
        } catch (Exception ignored) { }
        return sb.toString();
    }

    private void toggleWifi() {
        WifiManager wm = (WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) { settings(Settings.ACTION_WIFI_SETTINGS); return; }
        if (wm.isWifiEnabled()) {
            host.confirm("Turn off Wi-Fi?", "This disconnects the TV from the internet and the phone page will stop working.", "Turn off",
                    () -> { wm.setWifiEnabled(false); postDelayed(this::refresh, 1200); });
        } else {
            wm.setWifiEnabled(true);
            postDelayed(this::refresh, 1500);
        }
    }

    private void toggleBt() {
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba == null) return;
        if (!ba.isEnabled()) { ba.enable(); postDelayed(this::refresh, 1500); return; }
        host.confirm("Turn off Bluetooth?", "The Xiaomi remote works over Bluetooth: if you turn it off, the remote disconnects and you can only control the TV from your phone.", "Turn off",
                () -> { ba.disable(); postDelayed(this::refresh, 1500); });
    }

    private void settings(String action) {
        try { a.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { a.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    }

    /** Puts the box to sleep (the TV follows over HDMI-CEC); without device admin, falls back to the screensaver. */
    static void turnOff(Context c) { turnOff(c, false); }

    /** ask: from the Power menu, offer Android's one-time "activate device admin" screen when it isn't on yet. */
    static void turnOff(Context c, boolean ask) {
        android.app.admin.DevicePolicyManager dpm = (android.app.admin.DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        android.content.ComponentName admin = new android.content.ComponentName(c, Admin.class);
        try {
            if (dpm != null && dpm.isAdminActive(admin)) { dpm.lockNow(); return; }
            if (ask) {
                c.startActivity(new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION, "So the Sleep button can actually turn off the device and the TV")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
        } catch (Exception ignored) { }
        if (HomeKeyService.inst == null || !HomeKeyService.inst.performGlobalAction(8 /* GLOBAL_ACTION_LOCK_SCREEN */)) startDream(c);
    }

    static void setSleep(Context a, int minutes) {
        if (sleepTask != null) Ui.main.removeCallbacks(sleepTask);
        sleepMinutes = minutes;
        if (minutes == 0) { say(a, "Sleep timer off"); return; }
        Context app = a.getApplicationContext();
        sleepTask = () -> {
            sleepMinutes = 0;
            turnOff(app);
        };
        sleepAt = System.currentTimeMillis() + minutes * 60_000L;
        Ui.main.postDelayed(sleepTask, minutes * 60_000L);
        say(a, "Device will sleep in " + minutes + " min");
    }

    /** The launcher's own banner when it is on screen, else a system toast (over another app). */
    static void say(Context c, String s) {
        if (MainActivity.live != null && MainActivity.inFront) MainActivity.live.toast(s);
        else android.widget.Toast.makeText(c.getApplicationContext(), s, android.widget.Toast.LENGTH_LONG).show();
    }

    static void startDream(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_MAIN).setClassName("com.android.systemui", "com.android.systemui.Somnambulator")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            c.startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    /** Kills cached background processes of installed apps. Returns MB freed (approximate). */
    static long freeMemory(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long before = mi.availMem;
        for (Apps.App ap : Apps.all) am.killBackgroundProcesses(ap.pkg);
        for (String s : new String[]{"com.google.android.youtube.tv", "com.netflix.ninja", "com.google.android.katniss",
                "com.google.android.tvrecommendations", "com.android.vending", "com.google.android.gms.persistent"})
            am.killBackgroundProcesses(s);
        am.getMemoryInfo(mi);
        return (mi.availMem - before) / 1048576;
    }
}
