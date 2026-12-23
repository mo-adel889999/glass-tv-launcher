package com.mo.glasstv;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Adhan alerts, ported from the TvHome launcher and fitted to Glass TV. An exact alarm fires at every prayer
 * (and optionally a few minutes before it), whatever is on screen, and is re-armed after each alert, at boot,
 * after an update and whenever the prayer settings change.
 *
 *   full   - the owner's recording on a full-screen Glass page (AdhanActivity); every other app is closed for it
 *            (paused when it listens to audio focus, force-stopped when it does not), the volume set for the adhan
 *            and put back exactly afterwards
 *   banner - a Liquid Glass card at the top of the screen (AdhanBanner) with a soft chime
 *   off    - nothing (the home screen still counts down)
 *
 * A sleeping TV is never switched on: with the screen off the alert is skipped. A wrong clock right after boot
 * (alarm firing far from any prayer) is ignored too.
 */
public final class Adhan extends BroadcastReceiver {
    static final String FIRE = "com.mo.glasstv.ADHAN", REMIND = "com.mo.glasstv.ADHAN_SOON", TZSYNC = "com.mo.glasstv.TZSYNC";
    /** A full adhan on demand from adb (Settings > Adhan > Try it now works too); needs the key in adhanTestKey. */
    static final String TEST = "com.mo.glasstv.ADHAN_TEST";
    static final int[] FIVE = {0, 2, 3, 4, 5}; // Prayer indexes: Fajr, Dhuhr, Asr, Maghrib, Isha
    private static final String AUDIO_PREFS = "adhanAudio";

    // ---------------- settings ----------------

    /** "full", "banner" or "off"; without a saved choice, a recording means the full page. */
    static String mode(Context c) {
        Prefs p = Prefs.get(c);
        String m = p.str("adhanMode", null);
        if (m != null) return m;
        return recording(c) != null ? "full" : p.bool("azan", true) ? "banner" : "off";
    }
    /** Full stop: close every other app for the adhan, not only pause the ones that answer audio focus. */
    static boolean stopApps(Prefs p) { return p.bool("adhanStop", false); } // owner: pause and come back, never close
    static boolean enabledFor(Prefs p, int prayer) { return p.bool("adhanOn" + prayer, true); }
    static int remindBefore(Prefs p) { try { return Integer.parseInt(p.str("adhanBefore", "0")); } catch (Exception e) { return 0; } }
    static int volume(Prefs p) { try { return Integer.parseInt(p.str("adhanVol", "60")); } catch (Exception e) { return 60; } }

    /** The owner's recording, uploaded from the phone page. */
    static File recording(Context c) {
        File f = new File(c.getFilesDir(), "adhan.audio");
        return f.isFile() && f.length() > 1024 ? f : null;
    }

    /** "Mute the next adhan": remembers that prayer's time; it passes by silently, once. */
    static void skipNext(Context c, boolean on) {
        long[] n = nextPrayer(Prefs.get(c), 0);
        Prefs.get(c).put("adhanSkipAt", on && n != null ? String.valueOf(n[1]) : "0");
    }

    static boolean skipNextSet(Context c) {
        long at = 0;
        try { at = Long.parseLong(Prefs.get(c).str("adhanSkipAt", "0")); } catch (Exception ignored) { }
        return at > System.currentTimeMillis() - 3 * 60_000L;
    }

    // ---------------- scheduling ----------------

    /** {prayer index, epoch ms} of the next enabled prayer at least `after` ms from now, within two days. */
    static long[] nextPrayer(Prefs p, long after) {
        Prayer.configure(p);
        Calendar day = Calendar.getInstance();
        long now = System.currentTimeMillis() + after;
        for (int d = 0; d < 3; d++) {
            int[] t = Prayer.times(day, p.lat(), p.lon());
            for (int i : FIVE) {
                if (!enabledFor(p, i)) continue;
                Calendar c = (Calendar) day.clone();
                c.set(Calendar.HOUR_OF_DAY, t[i] / 60);
                c.set(Calendar.MINUTE, t[i] % 60);
                c.set(Calendar.SECOND, 0);
                c.set(Calendar.MILLISECOND, 0);
                if (c.getTimeInMillis() > now) return new long[]{i, c.getTimeInMillis()};
            }
            day.add(Calendar.DAY_OF_MONTH, 1);
        }
        return null;
    }

