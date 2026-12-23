package com.mo.glasstv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** All persisted state: global settings, profiles, per-profile tabs. */
final class Prefs {
    static final String HOME_TAB = "HOME";
    private static final String OLD_HOME_TAB = "MOVIES";
    static final String[] BUILTIN_TABS = {HOME_TAB, "CONTINUE", "APPS"};
    private static final String[] DROPPED_TABS = {"MUSIC", "SPORTS", "NEWS"};
    private static Prefs inst;
    final SharedPreferences sp;

    private Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("glass", Context.MODE_PRIVATE);
        sp.edit().remove("pairCode").apply(); // old static 4-digit code; pairing is now one-time (PhoneServer)
        if (!sp.contains("profiles")) sp.edit().putString("profiles", "[{\"name\":\"Me\",\"kids\":false,\"color\":0}]").putString("profile", "Me").apply();
    }

    static Prefs get(Context c) {
        if (inst == null) inst = new Prefs(c);
        return inst;
    }

    String str(String k, String d) { return sp.getString(k, d); }
    boolean bool(String k, boolean d) { return sp.getBoolean(k, d); }
    void put(String k, String v) { sp.edit().putString(k, v).apply(); }
    void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }

    double lat() { return parse(str("lat", "30.0444"), 30.0444); }
    double lon() { return parse(str("lon", "31.2357"), 31.2357); }
    private static double parse(String s, double d) { try { return Double.parseDouble(s); } catch (Exception e) { return d; } }

    boolean glass() { return bool("glass", true); }
    /** Encrypted values (API keys, PIN): see Secrets. */
    String secret(String k) { return Secrets.get(sp, k); }
    void setSecret(String k, String v) { Secrets.put(sp, k, v); }
    boolean hasSecret(String k) { return Secrets.has(sp, k); }

    /** Assistant daily cap. Returns false once today's quota is used up. */
    synchronized boolean takeAssistantQuota() {
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        int used = today.equals(str("quotaDay", "")) ? sp.getInt("quotaUsed", 0) : 0;
        int cap = sp.getInt("quotaCap", 50);
        if (used >= cap) return false;
        sp.edit().putString("quotaDay", today).putInt("quotaUsed", used + 1).apply();
        return true;
    }

    // ---- profiles ----
    String profile() { return str("profile", "Me"); }
    void setProfile(String p) { put("profile", p); }

    JSONArray profiles() {
        try { return new JSONArray(str("profiles", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    boolean isKids() {
        JSONArray a = profiles();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && profile().equals(o.optString("name"))) return o.optBoolean("kids");
        }
        return false;
    }

    void addProfile(String name, boolean kids) { addProfile(name, kids, kids ? "boy" : "man"); }

    void addProfile(String name, boolean kids, String avatar) {
        JSONArray a = profiles();
        try {
            for (int i = 0; i < a.length(); i++) if (name.equals(a.getJSONObject(i).optString("name"))) return;
            a.put(new JSONObject().put("name", name).put("kids", kids).put("color", a.length()).put("avatar", avatar));
        } catch (Exception ignored) { }
        put("profiles", a.toString());
    }

    void removeProfile(String name) {
        JSONArray a = profiles(), b = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!name.equals(a.optJSONObject(i).optString("name"))) b.put(a.opt(i));
        if (b.length() == 0) return;
        put("profiles", b.toString());
        if (name.equals(profile())) setProfile(b.optJSONObject(0).optString("name"));
    }

    // ---- per-profile lists ----
    private String key(String k) { return k + ":" + profile(); }

    List<String> list(String k) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(str(key(k), "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    void setList(String k, List<String> v) { put(key(k), new JSONArray(v).toString()); }

    Set<String> set(String k) { return new LinkedHashSet<>(list(k)); }

    List<String> tabs() {
        List<String> t = list("tabs");
        if (t.remove("FOR YOU")) setTabs(t); // the recommendations tab is gone
        if (t.isEmpty()) for (String s : BUILTIN_TABS) t.add(s);
        else if (!bool("tabsTrimmed:" + profile(), false)) {
            // one-time per profile: drop the old MUSIC / SPORTS / NEWS tabs
            for (String d : DROPPED_TABS) t.remove(d);
            if (t.isEmpty()) for (String s : BUILTIN_TABS) t.add(s);
            setTabs(t);
            put("tabsTrimmed:" + profile(), true);
        }
        int movies = t.indexOf(OLD_HOME_TAB);
        if (movies >= 0) {
            // the first tab used to be called MOVIES: keep its place, order and removed apps under HOME
            if (t.contains(HOME_TAB)) t.remove(movies); else t.set(movies, HOME_TAB);
            for (String k : new String[]{"order.", "rm."}) {
                if (list(k + HOME_TAB).isEmpty()) setList(k + HOME_TAB, list(k + OLD_HOME_TAB));
                sp.edit().remove(key(k + OLD_HOME_TAB)).apply();
            }
            setTabs(t);
        }
        if (!t.contains(Resume.TAB) && !bool("continueAdded:" + profile(), false)) {
            // one-time: the Continue Watching tab, second, right after the first tab
            t.add(Math.min(1, t.size()), Resume.TAB);
            setTabs(t);
            put("continueAdded:" + profile(), true);
        }
        return t;
    }

    void setTabs(List<String> t) { setList("tabs", t); }

    void pushRecent(String pkg) {
        List<String> r = list("recent");
        r.remove(pkg);
        r.add(0, pkg);
        while (r.size() > 8) r.remove(r.size() - 1);
        setList("recent", r);
    }
}
