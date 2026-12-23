package com.mo.glasstv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "CONTINUE" tab: what you were watching, where you stopped. Android TV keeps this in its Watch Next table, but on
 * Android 9 only system apps may read other apps' rows (ACCESS_ALL_EPG_DATA, signature|privileged), so Glass TV
 * keeps its own list from the players' media sessions (YouTube, Jellyfin, Netflix...): title, artwork, position
 * and length, updated as you watch. Nothing leaves the box. Finished items (90% by default) drop off.
 *
 * Opening one starts the app; YouTube jumps straight to the video at that second, others resume their paused
 * player when it is still the same title. Apps that publish no session (Shahid) can't appear here.
 */
final class Resume {
    static final String TAB = "CONTINUE";
    private static final int MAX = 24, MIN_LEN = 90_000, MIN_POS = 20_000;
    private static final long KEEP_DAYS = 30L * 86_400_000L;

    static final class Entry {
        String key, pkg, title, sub = "", mediaId = "", art = "", intentUri = "";
        long pos, dur, t;
        boolean fromWatchNext; // Android's Watch Next row (Shahid and others publish there); opened through its own intent
    }

    private static final List<Entry> entries = new ArrayList<>();
    private static boolean loaded;
    private static Context app;
    private static MediaSessionManager.OnActiveSessionsChangedListener listener;
    private static final Map<MediaSession.Token, MediaController> watched = new HashMap<>();
    private static final Map<MediaSession.Token, MediaController.Callback> callbacks = new HashMap<>();
    private static long lastSave;
    private static final Map<String, long[]> lastPlay = new HashMap<>(); // key -> {position, elapsedRealtime} while playing
    static volatile List<Apps.App> items = new ArrayList<>();
    private static final Map<String, Entry> byCard = new HashMap<>();

    static boolean enabled(Prefs p) { return p.bool("cwOn", true); }
    static int done(Prefs p) { try { return Integer.parseInt(p.str("cwDone", "90")); } catch (Exception e) { return 90; } }
    static boolean isResume(Apps.App a) { return a != null && a.pkg.startsWith("cw:"); }

    // ---------------- watching the players ----------------

    static void start(Context c) {
        app = c.getApplicationContext();
        stop();
        try {
            MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(app, NotifListener.class);
            listener = list -> watch(list);
            m.addOnActiveSessionsChangedListener(listener, cn, Ui.main);
            watch(m.getActiveSessions(cn));
        } catch (Exception ignored) { } // no notification access yet
        Ui.main.postDelayed(TICK, 30_000);
    }

    static void stop() {
        Ui.main.removeCallbacks(TICK);
        if (app != null && listener != null) {
            try { ((MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE)).removeOnActiveSessionsChangedListener(listener); }
            catch (Exception ignored) { }
        }
        listener = null;
        for (Map.Entry<MediaSession.Token, MediaController> w : watched.entrySet()) {
            MediaController.Callback cb = callbacks.get(w.getKey());
            if (cb != null) try { w.getValue().unregisterCallback(cb); } catch (Exception ignored) { }
        }
        watched.clear();
        callbacks.clear();
    }

