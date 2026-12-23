package com.mo.glasstv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Glass power menu: Sleep, Restart, Screensaver. Shown as an accessibility overlay so it also covers other apps,
 * and it stands in for the system power dialog (HomeKeyService opens this the moment Android announces that dialog,
 * then dismisses the system one underneath). Restart has no public API, so it keeps this overlay on top, opens the
 * system dialog underneath and lets HomeKeyService press its Restart button.
 *
 * Over Glass TV the whole screen frosts into the blurred wallpaper (tvOS); over another app it dims instead, since
 * the wallpaper blur would not match what is actually behind.
 */
final class PowerMenu extends FrameLayout {
    private static PowerMenu live;
    private static final PathInterpolator EASE = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private final HomeKeyService s;
    private final LinearLayout card;
    private final TextView title, hint;
    private final View row;
    private final boolean frosted; // Glass TV is in front and a wallpaper blur exists

    static void show(HomeKeyService s) {
        if (s == null || live != null) return;
        live = new PowerMenu(s);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.windowAnimations = 0;
        try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).addView(live, lp); }
        catch (Exception e) { live = null; }
    }

    static boolean showing() { return live != null; }

    private PowerMenu(HomeKeyService s) {
        super(s);
        this.s = s;
        frosted = MainActivity.inFront && Glass.enabled && Glass.blur != null;
        setWillNotDraw(false);
        // keep white text readable on any wallpaper: darken the glass until it sits near 0.18 luminance (~4.5:1),
        // and keep the backdrop darker still so the card lifts off it
        float lum = frosted ? luminance(Glass.blur) : 0f;
        cardDim = Math.max(0.22f, Math.min(0.78f, lum > 0.18f ? 1f - 0.18f / lum : 0f));
        backDim = Math.min(0.88f, Math.max(0.55f, cardDim + 0.18f));

        card = new LinearLayout(s);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(44), Ui.dp(30), Ui.dp(44), Ui.dp(30));
        card.setBackground(new GlassCard(card, frosted, Ui.dp(32), cardDim));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        title = label(24, 0xFFFFFFFF, "sans-serif-medium");
        title.setText("Power");
        title.setLetterSpacing(-0.01f);
        card.addView(title);
        hint = label(15, 0xE6FFFFFF, "sans-serif");
        hint.setPadding(0, Ui.dp(6), 0, Ui.dp(26));
        card.addView(hint);

        LinearLayout r = new LinearLayout(s);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        Btn sleep = new Btn(s, "power", "Sleep", "Turns off the device and TV"),
                restart = new Btn(s, "restart", "Restart", "Full restart · about a minute"),
                saver = new Btn(s, "photo", "Screensaver", "Starts the screensaver");
        for (Btn b : new Btn[]{sleep, restart, saver}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(116), Ui.dp(132));
            if (b != sleep) p.leftMargin = Ui.dp(18);
            r.addView(b, p);
            b.setOnFocusChangeListener((v, f) -> { b.focus(f); if (f) hint.setText(b.hint); });
        }
        row = r;
        card.addView(r);
        addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        sleep.setOnClickListener(v -> { close(); Ui.main.postDelayed(() -> ControlCenter.turnOff(s, true), 250); });
        saver.setOnClickListener(v -> { close(); ControlCenter.startDream(s); });
        restart.setOnClickListener(v -> restart());

        // no fade-in: the backdrop must cover the system dialog from the very first frame
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(EASE).start();
        post(sleep::requestFocus);
    }

    private TextView label(float size, int color, String face) {
        TextView t = new TextView(getContext());
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.dp(size));
        t.setTextColor(color);
        t.setTypeface(Typeface.create(face, Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }

    private final float cardDim, backDim;

    /** Mean relative luminance (0..1) of the blurred wallpaper. */
    private static float luminance(Bitmap b) {
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        double sum = 0;
        for (int p : px) sum += 0.2126 * lin((p >> 16) & 255) + 0.7152 * lin((p >> 8) & 255) + 0.0722 * lin(p & 255);
        return (float) (sum / px.length);
    }

    private static double lin(int c) { double v = c / 255.0; return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }

    // ---- backdrop: frosted wallpaper over Glass TV, deep dim over other apps ----
    private final Paint bg = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dst = new Rect();

    @Override protected void onDraw(Canvas c) {
        Bitmap b = Glass.blur;
        if (frosted && b != null) {
            dst.set(0, 0, getWidth(), getHeight());
            c.drawBitmap(b, null, dst, bg);
            c.drawColor(Math.round(backDim * 255) << 24);
        } else c.drawColor(0xD1000000); // dark enough that nothing under it (incl. the system dialog) reads
    }

    private void restart() {
        title.setText("Restarting…");
        hint.setText("The device will be back in about a minute");
        hint.setPadding(0, Ui.dp(6), 0, 0);
        row.setVisibility(View.GONE);
        HomeKeyService.restartAt = SystemClock.uptimeMillis();
        if (!s.performGlobalAction(6 /* GLOBAL_ACTION_POWER_DIALOG */)) { close(); return; }
        // if the system dialog never offered Restart, don't leave the user stuck behind this card
        Ui.main.postDelayed(() -> {
            if (live != this || HomeKeyService.restartAt == 0) return;
            HomeKeyService.restartAt = 0;
            title.setText("Power");
            hint.setText("Couldn't restart from here");
            Ui.main.postDelayed(this::close, 1800);
        }, 6000);
    }

    void close() {
        if (live != this) return;
        live = null;
        animate().alpha(0f).setDuration(180).withEndAction(() -> {
            try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).removeView(this); } catch (Exception ignored) { }
        }).start();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_HOME || k == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /**
     * Card material: blurred wallpaper sample (when frosted) or translucent graphite, a white tint, a top gloss,
     * a light-from-above rim and a soft shadow that is clipped out of the card so it never darkens the glass.
     */
    private static final class GlassCard extends Drawable {
        private final View host;
        private final boolean frosted;
        private final float rad, dim;
        private final Paint sample = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                gloss = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();
        private final Matrix m = new Matrix();
        private final int[] loc = new int[2];
        private int builtH = -1;

        GlassCard(View host, boolean frosted, float rad, float dim) {
            this.host = host; this.frosted = frosted; this.rad = rad; this.dim = dim;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, Ui.dp(1.2f)));
            shadow.setColor(0xFF000000);
            shadow.setShadowLayer(Ui.dp(36), 0, Ui.dp(14), 0x73000000);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            r.set(b);
            if (builtH != b.height()) {
                gloss.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * 0.55f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                rim.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0xA6FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP));
                clip.reset();
                clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                builtH = b.height();
            }
            c.save();
            c.clipOutPath(clip);
            c.drawRoundRect(r, rad, rad, shadow);
            c.restore();
            Bitmap bl = Glass.blur;
            if (frosted && bl != null) {
                sample.setShader(new BitmapShader(bl, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                host.getLocationOnScreen(loc);
                m.setScale(Ui.screenW / (float) Glass.BW, Ui.screenH / (float) Glass.BH);
                m.postTranslate(-loc[0], -loc[1]);
                sample.getShader().setLocalMatrix(m);
                c.drawRoundRect(r, rad, rad, sample);
                fill.setColor(Math.round(dim * 255) << 24 | 0x0C0C10); // smoked glass, measured per wallpaper
                c.drawRoundRect(r, rad, rad, fill);
                fill.setColor(0x14FFFFFF); // a breath of frost on top
            } else fill.setColor(0xD92A2A2E);
            c.drawRoundRect(r, rad, rad, fill);
            c.drawRoundRect(r, rad, rad, gloss);
            float in = rim.getStrokeWidth() / 2;
            r.inset(in, in);
            c.drawRoundRect(r, rad - in, rad - in, rim);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Glass disc + label. Resting: clear glass lit from above (gradient body, specular rim, inner gloss).
     * Focused: bright white glass that lifts (scale + soft drop shadow), dark glyph, white label (tvOS focus).
     */
    private static final class Btn extends View {
        final String glyph, name, hint;
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG),
                shadow = new Paint(Paint.ANTI_ALIAS_FLAG), ic = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path hole = new Path();
        private float f; // focus 0..1, animated
        private android.animation.ValueAnimator anim;
        private float builtD = -1;

        Btn(Context c, String glyph, String name, String hint) {
            super(c);
            this.glyph = glyph; this.name = name; this.hint = hint;
            setFocusable(true); setClickable(true); setDefaultFocusHighlightEnabled(false);
            tp.setTextAlign(Paint.Align.CENTER);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, Ui.dp(1.2f)));
            shadow.setColor(0xFF000000);
        }

        void focus(boolean on) {
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(f, on ? 1f : 0f).setDuration(on ? 260 : 180);
            anim.setInterpolator(EASE);
            anim.addUpdateListener(a -> { f = (float) a.getAnimatedValue(); float sc = 1f + 0.1f * f; setScaleX(sc); setScaleY(sc); invalidate(); });
            anim.start();
        }

        private static int mix(int a, int b, float t) {
            int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
            int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), d = Ui.dp(80), cx = w / 2, cy = Ui.dp(6) + d / 2, rr = d / 2;
            if (builtD != d) { // rim and shine are lit from above
                rim.setShader(new LinearGradient(0, cy - rr, 0, cy + rr, 0xB3FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
                shine.setShader(new LinearGradient(0, cy - rr, 0, cy, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                builtD = d;
            }
            if (f > 0.01f) { // lift shadow under the focused disc, clipped out of the (translucent) disc itself
                hole.reset();
                hole.addCircle(cx, cy, rr, Path.Direction.CW);
                c.save();
                c.clipOutPath(hole);
                shadow.setShadowLayer(Ui.dp(18), 0, Ui.dp(8), ((int) (0x66 * f)) << 24);
                c.drawCircle(cx, cy, rr - Ui.dp(1), shadow);
                c.restore();
            }
            body.setShader(new LinearGradient(0, cy - rr, 0, cy + rr, mix(0x3DFFFFFF, 0xFFFFFFFF, f), mix(0x14FFFFFF, 0xFFE3E3E8, f), Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rr, body);
            r.set(cx - rr * 0.78f, cy - rr * 0.92f, cx + rr * 0.78f, cy + rr * 0.1f); // inner gloss
            c.drawOval(r, shine);
            c.drawCircle(cx, cy, rr - rim.getStrokeWidth() / 2, rim);
            ic.setColor(mix(0xFFFFFFFF, 0xFF1C1C1E, f));
            Glyphs.draw(c, glyph, ic, cx, cy, Ui.dp(32));
            tp.setTypeface(Typeface.create(f > 0.5f ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            tp.setTextSize(Ui.dp(15));
            tp.setColor(mix(0xE6FFFFFF, 0xFFFFFFFF, f));
            c.drawText(name, cx, cy + rr + Ui.dp(28), tp);
        }
    }
}
