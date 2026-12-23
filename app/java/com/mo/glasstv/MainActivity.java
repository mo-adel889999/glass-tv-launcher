package com.mo.glasstv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Home screen: top shelf hero, tvOS app grid on a glass plate, tabs, status capsule, weather, overlays. */
public class MainActivity extends Activity {
    static MainActivity live;

    Prefs P;
    FrameLayout root, home;
    HeroView hero;
    private TextView clock, date, prayerLine, weather, capTop, capTitle, banner;
    TextView hud;
    private LinearLayout tabsBar, rowsBox;
    private final List<LinearLayout> rows = new ArrayList<>();
    private FrameLayout plate;
    private TextView capsuleTime;
    private WxChip wxChip;
    private PrayerChip prayerChip;
    private BigClock bigClock;
    private Scene.SceneView sceneView;
    private TextView kwLabel;
    private final java.util.List<Orb> orbs = new java.util.ArrayList<>();
    private final java.util.List<View> orbBars = new java.util.ArrayList<>();
    private Orb radioOrb, sleepOrb, wifiOrb, btOrb, airplayOrb, appsOrb;
    private volatile boolean airplayUp;
    private android.net.ConnectivityManager.NetworkCallback netCb;
    private BroadcastReceiver btRx;
    private LinearLayout statusCapsule;
    private int focusRow;
    private boolean expanded;
    private long lastInput = android.os.SystemClock.uptimeMillis();
    private LinearLayout caption;
    private final List<Chip> tabChips = new ArrayList<>();
    private final List<View> overlays = new ArrayList<>();
    String tab = Prefs.HOME_TAB;
    private Bitmap wallpaper;
    private Tile focusedTile;
    private boolean appsDirty;
    Perf perf;
    Assistant assistant;