    static void schedule(Context c) {
        EgyptTime.apply(c);
        Prefs p = Prefs.get(c);
        upgrade(c, p);
        AdbBridge.start(c); // warmed up now, so at the prayer the shell is ready to close apps without delay
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent fire = pending(c, FIRE, 41), remind = pending(c, REMIND, 42);
        am.cancel(fire);
        am.cancel(remind);
        if ("off".equals(mode(c))) return;
        long[] n = nextPrayer(p, 45_000L); // a little grace so an early alarm is not re-armed for the same prayer
        if (n == null) return;
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, n[1], fire);
        int before = remindBefore(p);
        if (before > 0 && n[1] - before * 60_000L > System.currentTimeMillis() + 30_000L)
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, n[1] - before * 60_000L, remind);
    }

    private static PendingIntent pending(Context c, String action, int code) {
        return PendingIntent.getBroadcast(c, code, new Intent(c, Adhan.class).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /**
     * Once after this update: the full stop is the behaviour the owner asked for, and a recording already
     * uploaded means the full page (where the other apps are closed) rather than the banner card.
     */
    private static void upgrade(Context c, Prefs p) {
        if (p.bool("adhanFullStop", false)) return;
        p.put("adhanFullStop", true);
        if (recording(c) != null && !"off".equals(p.str("adhanMode", ""))) p.put("adhanMode", "full");
    }

    /** Secret for the adb test broadcast, so no other app on the TV can fire an adhan at will. */
    private static String testKey(Context c) {
        Prefs p = Prefs.get(c);
        String k = p.str("adhanTestKey", "");
        if (k.isEmpty()) { k = Long.toHexString(new java.security.SecureRandom().nextLong()); p.put("adhanTestKey", k); }
        return k;
    }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        try {
            if (FIRE.equals(a)) fire(c);
            else if (REMIND.equals(a)) remind(c);
            else if (TEST.equals(a)) test(c, i);
            if (!FIRE.equals(a) && !REMIND.equals(a)) EgyptTime.syncSystem(c); // changeover, boot, update, clock change
        } finally {
            schedule(c);
            if (!FIRE.equals(a) && !REMIND.equals(a)) restoreVolumeIfLeft(c);
        }
    }

    /** The adb test: a full adhan now, shown exactly as the alarm would show it. */
    private static void test(final Context c, Intent i) {
        String key = i.getStringExtra("key");
        if (key == null || !key.equals(testKey(c))) return;
        Ui.post(() -> {
            long[] n = nextPrayer(Prefs.get(c), 0);
            show(c, n == null ? 4 : (int) n[0], "off".equals(mode(c)) ? "full" : mode(c));
        });
    }

    /** Which prayer is it now? The enabled one whose time is within a minute; -1 if none (wrong clock). */
    private static int prayerNow(Prefs p) {
        Prayer.configure(p);
        Calendar now = Calendar.getInstance();
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int[] t = Prayer.times(now, p.lat(), p.lon());
        for (int i : FIVE) if (Math.abs(t[i] - m) <= 1) return i;
        return -1;
    }

    private static boolean screenOn(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }

    static void fire(Context c) {
        EgyptTime.apply(c);
        Prefs p = Prefs.get(c);
        String mode = mode(c);
        int prayer = prayerNow(p);
        if ("off".equals(mode) || prayer < 0 || !enabledFor(p, prayer) || !screenOn(c)) return;
        if (skipNextSet(c)) { p.put("adhanSkipAt", "0"); return; } // muted once
        show(c, prayer, mode);
    }

    /** Also used by "Try it now" (prayer = the next one). */
    static void show(Context c, int prayer, String mode) {
        frontAtFire = HomeKeyService.front(); // read before the adhan page covers it
        if ("full".equals(mode) && recording(c) != null) {
            // pause the player while it is still the window in front (Hydra takes the Pause key only then),
            // then cover it; it stays open underneath and plays on after the adhan
            silenceOthers(c);
            Ui.main.postDelayed(() -> { try { AdhanActivity.open(c, prayer); } catch (Exception e) { AdhanBanner.show(c, prayer, 0); } }, 600);
            return;
        }
        Ui.post(() -> AdhanBanner.show(c, prayer, 0));
    }

    private static void remind(Context c) {
        EgyptTime.apply(c);
        Prefs p = Prefs.get(c);
        int before = remindBefore(p);
        long[] n = nextPrayer(p, 0);
        if (before <= 0 || n == null || "off".equals(mode(c)) || !screenOn(c) || skipNextSet(c)) return;
        long mins = Math.round((n[1] - System.currentTimeMillis()) / 60_000.0);
        if (mins < 1 || mins > before + 1) return;
        Ui.post(() -> AdhanBanner.show(c, (int) n[0], (int) mins));
    }

    // ---------------- audio ----------------

    static final AudioAttributes MEDIA = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    /**
     * Soft chime for the banner (no recording uploaded). A muted TV, or one at zero, is turned up for it and put
     * back right after, so the prayer is never missed in silence.
     */
    static void chime(Context c) {
        Context app = c.getApplicationContext();
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        boolean silent = am.isStreamMute(AudioManager.STREAM_MUSIC) || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
        if (silent) raiseVolume(app);
        Runnable done = () -> { if (silent) restoreVolumeIfLeft(app); };
        try {
            AssetFileDescriptor fd = app.getAssets().openFd("sounds/adhan_chime.wav");
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(MEDIA);
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            fd.close();
            mp.setOnCompletionListener(p -> { p.release(); done.run(); });
            mp.setOnPreparedListener(MediaPlayer::start);
            mp.prepareAsync();
            Ui.main.postDelayed(() -> { try { mp.release(); } catch (Exception ignored) { } done.run(); }, 12_000);
        } catch (Exception e) { done.run(); }
    }

    // ---------------- pause / resume what was playing ----------------

    private static final java.util.List<MediaController> paused = new java.util.ArrayList<>();
    private static boolean pausedByKey, pausedByWindow;

    /** Pauses whatever is playing and remembers it, so resumeOthers() can start it again after the adhan. */
    private static boolean silenced;

    static void silenceOthers(Context c) {
        if (silenced) return; // already done (the banner pauses before it takes the screen, playRecording asks again)
        silenced = true;
        paused.clear();
        pausedByKey = false;
        pausedByWindow = false;
        boolean radio = QuranRadio.on() && !QuranRadio.held();
        QuranRadio.suspend(); // our own radio: held, and back on with resumeOthers()
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : m.getActiveSessions(new ComponentName(c, NotifListener.class))) {
                PlaybackState st = mc.getPlaybackState();
                if (c.getPackageName().equals(mc.getPackageName()) || st == null || st.getState() != PlaybackState.STATE_PLAYING) continue;
                mc.getTransportControls().pause();
                paused.add(mc);
            }
        } catch (Exception ignored) { } // no notification access: the Pause key below still works for most players
        if (paused.isEmpty() && !radio && am.isMusicActive()) { // (the radio's own sound fades a moment after it is held) // a player without a session (Shahid...): the media Pause key
            // the system key reaches the window in front (Hydra...); dispatchMediaKeyEvent only reaches another app's session
            if (!AdbBridge.send(c, "k " + KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) mediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE);
            else pausedByWindow = true;
            pausedByKey = true;
        }
        // a player that ignored the first pause gets one more
        Ui.main.postDelayed(() -> {
            for (MediaController mc : paused) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) mc.getTransportControls().pause();
            }
        }, 1200);
    }

    /** Starts again exactly what silenceOthers() paused. */
    static void resumeOthers(Context c) {
        for (MediaController mc : paused) {
            try {
                PlaybackState st = mc.getPlaybackState();
                if (st == null || st.getState() != PlaybackState.STATE_PLAYING) mc.getTransportControls().play();
            } catch (Exception ignored) { }
        }
        if (pausedByWindow) AdbBridge.send(c, "k " + KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); // toggles it back on
        else if (pausedByKey) mediaKey((AudioManager) c.getSystemService(Context.AUDIO_SERVICE), KeyEvent.KEYCODE_MEDIA_PLAY);
        QuranRadio.resume();
        paused.clear();
        pausedByKey = false;
        pausedByWindow = false;
        silenced = false;
    }

    private static void mediaKey(AudioManager am, int code) {
        try {
            long t = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        } catch (Exception ignored) { }
    }

    // ---------------- closing every other app ----------------

    /** Where the adhan fired from, read in show() before the page covers it. */
    private static volatile String frontAtFire = "";
    static String frontBefore() { return frontAtFire == null ? "" : frontAtFire; }

    /** Apps to keep closed for this adhan, and the ones the shell has already force-stopped. */
    private static final Set<String> closed = new LinkedHashSet<>();
    private static final Set<String> stopped = new HashSet<>();
    private static Runnable guard;

    /** Never closed: the system and what keeps the TV usable (keyboard, Play Store, our own apps). */
    private static final Set<String> KEEP = new HashSet<>(Arrays.asList(
            "com.android.systemui", "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
            "com.android.tv.settings", "com.google.android.tvlauncher", "com.google.android.katniss",
            "com.google.android.apps.mediashell", "com.android.providers.tv", "com.android.shell",
            "com.android.settings", "org.liskovsoft.androidtv.rukeyboard"));

    /** Apps the owner can open: the only ones worth closing. */
    private static Set<String> launchable(Context c) {
        Set<String> out = new HashSet<>();
        PackageManager pm = c.getPackageManager();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo r : pm.queryIntentActivities(i, 0)) if (r.activityInfo != null) out.add(r.activityInfo.packageName);
        }
        out.removeAll(KEEP);
        out.remove(c.getPackageName());
        return out;
    }

    /** The app in front, anything with a media session, and the last few opened. */
    private static List<String> targets(Context c) {
        Set<String> users = launchable(c), out = new LinkedHashSet<>();
        add(out, users, c, frontAtFire);
        add(out, users, c, HomeKeyService.front());
        for (MediaController mc : sessions(c)) add(out, users, c, mc.getPackageName());
        try {
            UsageStatsManager u = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            List<UsageStats> l = u == null ? null : u.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 6 * 3_600_000L, now);
            if (l != null) {
                l.sort((x, y) -> Long.compare(y.getLastTimeUsed(), x.getLastTimeUsed()));
                for (int i = 0; i < l.size() && out.size() < 12; i++) add(out, users, c, l.get(i).getPackageName());
            }
        } catch (Exception ignored) { } // usage access not granted: the front app and the sessions still count
        return new ArrayList<>(out);
    }

    private static void add(Set<String> out, Set<String> users, Context c, String pkg) {
        if (pkg != null && !pkg.isEmpty() && !pkg.equals(c.getPackageName()) && users.contains(pkg)) out.add(pkg);
    }

    private static List<MediaController> sessions(Context c) {
        List<MediaController> out = new ArrayList<>();
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m != null) out.addAll(m.getActiveSessions(new ComponentName(c, NotifListener.class)));
        } catch (Exception ignored) { } // no notification access: nothing to enumerate
        return out;
    }

    /**
     * Everything else out of the way for the adhan: the app in front, the last few opened and anything playing
     * are paused (a player keeps its place) and then killed while they sit in the background, which Android
     * allows; an app that holds a foreground service and survives that is force-stopped by the shell bridge.
     */
    static void stopEverything(Context c) {
        final Context app = c.getApplicationContext();
        List<String> t = targets(app);
        if (t.isEmpty()) return;
        closed.clear();
        closed.addAll(t);
        stopped.clear();
        ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) for (String pkg : t) { try { am.killBackgroundProcesses(pkg); } catch (Exception ignored) { } }
        if (guard == null) guard = new Runnable() {
            @Override public void run() {
                if (player == null && !AdhanActivity.running) { guard = null; return; }
                enforce(app);
                Ui.main.postDelayed(this, 2000);
            }
        };
        Ui.main.removeCallbacks(guard);
        Ui.main.postDelayed(guard, 1200);
        // a second pass once the page has settled: the first kill can land while the app behind is still visible
        Ui.main.postDelayed(() -> { if (AdhanActivity.running && !closed.isEmpty()) { stopped.clear(); enforce(app); } }, 4500);
    }

    /** Closes what came back or ignored the pause; the adhan keeps the TV to itself. */
    private static void enforce(Context c) {
        for (MediaController mc : sessions(c)) {
            String pkg = mc.getPackageName();
            if (pkg == null || pkg.equals(c.getPackageName())) continue;
            PlaybackState st = mc.getPlaybackState();
            int s = st == null ? 0 : st.getState();
            if (s != PlaybackState.STATE_PLAYING && s != PlaybackState.STATE_BUFFERING) continue;
            try { mc.getTransportControls().pause(); } catch (Exception ignored) { }
            closed.add(pkg);
            stopped.add(pkg);
            AdbBridge.forceStop(c, pkg); // it kept playing: close it properly
        }
        for (String pkg : closed) if (stopped.add(pkg)) AdbBridge.forceStop(c, pkg); // first pass for this adhan
    }

    /** After a full-stop adhan: nothing to resume, and our own radio stays off. */
    private static void forgetOthers() {
        paused.clear();
        pausedByKey = false;
        pausedByWindow = false;
        silenced = false;
        QuranRadio.stop();
        if (guard != null) Ui.main.removeCallbacks(guard);
        guard = null;
        closed.clear();
        stopped.clear();
    }

    // ---------------- the recording ----------------

    private static MediaPlayer player;
    private static android.media.AudioFocusRequest focus;
    private static Runnable onEnd;
    private static Context appCtx;
    private static final Runnable SAFETY = () -> stopRecording(null);

    static boolean playing() { return player != null; }

    /** 0..1 of the recording played. */
    private static volatile boolean prepared; // asking a preparing player for its duration is an error on Amlogic

    static float progress() {
        try { return player != null && prepared && player.getDuration() > 0 ? player.getCurrentPosition() / (float) player.getDuration() : 0; }
        catch (Exception e) { return 0; }
    }

    /**
     * Plays the owner's recording: pauses what was playing, takes audio focus, sets the adhan volume. When it ends
     * (or stopRecording is called) everything is put back: volume, mute, and the paused apps resume. Main thread.
     */
    static boolean playRecording(Context c, Runnable whenDone) {
        File f = recording(c);
        if (f == null) return false;
        if (player != null) stopRecording(c);
        Context app = c.getApplicationContext();
        appCtx = app;
        onEnd = whenDone;
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        silenceOthers(app);
        if ("full".equals(mode(app)) && stopApps(Prefs.get(app))) stopEverything(app);
        try {
            focus = new android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(MEDIA)
                    .setOnAudioFocusChangeListener(ch -> { }).build();
            am.requestAudioFocus(focus);
        } catch (Exception ignored) { }
        AdhanActivity.running = true;
        // the adhan plays at the TV's own volume; only a muted / zero TV is turned up, so it is never missed
        if (am.isStreamMute(AudioManager.STREAM_MUSIC) || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) raiseVolume(app);
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(MEDIA);
            player.setDataSource(f.getPath());
            prepared = false;
            player.setOnPreparedListener(mp -> { prepared = true; mp.start(); });
            player.setOnCompletionListener(mp -> stopRecording(app));
            player.setOnErrorListener((mp, w, e) -> { stopRecording(app); return true; });
            player.prepareAsync();
        } catch (Exception e) { stopRecording(app); return false; }
        Ui.main.postDelayed(SAFETY, 12 * 60_000L);
        return true;
    }

    static void stopRecording(Context c) {
        Ui.main.removeCallbacks(SAFETY);
        if (player == null && !AdhanActivity.running) return;
        Context app = c != null ? c.getApplicationContext() : appCtx;
        if (app == null) return;
        prepared = false;
        if (player != null) { try { player.stop(); } catch (Exception ignored) { } player.release(); player = null; }
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        try { if (focus != null) am.abandonAudioFocusRequest(focus); } catch (Exception ignored) { }
        focus = null;
        AdhanActivity.running = false;
        restoreVolumeIfLeft(app);
        if ("full".equals(mode(app)) && stopApps(Prefs.get(app))) forgetOthers();
        else Ui.main.postDelayed(() -> resumeOthers(app), 1000); // after the volume is back, so nothing blares
        Runnable r = onEnd;
        onEnd = null;
        if (r != null) r.run();
    }

    /** Volume changes made for the adhan (raise / restore) don't pop the volume pill. */
    static volatile long quietUntil;

    static void raiseVolume(Context c) {
        quietUntil = SystemClock.uptimeMillis() + 2000;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        SharedPreferences sp = c.getSharedPreferences(AUDIO_PREFS, Context.MODE_PRIVATE);
        if (!sp.contains("level"))
            sp.edit().putInt("level", am.getStreamVolume(AudioManager.STREAM_MUSIC)).putBoolean("muted", am.isStreamMute(AudioManager.STREAM_MUSIC)).commit();
        try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0); } catch (Exception ignored) { }
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(1, Math.round(max * volume(Prefs.get(c)) / 100f)), 0); } catch (Exception ignored) { }
    }

    /** Puts the media volume back as it was before the adhan (level, then mute), if an adhan changed it. */
    static void restoreVolumeIfLeft(Context c) {
        if (AdhanActivity.running) return;
        SharedPreferences sp = c.getSharedPreferences(AUDIO_PREFS, Context.MODE_PRIVATE);
        if (!sp.contains("level")) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        quietUntil = SystemClock.uptimeMillis() + 2000;
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, sp.getInt("level", am.getStreamVolume(AudioManager.STREAM_MUSIC)), 0);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, sp.getBoolean("muted", false) ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0);
        } catch (Exception ignored) { }
        sp.edit().remove("level").remove("muted").commit();
    }
}