    /** Every 30 s while something plays: positions move without any callback. */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            for (MediaController mc : new ArrayList<>(watched.values())) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) record(mc);
            }
            Ui.main.postDelayed(this, 30_000);
        }
    };

    private static void watch(List<MediaController> list) {
        if (list == null) return;
        Map<MediaSession.Token, MediaController> now = new HashMap<>();
        for (MediaController mc : list) if (!mc.getPackageName().equals(app.getPackageName())) now.put(mc.getSessionToken(), mc);
        for (MediaSession.Token t : new ArrayList<>(watched.keySet())) {
            if (now.containsKey(t)) continue;
            MediaController old = watched.remove(t);
            MediaController.Callback cb = callbacks.remove(t);
            if (old != null) { record(old); if (cb != null) try { old.unregisterCallback(cb); } catch (Exception ignored) { } }
        }
        for (Map.Entry<MediaSession.Token, MediaController> e : now.entrySet()) {
            if (watched.containsKey(e.getKey())) continue;
            MediaController mc = e.getValue();
            MediaController.Callback cb = new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(PlaybackState s) { record(mc); }
                @Override public void onMetadataChanged(MediaMetadata m) { record(mc); }
                @Override public void onSessionDestroyed() { record(mc); }
            };
            mc.registerCallback(cb, Ui.main);
            watched.put(e.getKey(), mc);
            callbacks.put(e.getKey(), cb);
            record(mc);
        }
    }

    private static String text(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence s = m.getText(k);
            if (s != null && s.toString().trim().length() > 0) return s.toString().trim();
        }
        return "";
    }

    private static long position(PlaybackState st) {
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0)
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        return Math.max(0, pos);
    }

    /** Notes title, artwork and position of a player's current item (main thread). */
    private static void record(MediaController mc) {
        try {
            if (app == null || !enabled(Prefs.get(app))) return;
            MediaMetadata md = mc.getMetadata();
            PlaybackState st = mc.getPlaybackState();
            if (md == null || st == null) return;
            String title = text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
            long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            int s = st.getState();
            // never a web browser: what is watched there is not followed (the owner's rule), even if the browser offers a session
            if (Browsers.is(app, mc.getPackageName())) return;
            android.util.Log.d("GlassResume", mc.getPackageName() + " state=" + s + " pos=" + position(st) + " dur=" + dur + " title=" + title);
            if (dur < MIN_LEN) return; // live streams, ads and short clips have no "where you stopped"
            if (s == PlaybackState.STATE_ERROR || s == PlaybackState.STATE_CONNECTING) return;
            String key = mc.getPackageName() + "|" + title;
            boolean untitled = title.isEmpty();
            if (untitled) { // players that name nothing (WATCH IT, Shahid): one card per video, told apart by id or length, not one per app
                String mid = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                key = mc.getPackageName() + "|" + (mid != null && !mid.isEmpty() ? mid : "len" + (dur / 1000));
                title = appName(app, mc.getPackageName());
            }
            long pos = position(st), now0 = SystemClock.elapsedRealtime();
            if (s == PlaybackState.STATE_PLAYING) lastPlay.put(key, new long[]{pos, now0});
            else if (pos == 0 || s == PlaybackState.STATE_NONE || s == PlaybackState.STATE_STOPPED) {
                // leaving the app, YouTube and others reset to 0: it played right up to this moment
                long[] lp = lastPlay.remove(key);
                if (lp == null) { android.util.Log.d("GlassResume", "reset to 0 with no play seen: skipped " + key); return; }
                pos = lp[0] + (now0 - lp[1]);
            } else lastPlay.remove(key); // paused (or buffering) with a real position
            load();
            Entry e = null;
            synchronized (entries) {
                for (Entry x : entries) if (x.key.equals(key)) { e = x; break; }
                if (e == null) { e = new Entry(); e.key = key; entries.add(0, e); }
                else { entries.remove(e); entries.add(0, e); }
                e.pkg = mc.getPackageName();
                e.title = title;
                e.sub = text(md, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM);
                if (untitled && e.sub.isEmpty()) e.sub = (dur >= 3_600_000 ? dur / 3_600_000 + " h " : "") + (dur / 60_000 % 60) + " min"; // something to tell the cards apart
                String id = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                if (id != null) e.mediaId = id;
                if (e.pkg.contains("youtube")) {
                    String yt = youtubeId(md);
                    if (!yt.isEmpty()) e.mediaId = yt;
                    else if (!e.mediaId.matches("[A-Za-z0-9_-]{11}")) logMeta(md);
                }
                e.dur = dur;
                e.pos = Math.min(pos, dur);
                e.t = System.currentTimeMillis();
                while (entries.size() > MAX) entries.remove(entries.size() - 1);
            }
            if (e.art.isEmpty() || !new File(dir(), e.art).exists()) saveArt(e, md);
            long now = SystemClock.uptimeMillis();
            boolean playing = s == PlaybackState.STATE_PLAYING;
            if (!playing || now - lastSave > 25_000) { lastSave = now; save(); }
        } catch (Exception ignored) { }
    }

    private static final java.util.regex.Pattern YT = java.util.regex.Pattern.compile("(?:ytimg\\.com/vi(?:_webp)?/|youtu\\.be/|[?&]v=|/watch/|/shorts/)([A-Za-z0-9_-]{11})");

    /** The 11-character YouTube id hiding in the thumbnail address, the media id or any other string of the session. */
    private static String youtubeId(MediaMetadata md) {
        try {
            String mid = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
            if (mid != null && mid.matches("[A-Za-z0-9_-]{11}")) return mid;
            for (String k : md.keySet()) {
                String v = null;
                try { v = md.getString(k); } catch (Exception ignored) { }
                if (v == null) continue;
                java.util.regex.Matcher m = YT.matcher(v);
                if (m.find()) return m.group(1);
            }
        } catch (Exception ignored) { }
        return "";
    }

    /** Once per title: what the player publishes (so the address can be found if the id is not in it). */
    private static void logMeta(MediaMetadata md) {
        try {
            StringBuilder b = new StringBuilder("meta:");
            for (String k : md.keySet()) {
                String v = null;
                try { v = md.getString(k); } catch (Exception ignored) { }
                b.append(' ').append(k).append('=').append(v == null ? "<non-string>" : v.length() > 90 ? v.substring(0, 90) : v);
            }
            android.util.Log.i("GlassResume", b.toString());
        } catch (Exception ignored) { }
    }

    private static File dir() { File d = new File(app.getFilesDir(), "resume"); d.mkdirs(); return d; }

    /** Artwork: the bitmap in the metadata, else its URI (http or content), stored once per title. */
    private static void saveArt(Entry e, MediaMetadata md) {
        Bitmap b = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            b = md.getBitmap(k);
            if (b != null) break;
        }
        String uri = null;
        if (b == null) uri = text(md, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        if (b == null && (uri == null || uri.isEmpty())) return;
        String name = Integer.toHexString(e.key.hashCode()) + ".jpg";
        Bitmap bm = b == null ? null : b.copy(Bitmap.Config.ARGB_8888, false);
        String u = uri;
        Ui.io.execute(() -> {
            File f = new File(dir(), name);
            try {
                if (bm != null) {
                    Bitmap s = bm.getWidth() > 960 ? Bitmap.createScaledBitmap(bm, 960, Math.round(bm.getHeight() * 960f / bm.getWidth()), true) : bm;
                    try (FileOutputStream o = new FileOutputStream(f)) { s.compress(Bitmap.CompressFormat.JPEG, 85, o); }
                } else if (u.startsWith("http")) {
                    if (!Net.download(u, f)) return;
                } else {
                    try (InputStream in = app.getContentResolver().openInputStream(Uri.parse(u)); FileOutputStream o = new FileOutputStream(f)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    }
                }
                synchronized (entries) { e.art = name; }
                save();
            } catch (Exception ignored) { f.delete(); }
        });
    }

    // ---------------- storage ----------------

    private static void load() {
        if (loaded || app == null) return;
        loaded = true;
        try {
            File f = new File(app.getFilesDir(), "resume.json");
            if (!f.exists()) return;
            JSONArray a = new JSONArray(new String(Net.readAll(new java.io.FileInputStream(f)), StandardCharsets.UTF_8));
            synchronized (entries) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Entry e = new Entry();
                    e.key = o.getString("k"); e.pkg = o.getString("pkg"); e.title = o.getString("title");
                    e.sub = o.optString("sub"); e.mediaId = o.optString("id"); e.art = o.optString("art");
                    e.pos = o.optLong("pos"); e.dur = o.optLong("dur"); e.t = o.optLong("t");
                    entries.add(e);
                }
            }
        } catch (Exception ignored) { }
    }

    private static void save() {
        JSONArray a = new JSONArray();
        synchronized (entries) {
            try {
                for (Entry e : entries)
                    a.put(new JSONObject().put("k", e.key).put("pkg", e.pkg).put("title", e.title).put("sub", e.sub).put("id", e.mediaId)
                            .put("art", e.art).put("pos", e.pos).put("dur", e.dur).put("t", e.t));
            } catch (Exception ignored) { }
        }
        String json = a.toString();
        Ui.io.execute(() -> {
            try {
                File tmp = new File(app.getFilesDir(), "resume.json.part");
                try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
                tmp.renameTo(new File(app.getFilesDir(), "resume.json"));
            } catch (Exception ignored) { }
        });
    }

    /** Entries to show: started, not finished, not older than a month, newest first. */
    static List<Entry> list(Context c) {
        if (app == null) app = c.getApplicationContext();
        load();
        Prefs p = Prefs.get(c);
        int doneAt = done(p);
        long cut = System.currentTimeMillis() - KEEP_DAYS;
        List<Entry> out = new ArrayList<>();
        synchronized (entries) {
            for (Entry e : entries) {
                if (e.t < cut || e.pos < MIN_POS || e.dur <= 0) continue;
                if (Browsers.is(c, e.pkg)) continue; // browsers are never followed
                if (e.pos * 100 >= e.dur * (long) doneAt) continue;
                if (c.getPackageManager().getLaunchIntentForPackage(e.pkg) == null
                        && c.getPackageManager().getLeanbackLaunchIntentForPackage(e.pkg) == null) continue; // uninstalled
                out.add(e);
            }
        }
        for (Entry w : watchNext(c)) { // the same show from both sources: ours wins (it has the exact position)
            boolean dup = false;
            for (Entry e : out) if (e.pkg.equals(w.pkg) && (e.title.equals(w.title) || (!e.sub.isEmpty() && e.sub.equals(w.sub) && e.title.equals(w.title)))) { dup = true; break; }
            if (!dup) out.add(w);
        }
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.t, a.t));
        while (out.size() > MAX) out.remove(out.size() - 1);
        return out;
    }

    static void remove(Context c, Apps.App a) {
        Entry e = entry(a);
        if (e == null) return;
        if (e.fromWatchNext) { // not ours to delete: remember it as hidden
            Prefs p = Prefs.get(c);
            List<String> h = p.list("cwHidden");
            if (!h.contains(e.key)) { h.add(0, e.key); while (h.size() > 60) h.remove(h.size() - 1); p.setList("cwHidden", h); }
            return;
        }
        synchronized (entries) { entries.remove(e); }
        if (!e.art.isEmpty()) new File(dir(), e.art).delete();
        save();
    }

    static void clear(Context c) {
        if (app == null) app = c.getApplicationContext();
        load();
        synchronized (entries) { entries.clear(); }
        File[] fs = dir().listFiles();
        if (fs != null) for (File f : fs) f.delete();
        save();
    }

    static int count(Context c) { return list(c).size(); }

    // ---------------- Watch Next (android.media.tv) ----------------
    // Apps that never expose a media session (Shahid) still tell Android what you are part way through.
    // Needs READ_TV_LISTINGS (asked for once, or granted over adb). Browsers are never taken from here either.

    private static final android.net.Uri WATCH_NEXT = android.net.Uri.parse("content://android.media.tv/watch_next_program");

    static boolean canWatchNext(Context c) {
        return c.checkSelfPermission("android.permission.READ_TV_LISTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static List<Entry> watchNext(Context c) {
        List<Entry> out = new ArrayList<>();
        if (!canWatchNext(c)) return out;
        String[] cols = {"_id", "package_name", "title", "episode_title", "season_display_number", "episode_display_number",
                "last_playback_position_millis", "duration_millis", "poster_art_uri", "intent_uri", "last_engagement_time_utc_millis", "watch_next_type", "browsable"};
        try (android.database.Cursor cu = c.getContentResolver().query(WATCH_NEXT, cols, null, null, "last_engagement_time_utc_millis DESC")) {
            if (cu == null) return out;
            long cut = System.currentTimeMillis() - KEEP_DAYS;
            while (cu.moveToNext() && out.size() < MAX) {
                try {
                    String pkg = cu.getString(1);
                    if (pkg == null || pkg.isEmpty() || Browsers.is(c, pkg)) continue;
                    if (!cu.isNull(12) && cu.getInt(12) == 0) continue; // the app hid it
                    int type = cu.isNull(11) ? 0 : cu.getInt(11);
                    if (type == 2) continue; // WATCH_NEXT_TYPE_NEW: "new episode", not something you started
                    String intent = cu.getString(9);
                    if (intent == null || intent.isEmpty()) continue;
                    Entry e = new Entry();
                    e.fromWatchNext = true;
                    e.key = "wn|" + pkg + "|" + cu.getLong(0);
                    e.pkg = pkg;
                    String title = cu.getString(2) == null ? "" : cu.getString(2).trim();
                    String ep = cu.getString(3) == null ? "" : cu.getString(3).trim();
                    String sn = cu.getString(4) == null ? "" : cu.getString(4).trim(), en = cu.getString(5) == null ? "" : cu.getString(5).trim();
                    String se = (sn.isEmpty() ? "" : "S" + sn) + (en.isEmpty() ? "" : (sn.isEmpty() ? "" : " ") + "E" + en);
                    e.title = title.isEmpty() ? (ep.isEmpty() ? appName(c, pkg) : ep) : title;
                    e.sub = !se.isEmpty() ? se : ep;
                    e.pos = cu.isNull(6) ? 0 : cu.getLong(6);
                    e.dur = cu.isNull(7) ? 0 : cu.getLong(7);
                    e.t = cu.isNull(10) ? System.currentTimeMillis() : cu.getLong(10);
                    e.intentUri = intent;
                    e.art = posterFile(c, cu.getString(8), cu.getLong(0));
                    if (e.t < cut) continue;
                    if (e.dur > 0 && e.pos * 100 >= e.dur * (long) done(Prefs.get(c))) continue;
                    if (Prefs.get(c).list("cwHidden").contains(e.key)) continue;
                    out.add(e);
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Watch Next poster, cached once under files/resume (http(s) or a content/resource URI). */
    private static String posterFile(Context c, String uri, long id) {
        if (uri == null || uri.isEmpty()) return "";
        String name = "wn_" + id + "_" + Math.abs(uri.hashCode()) + ".jpg";
        File f = new File(dir(), name);
        if (f.exists()) return name;
        try {
            if (uri.startsWith("http")) { if (!Net.download(uri, f)) return ""; }
            else {
                try (java.io.InputStream in = c.getContentResolver().openInputStream(android.net.Uri.parse(uri)); java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                    if (in == null) return "";
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                }
            }
            return f.exists() && f.length() > 0 ? name : "";
        } catch (Exception e) { f.delete(); return ""; }
    }

    /** The wide "Keep watching" card for the Scene home: picture on the left, app and episode on the right, a bar. */
    static Bitmap cardWide(Context c, Entry e) {
        int w = 520, h = 120;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xCC1A1C24);
        cv.drawRoundRect(new RectF(0, 0, w, h), 26, 26, p);
        // picture
        int pw = 168, ph = 94, px = 13, py = 13;
        Bitmap art = e.art.isEmpty() ? null : Art.decode(new File(dir(), e.art), pw * 2);
        Apps.App ap = Apps.byPkg.get(e.pkg);
        Drawable d = art != null ? new BitmapDrawable(c.getResources(), art) : ap != null ? (ap.banner != null ? ap.banner : ap.icon) : null;
        cv.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(new RectF(px, py, px + pw, py + ph), 14, 14, android.graphics.Path.Direction.CW);
        cv.clipPath(clip);
        p.setColor(0xFF2A2D38);
        cv.drawRect(px, py, px + pw, py + ph, p);
        if (d != null) {
            int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
            float s = art != null || (ap != null && d == ap.banner) ? Math.max(pw / (float) iw, ph / (float) ih) : ph * 0.6f / ih;
            int dw = Math.round(iw * s), dh = Math.round(ih * s);
            d.setBounds(px + (pw - dw) / 2, py + (ph - dh) / 2, px + (pw + dw) / 2, py + (ph + dh) / 2);
            d.draw(cv);
        }
        cv.restore();
        // app (small icon + name), then title / episode, then the bar
        int tx = px + pw + 18, right = w - 18;
        String app = appName(c, e.pkg);
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Ui.bold);
        tp.setTextSize(17);
        tp.setLetterSpacing(0.08f);
        tp.setColor(0xB3FFFFFF);
        int ax = tx;
        if (ap != null && ap.icon != null) {
            ap.icon.setBounds(tx, 20, tx + 22, 42);
            ap.icon.draw(cv);
            ax = tx + 30;
        }
        cv.drawText(TextUtils.ellipsize(app.toUpperCase(), tp, right - ax, TextUtils.TruncateAt.END).toString(), ax, 37, tp);
        tp.setLetterSpacing(0);
        tp.setTextSize(24);
        tp.setColor(0xFFFFFFFF);
        boolean named = !e.title.equals(app);
        String line = named ? e.title + (e.sub.isEmpty() ? "" : "  ·  " + e.sub) : (e.sub.isEmpty() ? left(e) : e.sub);
        boolean rtl = line.matches(".*[\u0600-\u06FF].*");
        tp.setTextAlign(rtl ? Paint.Align.RIGHT : Paint.Align.LEFT);
        cv.drawText(TextUtils.ellipsize(line, tp, right - tx, TextUtils.TruncateAt.END).toString(), rtl ? right : tx, 72, tp);
        float barY = 96, barH = 5;
        p.setColor(0x59FFFFFF);
        cv.drawRoundRect(new RectF(tx, barY, right, barY + barH), barH / 2, barH / 2, p);
        if (e.dur > 0) {
            p.setColor(0xFFFFFFFF);
            float f = Math.max(0.03f, Math.min(1f, e.pos / (float) e.dur));
            cv.drawRoundRect(new RectF(tx, barY, tx + (right - tx) * f, barY + barH), barH / 2, barH / 2, p);
        }
        return out;
    }

    // ---------------- cards ----------------

    static Entry entry(Apps.App a) { synchronized (byCard) { return byCard.get(a.pkg); } }

    /** Builds the cards off the main thread; onReady on the main thread. */
    static void load(Context c, Runnable onReady) {
        Context ctx = c.getApplicationContext();
        Ui.io.execute(() -> {
            List<Apps.App> out = new ArrayList<>();
            Map<String, Entry> map = new HashMap<>();
            for (Entry e : list(ctx)) {
                Apps.App a = new Apps.App();
                a.pkg = "cw:" + e.key;
                a.label = e.title;
                a.color = 0xFF202028;
                try { a.banner = new BitmapDrawable(ctx.getResources(), card(ctx, e)); } catch (Exception ignored) { }
                try { a.wide = new BitmapDrawable(ctx.getResources(), cardWide(ctx, e)); } catch (Exception ignored) { }
                out.add(a);
                map.put(a.pkg, e);
            }
            synchronized (byCard) { byCard.clear(); byCard.putAll(map); }
            items = out;
            Ui.post(onReady);
        });
    }

    /** Big artwork for the top shelf (blocking). */
    static Bitmap art(Context c, Apps.App a) {
        Entry e = entry(a);
        if (e == null || e.art.isEmpty()) return null;
        if (app == null) app = c.getApplicationContext();
        File f = new File(dir(), e.art);
        return f.exists() ? Art.decode(f, 1280) : null;
    }

    static String left(Entry e) {
        long m = Math.max(1, (e.dur - e.pos) / 60_000);
        return m >= 60 ? "" + m / 60 + " h " + m % 60 + " m left" : "" + m + " m left";
    }

    static String appName(Context c, String pkg) {
        Apps.App a = Apps.byPkg.get(pkg);
        if (a != null) return a.label;
        try { return String.valueOf(c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception ex) { return pkg; }
    }

    /** 16:9 card: artwork (or the app's banner), a shade, the title, the app, and the progress bar. */
    private static Bitmap card(Context c, Entry e) {
        int w = 480, h = 270;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(0xFF202028);
        Bitmap art = e.art.isEmpty() ? null : Art.decode(new File(dir(), e.art), w);
        Drawable d = art != null ? new BitmapDrawable(c.getResources(), art) : null;
        Apps.App ap = Apps.byPkg.get(e.pkg);
        if (d == null && ap != null) d = ap.banner != null ? ap.banner : ap.icon;
        if (d != null) {
            int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
            float s = art != null || (ap != null && d == ap.banner) ? Math.max(w / (float) iw, h / (float) ih) : h * 0.5f / ih;
            int dw = Math.round(iw * s), dh = Math.round(ih * s);
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
            d.draw(cv);
        }
        Paint shade = new Paint();
        shade.setShader(new LinearGradient(0, h * 0.35f, 0, h, 0x00000000, 0xE6000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, shade);
        // progress
        float pad = 18, barY = h - 20, barH = 6;
        Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setColor(0x59FFFFFF);
        cv.drawRoundRect(new RectF(pad, barY, w - pad, barY + barH), barH / 2, barH / 2, track);
        track.setColor(0xFFFFFFFF);
        float f = Math.max(0.03f, Math.min(1f, e.pos / (float) e.dur));
        cv.drawRoundRect(new RectF(pad, barY, pad + (w - 2 * pad) * f, barY + barH), barH / 2, barH / 2, track);
        // title (when the player names one) and app · time left, sized for a card seen from the sofa
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFFFFFFFF);
        tp.setShadowLayer(6, 0, 1, 0xAA000000);
        String app = appName(c, e.pkg);
        boolean named = !e.title.equals(app);
        tp.setTypeface(Ui.bold);
        tp.setTextSize(30);
        String sub = named ? app + "  ·  " + left(e) : left(e);
        if (named) {
            boolean rtl = e.title.matches(".*[\\u0600-\\u06FF].*");
            String t = TextUtils.ellipsize(e.title, tp, w - 2 * pad, TextUtils.TruncateAt.END).toString();
            tp.setTextAlign(rtl ? Paint.Align.RIGHT : Paint.Align.LEFT);
            cv.drawText(t, rtl ? w - pad : pad, barY - 50, tp);
            tp.setTypeface(Ui.font);
            tp.setTextSize(24);
            tp.setColor(0xD9FFFFFF);
        }
        tp.setTextAlign(Paint.Align.RIGHT);
        cv.drawText(sub, w - pad, barY - 16, tp);
        return out;
    }

    // ---------------- opening ----------------

    static void open(MainActivity m, Apps.App a) {
        Entry e = entry(a);
        if (e == null) return;
        if (e.fromWatchNext && !e.intentUri.isEmpty()) {
            try {
                Intent i = Intent.parseUri(e.intentUri, Intent.URI_INTENT_SCHEME);
                i.setPackage(e.pkg);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                m.startActivity(i);
                return;
            } catch (Exception ex) { /* fall through: open the app */ }
        }
        android.util.Log.i("GlassResume", "open pkg=" + e.pkg + " mediaId=" + e.mediaId + " title=" + e.title + " sub=" + e.sub + " intentUri=" + e.intentUri + " wn=" + e.fromWatchNext);
        long sec = e.pos / 1000;
        // YouTube: straight to the video, at the second you stopped
        if (e.pkg.contains("youtube") && e.mediaId.matches("[A-Za-z0-9_-]{11}")) {
            Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + e.mediaId + "&t=" + sec + "s"))
                    .setPackage(e.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (v.resolveActivity(m.getPackageManager()) != null) { m.startActivity(v); return; }
        }
        // YouTube without an id: its search for the exact title (first result is the video), not the home screen
        if (e.pkg.contains("youtube") && !e.title.isEmpty()) {
            Intent q = new Intent(Intent.ACTION_SEARCH).setPackage(e.pkg).putExtra(android.app.SearchManager.QUERY, e.title + " " + e.sub).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (q.resolveActivity(m.getPackageManager()) != null) { m.startActivity(q); return; }
        }
        if (!m.launchPkg(e.pkg)) {
            Intent i = m.getPackageManager().getLeanbackLaunchIntentForPackage(e.pkg);
            if (i == null) i = m.getPackageManager().getLaunchIntentForPackage(e.pkg);
            if (i == null) { m.toast("App isn't installed"); return; }
            m.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        Context ctx = m.getApplicationContext();
        Ui.main.postDelayed(() -> resumePlayer(ctx, e), 2500);
    }

    /** The app came back to its paused player on the same title: press play for you. */
    private static void resumePlayer(Context c, Entry e) {
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : m.getActiveSessions(new ComponentName(c, NotifListener.class))) {
                if (!mc.getPackageName().equals(e.pkg)) continue;
                MediaMetadata md = mc.getMetadata();
                PlaybackState st = mc.getPlaybackState();
                String title = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
                if (title.equals(e.title) && st != null && st.getState() == PlaybackState.STATE_PAUSED) mc.getTransportControls().play();
                return;
            }
        } catch (Exception ignored) { }
    }
}