    // ---------------- lifecycle ----------------

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        live = this;
        String openOnStart = getIntent().getStringExtra("open"); // from the system-wide Control Center
        if (openOnStart != null) Ui.main.postDelayed(() -> open(openOnStart), 900);
        Ui.init(this);
        P = Prefs.get(this);
        Glass.enabled = P.glass();
        try { HeroView.scrim = Integer.parseInt(P.str("scrim", "0")); } catch (Exception ignored) { }
        Prayer.configure(P);
        Tile.reducedMotion = P.bool("reduceMotion", false);
        immersive();
        getWindow().setBackgroundDrawable(null); // hero is opaque: skip the window fill
        build();
        setContentView(root);
        unclip(root);
        perf = new Perf(this);
        assistant = new Assistant(this);
        Ui.io.execute(() -> {
            Bitmap w = Wallpapers.current(this);
            Apps.load(this);
            Ui.post(() -> {
                wallpaper = w;
                if (w != null) showWall(w);
                if (sceneStyle() && P.bool("sceneBg", true)) rotateWallpaper();
                List<String> t = P.tabs();
                buildTabs();
                setTab(t.contains(tab) ? tab : t.get(0), true);
                if (overlays.isEmpty()) focusFirst();
            });
        });
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(pkgReceiver, pf);
        registerReceiver(screenReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));
        PhoneServer.start(getApplicationContext());
        if (!P.bool("wall20s", false)) { P.put("wallEvery", "20s"); P.put("wall20s", true); } // one-time: the new 20-second default
        Ui.io.execute(() -> { // the TMDB / trending feature is gone: its key and caches go with it
            P.setSecret("tmdb", "");
            for (String d : new String[]{"trending", "recs"}) { java.io.File[] fs = new java.io.File(getCacheDir(), d).listFiles(); if (fs != null) for (java.io.File f : fs) f.delete(); }
        });
        Wallpapers.purgeOld(this); // the old downloaded library is gone; the 70 bundled scenes replace it
        // after boot only; a launcher restart (Android reclaiming memory while you were in an app) must not ask
        if (!P.bool("setupDone", false)) Ui.main.postDelayed(this::openSetup, 500);
        else if (P.profiles().length() > 1 && P.bool("askProfile", true) && android.os.SystemClock.elapsedRealtime() < 3 * 60_000L)
            Ui.main.postDelayed(this::showProfiles, 400);
    }

    static volatile boolean inFront;

    @Override protected void onResume() {
        super.onResume();
        inFront = true;
        live = this;
        HomeKeyService.leftShahid();
        startOrbWatch();
        refreshOrbs();
        immersive();
        tick.run();
        Ui.main.removeCallbacks(wallTick);
        wallTick.run();
        Weather.refresh(P, s -> { wxChip.invalidate(); sceneView.refresh(); });
        lastInput = android.os.SystemClock.uptimeMillis();
        Ui.main.removeCallbacks(idleCheck);
        Ui.main.postDelayed(idleCheck, 20_000);
        for (View o : overlays) if (o instanceof SetupWizard) ((SetupWizard) o).onResumed();
        if (appsDirty) reloadApps();
        if (Resume.TAB.equals(tab) || sceneStyle()) Resume.load(this, this::refreshResume); // back from the player: new positions
        if (!Resume.canWatchNext(this) && !P.bool("wnAsked", false)) { P.put("wnAsked", true); try { requestPermissions(new String[]{"android.permission.READ_TV_LISTINGS"}, 9); } catch (Exception ignored) { } }
        Ui.io.execute(() -> {
            Bitmap w = Wallpapers.current(this);
            Ui.post(() -> {
                if (w != null && w != wallpaper) {
                    wallpaper = w;
                    if (focusedTile == null || "APPS".equals(tab)) showWall(w);
                }
            });
        });
    }

    @Override protected void onPause() {
        super.onPause();
        inFront = false;
        stopOrbWatch();
        Ui.main.removeCallbacks(tick);
        Ui.main.removeCallbacks(wallTick);
        Ui.main.removeCallbacks(idleCheck);
    }

    /** Another app covers the home: let the decoded photos go; the picture on screen stays, so coming back is instant. */
    @Override protected void onStop() {
        super.onStop();
        Scene.release();
        sceneView.trim();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (live == this) live = null;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        closeAllOverlays();
        scrollToRow(0, true);
        focusFirst();
        String what = i.getStringExtra("open");
        if (what != null) Ui.main.postDelayed(() -> open(what), 150);
    }

    @Override public void onBackPressed() {
        if (!overlays.isEmpty()) closeOverlay(overlays.get(overlays.size() - 1));
        else focusFirst();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (hasWindowFocus()) reloadApps(); else appsDirty = true;
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (P.profiles().length() > 1 && P.bool("askProfile", true)) showProfiles();
        }
    };

    void reloadApps() {
        appsDirty = false;
        Ui.io.execute(() -> { Apps.load(this); Ui.post(() -> { applyStyleViews(); setTab(tab, true); }); });
    }

    // ---------------- layout ----------------

    private FrameLayout.LayoutParams lp(int w, int h, int gravity, int l, int t, int r, int b) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, gravity);
        p.setMargins(Ui.dp(l), Ui.dp(t), Ui.dp(r), Ui.dp(b));
        return p;
    }

    private void build() {
        root = new FrameLayout(this);
        root.setClipChildren(false);
        hero = new HeroView(this);
        root.addView(hero, new FrameLayout.LayoutParams(-1, -1));
        home = new FrameLayout(this);
        home.setClipChildren(false);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        sceneView = new Scene.SceneView(this); // Scene home: date, glass clock, the scenery cut-out over it
        home.addView(sceneView, new FrameLayout.LayoutParams(-1, -1));
        sceneView.onOpaque = () -> hero.setVisibility(View.INVISIBLE); // the scene covers it: one full-screen picture per frame, not two

        // weather chip (top-left), opens the Apple-style weather card
        wxChip = new WxChip(this);
        wxChip.setOnClickListener(v -> openWeather());
        home.addView(wxChip, lp(Ui.dp(52), Ui.dp(52), Gravity.TOP | Gravity.START, 44, 22, 0, 0));
        prayerChip = new PrayerChip(this); // beside the weather: next prayer, opens the prayer card
        prayerChip.setOnClickListener(v -> openPrayer());
        home.addView(prayerChip, lp(Ui.dp(PrayerChip.W), Ui.dp(52), Gravity.TOP | Gravity.START, 44 + 52 + 12, 22, 0, 0));
        // big lock-screen clock under it (Appearance > Clock: glass / solid / off)
        bigClock = new BigClock(this);
        home.addView(bigClock, lp(-2, -2, Gravity.TOP | Gravity.START, 44, 84, 0, 0));
        clock = new TextView(this); date = new TextView(this); prayerLine = new TextView(this); weather = new TextView(this); // kept off-screen

        // status capsule (top-right): time, assistant, Control Center, profile avatar in one glass pill
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        tr.setClipChildren(false);
        tr.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(5), Ui.dp(4));
        statusCapsule = tr;
        Glass.Pane cap = new Glass.Pane(tr, true, 0);
        cap.tint = 0x59121419;
        tr.setBackground(cap);
        capsuleTime = Ui.text(this, 14, 0xFFFFFFFF, Ui.bold);
        capsuleTime.setShadowLayer(0, 0, 0, 0);
        tr.addView(capsuleTime);
        int[] kinds = {Chip.ASSIST, Chip.CONTROLS, Chip.SETTINGS, Chip.PROFILE};
        for (int k : kinds) {
            Chip c = new Chip(this, k, "", true);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36));
            p.leftMargin = Ui.dp(k == Chip.ASSIST ? 0 : 4);
            tr.addView(c, p);
            if (k == Chip.PROFILE) { profileChip = c; updateProfileChip(); }
            c.setOnClickListener(v -> {
                if (k == Chip.PROFILE) showProfiles();
                else if (k == Chip.CONTROLS) openControlCenter();
                else if (k == Chip.SETTINGS) openSettings();
                else assistant.open();
            });
        }
        home.addView(tr, lp(-2, Ui.dp(44), Gravity.TOP | Gravity.END, 0, 26, 44, 0));
        applyClock();
        // Mali-450 redraws the whole screen every frame: give the static glass pieces their own layers, so each
        // frame composites one image per piece instead of re-running their 3-4 drawing passes
        for (View v : new View[]{bigClock, tr, wxChip, prayerChip}) v.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        // prayer card under the top-right buttons (replaces the one-line prayer text)

        // top-shelf caption: bottom-left, like tvOS
        caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        capTop = Ui.text(this, 11, 0xE6FFFFFF, Ui.bold);
        capTop.setLetterSpacing(0.12f);
        capTitle = Ui.text(this, 32, 0xFFFFFFFF, Ui.bold);
        capTitle.setMaxLines(2);
        capTitle.setLetterSpacing(-0.01f);
        capTitle.setMaxWidth(Ui.dp(560));
        capTitle.setShadowLayer(Ui.dp(16), 0, Ui.dp(3), 0x99000000);
        caption.addView(capTop);
        caption.addView(capTitle);
        ((LinearLayout.LayoutParams) capTitle.getLayoutParams()).topMargin = Ui.dp(6);
        home.addView(caption, lp(-2, -2, Gravity.BOTTOM | Gravity.START, 48, 0, 0, 160));


        // tvOS app grid: rows of cards; the first row sits on a glass plate above the top shelf,
        // moving down scrolls the whole grid up over a dimmed wallpaper
        plate = new FrameLayout(this);
        Glass.Pane pl = new Glass.Pane(plate, false, 30);
        pl.tint = 0x4D121419; // smoked glass: reads on bright and dark wallpapers
        plate.setBackground(pl);
        plate.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        rowsBox.setClipChildren(false);
        rowsBox.setClipToPadding(false);
        home.addView(plate, lp(-1, 0, Gravity.TOP, 34, 0, 34, 0));
        home.addView(rowsBox, lp(-1, -2, Gravity.TOP, 0, 0, 0, 0));

        kwLabel = Ui.text(this, 16, 0xFFFFFFFF, Ui.bold);
        kwLabel.setText("Keep watching");
        kwLabel.setLayerType(View.LAYER_TYPE_HARDWARE, null); // blurred text shadow: rendered once
        kwLabel.setVisibility(View.GONE);
        home.addView(kwLabel, lp(-2, -2, Gravity.TOP | Gravity.START, 48, 0, 0, 0));

        // round shortcuts in a slim glass bar at each top corner (Scene home)
        String[][] left = {{"note", "radio"}, {"timer", "sleep"}, {"grid", "apps"}, {"play", "media"}, {"airplay", "airplay"}},
                right = {{"gear", "settings"}, {"wifi", "settings:wifi"}, {"bt", "settings:bluetooth"}, {"gauge", "control"}};
        for (int side = 0; side < 2; side++) {
            String[][] col = side == 0 ? left : right;
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER);
            bar.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
            for (int i = 0; i < col.length; i++) {
                final String act = col[i][1];
                Orb o = new Orb(this, col[i][0], () -> orbAction(act));
                if ("radio".equals(act)) { radioOrb = o; o.onLong(() -> open("settings:radio")); }
                if ("sleep".equals(act)) sleepOrb = o;
                if ("settings:wifi".equals(act)) wifiOrb = o;
                if ("settings:bluetooth".equals(act)) btOrb = o;
                if ("airplay".equals(act)) airplayOrb = o;
                if ("apps".equals(act)) appsOrb = o;
                if ("media".equals(act)) o.onLong(() -> openMedia(1)); // hold ▶ to land on the IPTV lists
                orbs.add(o);
                LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(Ui.dp(Orb.SIZE), Ui.dp(Orb.SIZE));
                if (i > 0) op.leftMargin = Ui.dp(1);
                bar.addView(o, op);
            }
            orbBars.add(bar);
            home.addView(bar, lp(-2, -2, Gravity.TOP | (side == 0 ? Gravity.START : Gravity.END), side == 0 ? 40 : 0, 20, side == 0 ? 0 : 40, 0));
        }

        // tabs: floating Liquid Glass bar, top centre (tvOS 26 tab bar)
        tabsBar = new LinearLayout(this);
        tabsBar.setGravity(Gravity.CENTER_VERTICAL);
        tabsBar.setPadding(Ui.dp(5), 0, Ui.dp(5), 0);
        tabsBar.setClipChildren(false);
        Glass.Pane bar = new Glass.Pane(tabsBar, true, 0);
        bar.tint = 0xD9F4F4F7; // light frosted glass so black text always reads
        bar.solid = 0xF2F4F4F7;
        tabsBar.setBackground(bar);
        home.addView(tabsBar, lp(-2, Ui.dp(38), Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 28, 0, 0));

        // status banner + perf HUD
        banner = Ui.text(this, 13, 0xFFFFFFFF, Ui.font);
        banner.setPadding(Ui.dp(18), Ui.dp(9), Ui.dp(18), Ui.dp(9));
        banner.setBackground(new Glass.Pane(banner, false, 16));
        banner.setVisibility(View.GONE);
        root.addView(banner, lp(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 26, 0, 0));
        hud = Ui.text(this, 10, 0xFF9CFF9C, Typeface());
        hud.setVisibility(P.bool("hud", false) ? View.VISIBLE : View.GONE);
        root.addView(hud, lp(-2, -2, Gravity.BOTTOM | Gravity.START, 12, 0, 0, 6));
    }

    private static android.graphics.Typeface Typeface() { return android.graphics.Typeface.MONOSPACE; }


    // grid metrics (dp), from Appearance > icons per row
    private static final int CARD_GAP = 20, PLATE_PAD = 14, ROW_GAP = 34;
    private int cardW = 127, cardH = 71;

    private int perRow() { try { return Math.max(4, Math.min(8, Integer.parseInt(P.str("perRow", "6")))); } catch (Exception e) { return 6; } }

    private void measureCards() {
        float wdp = Ui.screenW / Ui.density;
        int n = perRow();
        cardW = (int) ((wdp - 96 - CARD_GAP * (n - 1)) / n);
        cardH = Math.round(cardW * 0.5625f);
    }

    private float hdp() { return Ui.screenH / Ui.density; }
    private int rowStep() { return cardH + ROW_GAP; }
    /** Top of the first row (dp): sitting on the plate near the bottom edge. */
    private int baseTop() { return (int) (hdp() - 14 - PLATE_PAD - cardH - 6); }
    private static final int CAPTION_GAP = 18;

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this) { // alpha per child: no off-screen copy of the whole row on every frame
            @Override public boolean hasOverlappingRendering() { return false; }
        };
        r.setGravity(Gravity.TOP);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        r.setPadding(Ui.dp(48), 0, Ui.dp(48), 0);
        return r;
    }

    // ---------------- tabs ----------------

    void buildTabs() {
        tabsBar.removeAllViews();
        tabChips.clear();
        for (String t : P.tabs()) {
            Chip c = new Chip(this, Chip.TEXT, t, true);
            c.onLight = true;
            tabChips.add(c);
            tabsBar.addView(c, new LinearLayout.LayoutParams(c.measureWidth(), Ui.dp(30)));
            c.setOnFocusChangeListener((v, f) -> {
                v.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(160).start();
                v.invalidate();
                if (f) { Ui.main.removeCallbacks(pendingTab); pendingTab = () -> setTab(t, false); Ui.main.postDelayed(pendingTab, 160); }
            });
            c.setOnLongClickListener(v -> { tabMenu(t); return true; });
            c.setOnClickListener(v -> { setTab(t, false); focusFirst(); }); // touch from the phone screen
        }
        if (!P.isKids()) {
            Chip plus = new Chip(this, Chip.PLUS, "", true);
            plus.onLight = true;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30));
            p.leftMargin = Ui.dp(4);
            tabsBar.addView(plus, p);
            plus.setOnClickListener(v -> addTabDialog());
        }
    }

    private Runnable pendingTab = () -> { };

    private int edgeDir;
    private long edgeAt;

    /** Next (+1) or previous (-1) tab, wrapping around; focus lands on its first card. */
    void stepTab(int d) {
        List<String> tabs = P.tabs();
        int i = tabs.indexOf(tab), n = tabs.size();
        if (n == 0) return;
        setTab(tabs.get(((i < 0 ? 0 : i) + d + n) % n), false);
        focusFirst();
    }

    void setTab(String t, boolean force) {
        if (!force && t.equals(tab)) return;
        tab = t;
        refreshOrbs();
        for (Chip c : tabChips) { c.selected = c.label.equals(t); c.invalidate(); }

        hero.setShade(1f);
        List<Apps.App> list = Resume.TAB.equals(t) ? Resume.items : Apps.forTab(P, t);
        if (Resume.TAB.equals(t) && !force) Resume.load(this, () -> { if (Resume.TAB.equals(tab)) refreshResume(); });
        focusedTile = null;
        fillGrid(list);
        scrollToRow(0, false);
        capTop.setText("");
        capTitle.setText("");
        if (wallpaper != null && list.isEmpty()) showWall(wallpaper);
    }

    /** Rebuild the CONTINUE grid in place, keeping focus on the grid if it was there. */
    void refreshResume() {
        if (sceneStyle()) {
            Tile f = focusedTile;
            int idx = f != null && f.getParent() instanceof ViewGroup ? ((ViewGroup) f.getParent()).indexOfChild(f) : -1;
            int ri = f != null ? rows.indexOf(f.getParent()) : -1;
            boolean inGrid = f != null && f.isFocused();
            setTab(tab, true);
            if (inGrid && ri >= 0 && ri < rows.size() && idx >= 0 && idx < rows.get(ri).getChildCount()) rows.get(ri).getChildAt(idx).requestFocus();
            else if (inGrid) focusFirst();
            return;
        }
        if (!Resume.TAB.equals(tab)) return;
        boolean inGrid = focusedTile != null && focusedTile.isFocused();
        setTab(tab, true);
        if (inGrid) focusFirst();
    }

    private Tile tile(Apps.App a, String label, int w, int h, int gapRight) {
        Tile t = new Tile(this, a, label);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(w), Ui.dp(h));
        p.rightMargin = Ui.dp(gapRight);
        t.setLayoutParams(p);
        if (a != null) {
            t.setOnClickListener(v -> launch(a));
            t.setOnLongClickListener(v -> { editMenu(a); return true; });
        }
        return t;
    }

    // ---------------- home style: Scene (big glass clock, no top bar) or Glass (tabs) ----------------

    boolean sceneStyle() { return "scene".equals(P.str("homeStyle", "scene")); }

    /** Scene: the top bar (tabs, weather, prayer, capsule, old clock) is gone; the scene layer carries the clock. */
    private void applyStyleViews() {
        boolean sc = sceneStyle();
        int top = sc ? View.GONE : View.VISIBLE;
        for (View v : new View[]{tabsBar, wxChip, statusCapsule, caption}) v.setVisibility(top);
        prayerChip.setVisibility(!sc && P.bool("prayer", true) ? View.VISIBLE : View.GONE);
        bigClock.setVisibility(!sc && !"off".equals(P.str("homeClock", "glass")) ? View.VISIBLE : View.GONE);
        sceneView.setVisibility(sc ? View.VISIBLE : View.GONE);
        for (View o : orbBars) o.setVisibility(sc ? View.VISIBLE : View.GONE);
        if (!sc) kwLabel.setVisibility(View.GONE);
    }

    /** After the style changed in Settings: views, picture and rows. */
    void applyStyle() {
        applyStyleViews();
        if (!sceneStyle()) applyClock();
        rotateWallpaper();
        setTab(Prefs.HOME_TAB, true);
        focusFirst();
    }

    private static final int KW_H = 58, KW_GAP = 22;

    /** Scene: the "Keep watching" row (wide cards) sits above the first row of apps, which stays on its plate. */
    private void addKeepWatching() {
        List<Apps.App> kw = new ArrayList<>();
        for (Apps.App r : Resume.items) if (r.wide != null) { Apps.App w = new Apps.App(); w.pkg = r.pkg; w.label = r.label; w.color = r.color; w.banner = r.wide; kw.add(w); }
        if (kw.isEmpty()) { kwLabel.setVisibility(View.GONE); return; }
        float wdp = Ui.screenW / Ui.density;
        int kwW = Math.round(KW_H * 520f / 120f), gap = 14;
        int per = Math.max(1, (int) ((wdp - 96 + gap) / (kwW + gap)));
        LinearLayout r = row();
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(KW_H));
        p.bottomMargin = Ui.dp(KW_GAP);
        rowsBox.addView(r, 0, p);
        rows.add(0, r);
        for (int i = 0; i < Math.min(kw.size(), per); i++) { Tile t = tile(kw.get(i), null, kwW, KW_H, i == per - 1 ? 0 : gap); t.noName = true; r.addView(t); }
        FrameLayout.LayoutParams rp = (FrameLayout.LayoutParams) rowsBox.getLayoutParams();
        rp.topMargin = Ui.dp(baseTop() - KW_H - KW_GAP);
        rowsBox.setLayoutParams(rp);
        kwLabel.setVisibility(View.VISIBLE);
        FrameLayout.LayoutParams kp = (FrameLayout.LayoutParams) kwLabel.getLayoutParams();
        kp.topMargin = Ui.dp(baseTop() - KW_H - KW_GAP - 30);
        kwLabel.setLayoutParams(kp);
    }

    private void fillGrid(List<Apps.App> list) {
        applyStyleViews();
        kwLabel.setVisibility(View.GONE);
        measureCards();
        rowsBox.removeAllViews();
        rows.clear();
        int n = perRow();
        LinearLayout r = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % n == 0) {
                r = row();
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(cardH));
                p.bottomMargin = Ui.dp(ROW_GAP);
                rowsBox.addView(r, p);
                rows.add(r);
            }
            r.addView(tile(list.get(i), null, cardW, cardH, i % n == n - 1 ? 0 : CARD_GAP));
        }
        unclip(rowsBox);
        if (list.isEmpty()) {
            r = row();
            rowsBox.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(cardH)));
            rows.add(r);
            r.addView(tile(null, Resume.TAB.equals(tab) ? "What you watch on YouTube and other apps will show up here so you can resume it"
                    : "Long-press any app ← Add to tab", 420, 58, 0));
        }
        FrameLayout.LayoutParams rp = (FrameLayout.LayoutParams) rowsBox.getLayoutParams();
        rp.topMargin = Ui.dp(baseTop());
        rowsBox.setLayoutParams(rp);
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) plate.getLayoutParams();
        pp.topMargin = Ui.dp(baseTop() - PLATE_PAD);
        pp.height = Ui.dp(cardH + PLATE_PAD * 2);
        plate.setLayoutParams(pp);
        FrameLayout.LayoutParams cp = (FrameLayout.LayoutParams) caption.getLayoutParams();
        cp.bottomMargin = Ui.dp(hdp() - (baseTop() - PLATE_PAD) + CAPTION_GAP);
        caption.setLayoutParams(cp);        if (sceneStyle()) addKeepWatching();
    }

    /** Card in row whose centre is closest horizontally to from's centre: straight down/up, never a jump. */
    private View nearest(ViewGroup row, View from) {
        int[] a = new int[2], b = new int[2];
        from.getLocationOnScreen(a);
        float cx = a[0] + from.getWidth() * from.getScaleX() / 2f;
        View best = row.getChildAt(0);
        float bd = Float.MAX_VALUE;
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            v.getLocationOnScreen(b);
            float d = Math.abs(b[0] + v.getWidth() / 2f - cx);
            if (d < bd) { bd = d; best = v; }
        }
        return best;
    }

    /** Row 0 rests on the glass plate; deeper rows slide the grid up under the tab bar, tvOS style. */
    private void scrollToRow(int r, boolean animate) {
        focusRow = r;
        if (sceneStyle()) { sceneRow(r, animate); return; }
        int base = sceneStyle() && !rows.isEmpty() && rows.size() > 1 && kwLabel.getVisibility() == View.VISIBLE ? 1 : 0; // the first app row
        int rr = Math.max(0, r - base);
        boolean e = rr > 0;
        float dy = e ? -Ui.dp(baseTop() - 104 + (rr - 1) * rowStep()) : 0;
        android.view.animation.Interpolator ease = new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f);
        long ms = animate ? 460 : 0;
        rowsBox.animate().translationY(dy).setDuration(ms).setInterpolator(ease).start();
        plate.animate().translationY(dy).alpha(e ? 0 : 1).setDuration(ms).setInterpolator(ease).start();
        for (int i = 0; i < rows.size(); i++) rows.get(i).animate().alpha(i < (e ? r : 0) ? 0f : 1f).setDuration(ms).start(); // nothing hides until the grid scrolls
        kwLabel.animate().alpha(e ? 0f : 1f).setDuration(ms).start();
        if (e == expanded && animate) return;
        expanded = e;
        caption.animate().alpha(e ? 0 : 1).setDuration(ms / 2 + 1).start();
        bigClock.animate().alpha(e ? 0 : 1).setDuration(ms / 2 + 1).start();
        hero.setShade(e ? 1.45f : 1f);

    }

    /** Scene: the dock and the Keep watching row stay put; the app rows slide up through the dock, the next one taking the place of the last. */
    private void sceneRow(int r, boolean animate) {
        int base = kwLabel.getVisibility() == View.VISIBLE && rows.size() > 1 ? 1 : 0; // rows[0] is Keep watching
        int a = Math.max(base, Math.min(r, rows.size() - 1));
        float step = Ui.dp(rowStep());
        // fast and glassy: a long-tailed ease for the slide, the old row leaves quickly, the new one arrives a beat later
        android.view.animation.Interpolator slide = new android.view.animation.PathInterpolator(0.2f, 0.9f, 0.2f, 1f);
        for (int i = base; i < rows.size(); i++) {
            final LinearLayout row = rows.get(i);
            boolean on = i == a;
            float ty = -(a - base) * step;
            row.animate().cancel();
            if (!animate) { row.setTranslationY(ty); row.setAlpha(on ? 1f : 0f); continue; }
            row.animate().translationY(ty).alpha(on ? 1f : 0f)
                    .setStartDelay(on ? 30 : 0).setDuration(on ? 220 : 140)
                    .setInterpolator(slide).start();
        }
    }

    void focusFirst() {
        View v = !rows.isEmpty() && rows.get(0).getChildCount() > 0 ? rows.get(0).getChildAt(0) : null;
        if (v != null) v.requestFocus();
    }

    // ---------------- focus → hero ----------------

    private Runnable pendingHero = () -> { };

    void onTileFocus(Tile t) {
        if (!overlays.isEmpty()) return;
        focusedTile = t;
        ViewGroup parent = (ViewGroup) t.getParent();
        int r = rows.indexOf(parent);
        if (r >= 0 && r != focusRow) scrollToRow(r, true);
        if (parent != null && parent.getChildCount() > 1)
            hero.driftTo(parent.indexOfChild(t) / (float) (parent.getChildCount() - 1) - 0.5f);
        if (t.app == null || t.app.folder != null || focusRow > (sceneStyle() && kwLabel.getVisibility() == View.VISIBLE ? 1 : 0)) return;
        Ui.main.removeCallbacks(pendingHero);
        pendingHero = () -> heroFor(t);
        Ui.main.postDelayed(pendingHero, 350); // only when focus settles: no crossfades while you sweep across a row
    }

    private void heroFor(Tile t) {
        if (focusedTile != t || !t.isFocused()) return;
        if (sceneStyle()) return; // the picture is the scene or the wallpaper; the caption is hidden
        Apps.App a = t.app;
        if (Resume.isResume(a)) {
            Resume.Entry e = Resume.entry(a);
            capTop.setText(e == null ? "" : "Continue on " + Resume.appName(this, e.pkg) + "  ·  " + Resume.left(e));
            capTitle.setText(a.label);
            Ui.io.execute(() -> {
                Bitmap b = Resume.art(this, a);
                Ui.post(() -> { if (focusedTile == t) { if (b != null) hero.show(b); else if (wallpaper != null) showWall(wallpaper); } });
            });
            return;
        }
        capTop.setText("");
        capTitle.setText("");
        if (wallpaper == null) return;
        if (P.bool("artHero", false)) {
            if (a.soft == null || a.softBase != wallpaper) { a.soft = Art.tint(wallpaper, a.color); a.softBase = wallpaper; }
            showWall(a.soft);
        } else showWall(wallpaper);
    }

    // ---------------- actions ----------------

    void launch(Apps.App a) {
        if (a.folder != null) { openFolder(a.folder); return; }
        if (Resume.isResume(a)) {
            Resume.Entry e = Resume.entry(a);
            if (e != null && P.list("locked").contains(e.pkg) && P.hasSecret("pin")) { askPin(() -> Resume.open(this, a)); return; }
            Resume.open(this, a);
            return;
        }
        if (P.list("locked").contains(a.pkg) && P.hasSecret("pin")) { askPin(() -> open(a)); return; }
        open(a);
    }

    private void open(Apps.App a) {
        if (AirPlayScreen.PKG.equals(a.pkg) && P.bool("airplayScreen", true)) { openAirPlay(); return; } // our face for the receiver
        try {
            startActivity(a.launch);
            P.pushRecent(a.pkg);
        } catch (Exception e) { toast("Couldn't open " + a.label); }
    }

    boolean launchPkg(String pkg) {
        Apps.App a = Apps.byPkg.get(pkg);
        if (a == null) return false;
        launch(a);
        return true;
    }

    private void editMenu(Apps.App a) {
        if (Resume.isResume(a)) {
            dialog().setTitle(a.label).setItems(new String[]{"Remove from Continue Watching", "Clear the whole list"}, (d, w) -> {
                if (w == 0) Resume.remove(this, a); else Resume.clear(this);
                Resume.load(this, this::refreshResume);
            }).show();
            return;
        }
        if (P.isKids()) return;
        if (a.folder != null) { folderMenu(a); return; }
        String[] items = {"Move (with arrows)", "Add to tab…", "Remove from this tab", "Hide app", "App info", "Uninstall", "Move to folder…"};
        dialog().setTitle(a.label).setItems(items, (d, w0) -> {
            int w = w0 == 0 ? 0 : w0 + 1; // keep the old case numbers below
            switch (w) {
                case 0: startMove(a); break;
                case 2: chooseTab(a); break;
                case 3: {
                    List<String> rm = P.list("rm." + tab);
                    if (!rm.contains(a.pkg)) rm.add(a.pkg);
                    P.setList("rm." + tab, rm);
                    List<String> o = P.list("order." + tab);
                    o.remove(a.pkg);
                    P.setList("order." + tab, o);
                    setTab(tab, true);
                    focusFirst();
                    break;
                }
                case 4: {
                    List<String> h = P.list("hidden");
                    h.add(a.pkg);
                    P.setList("hidden", h);
                    setTab(tab, true);
                    focusFirst();
                    toast("Hid " + a.label + " (you can restore it from Settings › Hidden Apps)");
                    break;
                }
                case 5:
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    break;
                case 6:
                    startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    break;
                case 7: chooseFolder(a); break;
            }
        }).show();
    }

    // ---------------- Move mode (Apple TV "Move"): arrows carry the lifted icon, OK / Back drops it ----------------

    private Apps.App moving;
    private android.animation.ObjectAnimator wiggle;

    private void startMove(Apps.App a) {
        moving = a;
        Ui.main.post(this::liftMoving);
        toast("Arrows move " + a.label + " · OK to place", 3500);
    }

    /** Arrow while moving: Left/Right one place, Up/Down a whole row. */
    private void moveBy(int delta) {
        List<Apps.App> list = Apps.forTab(P, tab);
        int i = -1;
        for (int k = 0; k < list.size(); k++) if (list.get(k).pkg.equals(moving.pkg)) i = k; // folder cards are new objects each refresh
        if (i < 0) { endMove(); return; }
        int j = Math.max(0, Math.min(list.size() - 1, i + delta));
        if (j == i) return;
        Apps.App m = list.remove(i);
        list.add(j, m);
        Apps.saveOrder(P, tab, list);
        setTab(tab, true);
        Ui.main.post(() -> { focusPkg(rowsBox, moving.pkg); liftMoving(); });
    }

    private void liftMoving() {
        if (wiggle != null) wiggle.cancel();
        View v = getCurrentFocus();
        if (!(v instanceof Tile) || ((Tile) v).app == null || !((Tile) v).app.pkg.equals(moving.pkg)) return;
        moving = ((Tile) v).app;
        wiggle = android.animation.ObjectAnimator.ofFloat(v, View.ROTATION, -1.6f, 1.6f);
        wiggle.setDuration(130);
        wiggle.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        wiggle.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        wiggle.start();
    }

    private void endMove() {
        if (wiggle != null) { View t = (View) wiggle.getTarget(); wiggle.cancel(); if (t != null) t.setRotation(0); wiggle = null; }
        Apps.App a = moving;
        moving = null;
        if (a != null) toast("Placed " + a.label, 1500);
    }

    private void refocus(Apps.App a) {
        Ui.main.post(() -> focusIn(rowsBox, a));
    }

    // ---------------- folders ----------------

    void openFolder(String name) {
        if (overlayOpen(FolderView.class)) return;
        openOverlay(new FolderView(this, name));
    }

    private void chooseFolder(Apps.App a) {
        List<String> names = Folders.names(P);
        List<String> items = new ArrayList<>(names);
        items.add("+ New folder…");
        dialog().setTitle("Move " + a.label + " to").setItems(items.toArray(new String[0]), (d, w) -> {
            if (w < names.size()) moveToFolder(a, names.get(w));
            else {
                EditText e = new EditText(this);
                e.setHint("e.g. Movies, Kids, Tools");
                dialog().setTitle("New folder").setView(e).setPositiveButton("Create", (d2, w2) -> {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) moveToFolder(a, n);
                }).setNegativeButton("Cancel", null).show();
            }
        }).show();
    }

    /** Put the app in the folder; the folder card takes the app's place in this tab. */
    private void moveToFolder(Apps.App a, String name) {
        List<Apps.App> list = Apps.forTab(P, tab);
        List<String> order = new ArrayList<>();
        for (Apps.App x : list) order.add(x.pkg);
        String key = Folders.KEY + name;
        int i = order.indexOf(a.pkg);
        if (!order.contains(key)) { if (i >= 0) order.set(i, key); else order.add(key); }
        else order.remove(a.pkg);
        Folders.add(P, name, a.pkg);
        P.setList("order." + tab, order);
        setTab(tab, true);
        toast("Moved " + a.label + " to «" + name + "»");
        Ui.main.post(() -> { for (LinearLayout r : rows) for (int k = 0; k < r.getChildCount(); k++)
            if (r.getChildAt(k) instanceof Tile && key.equals(((Tile) r.getChildAt(k)).app != null ? ((Tile) r.getChildAt(k)).app.pkg : null)) { r.getChildAt(k).requestFocus(); return; } });
    }

    private void folderMenu(Apps.App f) {
        String[] items = {"Open", "Move (with arrows)", "Rename", "Dissolve folder"};
        dialog().setTitle(f.label).setItems(items, (d, w0) -> {
            int w = w0 >= 2 ? w0 + 1 : w0; // keep the case numbers below
            switch (w) {
                case 0: openFolder(f.folder); break;
                case 1: startMove(f); break;
                case 3: {
                    EditText e = new EditText(this);
                    e.setText(f.folder);
                    dialog().setTitle("Folder name").setView(e).setPositiveButton("Save", (d2, w2) -> {
                        String n = e.getText().toString().trim();
                        if (!n.isEmpty()) { Folders.rename(P, f.folder, n); setTab(tab, true); }
                    }).setNegativeButton("Cancel", null).show();
                    break;
                }
                case 4: Folders.dissolve(P, f.folder); setTab(tab, true); focusFirst(); toast("Apps moved back to the page"); break;
            }
        }).show();
    }

    // ---------------- weather / standby / setup ----------------

    void openPrayer() {
        if (overlayOpen(PrayerPanel.class)) return;
        openOverlay(new PrayerPanel(this));
    }

    void openAirPlay() {
        if (overlayOpen(AirPlayScreen.class)) return;
        openOverlay(new AirPlayScreen(this));
    }

    void openWeather() {
        if (overlayOpen(WeatherPanel.class)) return;
        openOverlay(new WeatherPanel(this));
    }

    void openStandBy() {
        if (overlayOpen(StandBy.class)) return;
        closeAllOverlays();
        openOverlay(new StandBy(this));
    }

    void openSetup() {
        if (overlayOpen(SetupWizard.class)) return;
        openOverlay(new SetupWizard(this));
    }

    private int standbyMinutes() { try { return Integer.parseInt(P.str("standby", "5")); } catch (Exception e) { return 5; } }

    private final Runnable idleCheck = new Runnable() {
        @Override public void run() {
            int m = standbyMinutes();
            if (m > 0 && inFront && overlays.isEmpty() && android.os.SystemClock.uptimeMillis() - lastInput > m * 60_000L) openStandBy();
            Ui.main.postDelayed(this, 20_000);
        }
    };

    private boolean focusPkg(ViewGroup g, String pkg) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Tile && ((Tile) v).app != null && pkg.equals(((Tile) v).app.pkg)) { v.requestFocus(); return true; }
            if (v instanceof ViewGroup && focusPkg((ViewGroup) v, pkg)) return true;
        }
        return false;
    }

    private boolean focusIn(ViewGroup g, Apps.App a) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Tile && ((Tile) v).app == a) { v.requestFocus(); return true; }
            if (v instanceof ViewGroup && focusIn((ViewGroup) v, a)) return true;
        }
        return false;
    }

    private void chooseTab(Apps.App a) {
        List<String> ts = new ArrayList<>();
        for (String t : P.tabs()) if (!"APPS".equals(t)) ts.add(t);
        dialog().setTitle("Add " + a.label + " to").setItems(ts.toArray(new String[0]), (d, w) -> {
            String t = ts.get(w);
            List<String> o = P.list("order." + t);
            if (o.isEmpty()) for (Apps.App x : Apps.forTab(P, t)) o.add(x.pkg);
            if (!o.contains(a.pkg)) o.add(a.pkg);
            P.setList("order." + t, o);
            List<String> rm = P.list("rm." + t);
            rm.remove(a.pkg);
            P.setList("rm." + t, rm);
            toast("Added to " + t);
            if (t.equals(tab)) setTab(tab, true);
        }).show();
    }

    private void addTabDialog() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setHint("KIDS, GAMES, ...");
        dialog().setTitle("New tab").setView(e).setPositiveButton("Add", (d, w) -> {
            String n = e.getText().toString().trim().toUpperCase(Locale.ROOT);
            List<String> t = P.tabs();
            if (n.isEmpty() || t.contains(n) || t.size() >= 9) return;
            t.add(n);
            P.setTabs(t);
            buildTabs();
            setTab(n, true);
        }).setNegativeButton("Cancel", null).show();
    }

    private void tabMenu(String t) {
        if (P.isKids()) return;
        String[] items = {"Move left", "Move right", "Delete tab", "Reset to default order"};
        dialog().setTitle(t).setItems(items, (d, w) -> {
            List<String> ts = P.tabs();
            int i = ts.indexOf(t);
            if (w <= 1) {
                int j = i + (w == 0 ? -1 : 1);
                if (j < 0 || j >= ts.size()) return;
                Collections.swap(ts, i, j);
                P.setTabs(ts);
            } else if (w == 2) {
                if ("APPS".equals(t) || ts.size() <= 1) { toast("This tab can't be deleted"); return; }
                ts.remove(t);
                P.setTabs(ts);
                if (t.equals(tab)) tab = ts.get(0);
            } else {
                P.setList("order." + t, new ArrayList<>());
                P.setList("rm." + t, new ArrayList<>());
            }
            buildTabs();
            setTab(tab, true);
        }).show();
    }

    /**
     * Every dialog goes through here. A dialog with a text box gets "DONE on the keyboard = the confirm button":
     * with a remote, Down from the text box does not reach the buttons once the keyboard closes.
     */
    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert) {
            private View content;
            @Override public AlertDialog.Builder setView(View v) { content = v; return super.setView(v); }
            @Override public AlertDialog show() {
                AlertDialog d = super.show();
                if (content instanceof EditText) Ui.doneSubmits((EditText) content, d);
                return d;
            }
        };
    }

    // ---------------- overlays ----------------

    /** Focused items grow (scale, ring, label below); no container may crop them. Scrollers keep their clip. */
    static void unclip(View v) {
        if (!(v instanceof ViewGroup) || v instanceof android.widget.ScrollView) return;
        ViewGroup g = (ViewGroup) v;
        g.setClipChildren(false);
        g.setClipToPadding(false);
        for (int i = 0; i < g.getChildCount(); i++) unclip(g.getChildAt(i));
    }

    void openOverlay(View v) {
        unclip(v);
        v.addOnLayoutChangeListener((x, l, t, r, b, ol, ot, or, ob) -> unclip(x)); // rows added later (Settings pages)
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        overlays.add(v);
        if (v instanceof StandBy) sceneView.covered(true);
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        v.setAlpha(0);
        v.animate().alpha(1).setDuration(180).start();
    }

    void closeOverlay(View v) {
        overlays.remove(v);
        root.removeView(v);
        if (v instanceof StandBy) sceneView.covered(false);
        if (overlays.isEmpty()) {
            home.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (focusedTile != null && focusedTile.isAttachedToWindow()) focusedTile.requestFocus(); else focusFirst();
        }
    }

    void closeAllOverlays() {
        for (View v : new ArrayList<>(overlays)) closeOverlay(v);
    }

    boolean overlayOpen(Class<?> type) {
        for (View v : overlays) if (type.isInstance(v)) return true;
        return false;
    }

    /** Button Remap: what Menu / Mic do inside the launcher ("control", "settings", "assistant", "app:<pkg>"). */
    /** Phone remote: feed a key through the normal key path, as if pressed on the remote. */
    void injectKey(int code) {
        long t = android.os.SystemClock.uptimeMillis();
        if (code == KeyEvent.KEYCODE_BACK) {
            // let an overlay (Settings page stack) consume it first, else behave like the remote's Back
            View d = getWindow().getDecorView();
            boolean used = d.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
                    | d.dispatchKeyEvent(new KeyEvent(t, t + 40, KeyEvent.ACTION_UP, code, 0));
            if (!used) onBackPressed();
            return;
        }
        boolean used = dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        dispatchKeyEvent(new KeyEvent(t, t + 40, KeyEvent.ACTION_UP, code, 0));
        // a key handed straight to the activity skips ViewRootImpl, which is where Android moves focus between
        // views; when nobody used the arrow, do that step here
        int dir = code == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : code == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : code == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : code == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
        if (!used && dir != 0) {
            View f = getCurrentFocus();
            View next = f != null ? f.focusSearch(dir) : null;
            if (next != null) next.requestFocus(dir);
            else if (f == null) focusFirst();
        }
    }

    /** Phone trackpad long press: down, a long-press repeat, up (opens the edit menu on a card). */
    void injectLongPress(int code) {
        // key events alone end in a click (the view's own long-press timer never fires); long-click directly
        View f = getCurrentFocus();
        if (f != null) f.performLongClick();
    }

    void buttonAction(String act) {
        if (act.startsWith("app:")) { if (!launchPkg(act.substring(4))) toast("App isn't installed"); }
        else if ("settings".equals(act)) openSettings();
        else if ("assistant".equals(act)) assistant.open();
        else openControlCenter();
    }

    void openSettings() { openSettings(null); }

    /** page: null, "wifi", "bluetooth" or "sound". */
    void openSettings(String page) {
        if (overlayOpen(SettingsScreen.class)) return;
        withPin(() -> openOverlay(new SettingsScreen(this, page)));
    }

    /** Big clock on/off and style; the capsule keeps a small time only when the big one is off. */
    void applyClock() {
        String st = P.str("homeClock", "glass");
        bigClock.style = st;
        bigClock.setVisibility("off".equals(st) || sceneStyle() ? View.GONE : View.VISIBLE);
        bigClock.setAlpha(expanded ? 0 : 1);
        bigClock.invalidate();
        boolean small = "off".equals(st); // the capsule shows a small time only when the big clock is off
        capsuleTime.setVisibility(small ? View.VISIBLE : View.GONE);
        capsuleTime.setPadding(0, 0, small ? Ui.dp(12) : 0, 0);
        statusCapsule.setPadding(Ui.dp(small ? 16 : 5), Ui.dp(4), Ui.dp(5), Ui.dp(4));
    }

    void refreshPrayer() {
        Prayer.configure(P);
        Ui.main.removeCallbacks(tick);
        tick.run();
    }

    /** Control Center inside the launcher: its panels are launcher overlays. */
    ControlCenter.Host ccHost() {
        return new ControlCenter.Host() {
            @Override public void close() { closeAllOverlays(); }
            @Override public void toast(String s) { MainActivity.this.toast(s); }
            @Override public void confirm(String title, String message, String ok, Runnable onOk) {
                dialog().setTitle(title).setMessage(message).setPositiveButton(ok, (d, w) -> onOk.run()).setNegativeButton("Cancel", null).show();
            }
            @Override public void launcher(String what) { closeAllOverlays(); open(what); }
        };
    }

    /** "settings", "settings:wifi", "settings:bluetooth", "standby" (also from the system-wide Control Center). */
    void open(String what) {
        if (what == null) return;
        if ("standby".equals(what)) openStandBy();
        else if ("assistant".equals(what)) assistant.open();
        else if ("control".equals(what)) openControlCenter();
        else if ("airplay".equals(what)) openAirPlay();
        else if ("media".equals(what)) openMedia();
        else if ("phone".equals(what)) showPhoneInfo();
        else if (what.startsWith("ask:")) assistant.ask(what.substring(4)); // typed request (adb / automation)
        else if (what.startsWith("settings")) openSettings(what.contains(":") ? what.substring(what.indexOf(':') + 1) : null);
    }

    private void orbAction(String act) {
        if ("radio".equals(act)) {
            QuranRadio.toggle(this);
            Ui.main.postDelayed(this::refreshOrbs, 400);
        } else if ("sleep".equals(act)) { // cycles off / 15 / 30 / 45 / 60 / 90 / 120 min, like the Control Center
            int[] steps = {0, 15, 30, 45, 60, 90, 120};
            int i = 0;
            while (i < steps.length && steps[i] != ControlCenter.sleepMinutes) i++;
            ControlCenter.setSleep(this, steps[(i + 1) % steps.length]);
            refreshOrbs();
        } else if ("apps".equals(act)) {
            setTab("APPS", true);
            focusFirst();
        } else if ("media".equals(act)) {
            openMedia();
        } else open(act);
    }

    /** The standalone GLASS Media Player: its own APK, its own icon, its own video shelf. */
    private static final String GLASS_MEDIA = "com.mo.glassmedia";

    /** Opens GLASS Media Player on its video shelf; {@code tab} 1 lands on the IPTV lists. */
    void openMedia(int tab) {
        android.content.Intent it = getPackageManager().getLaunchIntentForPackage(GLASS_MEDIA);
        if (it == null) {
            android.widget.Toast.makeText(this, "GLASS Media Player is not installed", android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (tab != 0) it.putExtra("tab", tab);
        try {
            startActivity(it);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "GLASS Media Player is unavailable", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    void openMedia() {
        openMedia(0);
    }

    private static final int GREEN = 0xFF30D158, AMBER = 0xFFFFB340, RED = 0xFFFF5A52, BLUE = 0xFF4DA3FF, DIM = 0x80FFFFFF;

    /** Bluetooth devices connected right now; -1 when Bluetooth is off. */
    private int btConnected() {
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) return -1;
            int n = 0;
            for (android.bluetooth.BluetoothDevice d : ad.getBondedDevices()) {
                try { if ((Boolean) android.bluetooth.BluetoothDevice.class.getMethod("isConnected").invoke(d)) n++; } catch (Exception ignored) { }
            }
            return n;
        } catch (Exception e) { return 0; }
    }

    /** Every shortcut shows what it is doing: Wi-Fi green with internet, Bluetooth with its device count, and so on. */
    private void refreshOrbs() {
        if (radioOrb != null) {
            boolean on = QuranRadio.on();
            radioOrb.state(on ? (QuranRadio.connecting() ? AMBER : GREEN) : 0xFFFFFFFF, null, 0, on);
        }
        if (sleepOrb != null) {
            long left = ControlCenter.sleepMinutes == 0 ? 0 : Math.max(0, (ControlCenter.sleepAt - System.currentTimeMillis()) / 60000 + 1);
            sleepOrb.state(left > 0 ? AMBER : 0xFFFFFFFF, left > 0 ? (left > 99 ? "99" : String.valueOf(left)) : null, 0xFFE08A00, left > 0);
        }
        if (appsOrb != null) appsOrb.state(0xFFFFFFFF, null, 0, "APPS".equals(tab));
        if (airplayOrb != null) airplayOrb.state(airplayUp ? GREEN : 0xFFFFFFFF, null, 0, airplayUp);
        if (wifiOrb != null) {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = null;
            try { android.net.Network n = cm.getActiveNetwork(); nc = n == null ? null : cm.getNetworkCapabilities(n); } catch (Exception ignored) { }
            if (nc == null) wifiOrb.state(RED, "×", RED, true);
            else if (nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) wifiOrb.state(GREEN, null, 0, true);
            else wifiOrb.state(AMBER, "!", 0xFFE08A00, true);
        }
        if (btOrb != null) {
            int n = btConnected();
            if (n < 0) btOrb.state(DIM, null, 0, false);
            else if (n == 0) btOrb.state(0xFFFFFFFF, null, 0, false);
            else btOrb.state(BLUE, String.valueOf(n), 0xFF0A84FF, true);
        }
    }

    /** Light polling while the home is up: the sleep countdown and whether the AirPlay receiver is listening. */
    private final Runnable orbTick = new Runnable() {
        @Override public void run() {
            Ui.io.execute(() -> {
                boolean up = false;
                try (java.net.Socket s = new java.net.Socket()) { s.connect(new java.net.InetSocketAddress("127.0.0.1", 7000), 150); up = true; } catch (Exception ignored) { }
                airplayUp = up;
                Ui.post(MainActivity.this::refreshOrbs);
            });
            Ui.main.postDelayed(this, 5000);
        }
    };

    private void startOrbWatch() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCb = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) { Ui.post(MainActivity.this::refreshOrbs); }
                @Override public void onLost(android.net.Network n) { Ui.post(MainActivity.this::refreshOrbs); }
                @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) { Ui.post(MainActivity.this::refreshOrbs); }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception e) { netCb = null; }
        btRx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { Ui.main.postDelayed(MainActivity.this::refreshOrbs, 400); } };
        IntentFilter f = new IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED);
        registerReceiver(btRx, f);
        Ui.main.removeCallbacks(orbTick);
        Ui.main.post(orbTick);
    }

    private void stopOrbWatch() {
        Ui.main.removeCallbacks(orbTick);
        try { if (netCb != null) ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Exception ignored) { }
        netCb = null;
        try { if (btRx != null) unregisterReceiver(btRx); } catch (Exception ignored) { }
        btRx = null;
    }

    void openControlCenter() {
        if (overlayOpen(ControlCenter.class)) return;
        withPin(() -> openOverlay(new ControlCenter(this)));
    }

    void showProfiles() {
        if (overlayOpen(Profiles.class)) return;
        Runnable go = () -> openOverlay(new Profiles(this));
        if (P.isKids()) withPin(go); else go.run();
    }

    private Chip profileChip;

    void updateProfileChip() {
        if (profileChip == null) return;
        profileChip.label = P.profile();
        org.json.JSONArray a = P.profiles();
        for (int i = 0; i < a.length(); i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            if (o != null && P.profile().equals(o.optString("name"))) {
                profileChip.color = Profiles.color(o.optInt("color", i));
                profileChip.avatar = Profiles.type(o);
            }
        }
        profileChip.invalidate();
    }

    void onProfileChanged() {
        updateProfileChip();
        closeAllOverlays();
        buildTabs();
        List<String> t = P.tabs();
        setTab(t.get(0), true);
        focusFirst();
        toast("Welcome " + P.profile());
    }

    void withPin(Runnable r) {
        if (!P.isKids()) { r.run(); return; }
        askPin(r);
    }

    /** Runs r after the PIN is entered correctly (or right away if no PIN is set). */
    void askPin(Runnable r) {
        String pin = P.secret("pin");
        if (pin.isEmpty()) { r.run(); return; }
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        dialog().setTitle("Enter PIN").setView(e).setPositiveButton("OK", (d, w) -> {
            if (pin.equals(e.getText().toString())) r.run(); else toast("Wrong PIN");
        }).show();
    }

    void showPhoneInfo() {
        String ip = PhoneServer.ip(this);
        String mode = PhoneServer.mode();
        if (!"code".equals(mode)) {
            toast("From a phone or computer on the same Wi-Fi:  \u2066http://" + ip + ":" + PhoneServer.PORT + "\u2069"
                    + ("pin".equals(mode) ? "   (with the fixed PIN)" : "   (no code needed)"), 30000);
            return;
        }
        String code = PhoneServer.newCode();
        if (code == null) { toast("Phone page locked for " + (PhoneServer.lockedFor() / 60000 + 1) + " min after wrong attempts"); return; }
        toast("From a phone or computer on the same Wi-Fi:  \u2066http://" + ip + ":" + PhoneServer.PORT + "\u2069"
                + "     Code: \u2066" + code.substring(0, 3) + " " + code.substring(3) + "\u2069   (one-time, 10 minutes)", 60000);
    }

    // ---------------- status ----------------

    void toast(String s) { toast(s, 4500); }

    private final Runnable hideBanner = () -> banner.animate().alpha(0).setDuration(250).withEndAction(() -> banner.setVisibility(View.GONE)).start();

    void toast(String s, int ms) {
        banner.setText(s);
        banner.setVisibility(View.VISIBLE);
        banner.setAlpha(0);
        banner.animate().alpha(1).setDuration(200).start();
        Ui.main.removeCallbacks(hideBanner);
        Ui.main.postDelayed(hideBanner, ms);
    }

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm", Locale.US);
    private final SimpleDateFormat ampm = new SimpleDateFormat("a", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMM", Locale.US);

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (sceneStyle()) { Ui.main.postDelayed(this, 15000); return; } // the capsule and prayer chip are hidden: nothing to refresh
            Date now = new Date();
            capsuleTime.setText(timeFmt.format(now) + " " + ampm.format(now).toLowerCase(Locale.ROOT));
            // the next prayer lives in the top-bar capsule now (the big card on the right is retired);
            // the adhan itself is an exact alarm (Adhan), so it also comes over other apps
            prayerLine.setVisibility(View.GONE);
            if (prayerChip != null) {
                prayerChip.setVisibility(P.bool("prayer", true) && !sceneStyle() ? View.VISIBLE : View.GONE);
                prayerChip.invalidate();
            }
            Ui.main.postDelayed(this, 15000);
        }
    };

    /** Wallpaper changes on its own beat (every 20 s by default), timed to the slot boundary so it never lags. */
    private final Runnable wallTick = new Runnable() {
        @Override public void run() {
            rotateWallpaper();
            long every = sceneStyle() && P.bool("sceneBg", true) ? Scene.EVERY_MS : Wallpapers.everyMs(P);
            long wait = every <= 0 ? 60_000 : every - System.currentTimeMillis() % every + 50;
            Ui.main.postDelayed(this, Math.max(1000, wait));
        }
    };

    /** The wallpaper library behind the home; in the Scene style with its photos on, the scene photo is the picture. */
    private void showWall(Bitmap w) {
        if (w == null || (sceneStyle() && P.bool("sceneBg", true))) return;
        hero.show(w);
    }

    void rotateWallpaper() {
        if (overlayOpen(StandBy.class)) return; // StandBy is on top: do not decode scenes underneath it
        if (!sceneStyle() || !P.bool("sceneBg", true)) hero.setVisibility(View.VISIBLE);
        if (sceneStyle() && !P.bool("sceneBg", true)) sceneView.show(-2);
        if (sceneStyle() && P.bool("sceneBg", true)) {
            int i = Scene.index(System.currentTimeMillis());
            Ui.io.execute(() -> {
                Bitmap bg = Scene.background(this, i);
                Ui.post(() -> {
                    if (!sceneStyle() || !P.bool("sceneBg", true)) return;
                    if (bg != null) Glass.setSourceAsync(bg);
                    sceneView.show(i);
                    if (sceneView.opaque()) hero.setVisibility(View.INVISIBLE);
                });
            });
            return;
        }
        Ui.io.execute(() -> {
            Bitmap w = Wallpapers.current(this);
            Ui.post(() -> {
                if (w == null || (w == wallpaper && hero.hasPicture())) return; // after the scene photos the hero is still empty
                wallpaper = w;
                if (focusedTile != null && focusedTile.isFocused() && !"APPS".equals(tab) && focusedTile.app != null) heroFor(focusedTile);
                else showWall(w);
            });
        });
    }

    // ---------------- keys ----------------

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        lastInput = android.os.SystemClock.uptimeMillis();
        for (View o : overlays) if (o instanceof StandBy) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) { // switch faces, like swiping on iPhone
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) ((StandBy) o).switchFace(k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            }
            if (e.getAction() == KeyEvent.ACTION_UP) closeOverlay(o);
            return true;
        }
        if (moving != null && overlays.isEmpty()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) moveBy(-1);
                else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) moveBy(1);
                else if (k == KeyEvent.KEYCODE_DPAD_UP) moveBy(-perRow());
                else if (k == KeyEvent.KEYCODE_DPAD_DOWN) moveBy(perRow());
            } else if (e.getAction() == KeyEvent.ACTION_UP && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                    || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_HOME)) endMove();
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) Tile.lastDir = -1;
            else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) Tile.lastDir = 1;
            else if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) Tile.lastDir = 0;
            perf.kick();
            View f = getCurrentFocus();
            ViewGroup fp = f != null && f.getParent() instanceof ViewGroup ? (ViewGroup) f.getParent() : null;
            int ri = overlays.isEmpty() ? rows.indexOf(fp) : -1;
            if (ri >= 0 && k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (ri + 1 < rows.size() && rows.get(ri + 1).getChildCount() > 0) nearest(rows.get(ri + 1), f).requestFocus();
                return true; // bottom edge
            }
            if (ri > 0 && k == KeyEvent.KEYCODE_DPAD_UP) { nearest(rows.get(ri - 1), f).requestFocus(); return true; }
            // row edge: the first press nudges the card, a second press within 1.5 s goes to the next / previous tab,
            // instead of focus wandering up into the top bar
            if (ri >= 0 && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                int idx = fp.indexOfChild(f), d = k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
                if (d < 0 ? idx == 0 : idx == fp.getChildCount() - 1) {
                    if (e.getRepeatCount() > 0) return true;
                    long now = android.os.SystemClock.uptimeMillis();
                    if (edgeDir == d && now - edgeAt < 1500) { edgeAt = 0; stepTab(d); }
                    else { edgeDir = d; edgeAt = now; f.animate().translationX(d * Ui.dp(14)).setDuration(90).withEndAction(() -> f.animate().translationX(0).setDuration(160).start()).start(); }
                    return true;
                }
            }
            if (ri == 0 && k == KeyEvent.KEYCODE_DPAD_UP) {
                if (sceneStyle()) { // up from the cards reaches the round shortcuts on that side
                    int[] at = new int[2];
                    f.getLocationOnScreen(at);
                    int fx = at[0] + f.getWidth() / 2, best = 0, bd = Integer.MAX_VALUE;
                    for (int i = 0; i < orbs.size(); i++) {
                        orbs.get(i).getLocationOnScreen(at);
                        int d = Math.abs(at[0] + orbs.get(i).getWidth() / 2 - fx);
                        if (d < bd) { bd = d; best = i; }
                    }
                    orbs.get(best).requestFocus();
                    return true;
                }
                for (Chip c : tabChips) if (c.selected) { c.requestFocus(); return true; }
            }
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP) buttonAction(P.str("btnMenu", "control"));
            return true;
        }
        if (k == KeyEvent.KEYCODE_SEARCH || k == KeyEvent.KEYCODE_VOICE_ASSIST || k == KeyEvent.KEYCODE_ASSIST) {
            if (e.getAction() == KeyEvent.ACTION_UP) buttonAction(P.str("btnMic", "assistant"));
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 9 && res.length > 0 && res[0] == 0) Resume.load(this, this::refreshResume);
        if (code == 7 && res.length > 0 && res[0] == 0) assistant.listen();
    }
}
