package com.mo.glasstv;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * tvOS-style Settings: big gear and title on the left, a list of rows on the right.
 * Each row has a colored icon tile, a title, its current value and a chevron. Option
 * pages show a check next to the active choice. Back walks up the page stack.
 */
final class SettingsScreen extends FrameLayout {
    private final MainActivity a;
    private final LinearLayout list;
    private final TextView pageTitle;
    private final ScrollView scroll;
    private final List<Runnable> stack = new ArrayList<>();

    SettingsScreen(MainActivity a) { this(a, null); }

    /** page: null for the root list, or "wifi" / "bluetooth" / "sound" to open straight on that page. */
    SettingsScreen(MainActivity a, String page) {
        super(a);
        this.a = a;
        setBackgroundColor(0xF20A0A0E);
        setClickable(true);
        setFocusable(false); // overlay
        setFocusable(false);

        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        View gear = new View(a) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight();
                p.setStyle(Paint.Style.FILL);
                p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, 0xFFB8B8BE, 0xFF5A5A60, android.graphics.Shader.TileMode.CLAMP));
                c.drawCircle(w / 2, h / 2, w / 2, p);
                p.setShader(null);
                p.setColor(0xFF2C2C30);
                Glyphs.draw(c, "gear", p, w / 2, h / 2, w * 0.78f);
            }
        };
        left.addView(gear, new LinearLayout.LayoutParams(Ui.dp(104), Ui.dp(104)));
        TextView t = Ui.text(a, 34, 0xFFFFFFFF, Ui.bold);
        t.setText("Settings");
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(28), 0, Ui.dp(6));
        left.addView(t);
        TextView sub = Ui.text(a, 14, 0x99FFFFFF, Ui.font);
        sub.setText("Glass TV");
        sub.setGravity(Gravity.CENTER);
        left.addView(sub);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(Ui.dp(400), -2, Gravity.START | Gravity.CENTER_VERTICAL);
        addView(left, llp);

        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        pageTitle = Ui.text(a, 18, 0xFFFFFFFF, Ui.bold);
        pageTitle.setPadding(Ui.dp(10), 0, 0, Ui.dp(12));
        right.addView(pageTitle);
        scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalFadingEdgeEnabled(false);
        scroll.setFadingEdgeLength(Ui.dp(30));
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(28));
        scroll.addView(list);
        right.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(Ui.dp(500), -1, Gravity.END);
        rlp.setMargins(0, Ui.dp(36), Ui.dp(40), 0);
        addView(right, rlp);

        go(this::root);
        if ("wifi".equals(page)) go(this::wifi);
        else if ("bluetooth".equals(page)) go(this::bluetooth);
        else if ("sound".equals(page)) go(this::sound);
        else if ("radio".equals(page)) go(this::radio);
        else if ("buttons".equals(page)) go(this::buttons);
        else if ("resume".equals(page)) go(this::resume);
        else if ("prayer".equals(page)) go(this::prayer);
        else if ("wallpaper".equals(page)) go(this::wallpaper);
    }

    // ---------------- navigation ----------------

    private final List<Integer> cameFrom = new ArrayList<>(); // focused row on each page we left, for Back

    private void go(Runnable page) {
        scanned = false;
        int f = 0;
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).isFocused()) f = i;
        cameFrom.add(f);
        stack.add(page);
        render(page);
    }

    private void render(Runnable page) {
        rebuild(page, 0);
        scroll.scrollTo(0, 0);
    }

    private void refresh() {
        int focus = 0;
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).isFocused()) focus = i;
        rebuild(stack.get(stack.size() - 1), focus);
    }

    /**
     * Re-create the rows without letting focus escape: removing the focused row would hand focus to the
     * home grid behind this overlay (and Back would then close Settings), so the title holds it meanwhile.
     */
    private void rebuild(Runnable page, int focusIndex) {
        pageTitle.setFocusable(true);
        pageTitle.requestFocus();
        list.removeAllViews();
        page.run();
        View target = null;
        for (int d = 0; d < list.getChildCount() && target == null; d++)
            for (int i : new int[]{focusIndex + d, focusIndex - d})
                if (i >= 0 && i < list.getChildCount() && list.getChildAt(i).isFocusable()) { target = list.getChildAt(i); break; }
        if (target != null) target.requestFocus();
        pageTitle.setFocusable(false);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && stack.size() > 1) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                int back = cameFrom.remove(cameFrom.size() - 1);
                stack.remove(stack.size() - 1);
                rebuild(stack.get(stack.size() - 1), back);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private Row row(String glyph, int color, String title, String value, boolean chevron, Runnable click) {
        Row r = new Row(a, glyph, color, title, value, chevron, false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(46));
        p.bottomMargin = Ui.dp(8);
        list.addView(r, p);
        r.setOnClickListener(v -> click.run());
        return r;
    }

    private void option(String title, boolean checked, Runnable pick) {
        Row r = new Row(a, null, 0, title, "", false, checked);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(46));
        p.bottomMargin = Ui.dp(8);
        list.addView(r, p);
        r.setOnClickListener(v -> { pick.run(); refresh(); });
    }

    private void header(String t) { pageTitle.setText(t); }

    private static String onOff(boolean b) { return b ? "On" : "Off"; }

    // ---------------- pages ----------------

    private void root() {
        header("");
        Prefs P = a.P;
        row("glass", 0xFF5E5CE6, "Appearance", Glass.enabled ? "Liquid Glass" : "Solid", true, () -> go(this::appearance));
        row("photo", 0xFF30B0C7, "Wallpaper", interval(P.str("wallEvery", "20s")), true, () -> go(this::wallpaper));
        row("person", 0xFFFF9F0A, "Profiles", P.profile(), true, () -> go(this::profiles));
        row("lock", 0xFFFF453A, "App Locks", P.list("locked").size() + " locked", true, () -> go(this::locks));
        row("eyeoff", 0xFF8E8E93, "Hidden Apps", P.list("hidden").size() + " hidden", true, () -> go(this::hiddenApps));
        row("moon", 0xFF34C759, "Prayer Times", onOff(P.bool("prayer", true)), true, () -> go(this::prayer));
        row("moon", 0xFF30D158, "Quran Radio", QuranRadio.on() ? "On · " + QuranRadio.name(a) : "Off", true, () -> go(this::radio));
        row("play", 0xFFFF9F0A, "Continue Watching", Resume.enabled(P) ? Resume.count(a) + " in list" : "Off", true, () -> go(this::resume));
        row("sparkle", 0xFFBF5AF2, "Assistant", P.hasSecret("claude") ? "Ready" : "No key", true, () -> go(this::assistant));
        row("phone", 0xFF0A84FF, "Phone Remote", modeName(PhoneServer.mode()), true, () -> go(this::remote));
        row("motion", 0xFF8E8E93, "Button Remap", "", true, () -> go(this::buttons));
        row("tv", 0xFF0A84FF, "Default Launcher", isDefault() ? "On" : "Off", true, this::defaultLauncher);
        row("wifi", 0xFF0A84FF, "Wi-Fi", wifiName(), true, () -> go(this::wifi));
        row("bt", 0xFF0A84FF, "Bluetooth", btName(), true, () -> go(this::bluetooth));
        row("speaker", 0xFFFF375F, "Sound", volumePct() + "%", true, () -> go(this::sound));
        row("tv", 0xFF64D2FF, "Display", "Android", false, () -> sys(Settings.ACTION_DISPLAY_SETTINGS));
        row("memory", 0xFF5E5CE6, "Apps", "Android", false, () -> sys(Settings.ACTION_APPLICATION_SETTINGS));
        row("gear", 0xFF8E8E93, "All Settings", "Android", false, () -> sys(Settings.ACTION_SETTINGS));
        row("moon", 0xFF5E5CE6, "StandBy", standbyName(P.str("standby", "5")), true, () -> go(this::standby));
        row("sparkle", 0xFF30D158, "Run Setup Again", "", false, () -> { a.closeAllOverlays(); a.openSetup(); });
        row("memory", 0xFF30D158, "Auto RAM Cleaner", RamCleaner.enabled(P) ? "On · " + RamCleaner.high(P) + "% ← " + RamCleaner.low(P) + "%" : "Off", true, () -> go(this::ram));
        row("memory", 0xFF30B0C7, "Storage", Storage.summary(), true, () -> go(this::storage));
        row("gauge", 0xFF8E8E93, "About", "v" + version(), true, () -> go(this::about));
    }

    private static String modeName(String m) {
        return "open".equals(m) ? "Open on home network" : "pin".equals(m) ? "Fixed PIN" : "One-time code";
    }

    private void remote() {
        header("Phone Remote");
        String m = PhoneServer.mode();
        row("phone", 0xFF0A84FF, "Link", "http://" + PhoneServer.ip(a) + ":" + PhoneServer.PORT, false, () -> { a.closeAllOverlays(); a.showPhoneInfo(); });
        boolean cast = a.P.bool("castEnabled", true);
        option("Share screen to phone: " + onOff(cast), cast, () -> {
            a.P.put("castEnabled", !cast);
            if (cast) ScreenCast.disable();
            a.toast(cast ? "Screen sharing off" : "Screen sharing on");
        });
        option("Open: any Wi-Fi device connects instantly", "open".equals(m), () -> a.P.put("remoteMode", "open"));
        option("Fixed PIN: once per device", "pin".equals(m), () -> {
            if (!a.P.hasSecret("remotePin")) { setRemotePin(() -> a.P.put("remoteMode", "pin")); return; }
            a.P.put("remoteMode", "pin");
        });
        option("New code every time (safest)", "code".equals(m), () -> a.P.put("remoteMode", "code"));
        row("key", 0xFFFF9F0A, "Change fixed PIN", a.P.hasSecret("remotePin") ? "Set" : "Not set", false, () -> setRemotePin(null));
        row("lock", 0xFFFF453A, "Revoke all trusted devices", PhoneServer.devices().length() + " devices", false, () -> {
            PhoneServer.revokeDevice(null); PhoneServer.revokeAll(); a.toast("All devices revoked"); refresh();
        });
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("Open mode is convenient, but anyone on the same Wi-Fi (guests, for example) can control the TV and use the assistant. Keys never appear on the page in any mode.");
        note.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), 0);
        list.addView(note);
    }

    private void setRemotePin(Runnable after) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint("4 to 8 digits");
        a.dialog().setTitle("Phone page PIN").setView(e).setPositiveButton("Save", (d, w) -> {
            String v = e.getText().toString();
            if (!v.matches("\\d{4,8}")) { a.toast("Must be 4 to 8 digits"); return; }
            a.P.setSecret("remotePin", v);
            if (after != null) after.run();
            a.toast("PIN saved");
            refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    private void appearance() {
        header("Appearance");
        String sc = a.P.str("uiScale", "1");
        for (String[] o : new String[][]{{"0.9", "UI size: Small"}, {"1", "UI size: Normal"}, {"1.12", "UI size: Large"}})
            option(o[1], o[0].equals(sc), () -> applyLayout("uiScale", o[0]));
        String pr = a.P.str("perRow", "6");
        for (String n : new String[]{"5", "6", "7"}) option("Icons per row: " + n, n.equals(pr), () -> applyLayout("perRow", n));
        String dim = a.P.str("scrim", "0");
        for (String[] o : new String[][]{{"0", "Background dim: None"}, {"15", "Background dim: Light"}, {"30", "Background dim: Medium"}, {"45", "Background dim: Strong"}})
            option(o[1], o[0].equals(dim), () -> { a.P.put("scrim", o[0]); HeroView.scrim = Integer.parseInt(o[0]); a.hero.refresh(); a.rotateWallpaper(); });
        String hs = a.P.str("homeStyle", "scene");
        option("Home style: Scene (photo, big clock, dock)", "scene".equals(hs), () -> { a.P.put("homeStyle", "scene"); a.applyStyle(); });
        option("Home style: Glass (tabs and cards)", !"scene".equals(hs), () -> { a.P.put("homeStyle", "glass"); a.applyStyle(); });
        boolean sb = a.P.bool("sceneBg", true);
        option("Scene photos behind the clock (instead of the wallpapers)", sb, () -> { a.P.put("sceneBg", !sb); a.applyStyle(); });
        String clk = a.P.str("homeClock", "glass");
        for (String[] o : new String[][]{{"glass", "Big clock: Liquid Glass"}, {"solid", "Big clock: White"}, {"off", "Big clock: Hidden"}})
            option(o[1], o[0].equals(clk), () -> { a.P.put("homeClock", o[0]); a.applyClock(); });
        String font = a.P.str("font", "outfit");
        option("Font: Outfit", "outfit".equals(font), () -> applyLayout("font", "outfit"));
        option("Font: System (Roboto)", "system".equals(font), () -> applyLayout("font", "system"));
        option("Liquid Glass", Glass.enabled, () -> setGlass(true));
        option("Solid (faster)", !Glass.enabled, () -> setGlass(false));
        option("Full motion", !Tile.reducedMotion, () -> setMotion(false));
        option("Reduce motion", Tile.reducedMotion, () -> setMotion(true));
        option("Tint background with app color: " + onOff(a.P.bool("artHero", false)), a.P.bool("artHero", false), () -> a.P.put("artHero", !a.P.bool("artHero", false)));
        option("Auto-switch to Solid if motion lags: " + onOff(a.P.bool("autoSolid", true)), a.P.bool("autoSolid", true), () -> a.P.put("autoSolid", !a.P.bool("autoSolid", true)));
        option("Performance counter (Perf HUD): " + onOff(a.P.bool("hud", false)), a.P.bool("hud", false), () -> {
            boolean on = !a.P.bool("hud", false);
            a.P.put("hud", on);
            a.hud.setVisibility(on ? View.VISIBLE : View.GONE);
            a.perf.kick();
        });
    }

    private static String standbyName(String m) { return "0".equals(m) ? "Off" : "After " + m + " min"; }

    private void standby() {
        header("StandBy");
        for (String m : new String[]{"2", "5", "10", "20", "0"}) {
            String cur = a.P.str("standby", "5");
            option("0".equals(m) ? "Off" : "After " + m + " min idle", m.equals(cur), () -> a.P.put("standby", m));
        }
        String face = a.P.str("standbyFace", "photo");
        String[][] faces = {{"photo", "Style: Photos and big clock"}, {"bold", "Style: Huge colored digits"}, {"analog", "Style: Analog clock"}};
        for (String[] o : faces) option(o[1] + " (◀ ▶ to switch inside StandBy)", o[0].equals(face), () -> a.P.put("standbyFace", o[0]));
        option("Red night mode (10 PM - 6 AM, black screens only): " + onOff(a.P.bool("standbyNight", true)), a.P.bool("standbyNight", true),
                () -> a.P.put("standbyNight", !a.P.bool("standbyNight", true)));
        row("moon", 0xFF5E5CE6, "Try StandBy now", "", false, () -> { a.closeAllOverlays(); a.openStandBy(); });
    }

    /** Values that change layout metrics rebuild the home screen. */
    private void applyLayout(String key, String value) {
        a.P.put(key, value);
        a.closeAllOverlays();
        a.recreate();
    }

    private void setGlass(boolean on) { Glass.enabled = on; a.P.put("glass", on); Glass.invalidateAll(); }
    private void setMotion(boolean reduced) { Tile.reducedMotion = reduced; a.P.put("reduceMotion", reduced); }

    private static String interval(String m) {
        if (m.endsWith("s")) return "Every " + m.substring(0, m.length() - 1) + " sec (random)";
        switch (m) { case "0": return "Fixed"; case "1": return "Every minute"; default: return "Every " + m + " min"; }
    }

    private void wallpaper() {
        header("Wallpaper");
        for (String m : new String[]{"20s", "1", "5", "15", "30", "0"}) {
            String cur = a.P.str("wallEvery", "20s");
            option(interval(m), m.equals(cur), () -> a.P.put("wallEvery", m));
        }
        row("photo", 0xFF30B0C7, "Built-in scenes", Scene.ALL.length + " landscapes with a depth effect", false, () -> { });
        int n = Wallpapers.photoCount(a);
        row("photo", 0xFF30B0C7, "Your photos", n + " photos · " + mb(new java.io.File(a.getFilesDir(), "photos")) + " (upload from the phone page)", false, () -> { a.closeAllOverlays(); a.showPhoneInfo(); });
    }

    /** Size of the files in a folder, "12.4 MB". */
    private static String mb(java.io.File dir) {
        long b = 0;
        java.io.File[] fs = dir.listFiles();
        if (fs != null) for (java.io.File f : fs) b += f.length();
        return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
    }

    private void profiles() {
        header("Profiles");
        JSONArray ps = a.P.profiles();
        for (int i = 0; i < ps.length(); i++) {
            String name = ps.optJSONObject(i).optString("name");
            boolean kids = ps.optJSONObject(i).optBoolean("kids");
            option(name + (kids ? "  ★ Kids" : ""), name.equals(a.P.profile()), () -> { a.P.setProfile(name); a.onProfileChanged(); });
        }
        option("Ask \"Who's watching?\" on wake: " + onOff(a.P.bool("askProfile", true)), a.P.bool("askProfile", true),
                () -> a.P.put("askProfile", !a.P.bool("askProfile", true)));
        row("person", 0xFFFF9F0A, "Add / remove profile", "", true, () -> { a.closeAllOverlays(); a.showProfiles(); });
        row("lock", 0xFFFF453A, "Change PIN", a.P.hasSecret("pin") ? "Set" : "Not set", false, this::changePin);
    }

    private void locks() {
        header("App Locks");
        List<String> locked = a.P.list("locked");
        if (!a.P.hasSecret("pin")) row("lock", 0xFFFF453A, "Set a PIN first", "", false, this::changePin);
        for (Apps.App ap : Apps.all) {
            boolean on = locked.contains(ap.pkg);
            option(ap.label, on, () -> {
                List<String> l = a.P.list("locked");
                if (l.contains(ap.pkg)) l.remove(ap.pkg); else l.add(ap.pkg);
                a.P.setList("locked", l);
                a.setTab(a.tab, true);
            });
        }
    }

    /** Apps hidden from the long-press menu; OK shows one again. */
    private void hiddenApps() {
        header("Hidden Apps");
        List<String> hidden = a.P.list("hidden");
        if (hidden.isEmpty()) row("eyeoff", 0xFF8E8E93, "No hidden apps", "", false, () -> { });
        for (String pkg : hidden) {
            Apps.App ap = Apps.byPkg.get(pkg);
            row("eyeoff", 0xFF8E8E93, ap != null ? ap.label : pkg, "Show", false, () -> {
                List<String> h = a.P.list("hidden");
                h.remove(pkg);
                a.P.setList("hidden", h);
                a.setTab(a.tab, true);
                refresh();
            });
        }
    }

    // ---------------- Wi-Fi / Bluetooth / Sound (Glass versions of the Android pages) ----------------

    private void section(String t) {
        TextView v = Ui.text(a, 12, 0x8CFFFFFF, Ui.bold);
        v.setText(t);
        v.setPadding(Ui.dp(10), Ui.dp(12), 0, Ui.dp(8));
        list.addView(v);
    }

    /** Re-render the page after a system change lands, if the user is still on it. */
    private void later(String page, long ms) {
        postDelayed(() -> { if (isAttachedToWindow() && page.contentEquals(pageTitle.getText())) refresh(); }, ms);
    }

    private WifiManager wifiMgr() { return (WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE); }

    private String wifiName() {
        WifiManager wm = wifiMgr();
        if (wm == null || !wm.isWifiEnabled()) return "Off";
        WifiInfo wi = wm.getConnectionInfo();
        if (wi == null || wi.getNetworkId() == -1) return "Not Connected";
        String n = wi.getSSID() == null ? "" : wi.getSSID().replace("\"", "");
        return n.isEmpty() || n.contains("unknown") ? "Connected" : n;
    }

    private void wifi() {
        header("Wi-Fi");
        WifiManager wm = wifiMgr();
        boolean on = wm != null && wm.isWifiEnabled();
        row("wifi", 0xFF0A84FF, "Wi-Fi", on ? "On" : "Off", false, () -> {
            if (wm == null) return;
            if (wm.isWifiEnabled()) a.dialog().setTitle("Turn off Wi-Fi?").setMessage("This disconnects the TV from the internet and the phone page will stop.")
                    .setPositiveButton("Turn off", (d, w) -> { wm.setWifiEnabled(false); later("Wi-Fi", 1500); }).setNegativeButton("Cancel", null).show();
            else { wm.setWifiEnabled(true); later("Wi-Fi", 2500); later("Wi-Fi", 6000); }
        });
        if (!on) return;
        WifiInfo wi = wm.getConnectionInfo();
        String cur = wi != null && wi.getNetworkId() != -1 && wi.getSSID() != null ? wi.getSSID().replace("\"", "") : null;
        if (cur != null) {
            section("Connected");
            int id = wi.getNetworkId();
            row("wifi", 0xFF34C759, cur, PhoneServer.ip(a), true, () -> a.dialog().setTitle(cur)
                    .setItems(new String[]{"Forget this network"}, (d, w) -> forgetWifi(wm, id, cur)).show());
        }
        section("Available networks");
        java.util.Map<String, ScanResult> best = new java.util.HashMap<>();
        for (ScanResult r : wm.getScanResults()) {
            if (r.SSID == null || r.SSID.isEmpty() || r.SSID.equals(cur)) continue;
            ScanResult o = best.get(r.SSID);
            if (o == null || r.level > o.level) best.put(r.SSID, r);
        }
        List<ScanResult> nets = new ArrayList<>(best.values());
        java.util.Collections.sort(nets, (x, y) -> y.level - x.level);
        if (nets.isEmpty()) row("wifi", 0xFF8E8E93, "Searching for networks…", "", false, () -> { });
        for (int i = 0; i < Math.min(14, nets.size()); i++) {
            ScanResult r = nets.get(i);
            boolean secure = r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("SAE");
            int bars = WifiManager.calculateSignalLevel(r.level, 4);
            String strength = bars >= 3 ? "Strong" : bars == 2 ? "Medium" : "Weak";
            row("wifi", bars >= 2 ? 0xFF0A84FF : 0xFF8E8E93, r.SSID, strength + (secure ? " · Secured" : " · Open"), false, () -> joinWifi(wm, r, secure));
        }
        row("gear", 0xFF8E8E93, "Advanced settings", "Android", false, () -> sys(Settings.ACTION_WIFI_SETTINGS));
        listenWifi();
        if (!scanned) wm.startScan();
    }

    private boolean scanned; // scan results re-render the list once per visit, so rows don't reshuffle under the cursor
    private android.content.BroadcastReceiver wifiRx;

    private void listenWifi() {
        if (wifiRx != null) return;
        wifiRx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (!"Wi-Fi".contentEquals(pageTitle.getText())) return;
                if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(i.getAction())) { if (scanned) return; scanned = true; }
                refresh();
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        a.registerReceiver(wifiRx, f);
    }

    private void joinWifi(WifiManager wm, ScanResult r, boolean secure) {
        String q = "\"" + r.SSID + "\"";
        List<WifiConfiguration> saved = wm.getConfiguredNetworks();
        if (saved != null) for (WifiConfiguration c : saved)
            if (q.equals(c.SSID)) { wm.disconnect(); wm.enableNetwork(c.networkId, true); wm.reconnect(); a.toast("Connecting to " + r.SSID + "…"); later("Wi-Fi", 5000); return; }
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = q;
        if (!secure) { c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE); addWifi(wm, c, r.SSID); return; }
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setHint("Password");
        a.dialog().setTitle(r.SSID).setView(e).setPositiveButton("Connect", (d, w) -> {
            String pass = e.getText().toString();
            if (r.capabilities.contains("WEP")) {
                c.wepKeys[0] = "\"" + pass + "\"";
                c.wepTxKeyIndex = 0;
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
            } else c.preSharedKey = "\"" + pass + "\"";
            addWifi(wm, c, r.SSID);
        }).setNegativeButton("Cancel", null).show();
    }

    private void addWifi(WifiManager wm, WifiConfiguration c, String name) {
        int id = wm.addNetwork(c);
        if (id == -1) { a.toast("Couldn't add the network"); return; }
        wm.disconnect();
        wm.enableNetwork(id, true);
        wm.reconnect();
        a.toast("Connecting to " + name + "…");
        later("Wi-Fi", 5000);
        later("Wi-Fi", 10000);
    }

    private void forgetWifi(WifiManager wm, int id, String name) {
        a.dialog().setTitle("Forget " + name + "?").setMessage("The TV will disconnect from it and the phone page will stop until it joins another network.")
                .setPositiveButton("Forget", (d, w) -> {
                    if (wm.removeNetwork(id)) { wm.saveConfiguration(); later("Wi-Fi", 1500); }
                    else { a.toast("This network was saved from Android settings; forget it there"); sys(Settings.ACTION_WIFI_SETTINGS); }
                }).setNegativeButton("Cancel", null).show();
    }

    private static String btName() {
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        return ba == null ? "Unavailable" : ba.isEnabled() ? "On" : "Off";
    }

    private static final List<BluetoothDevice> found = new ArrayList<>();
    private android.content.BroadcastReceiver btRx;

    /** Bluetooth changes (found / paired / connected) re-render the page while it is open. */
    private void listenBt() {
        if (btRx != null) return;
        btRx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (BluetoothDevice.ACTION_FOUND.equals(i.getAction())) {
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d != null && d.getName() != null && !found.contains(d)) found.add(d);
                }
                if ("Bluetooth".contentEquals(pageTitle.getText())) refresh();
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        for (String act : new String[]{BluetoothDevice.ACTION_FOUND, BluetoothAdapter.ACTION_DISCOVERY_FINISHED, BluetoothAdapter.ACTION_STATE_CHANGED,
                BluetoothDevice.ACTION_BOND_STATE_CHANGED, BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED}) f.addAction(act);
        a.registerReceiver(btRx, f);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (btRx != null) { try { a.unregisterReceiver(btRx); } catch (Exception ignored) { } btRx = null; }
        if (wifiRx != null) { try { a.unregisterReceiver(wifiRx); } catch (Exception ignored) { } wifiRx = null; }
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba != null && ba.isDiscovering()) ba.cancelDiscovery();
    }

    static boolean btConnected(BluetoothDevice d) {
        try { return (Boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d); } catch (Exception e) { return false; }
    }

    private static boolean isRemote(BluetoothDevice d) {
        android.bluetooth.BluetoothClass k = d.getBluetoothClass();
        String n = d.getName() == null ? "" : d.getName().toLowerCase(java.util.Locale.ROOT);
        return (k != null && k.getMajorDeviceClass() == android.bluetooth.BluetoothClass.Device.Major.PERIPHERAL) || n.contains("rc") || n.contains("remote");
    }

    private static String btGlyph(BluetoothDevice d) {
        android.bluetooth.BluetoothClass k = d.getBluetoothClass();
        int m = k == null ? 0 : k.getMajorDeviceClass();
        if (m == android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO) return "speaker";
        if (m == android.bluetooth.BluetoothClass.Device.Major.PHONE) return "phone";
        if (isRemote(d)) return "tv";
        return "bt";
    }

    private void bluetooth() {
        header("Bluetooth");
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba == null) { row("bt", 0xFF8E8E93, "Bluetooth isn't available on this device", "", false, () -> { }); return; }
        listenBt();
        row("bt", 0xFF0A84FF, "Bluetooth", ba.isEnabled() ? "On" : "Off", false, () -> {
            if (ba.isEnabled()) a.dialog().setTitle("Turn off Bluetooth?").setMessage("The Xiaomi remote uses Bluetooth: if you turn it off, the remote disconnects and you can only control the TV from your phone.")
                    .setPositiveButton("Turn off", (d, w) -> ba.disable()).setNegativeButton("Cancel", null).show();
            else ba.enable();
        });
        if (!ba.isEnabled()) return;
        java.util.Set<BluetoothDevice> bonded = ba.getBondedDevices();
        section("My devices");
        if (bonded.isEmpty()) row("bt", 0xFF8E8E93, "No paired devices", "", false, () -> { });
        for (BluetoothDevice d : bonded) {
            boolean c = btConnected(d);
            row(btGlyph(d), c ? 0xFF0A84FF : 0xFF8E8E93, d.getName() == null ? d.getAddress() : d.getName(), c ? "Connected" : "Not connected", true, () -> btMenu(d, c));
        }
        section("Pair a new device");
        row("bt", 0xFF30D158, ba.isDiscovering() ? "Searching for nearby devices…" : "Scan for devices", "Headphones · Speakers · Controllers", false, () -> {
            found.clear();
            if (ba.isDiscovering()) ba.cancelDiscovery();
            ba.startDiscovery();
            later("Bluetooth", 300);
        });
        for (BluetoothDevice d : new ArrayList<>(found)) {
            if (bonded.contains(d)) continue;
            row(btGlyph(d), 0xFF0A84FF, d.getName(), d.getBondState() == BluetoothDevice.BOND_BONDING ? "Pairing…" : "Pair", false, () -> {
                ba.cancelDiscovery();
                d.createBond();
                a.toast("Pairing with " + d.getName() + "… confirm the code if shown");
                later("Bluetooth", 1500);
            });
        }
        row("gear", 0xFF8E8E93, "Advanced settings", "Android", false, () -> sys(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    private void btMenu(BluetoothDevice d, boolean connected) {
        String name = d.getName() == null ? d.getAddress() : d.getName();
        boolean remote = isRemote(d);
        a.dialog().setTitle(name).setItems(new String[]{connected ? "Disconnect" : "Connect", "Unpair"}, (dlg, w) -> {
            Runnable act = w == 0 ? () -> btProfiles(d, !connected) : () -> {
                try { d.getClass().getMethod("removeBond").invoke(d); } catch (Exception e) { a.toast("Couldn't unpair"); }
                later("Bluetooth", 1500);
            };
            if (remote && (w == 1 || connected)) a.dialog().setTitle("This is the remote!")
                    .setMessage("If you " + (w == 1 ? "unpair it" : "disconnect it") + ", you can only control the TV from your phone until you pair it again.")
                    .setPositiveButton("Continue", (x, y) -> act.run()).setNegativeButton("Cancel", null).show();
            else act.run();
        }).show();
    }

    /** Connect / disconnect the audio and input profiles (hidden API, reflected). */
    private void btProfiles(BluetoothDevice d, boolean connect) {
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        for (int prof : new int[]{BluetoothProfile.A2DP, 4 /* INPUT_DEVICE */}) {
            ba.getProfileProxy(a, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                    try { proxy.getClass().getMethod(connect ? "connect" : "disconnect", BluetoothDevice.class).invoke(proxy, d); } catch (Exception ignored) { }
                    ba.closeProfileProxy(p, proxy);
                }
                @Override public void onServiceDisconnected(int p) { }
            }, prof);
        }
        a.toast(connect ? "Connecting…" : "Disconnected");
        later("Bluetooth", 3000);
    }

    private int volumePct() {
        android.media.AudioManager am = (android.media.AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        return VolumeHud.percent(a);
    }

    private void sound() {
        header("Sound");
        VolumeBar vb = new VolumeBar(a);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(52));
        p.bottomMargin = Ui.dp(8);
        list.addView(vb, p);
        option("Glass-style volume indicator", a.P.bool("glassVolume", true), () -> a.P.put("glassVolume", !a.P.bool("glassVolume", true)));
        row("gear", 0xFF8E8E93, "Advanced settings", "Android", false, () -> sys(Settings.ACTION_SOUND_SETTINGS));
    }

    private void changePin() {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint("4 to 8 digits");
        Runnable set = () -> a.dialog().setTitle("New PIN").setView(e).setPositiveButton("Save", (d, w) -> {
            String v = e.getText().toString();
            if (v.matches("\\d{4,8}")) { a.P.setSecret("pin", v); a.toast("PIN saved"); refresh(); }
            else a.toast("Must be 4 to 8 digits");
        }).setNegativeButton("Cancel", null).show();
        if (a.P.hasSecret("pin")) a.askPin(set); else set.run();
    }

    private void prayer() {
        header("Prayer Times");
        boolean on = a.P.bool("prayer", true);
        option("Show prayer times: " + onOff(on), on, () -> { a.P.put("prayer", !on); a.refreshPrayer(); });
        row("moon", 0xFFFFD58A, "Adhan", adhanModeName(Adhan.mode(a)), true, () -> go(this::adhan));
        for (int i = 0; i < Prayer.METHODS.length; i++) {
            String m = Prayer.METHODS[i];
            option("Calculation method: " + Prayer.METHOD_NAMES[i], m.equals(a.P.str("prayerMethod", "egypt")), () -> { a.P.put("prayerMethod", m); a.refreshPrayer(); });
        }
        option("Asr (العصر) school: Shafi'i", !"hanafi".equals(a.P.str("asr", "shafi")), () -> { a.P.put("asr", "shafi"); a.refreshPrayer(); });
        option("Asr (العصر) school: Hanafi", "hanafi".equals(a.P.str("asr", "shafi")), () -> { a.P.put("asr", "hanafi"); a.refreshPrayer(); });
        int off = Hijri.offset(a.P);
        String today;
        try { today = Hijri.text(a.P); } catch (Exception e) { today = "—"; }
        row("moon", 0xFFFFD58A, "Hijri date (Umm al-Qura)", today, false, () -> { });
        for (int d = -2; d <= 2; d++) {
            int v = d;
            option("Hijri adjustment (moon sighting): " + (v == 0 ? "None" : (v > 0 ? "+" : "") + v + (Math.abs(v) == 1 ? " day" : " days")), v == off,
                    () -> { a.P.put("hijriOffset", String.valueOf(v)); a.refreshPrayer(); });
        }
        boolean rm = a.P.bool("ramadanMode", true);
        option("Auto Ramadan mode (الإمساك والإفطار on the card)", rm, () -> { a.P.put("ramadanMode", !rm); a.refreshPrayer(); });
        row("moon", 0xFF34C759, "Location", String.format(java.util.Locale.US, "%.3f, %.3f", a.P.lat(), a.P.lon()) + " (from the phone page)", false, () -> { });
        String et = EgyptTime.mode(a.P);
        String[][] zones = {{EgyptTime.AUTO, "Egypt time: Auto (summer/winter)"}, {EgyptTime.SUMMER, "Egypt time: Always summer (+3)"},
                {EgyptTime.WINTER, "Egypt time: Always winter (+2)"}, {EgyptTime.SYSTEM, "Device time as is"}};
        for (String[] z : zones) option(z[1], z[0].equals(et), () -> { a.P.put("egyptTime", z[0]); EgyptTime.apply(a); Adhan.schedule(a); a.refreshPrayer(); });
    }

    private static String adhanModeName(String m) { return "full".equals(m) ? "Full screen" : "banner".equals(m) ? "Banner" : "Off"; }

    /** Adhan alert: how, which prayers, a reminder before, the volume, and a test. */
    private void adhan() {
        header("Adhan");
        String mode = Adhan.mode(a);
        boolean rec = Adhan.recording(a) != null;
        option("Full-screen adhan" + (rec ? " · closes every other app" : " (upload the recording from the phone page)"), "full".equals(mode), () -> setAdhan("full"));
        option(rec ? "Glass banner + adhan audio (pauses anything playing until it ends)" : "Glass banner with a soft tone", "banner".equals(mode), () -> setAdhan("banner"));
        option("Off", "off".equals(mode), () -> setAdhan("off"));
        boolean stop = Adhan.stopApps(a.P);
        option("Full stop: close every other app", stop, () -> a.P.put("adhanStop", !stop));
        row("play", 0xFFFFD58A, "Try the adhan now", "", false, () -> {
            long[] n = Adhan.nextPrayer(a.P, 0);
            a.closeAllOverlays();
            Adhan.show(a, n == null ? 4 : (int) n[0], Adhan.mode(a).equals("off") ? "banner" : Adhan.mode(a));
        });
        boolean skip = Adhan.skipNextSet(a);
        option("Mute the next adhan only", skip, () -> Adhan.skipNext(a, !skip));
        for (int i : Adhan.FIVE) {
            boolean on = Adhan.enabledFor(a.P, i);
            option("Adhan: " + Prayer.NAMES[i], on, () -> { a.P.put("adhanOn" + i, !on); Adhan.schedule(a); });
        }
        String before = a.P.str("adhanBefore", "0");
        for (String m : new String[]{"0", "5", "10", "15"})
            option("Reminder before adhan: " + ("0".equals(m) ? "None" : m + " min"), m.equals(before), () -> { a.P.put("adhanBefore", m); Adhan.schedule(a); });
        String vol = a.P.str("adhanVol", "60");
        for (String v : new String[]{"40", "60", "80", "100"})
            option("Adhan volume: " + v + "%", v.equals(vol), () -> a.P.put("adhanVol", v));
        row("phone", 0xFF0A84FF, "Adhan recording", rec ? "Uploaded · change it from the phone page" : "Upload from the phone page ← Settings", false, () -> { a.closeAllOverlays(); a.showPhoneInfo(); });
    }

    private void setAdhan(String m) {
        a.P.put("adhanMode", m);
        a.P.put("azan", !"off".equals(m));
        Adhan.schedule(a);
    }

    private void assistant() {
        header("Assistant");
        row("key", 0xFFBF5AF2, "Claude key", a.P.hasSecret("claude") ? "Saved and encrypted" : "Add it from the phone page", false, () -> { a.closeAllOverlays(); a.showPhoneInfo(); });
        for (String cap : new String[]{"25", "50", "100"}) {
            int c = Integer.parseInt(cap);
            option("Daily limit: " + cap + " requests", a.P.sp.getInt("quotaCap", 50) == c, () -> a.P.sp.edit().putInt("quotaCap", c).apply());
        }
        option("Model: Haiku (faster)", a.P.str("model", "claude-haiku-5-5").contains("haiku"), () -> a.P.put("model", "claude-haiku-5-5"));
        option("Model: Sonnet (smarter)", a.P.str("model", "").contains("sonnet"), () -> a.P.put("model", "claude-sonnet-5-5"));
        option("Voice language: Egyptian Arabic", "ar-EG".equals(a.P.str("voiceLang", "ar-EG")), () -> a.P.put("voiceLang", "ar-EG"));
        option("Voice language: English", "en-US".equals(a.P.str("voiceLang", "ar-EG")), () -> a.P.put("voiceLang", "en-US"));
    }

    /** Every remote button: what a press does and what a hold (half a second) does. */
    private void buttons() {
        header("Button Remap");
        for (Object[] b : Keys.BUTTONS) {
            String id = (String) b[0];
            int[] codes = Keys.codes(a, id, (int[]) b[2]);
            if (codes.length == 0) {
                row("motion", 0xFF8E8E93, (String) b[1], "Press here, then press the button to detect it", true, () -> learn(id, (String) b[1]));
                continue;
            }
            String press = Keys.press(a.P, id), hold = Keys.hold(a.P, id);
            String sub = ("home".equals(id) ? "Press: Home screen" : "Press: " + Keys.label(a, press)) + "  ·  Hold: " + Keys.label(a, hold);
            row("motion", 0xFF0A84FF, (String) b[1], sub, true, () -> go(() -> button(id, (String) b[1])));
        }
        boolean ccAll = a.P.bool("ccEverywhere", true);
        option("Menu button opens Control Center inside any app", ccAll, () -> a.P.put("ccEverywhere", !ccAll));
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("A long press is half a second. Unchanged buttons work as before. Volume and power buttons are handled by the system before the launcher, so they are not here.");
        note.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), 0);
        list.addView(note);
    }

    private void button(String id, String name) {
        header(name);
        String press = Keys.press(a.P, id), hold = Keys.hold(a.P, id);
        if (!"home".equals(id)) {
            section("Normal press");
            for (String[] act : Keys.ACTIONS) {
                if ("home".equals(act[0]) && "home".equals(id)) continue;
                option(act[1], act[0].equals(press), () -> Keys.setPress(a.P, id, act[0]));
            }
            row("tv", 0xFF8E8E93, "Opens an app…", press.startsWith("app:") ? Keys.label(a, press) : "", true, () -> pickAppFor(p -> Keys.setPress(a.P, id, p)));
        }
        section("Long press");
        for (String[] act : Keys.ACTIONS) option(act[1], act[0].equals(hold), () -> a.P.put("hold." + id, act[0]));
        row("tv", 0xFF8E8E93, "Opens an app…", hold.startsWith("app:") ? Keys.label(a, hold) : "", true, () -> pickAppFor(p -> a.P.put("hold." + id, p)));
        if ("netflix".equals(id) || "prime".equals(id))
            row("motion", 0xFF8E8E93, "Re-detect the button", "", false, () -> learn(id, name));
    }

    private void pickAppFor(java.util.function.Consumer<String> set) {
        List<Apps.App> apps = Apps.all;
        String[] names = new String[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i).label;
        a.dialog().setTitle("Choose an app").setItems(names, (d, w) -> { set.accept("app:" + apps.get(w).pkg); refresh(); }).show();
    }

    /** The next button pressed (not the arrows or OK) is remembered as this one. */
    private void learn(String id, String name) {
        if (HomeKeyService.inst == null) { a.toast("Enable the Home button service first"); return; }
        a.toast("Press " + name + " now…");
        Keys.learner = code -> {
            a.P.sp.edit().putInt("keyCode." + id, code).apply();
            a.toast(name + " recorded (code " + code + ")");
            refresh();
        };
        Ui.main.postDelayed(() -> Keys.learner = null, 10_000);
    }

    /** Quran radio: stations, on/off. */
    private void radio() {
        header("Quran Radio");
        boolean on = QuranRadio.on();
        row(on ? "pause" : "play", 0xFF30D158, on ? "Stop radio" : "Play", on ? QuranRadio.name(a) : "", false, () -> { QuranRadio.toggle(a); later("radio", 1200); });
        section("Stations");
        int cur = QuranRadio.station(a);
        for (int i = 0; i < QuranRadio.STATIONS.length; i++) {
            int idx = i;
            option(QuranRadio.STATIONS[i][0], i == cur && on, () -> { QuranRadio.play(a, idx); later("radio", 1500); });
        }
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("Pauses by itself during the adhan and resumes after. Stops if you play a video. Uses internet only while playing.");
        note.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), 0);
        list.addView(note);
    }

    /** Continue Watching: on/off, when an item counts as finished, clear. */
    private void resume() {
        header("Continue Watching");
        boolean on = Resume.enabled(a.P);
        option("Track what you watch: " + onOff(on), on, () -> a.P.put("cwOn", !on));
        String done = String.valueOf(Resume.done(a.P));
        for (String v : new String[]{"85", "90", "95"})
            option("Hide after watching " + v + "%", v.equals(done), () -> a.P.put("cwDone", v));
        row("eyeoff", 0xFFFF453A, "Clear list", Resume.count(a) + " items", false, () -> { Resume.clear(a); a.toast("Cleared"); refresh(); });
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("Recorded from apps that report their player (YouTube, Jellyfin and others). Shahid doesn't report, so it won't appear. Everything stays on the device.");
        note.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), 0);
        list.addView(note);
    }

    private void pickApp(String key) {
        List<Apps.App> apps = Apps.all;
        String[] names = new String[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i).label;
        a.dialog().setTitle("Choose an app").setItems(names, (d, w) -> { a.P.put(key, "app:" + apps.get(w).pkg); refresh(); }).show();
    }

    private boolean isDefault() {
        android.content.pm.ResolveInfo ri = a.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && a.getPackageName().equals(ri.activityInfo.packageName);
    }

    private void defaultLauncher() {
        if (isDefault()) { a.toast("Glass TV is already the default launcher"); return; }
        try { a.startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { a.toast("This device has no launcher picker. Use tools/install.sh from your computer"); }
    }

    /** Automatic RAM cleaner: on/off, the two marks, clean now, and what it freed lately. */
    private void ram() {
        header("Auto RAM Cleaner");
        long[] m = RamCleaner.memory();
        row("memory", 0xFF30D158, "Usage now", RamCleaner.usedPercent() + "% · free " + m[1] + " of " + m[0] + " MB", false, () -> { });
        boolean on = RamCleaner.enabled(a.P);
        option("Auto cleaning", on, () -> a.P.put("ramAuto", !on));
        String hi = String.valueOf(RamCleaner.high(a.P)), lo = String.valueOf(RamCleaner.low(a.P));
        for (String v : new String[]{"80", "85", "90"}) option("Start when usage reaches " + v + "%", v.equals(hi), () -> a.P.put("ramHigh", v));
        for (String v : new String[]{"50", "60", "70"}) option("Stop when it drops to " + v + "%", v.equals(lo), () -> a.P.put("ramLow", v));
        row("sparkle", 0xFF30D158, "Clean now", "", false, () -> {
            RamCleaner.check(a, true);
            a.toast("Cleaning… least recently used first");
            postDelayed(this::refresh, 6000);
        });
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("Closes the least recently used apps first. It never touches the app in front of you, anything playing audio, a video paused less than half an hour ago, your last two opened apps, AirPlay, the keyboard or system services. No internet use.");
        note.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(8));
        list.addView(note);
        section("Recent cleanups");
        try {
            JSONArray l = new JSONArray(a.P.str("ramLog", "[]"));
            if (l.length() == 0) row("memory", 0xFF8E8E93, "Nothing to clean yet", "", false, () -> { });
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE h:mm a", new java.util.Locale("ar"));
            for (int i = 0; i < Math.min(10, l.length()); i++) {
                org.json.JSONObject o = l.getJSONObject(i);
                JSONArray apps = o.optJSONArray("apps");
                StringBuilder names = new StringBuilder();
                for (int j = 0; apps != null && j < apps.length(); j++) names.append(j > 0 ? ", " : "").append(apps.optString(j));
                row("memory", 0xFF8E8E93, f.format(new java.util.Date(o.optLong("t"))) + "  ·  " + o.optInt("from") + "% ← " + o.optInt("to") + "%",
                        "+" + o.optLong("mb") + " MB" + (names.length() > 0 ? " · " + names : ""), false, () -> { });
            }
        } catch (Exception ignored) { }
    }

    /** Room on the box: what is free, the poster cache, and Android's own app-cache trim through the bridge. */
    private void storage() {
        header("Storage");
        row("memory", 0xFF30B0C7, "Free space", Storage.size(Storage.free()) + " of " + Storage.size(Storage.total()) + " · " + Storage.usedPercent() + "% used", false, () -> { });
        row("photo", 0xFF30B0C7, "Cached pictures", Storage.size(Storage.artSize(a)) + " · " + Storage.artCount(a) + " posters", false, () -> { });
        row("sparkle", 0xFF30D158, "Free up space now", "Old posters + every app's cache", true, () -> {
            a.toast("Freeing space…");
            final long before = Storage.free();
            Ui.io.execute(() -> Storage.clean(a));
            postDelayed(() -> {
                refresh();
                a.toast("+" + Storage.size(Math.max(0, Storage.free() - before)) + " free");
            }, 6000);
        });
        row("sparkle", 0xFF5E5CE6, "Clear old posters only", Storage.artCount(a) + " kept at most 160", true, () -> {
            long freed = Storage.pruneArt(a);
            a.toast("Freed " + Storage.size(freed) + " · " + Storage.artCount(a) + " posters left");
            refresh();
        });
        section("Android app caches");
        row("phone", 0xFF0A84FF, "Remote bridge", AdbBridge.ready ? "Connected" : AdbBridge.waitingUser ? "Allow it on the TV" : "Starting…", false, () -> {
            AdbBridge.start(a);
            later("Storage", 3000);
        });
        TextView note = Ui.text(a, 11, 0x99FFFFFF, Ui.font);
        note.setText("Continue Watching keeps a poster on the box for every title; only the newest 160 are kept (48 MB at most) and the rest are deleted, so a title falls back to its app icon. \"Free up space now\" also asks Android to drop every app's cache (pm trim-caches, exactly what Settings > Storage does) through the remote bridge. No app is uninstalled and nothing you set up is lost.");
        note.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(8));
        list.addView(note);
    }

    private void about() {
        header("About");
        ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        row("gauge", 0xFF8E8E93, "Version", version(), false, () -> { });
        row("wifi", 0xFF0A84FF, "IP", PhoneServer.ip(a), false, () -> { });
        row("memory", 0xFF5E5CE6, "RAM · OK to free", mi.availMem / 1048576 + " / " + mi.totalMem / 1048576 + " MB", false,
                () -> { a.toast("Freed " + Math.max(0, ControlCenter.freeMemory(a)) + " MB"); refresh(); });
        row("tv", 0xFF64D2FF, "Device", android.os.Build.MODEL + " · Android " + android.os.Build.VERSION.RELEASE, false, () -> { });
    }

    private String version() {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    private void sys(String action) {
        try { a.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { a.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    }

    /** One settings row. Focused: white with dark text (tvOS). */
    static final class Row extends View {
        private final String glyph, title, value;
        private final int color;
        private final boolean chevron, check;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), ic = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG), vp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Row(Context c, String glyph, int color, String title, String value, boolean chevron, boolean check) {
            super(c);
            this.glyph = glyph; this.color = color; this.title = title; this.value = value == null ? "" : value;
            this.chevron = chevron; this.check = check;
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setClickable(true);
            tp.setTypeface(Ui.bold);
            tp.setTextSize(Ui.dp(15));
            vp.setTypeface(Ui.font);
            vp.setTextSize(Ui.dp(13));
            setOnFocusChangeListener((v, f) -> {
                animate().scaleX(f ? 1.03f : 1f).scaleY(f ? 1.03f : 1f).setDuration(200).start();
                invalidate();
            });
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            boolean f = isFocused();
            r.set(0, 0, w, h);
            bg.setColor(f ? 0xFFF2F2F7 : 0xFF1F1F24);
            c.drawRoundRect(r, Ui.dp(14), Ui.dp(14), bg);
            float x = Ui.dp(16);
            if (glyph != null) {
                float s = Ui.dp(28);
                r.set(Ui.dp(9), (h - s) / 2, Ui.dp(9) + s, (h + s) / 2);
                ic.setColor(0xFF2C2C30);
                c.drawRoundRect(r, Ui.dp(8), Ui.dp(8), ic);
                ic.setColor(color);
                Glyphs.draw(c, glyph, ic, r.centerX(), r.centerY(), Ui.dp(17));
                x = Ui.dp(9) + s + Ui.dp(14);
            }
            tp.setColor(f ? 0xFF111114 : 0xFFFFFFFF);
            vp.setColor(f ? 0xFF6C6C72 : 0x8CFFFFFF);
            float right = w - Ui.dp(chevron || check ? 30 : 16);
            String v = TextUtils.ellipsize(value, vp, w * 0.45f, TextUtils.TruncateAt.END).toString();
            float vw = vp.measureText(v);
            String t = TextUtils.ellipsize(title, tp, right - x - vw - Ui.dp(12), TextUtils.TruncateAt.END).toString();
            float base = h / 2f + tp.getTextSize() / 3f;
            c.drawText(t, x, base, tp);
            c.drawText(v, right - vw, base, vp);
            ic.setStyle(Paint.Style.STROKE);
            ic.setStrokeWidth(Ui.dp(2));
            ic.setStrokeCap(Paint.Cap.ROUND);
            ic.setColor(f ? 0xFF6C6C72 : 0x8CFFFFFF);
            float cx = w - Ui.dp(18), cy = h / 2f;
            if (chevron) {
                c.drawLine(cx - Ui.dp(3), cy - Ui.dp(5), cx + Ui.dp(2), cy, ic);
                c.drawLine(cx + Ui.dp(2), cy, cx - Ui.dp(3), cy + Ui.dp(5), ic);
            } else if (check) {
                ic.setColor(f ? 0xFF0A84FF : 0xFFFFFFFF);
                c.drawLine(cx - Ui.dp(6), cy, cx - Ui.dp(2), cy + Ui.dp(4), ic);
                c.drawLine(cx - Ui.dp(2), cy + Ui.dp(4), cx + Ui.dp(5), cy - Ui.dp(5), ic);
            }
            ic.setStyle(Paint.Style.FILL);
        }
    }
}
