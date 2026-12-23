package com.mo.glasstv;

import android.app.ActivityManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Automatic RAM cleaner for a 2 GB box. Android frees memory late: compressed swap fills first and everything
 * slows down before its low-memory killer acts. Once a minute (screen on) this reads MemAvailable; above the
 * high mark (85% used by default) it frees apps least-recently-used first, one at a time, re-measuring after
 * each, until usage is down to the low mark (60%). At most once every 5 minutes, all on the device, no network.
 *
 * Never touched: the app on screen, anything playing or paused mid-video in the last 30 minutes, the last two apps
 * used, Glass TV, AirPlay, the keyboard and the system/Google services. killBackgroundProcesses itself only
 * stops processes Android already treats as background, so a foreground or perceptible one is safe anyway.
 */
final class RamCleaner {
    private static final long EVERY = 60_000L, MIN_GAP = 5 * 60_000L;
    private static final Set<String> KEEP = new HashSet<>(Arrays.asList(
            "io.github.jqssun.airplay", "org.liskovsoft.androidtv.rukeyboard", "com.google.android.tv.remote.service",
            "com.google.android.katniss", "com.google.android.gms", "com.google.android.apps.mediashell",
            "com.google.android.tvlauncher", "com.android.systemui", "com.android.providers.tv"));
    private static long lastRun;
    private static Runnable loop;
    private static volatile boolean busy;

    static boolean idle() { return !busy; }

    static boolean enabled(Prefs p) { return p.bool("ramAuto", true); }
    static int high(Prefs p) { return parse(p.str("ramHigh", "85"), 85); }
    static int low(Prefs p) { return parse(p.str("ramLow", "60"), 60); }

    /** Started by HomeKeyService (always running); cheap: one read of /proc/meminfo a minute. */
    static void start(Context c) {
        Context app = c.getApplicationContext();
        stop();
        loop = new Runnable() {
            @Override public void run() {
                check(app, false);
                Ui.main.postDelayed(this, EVERY);
            }
        };
        Ui.main.postDelayed(loop, EVERY);
    }

    static void stop() { if (loop != null) Ui.main.removeCallbacks(loop); loop = null; }

    /** {total, available} in MB, from the kernel (what the system itself uses to decide). */
    static long[] memory() {
        long total = 0, avail = 0;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("MemTotal:")) total = kb(l) / 1024;
                else if (l.startsWith("MemAvailable:")) avail = kb(l) / 1024;
            }
        } catch (Exception ignored) { }
        return new long[]{total, avail};
    }

    static int usedPercent() {
        long[] m = memory();
        return m[0] <= 0 ? 0 : (int) Math.round(100.0 * (m[0] - m[1]) / m[0]);
    }

    /** force = Settings' "clean now": ignores the high mark and the 5-minute gap. */
    static void check(Context c, boolean force) {
        Prefs p = Prefs.get(c);
        if (busy || (!force && !enabled(p))) return;
        if (!force && SystemClock.elapsedRealtime() - lastRun < MIN_GAP) return;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (!force && pm != null && !pm.isInteractive()) return;
        if (!force && usedPercent() < high(p)) return;
        busy = true;
        lastRun = SystemClock.elapsedRealtime();
        Ui.io.execute(() -> { try { clean(c, p); } finally { busy = false; } });
    }

    private static void clean(Context c, Prefs p) {
        long before = memory()[1];
        int startPct = usedPercent(), target = low(p);
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<String> killed = new ArrayList<>();
        for (String pkg : candidates(c)) {
            if (usedPercent() <= target) break;
            long a0 = memory()[1];
            am.killBackgroundProcesses(pkg); // a package that isn't running costs nothing here
            SystemClock.sleep(250); // the kernel needs a moment to return the memory
            if (memory()[1] - a0 >= 4) killed.add(pkg); // log only apps that were really holding memory
        }
        long freed = Math.max(0, memory()[1] - before);
        log(p, startPct, usedPercent(), freed, killed);
    }

    /** Apps to free, least recently used first, with everything on the keep-list left out. */
    static List<String> candidates(Context c) {
        if (Apps.all.isEmpty()) Apps.load(c);
        Set<String> keep = new HashSet<>(KEEP);
        keep.add(c.getPackageName());
        String front = HomeKeyService.front();
        if (!front.isEmpty()) keep.add(front);
        Map<String, Long> last = lastUsed(c);
        keep.addAll(playing(c, last));
        // the two most recently used apps (besides the one on screen) stay, so going back to them is instant
        List<String> recent = new ArrayList<>(last.keySet());
        recent.sort((x, y) -> Long.compare(last.get(y), last.get(x)));
        int kept = 0;
        for (String r : recent) {
            if (kept >= 2) break;
            if (keep.contains(r) || !Apps.byPkg.containsKey(r)) continue;
            keep.add(r);
            kept++;
        }
        List<String> out = new ArrayList<>();
        for (Apps.App a : Apps.all) if (!keep.contains(a.pkg)) out.add(a.pkg);
        if (!keep.contains("com.android.vending")) out.add("com.android.vending"); // Play Store: not on the home grid
        out.sort((x, y) -> Long.compare(last.getOrDefault(x, 0L), last.getOrDefault(y, 0L)));
        return out;
    }

    /**
     * Packages with media in progress: playing, or paused and used in the last 30 minutes (a video you stepped
     * away from to check something). Neither is closed, so you can go back and resume where you stopped.
     */
    private static Set<String> playing(Context c, Map<String, Long> last) {
        Set<String> out = new HashSet<>();
        long recent = System.currentTimeMillis() - 30 * 60_000L;
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : m.getActiveSessions(new ComponentName(c, NotifListener.class))) {
                PlaybackState st = mc.getPlaybackState();
                int s = st == null ? 0 : st.getState();
                boolean live = s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
                boolean resumable = s == PlaybackState.STATE_PAUSED && last.getOrDefault(mc.getPackageName(), 0L) > recent;
                if (live || resumable) out.add(mc.getPackageName());
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Last time each app was in front (usage access, granted once over adb); empty without it. */
    private static Map<String, Long> lastUsed(Context c) {
        Map<String, Long> out = new HashMap<>();
        try {
            UsageStatsManager u = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            List<UsageStats> l = u.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 3 * 86_400_000L, now);
            if (l != null) for (UsageStats s : l) {
                Long t = out.get(s.getPackageName());
                if (t == null || s.getLastTimeUsed() > t) out.put(s.getPackageName(), s.getLastTimeUsed());
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static void log(Prefs p, int from, int to, long freedMb, List<String> pkgs) {
        try {
            JSONArray old = new JSONArray(p.str("ramLog", "[]")), l = new JSONArray();
            JSONArray names = new JSONArray();
            for (String k : pkgs) { Apps.App a = Apps.byPkg.get(k); names.put(a != null ? a.label : k); }
            l.put(new JSONObject().put("t", System.currentTimeMillis()).put("from", from).put("to", to).put("mb", freedMb).put("apps", names));
            for (int i = 0; i < old.length() && l.length() < 20; i++) l.put(old.get(i));
            p.put("ramLog", l.toString());
        } catch (Exception ignored) { }
    }

    private static long kb(String l) { try { return Long.parseLong(l.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; } }
    private static int parse(String s, int d) { try { return Integer.parseInt(s); } catch (Exception e) { return d; } }
}
