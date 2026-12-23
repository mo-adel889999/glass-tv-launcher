package com.mo.glasstv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.net.wifi.WifiManager;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The AirPlay receiver's face, in the launcher's own style instead of the receiver app's plain page: an
 * AirDrop-like radar (the box glowing in the middle, rings rippling out, a couple of drifting sparks), and a
 * glass card with the receiver's name, how to connect from an iPhone, and the PIN the moment a new device asks
 * for one. The receiver itself (io.github.jqssun.airplay) keeps running in the background and opens its player
 * over this when a stream starts; this screen only reads its log lines (READ_LOGS) to know when a device
 * connects and what PIN it was given.
 */
final class AirPlayScreen extends FrameLayout {
    static final String PKG = "io.github.jqssun.airplay";
    private static final int CYAN = 0xFF5AC8FF, BLUE = 0xFF2B6FFF, GOLD = 0xFFFFD58A;
    private static final Pattern PIN = Pattern.compile("PIN = \"?(\\d{4})");

    private final MainActivity a;
    private final Radar radar;
    private final TextView status, pinLabel, pin;
    private volatile Thread watcher;
    private String device;

    AirPlayScreen(MainActivity a) {
        super(a);
        this.a = a;
        setBackgroundColor(0xF0060912);
        setClickable(true);
        setFocusable(false);
        radar = new Radar(a);
        addView(radar, new LayoutParams(-1, -1));

        // right-hand glass card
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(Ui.dp(28), Ui.dp(26), Ui.dp(28), Ui.dp(24));
        Glass.Pane bg = new Glass.Pane(card, false, 30);
        bg.tint = 0x7A141A2A;
        card.setBackground(bg);
        LayoutParams cp = new LayoutParams(Ui.dp(400), -2, Gravity.CENTER_VERTICAL | Gravity.END);
        cp.rightMargin = Ui.dp(64);
        addView(card, cp);

        TextView kicker = Ui.text(a, 12, 0xB3FFFFFF, Ui.font);
        kicker.setText("Receive from iPhone and Mac");
        card.addView(kicker);
        TextView title = Ui.text(a, 34, 0xFFFFFFFF, Ui.bold);
        title.setText("AirPlay");
        card.addView(title);
        TextView name = Ui.text(a, 15, CYAN, Ui.font);
        name.setText("Network name:  " + name(a));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.topMargin = Ui.dp(4);
        card.addView(name, np);

        status = Ui.text(a, 14, 0xE6FFFFFF, Ui.font);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = Ui.dp(16);
        card.addView(status, sp);

        // the PIN block: hidden until the receiver asks a new device for one
        pinLabel = Ui.text(a, 12, GOLD, Ui.font);
        pinLabel.setText("Enter this code on your iPhone");
        pinLabel.setVisibility(GONE);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
        pl.topMargin = Ui.dp(14);
        card.addView(pinLabel, pl);
        pin = Ui.text(a, 44, GOLD, Ui.bold);
        pin.setLetterSpacing(0.25f);
        pin.setVisibility(GONE);
        card.addView(pin);

        // how to
        String[] steps = {"Open Control Center on your iPhone", "Tap \"Screen Mirroring\" or the AirPlay icon in any video", "Choose  " + name(a)};
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(18);
        card.addView(list, lp);
        for (int i = 0; i < steps.length; i++) list.addView(step(i + 1, steps[i]));

        TextView wifi = Ui.text(a, 12, 0x99FFFFFF, Ui.font);
        String ssid = ssid(a);
        wifi.setText(ssid.isEmpty() ? "iPhone must be on the same Wi-Fi" : "iPhone must be on  " + ssid);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.topMargin = Ui.dp(14);
        card.addView(wifi, wp);

        LinearLayout acts = new LinearLayout(a);
        acts.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, Ui.dp(40));
        ap.topMargin = Ui.dp(20);
        card.addView(acts, ap);
        Tile close = button("Back", () -> a.closeOverlay(this));
        Tile more = button("Receiver settings", () -> {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(PKG);
            if (i != null) { a.closeOverlay(this); a.startActivity(i); }
        });
        for (Tile b : new Tile[]{close, more}) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -1, 1);
            bp.leftMargin = Ui.dp(4);
            bp.rightMargin = Ui.dp(4);
            acts.addView(b, bp);
        }
        post(close::requestFocus);
        setIdle();
    }

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** The receiver's advertised name; kept in our prefs (mirrors the receiver's server_name setting). */
    static String name(Context c) { return Prefs.get(c).str("airplayName", "Glass TV"); }

    private static String ssid(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            String s = wm.getConnectionInfo().getSSID();
            return s == null || s.contains("unknown") ? "" : s.replace("\"", "");
        } catch (Exception e) { return ""; }
    }

    private View step(int n, String text) {
        LinearLayout r = new LinearLayout(a);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
        TextView num = Ui.text(a, 12, 0xFF0B1020, Ui.bold);
        num.setText(String.valueOf(n));
        num.setGravity(Gravity.CENTER);
        num.setShadowLayer(0, 0, 0, 0);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(CYAN);
        num.setBackground(d);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22));
        nl.setMarginEnd(Ui.dp(10));
        r.addView(num, nl);
        TextView t = Ui.text(a, 13, 0xE6FFFFFF, Ui.font);
        t.setText(text);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private Tile button(String label, Runnable click) {
        Tile b = new Tile(a, null, label);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    // ---------------- state from the receiver's log ----------------

    private void setIdle() {
        device = null;
        status.setText("Ready  ·  waiting for a device…");
        radar.connected = false;
        pinLabel.setVisibility(GONE);
        pin.setVisibility(GONE);
    }

    private void setConnected(String who) {
        device = who == null || who.isEmpty() ? "iPhone" : who;
        status.setText("Connected:  " + device);
        radar.connected = true;
        pinLabel.setVisibility(GONE);
        pin.setVisibility(GONE);
    }

    private void showPin(String code) {
        status.setText("New device requesting permission");
        pinLabel.setVisibility(VISIBLE);
        pin.setText(code);
        pin.setVisibility(VISIBLE);
        radar.connected = true;
    }

    private void onLine(String line) {
        Matcher m = PIN.matcher(line);
        if (m.find()) { String c = m.group(1); Ui.post(() -> showPin(c)); return; }
        String l = line.toLowerCase();
        if (l.contains("new airplay connection") || l.contains("client connected") || l.contains("mirroring started") || l.contains("video play")) {
            Ui.post(() -> { if (device == null) setConnected(null); });
        } else if (l.contains("stopped") || l.contains("disconnect") || l.contains("connection closed") || l.contains("client left")) {
            Ui.post(this::setIdle);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (a.checkSelfPermission("android.permission.READ_LOGS") != PackageManager.PERMISSION_GRANTED) return;
        Thread t = new Thread(() -> {
            Process p = null;
            try {
                p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1", "AirPlayNative:V", "AirPlayService:V", "AirPlay:V", "*:S").redirectErrorStream(true).start();
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null && watcher == Thread.currentThread()) onLine(line);
            } catch (Exception ignored) {
            } finally { if (p != null) p.destroy(); }
        }, "airplay-watch");
        t.setDaemon(true);
        watcher = t;
        t.start();
    }

    @Override protected void onDetachedFromWindow() {
        watcher = null;
        super.onDetachedFromWindow();
    }

    // ---------------- the radar ----------------

    /** AirDrop's radar, Glass TV flavoured: a glowing centre, four quiet rings, three ripples, two drifting sparks. */
    private static final class Radar extends View {
        boolean connected;
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), ripple = new Paint(Paint.ANTI_ALIAS_FLAG),
                glow = new Paint(Paint.ANTI_ALIAS_FLAG), disc = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                glyph = new Paint(Paint.ANTI_ALIAS_FLAG), spark = new Paint(Paint.ANTI_ALIAS_FLAG), link = new Paint(Paint.ANTI_ALIAS_FLAG),
                label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int glowR = -1;

        Radar(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(1));
            ripple.setStyle(Paint.Style.STROKE);
            ripple.setColor(CYAN);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Ui.dp(1.5f));
            rim.setColor(0xCCFFFFFF);
            glyph.setColor(0xFFFFFFFF);
            glyph.setStyle(Paint.Style.STROKE);
            glyph.setStrokeCap(Paint.Cap.ROUND);
            glyph.setStrokeJoin(Paint.Join.ROUND);
            link.setStyle(Paint.Style.STROKE);
            link.setStrokeWidth(Ui.dp(1.5f));
            link.setColor(0x80FFFFFF);
            link.setPathEffect(new android.graphics.DashPathEffect(new float[]{Ui.dp(6), Ui.dp(6)}, 0));
            label.setColor(0xE6FFFFFF);
            label.setTextSize(Ui.dp(13));
            label.setTypeface(Ui.font);
            label.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float cx = w * 0.36f, cy = h * 0.5f, R = Math.min(w, h) * 0.42f;
            long t = AnimationUtils.currentAnimationTimeMillis();
            if (glowR != (int) R) {
                glow.setShader(new RadialGradient(0, 0, R * 1.1f, new int[]{0x4A2B6FFF, 0x1A2B6FFF, 0x00000000}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
                disc.setShader(new LinearGradient(0, -R * 0.18f, 0, R * 0.18f, BLUE, CYAN, Shader.TileMode.CLAMP));
                glowR = (int) R;
            }
            c.save();
            c.translate(cx, cy);
            // breathing glow behind everything
            float breath = 0.92f + 0.08f * (float) Math.sin(t / 1400.0);
            c.save(); c.scale(breath, breath); c.drawCircle(0, 0, R * 1.1f, glow); c.restore();
            // quiet rings
            float[] rr = {0.30f, 0.52f, 0.74f, 0.96f};
            for (int i = 0; i < rr.length; i++) {
                ring.setColor((0x14 + (3 - i) * 0x0A) << 24 | 0xFFFFFF);
                c.drawCircle(0, 0, R * rr[i], ring);
            }
            // ripples rolling outward, like a signal leaving the box
            for (int i = 0; i < 3; i++) {
                float p = (float) (((t / 2600.0) + i / 3.0) % 1.0);
                float rad = R * (0.18f + 0.82f * p);
                ripple.setStrokeWidth(Ui.dp(2.2f) * (1 - p) + Ui.dp(0.6f));
                ripple.setAlpha((int) (150 * (1 - p) * (1 - p)));
                c.drawCircle(0, 0, rad, ripple);
            }
            // two sparks drifting along the rings
            for (int i = 0; i < 2; i++) {
                double ang = t / (i == 0 ? 9000.0 : -13000.0) * Math.PI * 2 + i * 2.1;
                float rad = R * rr[i + 1];
                float x = (float) Math.cos(ang) * rad, y = (float) Math.sin(ang) * rad;
                float pulse = 0.6f + 0.4f * (float) Math.sin(t / 700.0 + i);
                spark.setColor(i == 0 ? CYAN : GOLD);
                spark.setAlpha((int) (200 * pulse));
                c.drawCircle(x, y, Ui.dp(3.2f) * pulse + Ui.dp(1.5f), spark);
                spark.setAlpha((int) (60 * pulse));
                c.drawCircle(x, y, Ui.dp(9) * pulse, spark);
            }
            // the connected device sits on the first ring, tied to the box
            if (connected) {
                double ang = -Math.PI / 5;
                float rad = R * rr[0];
                float x = (float) Math.cos(ang) * rad, y = (float) Math.sin(ang) * rad;
                c.drawLine(0, 0, x, y, link);
                float pr = R * 0.09f;
                disc.setShader(null);
                disc.setColor(0xFF1B1F2A);
                c.drawCircle(x, y, pr, disc);
                c.drawCircle(x, y, pr, rim);
                glyph.setStrokeWidth(Ui.dp(2));
                Glyphs.draw(c, "phone", glyph, x, y, pr * 1.05f);
                c.drawText("iPhone", x, y + pr + Ui.dp(18), label);
                glowR = -1; // disc shader back next frame
            }
            // the box itself: a glass disc with the TV glyph
            float r0 = R * 0.17f;
            if (disc.getShader() == null) disc.setShader(new LinearGradient(0, -r0, 0, r0, BLUE, CYAN, Shader.TileMode.CLAMP));
            spark.setColor(CYAN);
            spark.setAlpha(70);
            c.drawCircle(0, 0, r0 * 1.35f, spark);
            c.drawCircle(0, 0, r0, disc);
            c.drawCircle(0, 0, r0, rim);
            glyph.setStrokeWidth(Ui.dp(2.4f));
            Glyphs.draw(c, "tv", glyph, 0, 0, r0 * 1.15f);
            c.drawText(AirPlayScreen.name(getContext()), 0, r0 + Ui.dp(26), label);
            c.restore();
            postInvalidateOnAnimation();
        }
    }
}
