package com.mo.glasstv;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/**
 * Home wallpaper: your photos (files/photos) plus the 70 bundled scenes (assets/scenes),
 * shown in random order; the bundled nature shots (from tv-vibehack, Unsplash-licensed) only fill in
 * while both are empty. Graded for time of day.
 */
final class Wallpapers {
    private static Bitmap cached;
    private static String cachedKey = "";

    /** One-off: the daily-download library (up to 100 photos in files/daily) is deleted for good. */
    static void purgeOld(Context c) {
        Ui.io.execute(() -> {
            File[] old = new File(c.getFilesDir(), "daily").listFiles();
            if (old != null) for (File f : old) f.delete();
            new File(c.getFilesDir(), "daily").delete();
        });
    }

    static List<String> sources(Context c) {
        List<String> out = new ArrayList<>();
        File[] photos = new File(c.getFilesDir(), "photos").listFiles();
        if (photos != null) {
            Arrays.sort(photos);
            for (File f : photos) out.add(f.getPath());
        }
        if (!out.isEmpty()) return out;
        try {
            String[] a = c.getAssets().list("scenes");
            if (a != null) { Arrays.sort(a); for (String s : a) if (s.endsWith(".jpg")) out.add("asset:scenes/" + s); }
        } catch (Exception ignored) { }
        return out;
    }

    static Bitmap load(Context c, String src, int maxW) {
        try {
            if (src.startsWith("asset:")) {
                try (InputStream in = c.getAssets().open(src.substring(6))) { return Art.decode(in); }
            }
            return Art.decode(new File(src), maxW);
        } catch (Exception e) { return null; }
    }

    /** Current home wallpaper (blocking; call off the main thread). */
    static Bitmap current(Context c) {
        Calendar now = Calendar.getInstance();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        List<String> s = sources(c);
        if (s.isEmpty()) return null;
        long every = everyMs(Prefs.get(c));
        long n = every == 0 ? 0 : now.getTimeInMillis() / every;
        int slot = pick(n, s.size());
        if (s.size() > 1 && slot == pick(n - 1, s.size())) slot = (slot + 1) % s.size(); // never the same twice in a row
        String key = s.get(slot) + "@" + gradeBand(hour);
        if (key.equals(cachedKey) && cached != null) return cached;
        Bitmap b = load(c, s.get(slot), 1280);
        if (b == null) return cached;
        cached = Art.grade(b, hour);
        cachedKey = key;
        return cached;
    }

    /** Random-looking but stable for a given time slot, so every screen agrees on the picture. */
    private static int pick(long slotNumber, int size) {
        return new java.util.Random(slotNumber * 0x9E3779B97F4A7C15L).nextInt(size);
    }

    /** "20s" (seconds) or "5" (minutes, the older form); 0 = fixed. */
    static long everyMs(Prefs p) {
        String v = p.str("wallEvery", "20s");
        if (v.endsWith("s")) return Math.max(5, parseInt(v.substring(0, v.length() - 1))) * 1000L;
        return Math.max(0, parseInt(v)) * 60_000L;
    }

    private static int parseInt(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return 1; } }

    static int photoCount(Context c) {
        File[] f = new File(c.getFilesDir(), "photos").listFiles();
        return f == null ? 0 : f.length;
    }

    private static int gradeBand(int h) { return h >= 5 && h < 8 ? 0 : h < 16 && h >= 8 ? 1 : h >= 16 && h < 19 ? 2 : 3; }
}
