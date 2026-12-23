package com.mo.glasstv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The box's web browsers: whatever handles an http link. A link from the assistant or the phone opens in
 * the browser used most recently (the launcher's recents list), else the system default, else any installed.
 * The phone trackpad also asks whether the app in front is a browser, to move faster inside pages.
 */
final class Browsers {
    private static Set<String> cache;
    private static long cachedAt;

    static synchronized Set<String> all(Context c) {
        if (cache != null && System.currentTimeMillis() - cachedAt < 60_000) return cache;
        Set<String> out = new LinkedHashSet<>();
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE);
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(i, PackageManager.MATCH_ALL)) {
                String p = r.activityInfo.packageName;
                if (!p.equals(c.getPackageName())) out.add(p);
            }
        } catch (Exception ignored) { }
        cache = out;
        cachedAt = System.currentTimeMillis();
        return out;
    }

    static boolean is(Context c, String pkg) { return pkg != null && !pkg.isEmpty() && all(c).contains(pkg); }

    /** Most recently used browser, else the system default, else the first one installed; null when none. */
    static String pick(Context c, Prefs p) {
        Set<String> b = all(c);
        if (b.isEmpty()) return null;
        for (String r : p.list("recent")) if (b.contains(r)) return r;
        try {
            ResolveInfo d = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")), PackageManager.MATCH_DEFAULT_ONLY);
            if (d != null && d.activityInfo != null && b.contains(d.activityInfo.packageName)) return d.activityInfo.packageName;
        } catch (Exception ignored) { }
        return b.iterator().next();
    }

    /** Opens the link in pick(); a scheme-less "site.com/x" gets https. Returns the browser's label, or null. */
    static String open(Context c, Prefs p, String url) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return null;
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u;
        String pkg = pick(c, p);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (pkg != null) i.setPackage(pkg);
        try {
            c.startActivity(i);
        } catch (Exception e) {
            if (pkg == null) return null;
            try { c.startActivity(i.setPackage(null)); } catch (Exception e2) { return null; }
        }
        if (pkg != null) p.pushRecent(pkg);
        Apps.App a = pkg == null ? null : Apps.byPkg.get(pkg);
        return a != null ? a.label : pkg != null ? pkg : "browser";
    }

    /** The first http(s) link or bare domain in a sentence, or null. */
    static String find(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\b((?:https?://|www\\.)[^\\s\"'<>]+|[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/[^\\s\"'<>]*)?)").matcher(text);
        while (m.find()) {
            String u = m.group(1);
            // a bare domain needs a real TLD-looking tail, so "و.كده" or version numbers don't count
            if (u.matches("(?i)^(https?://|www\\.).*") || u.matches("(?i)^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(com|net|org|io|co|tv|me|eg|uk|de|fr|app|dev|info|edu|gov|xyz|ai)(/.*)?$")) return u;
        }
        return null;
    }
}
