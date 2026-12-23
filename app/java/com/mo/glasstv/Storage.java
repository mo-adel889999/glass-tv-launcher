package com.mo.glasstv;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * Room on a 5 GB box. Two things this app can do without root: cap the artwork cache it writes under
 * files/resume (one poster per title watched, never pruned until now), and ask Android to drop every app's
 * cache (pm trim-caches, the same thing Settings > Storage > Free up space does) through the shell bridge.
 *
 * The artwork is only a poster: a title whose picture has been pruned shows its app icon instead, and the
 * entry stays in Continue Watching, so pruning costs nothing but a placeholder.
 */
final class Storage {
    /** What the poster cache may use on disk: it was growing past 280 MB on this box. */
    private static final long ART_MAX = 48L * 1024 * 1024;
    private static final int ART_FILES = 160;
    /** Prune on start when the box is this full (a 5 GB /data at 88% is where Android starts to struggle). */
    private static final int LOW_PERCENT = 12;
    private static final String DAY = "storagePruneDay";

    static long total() { return stat(true); }

    static long free() { return stat(false); }

    private static long stat(boolean total) {
        try {
            StatFs s = new StatFs(Environment.getDataDirectory().getPath());
            return total ? s.getTotalBytes() : s.getAvailableBytes();
        } catch (Exception e) {
            return 0;
        }
    }

    static int usedPercent() {
        long t = total();
        return t <= 0 ? 0 : (int) Math.round(100.0 * (t - free()) / t);
    }

    static File artDir(Context c) { return new File(c.getFilesDir(), "resume"); }

    static long artSize(Context c) { return dirSize(artDir(c)); }

    static int artCount(Context c) {
        File[] f = artDir(c).listFiles();
        return f == null ? 0 : f.length;
    }

    /** "1.1 GB free · 78% used" for the Settings row. */
    static String summary() {
        return size(free()) + " free · " + usedPercent() + "% used";
    }

    static String size(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024));
        return Math.max(0, bytes / (1024 * 1024)) + " MB";
    }

    /** Deletes the oldest posters beyond the file and byte caps; returns what it freed. */
    static long pruneArt(Context c) {
        File[] fs = artDir(c).listFiles();
        if (fs == null || fs.length == 0) return 0;
        List<File> l = new ArrayList<>();
        Collections.addAll(l, fs);
        l.sort((x, y) -> Long.compare(y.lastModified(), x.lastModified())); // newest first
        long kept = 0, freed = 0;
        for (int i = 0; i < l.size(); i++) {
            File f = l.get(i);
            kept += f.length();
            if (i < ART_FILES && kept <= ART_MAX) continue;
            long n = f.length();
            if (f.delete()) freed += n;
        }
        return freed;
    }

    /** Frees what this app can, then asks the system to trim every app's cache. */
    static long clean(Context c) {
        long before = free();
        pruneArt(c);
        delete(new File(c.getFilesDir(), "resume.json.part"));
        clearDir(c.getCacheDir());
        AdbBridge.trimCaches(c); // asynchronous: the bridge runs pm trim-caches as the shell user
        return Math.max(0, free() - before);
    }

    /** Once a day at startup: prune the posters when the disk is low or the cache outgrew its cap. */
    static void auto(Context c) {
        try {
            Prefs p = Prefs.get(c);
            Calendar now = Calendar.getInstance();
            String day = now.get(Calendar.YEAR) + "-" + (now.get(Calendar.MONTH) + 1) + "-" + now.get(Calendar.DAY_OF_MONTH);
            if (day.equals(p.str(DAY, ""))) return;
            p.put(DAY, day);
            if (artSize(c) > ART_MAX || usedPercent() >= 100 - LOW_PERCENT) pruneArt(c);
        } catch (Exception ignored) { }
    }

    private static long dirSize(File d) {
        File[] fs = d.listFiles();
        if (fs == null) return 0;
        long n = 0;
        for (File f : fs) n += f.isDirectory() ? dirSize(f) : f.length();
        return n;
    }

    private static void clearDir(File d) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) clearDir(f);
            f.delete();
        }
    }

    private static void delete(File f) {
        try { if (f.exists()) f.delete(); } catch (Exception ignored) { }
    }
}
