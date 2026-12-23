package com.mo.glasstv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Installed launchable apps, auto-categories and per-tab ordering. */
final class Apps {
    static final class App {
        android.graphics.Bitmap faceIcon; // dock (icon) rendering, cached like face
        Drawable wide; // Continue Watching: the wide card for the Scene home (banner holds the 16:9 one)
        String pkg, label;
        Intent launch;
        Drawable banner, icon;
        int category = -1;
        int color = 0xFF3A3A40;
        Bitmap soft, softBase; // tinted hero for this app, and the wallpaper it was made from
        Bitmap face; // pre-rendered rounded card (Tile)
        String folder; // non-null for a folder tile
    }

    static volatile List<App> all = new ArrayList<>();
    static volatile Map<String, App> byPkg = new HashMap<>();

    private static final String[] VIDEO = {"netflix", "shahid", "watchit", "disney", "primevideo", "amazon.avod", "appletv", "apple.atve",
            "plex", "jellyfin", "smarttube", "youtube", "osn", "starz", "yango", "spacetoon", "vod", "tvplayer", "nova", "tivimate", "hulu", "mbc", "ostora", "vp"};
    private static final String[] MUSIC = {"music", "spotify", "anghami", "soundcloud", "deezer", "tidal", "radio", "podcast"};
    private static final String[] SPORTS = {"sport", "bein", "tod", "yalla", "fifa", "nba", "f1", "kora", "dazn", "espn"};
    private static final String[] NEWS = {"news", "aljazeera", "cnn", "bbc", "skynews", "alarabiya", "cnbc", "rt."};
    private static final String[] GAMES = {"sm64port"};
    static final String[] KIDS = {"spacetoon", "youtube.tv.kids", "kids", "cartoon", "disney"};

    static void load(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, App> map = new LinkedHashMap<>();
        collect(pm, map, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), c.getPackageName());
        collect(pm, map, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), c.getPackageName());
        List<App> list = new ArrayList<>(map.values());
        Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
        byPkg = map;
        all = list;
    }

    private static void collect(PackageManager pm, Map<String, App> map, Intent q, String self) {
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || self.equals(ai.packageName) || map.containsKey(ai.packageName)) continue;
            App a = new App();
            a.pkg = ai.packageName;
            a.label = String.valueOf(ri.loadLabel(pm));
            a.launch = new Intent(q).setClassName(ai.packageName, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try { a.banner = ai.loadBanner(pm); } catch (Exception ignored) { }
            if (a.banner == null) try { a.banner = ai.applicationInfo.loadBanner(pm); } catch (Exception ignored) { }
            try { a.icon = ri.loadIcon(pm); } catch (Exception ignored) { }
            if (ai.applicationInfo != null) a.category = ai.applicationInfo.category;
            a.color = Art.dominant(a.banner != null ? a.banner : a.icon);
            map.put(a.pkg, a);
        }
    }

    private static boolean has(App a, String[] words) {
        String s = (a.pkg + " " + a.label).toLowerCase(Locale.ROOT).replace(" ", "");
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    static boolean matches(App a, String tab) {
        switch (tab) {
            case Prefs.HOME_TAB: return a.category == ApplicationInfo.CATEGORY_VIDEO || (has(a, VIDEO) && !has(a, MUSIC)) || has(a, GAMES);
            case "MUSIC": return a.category == ApplicationInfo.CATEGORY_AUDIO || has(a, MUSIC);
            case "SPORTS": return has(a, SPORTS);
            case "NEWS": return a.category == ApplicationInfo.CATEGORY_NEWS || has(a, NEWS);
            case "KIDS": return has(a, KIDS);
            default: return false;
        }
    }

    /** Apps shown in a tab for the current profile: saved order, then auto matches, minus removed/hidden. */
    static List<App> forTab(Prefs p, String tab) {
        Set<String> hidden = p.set("hidden");
        Set<String> removed = p.set("rm." + tab);
        boolean kids = p.isKids();
        List<App> out = new ArrayList<>();
        Set<String> inFolders = Folders.members(p);
        for (String pkg : p.list("order." + tab)) {
            if (pkg.startsWith(Folders.KEY)) {
                App f = Folders.tile(p, pkg.substring(Folders.KEY.length()));
                if (f != null) out.add(f);
                continue;
            }
            App a = byPkg.get(pkg);
            if (a != null && !hidden.contains(pkg) && !inFolders.contains(pkg) && !out.contains(a)) out.add(a);
        }
        for (App a : all) {
            if (out.contains(a) || hidden.contains(a.pkg) || removed.contains(a.pkg) || inFolders.contains(a.pkg)) continue;
            if ("APPS".equals(tab) || matches(a, tab)) out.add(a);
        }
        if (kids) {
            Set<String> allow = p.set("kidsAllow");
            List<App> k = new ArrayList<>();
            for (App a : out) if (a.folder == null && (allow.contains(a.pkg) || matches(a, "KIDS"))) k.add(a);
            return k;
        }
        return out;
    }

    static void saveOrder(Prefs p, String tab, List<App> apps) {
        List<String> pk = new ArrayList<>();
        for (App a : apps) pk.add(a.pkg);
        p.setList("order." + tab, pk);
    }

    static Bitmap render(Drawable d, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
        if (iw > 0 && ih > 0) {
            float s = Math.max(w / (float) iw, h / (float) ih);
            int dw = Math.round(iw * s), dh = Math.round(ih * s);
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
        } else d.setBounds(0, 0, w, h);
        d.draw(c);
        return b;
    }
}
