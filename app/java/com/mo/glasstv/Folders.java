package com.mo.glasstv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * App folders, per profile: {"name", "apps":[pkg]}. A folder sits in a tab's order as "folder:<name>"
 * and renders as one card showing its first four apps; opening it shows a glass panel (FolderView).
 */
final class Folders {
    static final String KEY = "folder:";

    private static String store(Prefs p) { return "folders:" + p.profile(); }

    static JSONArray all(Prefs p) {
        try { return new JSONArray(p.str(store(p), "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void save(Prefs p, JSONArray a) { p.put(store(p), a.toString()); }

    static List<String> names(Prefs p) {
        List<String> out = new ArrayList<>();
        JSONArray a = all(p);
        for (int i = 0; i < a.length(); i++) out.add(a.optJSONObject(i).optString("name"));
        return out;
    }

    static List<String> apps(Prefs p, String name) {
        List<String> out = new ArrayList<>();
        JSONObject f = find(all(p), name);
        if (f == null) return out;
        JSONArray l = f.optJSONArray("apps");
        for (int i = 0; l != null && i < l.length(); i++) out.add(l.optString(i));
        return out;
    }

    /** Every package that lives in some folder of this profile (hidden from the tab grids). */
    static Set<String> members(Prefs p) {
        Set<String> s = new HashSet<>();
        JSONArray a = all(p);
        for (int i = 0; i < a.length(); i++) {
            JSONArray l = a.optJSONObject(i).optJSONArray("apps");
            for (int j = 0; l != null && j < l.length(); j++) s.add(l.optString(j));
        }
        return s;
    }

    static void add(Prefs p, String name, String pkg) {
        JSONArray a = all(p);
        try {
            for (int i = 0; i < a.length(); i++) remove(a.optJSONObject(i), pkg); // one folder per app
            JSONObject f = find(a, name);
            if (f == null) { f = new JSONObject().put("name", name).put("apps", new JSONArray()); a.put(f); }
            f.getJSONArray("apps").put(pkg);
        } catch (Exception ignored) { }
        save(p, a);
    }

    static void removeApp(Prefs p, String name, String pkg) {
        JSONArray a = all(p);
        JSONObject f = find(a, name);
        if (f != null) remove(f, pkg);
        save(p, a);
    }

    static void rename(Prefs p, String from, String to) {
        JSONArray a = all(p);
        JSONObject f = find(a, from);
        if (f == null || find(a, to) != null) return;
        try { f.put("name", to); } catch (Exception ignored) { }
        save(p, a);
        for (String t : p.tabs()) {
            List<String> o = p.list("order." + t);
            int i = o.indexOf(KEY + from);
            if (i >= 0) { o.set(i, KEY + to); p.setList("order." + t, o); }
        }
    }

    /** Delete the folder; its apps go back to the tab grids. */
    static void dissolve(Prefs p, String name) {
        JSONArray a = all(p), keep = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!name.equals(a.optJSONObject(i).optString("name"))) keep.put(a.opt(i));
        save(p, keep);
        for (String t : p.tabs()) {
            List<String> o = p.list("order." + t);
            if (o.remove(KEY + name)) p.setList("order." + t, o);
        }
    }

    /** Card for the folder, or null when none of its apps is installed. */
    static Apps.App tile(Prefs p, String name) {
        List<Apps.App> inside = new ArrayList<>();
        Set<String> hidden = p.set("hidden");
        for (String pkg : apps(p, name)) {
            Apps.App a = Apps.byPkg.get(pkg);
            if (a != null && !hidden.contains(pkg)) inside.add(a);
        }
        if (inside.isEmpty()) return null;
        Apps.App f = new Apps.App();
        f.pkg = KEY + name;
        f.label = name;
        f.folder = name;
        f.color = 0xFF2A2D35;
        f.banner = new Face(inside);
        return f;
    }

    static List<Apps.App> installed(Prefs p, String name) {
        List<Apps.App> out = new ArrayList<>();
        for (String pkg : apps(p, name)) { Apps.App a = Apps.byPkg.get(pkg); if (a != null) out.add(a); }
        return out;
    }

    private static JSONObject find(JSONArray a, String name) {
        for (int i = 0; i < a.length(); i++) if (name.equals(a.optJSONObject(i).optString("name"))) return a.optJSONObject(i);
        return null;
    }

    private static void remove(JSONObject f, String pkg) {
        JSONArray l = f.optJSONArray("apps"), k = new JSONArray();
        for (int i = 0; l != null && i < l.length(); i++) if (!pkg.equals(l.optString(i))) k.put(l.optString(i));
        try { f.put("apps", k); } catch (Exception ignored) { }
    }

    /** Folder card face: frosted graphite plate with a 2x2 grid of mini app cards. */
    static final class Face extends Drawable {
        private final List<Apps.App> apps;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Face(List<Apps.App> apps) { this.apps = apps; }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            p.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0xFF4A4F5C, 0xFF23262E, Shader.TileMode.CLAMP));
            c.drawRect(b, p);
            p.setShader(null);
            float pad = b.height() * 0.1f, gap = b.height() * 0.07f;
            float w = (b.width() - pad * 2 - gap) / 2f, h = (b.height() - pad * 2 - gap) / 2f;
            for (int i = 0; i < 4; i++) {
                float x = b.left + pad + (i % 2) * (w + gap), y = b.top + pad + (i / 2) * (h + gap);
                r.set(x, y, x + w, y + h);
                float rad = h * 0.22f;
                if (i >= apps.size()) { p.setColor(0x1FFFFFFF); c.drawRoundRect(r, rad, rad, p); continue; }
                Apps.App a = apps.get(i);
                c.save();
                android.graphics.Path clip = new android.graphics.Path();
                clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW);
                c.clipPath(clip);
                p.setColor(a.color);
                c.drawRect(r, p);
                Drawable d = a.banner != null ? a.banner : a.icon;
                if (d != null) {
                    int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
                    float s = a.banner != null ? Math.max(w / iw, h / ih) : Math.min(w, h) * 0.7f / Math.max(iw, ih);
                    int dw = Math.round(iw * s), dh = Math.round(ih * s);
                    int cx = Math.round(r.centerX()), cy = Math.round(r.centerY());
                    d.setBounds(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2);
                    d.draw(c);
                }
                c.restore();
            }
        }

        @Override public int getIntrinsicWidth() { return 320; }
        @Override public int getIntrinsicHeight() { return 180; }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
