package com.mo.glasstv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The "Scene" home (after couch-tv, MIT): a landscape photo fills the screen, the date and weather sit high in
 * the middle, a huge glass clock stands behind the scenery, and a transparent cut-out of the peaks, trees and
 * hills is drawn over the digits so the landscape overlaps them. Seventy scenes take turns every 20 s. The photos
 * are Unsplash-licensed landscapes with generated horizon cut-outs (assets/scenes, see CREDITS.md).
 */
final class Scene {
    /** id, has foreground cut-out, clock centre y (share of height), clock size (share of height), date y (share). */
    static final Object[][] ALL = {
            {"s01", true, 0.367f, 0.37f, 0.09f},
            {"s02", true, 0.367f, 0.37f, 0.09f},
            {"s03", true, 0.307f, 0.37f, 0.09f},
            {"s04", true, 0.367f, 0.37f, 0.09f},
            {"s05", true, 0.307f, 0.37f, 0.09f},
            {"s06", true, 0.367f, 0.37f, 0.09f},
            {"s07", true, 0.350f, 0.37f, 0.09f},
            {"s08", true, 0.367f, 0.37f, 0.09f},
            {"s09", true, 0.367f, 0.37f, 0.09f},
            {"s10", true, 0.307f, 0.37f, 0.09f},
            {"s11", true, 0.307f, 0.37f, 0.09f},
            {"s12", true, 0.307f, 0.37f, 0.09f},
            {"s13", true, 0.307f, 0.37f, 0.09f},
            {"s14", true, 0.307f, 0.37f, 0.09f},
            {"s15", true, 0.307f, 0.37f, 0.09f},
            {"s16", true, 0.320f, 0.37f, 0.09f},
            {"s17", true, 0.367f, 0.37f, 0.09f},
            {"s18", true, 0.307f, 0.37f, 0.09f},
            {"s19", true, 0.307f, 0.37f, 0.09f},
            {"s20", true, 0.367f, 0.37f, 0.09f},
            {"s21", true, 0.367f, 0.37f, 0.09f},
            {"s22", true, 0.328f, 0.37f, 0.09f},
            {"s23", true, 0.357f, 0.37f, 0.09f},
            {"s24", true, 0.307f, 0.37f, 0.09f},
            {"s25", true, 0.367f, 0.37f, 0.09f},
            {"s26", true, 0.307f, 0.37f, 0.09f},
            {"s27", true, 0.367f, 0.37f, 0.09f},
            {"s28", true, 0.347f, 0.37f, 0.09f},
            {"s29", true, 0.307f, 0.37f, 0.09f},
            {"s30", true, 0.307f, 0.37f, 0.09f},
            {"s31", true, 0.324f, 0.37f, 0.09f},
            {"s32", true, 0.336f, 0.37f, 0.09f},
            {"s33", true, 0.307f, 0.37f, 0.09f},
            {"s34", true, 0.307f, 0.37f, 0.09f},
            {"s35", true, 0.367f, 0.37f, 0.09f},
            {"s36", true, 0.367f, 0.37f, 0.09f},
            {"s37", true, 0.307f, 0.37f, 0.09f},
            {"s38", true, 0.367f, 0.37f, 0.09f},
            {"s39", true, 0.307f, 0.37f, 0.09f},
            {"s40", true, 0.367f, 0.37f, 0.09f},
            {"s41", true, 0.311f, 0.37f, 0.09f},
            {"s42", true, 0.367f, 0.37f, 0.09f},
            {"s43", true, 0.307f, 0.37f, 0.09f},
            {"s44", true, 0.341f, 0.37f, 0.09f},
            {"s45", true, 0.367f, 0.37f, 0.09f},
            {"s46", true, 0.347f, 0.37f, 0.09f},
            {"s47", true, 0.367f, 0.37f, 0.09f},
            {"s48", true, 0.307f, 0.37f, 0.09f},
            {"s49", true, 0.367f, 0.37f, 0.09f},
            {"s50", true, 0.367f, 0.37f, 0.09f},
            {"s51", true, 0.367f, 0.37f, 0.09f},
            {"s52", true, 0.367f, 0.37f, 0.09f},
            {"s53", true, 0.307f, 0.37f, 0.09f},
            {"s54", true, 0.367f, 0.37f, 0.09f},
            {"s55", true, 0.367f, 0.37f, 0.09f},
            {"s56", true, 0.367f, 0.37f, 0.09f},
            {"s57", true, 0.366f, 0.37f, 0.09f},
            {"s58", true, 0.367f, 0.37f, 0.09f},
            {"s59", true, 0.367f, 0.37f, 0.09f},
            {"s60", true, 0.367f, 0.37f, 0.09f},
            {"s61", true, 0.307f, 0.37f, 0.09f},
            {"s62", true, 0.367f, 0.37f, 0.09f},
            {"s63", true, 0.307f, 0.37f, 0.09f},
            {"s64", true, 0.324f, 0.37f, 0.09f},
            {"s65", true, 0.367f, 0.37f, 0.09f},
            {"s66", true, 0.367f, 0.37f, 0.09f},
            {"s67", true, 0.367f, 0.37f, 0.09f},
            {"s68", true, 0.367f, 0.37f, 0.09f},
            {"s69", true, 0.367f, 0.37f, 0.09f},
            {"s70", true, 0.367f, 0.37f, 0.09f},
    };
    /** Decoded scenes, newest last; only the latest scene stays (whoever is drawing keeps its own reference). Never recycled. */
    private static final java.util.Map<String, Bitmap> cache = new java.util.LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Bitmap> e) { return size() > 2; } // one scene: its photo and its cut-out
    };

    /** The scene for this moment when each one stays {@code every} ms; 0 = always the first one. */
    static int index(long now, long every) { return every <= 0 ? 0 : (int) ((now / every) % ALL.length); }

    static String id(int i) { return (String) ALL[i][0]; }

    /** Background photo, scaled to the screen; cached (1920x1080 RGB_565 images, ~4 MB each). */
    static synchronized Bitmap background(Context c, int i) { return load(c, id(i) + ".jpg", Bitmap.Config.RGB_565); }

    /** The cut-out in front of the sky, or null when the scene has none. */
    static synchronized Bitmap foreground(Context c, int i) {
        if (!(Boolean) ALL[i][1]) return null;
        return load(c, id(i) + "-fg.webp", Bitmap.Config.ARGB_8888);
    }

    /** The photo only if it is already decoded (never loads on the UI thread). */
    static synchronized Bitmap cached(int i) { return i < 0 ? null : cache.get(id(i) + ".jpg"); }

    private static Bitmap load(Context c, String name, Bitmap.Config cfg) {
        Bitmap b = cache.get(name);
        if (b != null) return b;
        try (java.io.InputStream in = c.getAssets().open("scenes/" + name)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = cfg;
            Bitmap raw = BitmapFactory.decodeStream(in, null, o);
            if (raw == null) return null;
            if (raw.getWidth() != Ui.screenW || raw.getHeight() != Ui.screenH) {
                Bitmap s = Bitmap.createScaledBitmap(raw, Ui.screenW, Ui.screenH, true);
                if (s != raw) raw.recycle();
                raw = s;
            }
            cache.put(name, raw);
            return raw;
        } catch (Exception e) { return null; }
    }

    /** Another app is in front: the decoded photos (about 12 MB a scene) are only needed to draw the next picture. */
    static synchronized void release() { cache.clear(); }

    /**
     * Everything the scene draws over the photo: date and weather line, the next prayer, the glass clock, then
     * the cut-out on top so the scenery overlaps the digits, then a shade for the rows below.
     * An instance belongs to one thread at a time (its paints and paths are reused).
     */
    private static final class Painter {
        private final TextPaint date = new TextPaint(Paint.ANTI_ALIAS_FLAG), small = new TextPaint(Paint.ANTI_ALIAS_FLAG), time = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG), scrim = new Paint(Paint.DITHER_FLAG);
        private final SimpleDateFormat hm = new SimpleDateFormat("h:mm", Locale.US), day = new SimpleDateFormat("EEEE d MMMM", Locale.US);
        private final Rect dst = new Rect();
        private final Numerals numerals = new Numerals();
        private final Matrix lensMx = new Matrix();
        private int scrimH;

        Painter(Context c) {
            date.setTypeface(Ui.outfit(c.getAssets(), 500));
            date.setTextSize(Ui.dp(22));
            date.setColor(0xFFFFFFFF);
            date.setTextAlign(Paint.Align.CENTER);
            date.setShadowLayer(Ui.dp(12), 0, Ui.dp(1), 0x59000000);
            small.setTypeface(Ui.font);
            small.setTextSize(Ui.dp(15));
            small.setColor(0xD9FFFFFF);
            small.setTextAlign(Paint.Align.CENTER);
            small.setShadowLayer(Ui.dp(10), 0, Ui.dp(1), 0x59000000);
            time.setTypeface(Ui.outfit(c.getAssets(), 800)); // very bold: the glass has room to show the picture through it
            time.setLetterSpacing(-0.04f);
            time.setTextAlign(Paint.Align.CENTER);
        }

        /** @param photo the scene's photo, or null over a wallpaper (then {@code host} places the frosted digits) */
        void draw(Canvas c, View host, int w, int h, int index, Bitmap photo, Bitmap fg, Date now, String pr) {
            boolean scene = index >= 0;
            Object[] s = scene ? ALL[index] : null;
            // the clock's box stays under about 30% of the screen: digits ~0.3 of the height, ~0.55 of the width
            float cy = scene ? h * (Float) s[2] : h * 0.36f, size = scene ? h * (Float) s[3] : h * 0.40f, dy = scene ? h * (Float) s[4] : h * 0.115f;
            // date and weather in one line, the next prayer under it
            String wx = Weather.line == null ? "" : Weather.line;
            c.drawText(day.format(now) + (wx.isEmpty() ? "" : "   " + wx), w / 2f, dy, date);
            if (!pr.isEmpty()) c.drawText(pr, w / 2f, dy + Ui.dp(26), small);
            // glass numerals, centred on the scene's clock line
            time.setTextSize(size);
            String hmTxt = hm.format(now);
            float tw = time.measureText(hmTxt);
            float base = cy + size * 0.36f, gx = (w - tw) / 2f;
            if (photo != null) {
                lensMx.setScale(1.07f, 1.07f, w / 2f, cy);
                numerals.draw(c, time, hmTxt, gx, base, size, tw, photo, lensMx);
            } else {
                time.setTextAlign(Paint.Align.LEFT);
                BigClock.frostScale = 0.3f;
                BigClock.seeThrough = true;
                BigClock.draw(c, host, hmTxt, gx, base, time, false);
                BigClock.seeThrough = false;
                BigClock.frostScale = 1f;
                time.setTextAlign(Paint.Align.CENTER);
            }
            dst.set(0, 0, w, h);
            if (scene && fg != null) c.drawBitmap(fg, null, dst, bmp); // the scenery in front of the clock
            if (scrimH != h) { scrimH = h; scrim.setShader(new LinearGradient(0, h * 0.55f, 0, h, 0x00000000, 0x99000000, Shader.TileMode.CLAMP)); }
            c.drawRect(0, 0, w, h, scrim);
        }
    }

    /**
     * The Scene home's picture. Fill rate is what the MiBox's Mali-450 runs out of, so with a scene photo the whole
     * stack (photo, shades, date, glass clock, cut-out) is painted once into a single opaque bitmap off the main
     * thread, and a frame of the home draws just that instead of two blended full-screen layers. It is painted again
     * only when something in it changes: the minute, the scene, the weather or the dim setting. Over a wallpaper
     * (index below 0) it still draws live, transparent, in its own layer.
     * Idea of baking the static scene: techgenius1/tvOS-Launcher (Apache 2.0); no code was copied.
     */
    static final class SceneView extends View {
        private static final long FADE_MS = 300;
        private static Painter offscreen; // shared by the background bakes, guarded by the class lock
        private final Painter live;
        private final Paint pic = new Paint();
        private int index = -1;
        private Bitmap front, back, spare; // shown, fading out, free to paint into
        private String frontKey = "", wantedKey = "", minute = "";
        private int frontIndex = -1;
        private float fade = 1f;
        private boolean baking, covered;
        private android.animation.ValueAnimator anim;
        private final SimpleDateFormat hm = new SimpleDateFormat("h:mm", Locale.US);
        /** Runs when the first opaque picture is up: whatever is behind this view no longer needs drawing. */
        Runnable onOpaque;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                String now = hm.format(new Date());
                if (!now.equals(minute)) { minute = now; refresh(); }
                postDelayed(this, 1000);
            }
        };

        SceneView(Context c) {
            super(c);
            live = new Painter(c);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            Glass.register(this); // redraw when the blurred picture arrives, else the clock stays on the solid fallback
        }

        /** Scene {@code i}, or -2 for the clock alone over a wallpaper. */
        void show(int i) {
            index = i;
            if (i < 0 && front != null) { // back to live drawing
                if (anim != null) anim.cancel();
                front = back = spare = null;
                frontKey = wantedKey = "";
                frontIndex = -1;
                setLayerType(LAYER_TYPE_HARDWARE, null);
            }
            refresh();
        }

        boolean opaque() { return front != null; }

        /** StandBy is on top: no painting underneath it. */
        void covered(boolean on) { if (covered != on) { covered = on; if (!on) refresh(); } }

        @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); if (v == VISIBLE && index >= 0) refresh(); }

        /** Another app is in front: only the picture on screen stays. */
        void trim() { spare = null; }

        /** Paint again if anything in the picture changed. */
        void refresh() {
            if (index < 0) { invalidate(); return; }
            if (covered || getVisibility() != VISIBLE || getWindowVisibility() != VISIBLE) return; // nobody sees it: catch up on return
            wantedKey = index + "|" + hm.format(new Date()) + "|" + Weather.line + "|" + prayerLine(getContext()) + "|" + HeroView.scrim;
            if (baking || wantedKey.equals(frontKey)) return;
            baking = true;
            final int i = index, w = Ui.screenW, h = Ui.screenH;
            final String key = wantedKey, pr = prayerLine(getContext());
            final Bitmap into = spare;
            spare = null;
            final Context app = getContext().getApplicationContext();
            Ui.io.execute(() -> {
                Bitmap done = null;
                try { done = bake(app, i, w, h, pr, into); } catch (Throwable t) { android.util.Log.w("GlassScene", "bake failed", t); }
                final Bitmap b = done;
                Ui.post(() -> {
                    baking = false;
                    if (b == null || index < 0) return; // failed: the next minute or scene tries again
                    swap(b, i, key);
                    if (!wantedKey.equals(key)) refresh(); // changed while painting
                });
            });
        }

        private static Bitmap bake(Context c, int i, int w, int h, String pr, Bitmap into) {
            Bitmap photo = background(c, i), fg = foreground(c, i);
            if (photo == null) return null;
            Bitmap out = into != null && into.getWidth() == w && into.getHeight() == h ? into : Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            synchronized (SceneView.class) {
                if (offscreen == null) offscreen = new Painter(c);
                Canvas cv = new Canvas(out);
                cv.drawBitmap(photo, null, new Rect(0, 0, w, h), offscreen.bmp);
                HeroView.shades(cv, w, h);
                offscreen.draw(cv, null, w, h, i, photo, fg, new Date(), pr);
            }
            return out;
        }

        private void swap(Bitmap b, int i, String key) {
            if (anim != null) anim.cancel();
            boolean first = front == null, cross = !first && i != frontIndex && isShown();
            if (cross) back = front; else spare = front;
            front = b;
            frontKey = key;
            frontIndex = i;
            fade = cross ? 0f : 1f;
            if (first) { setLayerType(LAYER_TYPE_NONE, null); if (onOpaque != null) onOpaque.run(); }
            invalidate();
            if (!cross) return;
            anim = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(FADE_MS); // two pictures while it runs: keep it short
            anim.addUpdateListener(a -> { fade = (float) a.getAnimatedValue(); invalidate(); });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { fade = 1f; spare = back; back = null; invalidate(); }
            });
            anim.start();
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(tick); }

        @Override protected void onDraw(Canvas c) {
            if (front == null) {
                if (index < 0) live.draw(c, this, getWidth(), getHeight(), index, null, null, new Date(), prayerLine(getContext()));
                return; // a scene still being painted: whatever is behind shows for that moment
            }
            if (back != null && fade < 1f) { pic.setAlpha(255); c.drawBitmap(back, 0, 0, pic); }
            pic.setAlpha(Math.round(255 * fade));
            c.drawBitmap(front, 0, 0, pic);
        }
    }

    private static String prayerLine(Context c) {
        try {
            Prefs p = Prefs.get(c);
            if (!p.bool("prayer", true)) return "";
            int[] n = Prayer.next(p);
            String nm = Hijri.name(n[0]);
            if (n[0] == 4 && Hijri.ramadan(p)) nm = "الإفطار";
            int hh = n[2] / 60, mm = n[2] % 60;
            String hmTxt = Prayer.fmt(n[1]);
            return nm + "  " + hmTxt.substring(0, hmTxt.indexOf(' ')) + "   ·   in " + (hh > 0 ? hh + " h " : "") + mm + " m";
        } catch (Exception e) { return ""; }
    }

    /**
     * iOS lock-screen numerals: the sharp photo through the digits, veiled toward white at the bottom, a soft wide
     * shadow for legibility, no outline. Shared by the Scene home, StandBy and the screensaver.
     */
    static final class Numerals {
        private final Path raw = new Path(), glyph = new Path(), none = new Path();
        private final Paint lens = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), veil = new Paint(Paint.ANTI_ALIAS_FLAG),
                edge = new Paint(Paint.ANTI_ALIAS_FLAG), inner = new Paint(Paint.ANTI_ALIAS_FLAG), sheen = new Paint(Paint.ANTI_ALIAS_FLAG),
                drop = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String glyphKey = "";
        private Bitmap lensFor;

        /**
         * iOS lock-screen numerals: the sharp photo through the digits, veiled toward white at the bottom, no edges.
         */
        void draw(Canvas c, TextPaint time, String txt, float x, float base, float size, float tw, Bitmap photo, Matrix lensMx) {
            String key = txt + "|" + base + "|" + size; // the outline is built once at x = 0; the canvas moves it
            if (!key.equals(glyphKey)) {
                raw.reset();
                time.setTextAlign(Paint.Align.LEFT);
                time.getTextPath(txt, 0, txt.length(), 0, base, raw);
                time.setTextAlign(Paint.Align.CENTER);
                glyph.reset();
                if (!glyph.op(raw, none, Path.Op.UNION)) glyph.set(raw);
                glyphKey = key;
                veil.setShader(new LinearGradient(0, base - size * 0.74f, 0, base, 0x5CFFFFFF, 0xD2FFFFFF, Shader.TileMode.CLAMP));
            }
            float top = base - size * 0.74f;
            c.save();
            c.translate(x, 0);
            lensMx.postTranslate(-x, 0);
            // 1. a soft, wide shadow so the glass stays readable on any sky (no outline)
            drop.setStyle(Paint.Style.FILL);
            drop.setColor(0x1A000000);
            drop.setShadowLayer(size * 0.10f, 0, size * 0.03f, 0x50000000);
            c.drawPath(glyph, drop);
            // 2. the lens: the sharp photo, magnified about the clock's centre and drifting against the picture
            if (lensFor != photo) {
                lens.setShader(new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(1.3f);
                ColorMatrix lift = new ColorMatrix(new float[]{1.04f, 0, 0, 0, 14, 0, 1.04f, 0, 0, 14, 0, 0, 1.04f, 0, 14, 0, 0, 0, 1, 0});
                cm.postConcat(lift);
                lens.setColorFilter(new ColorMatrixColorFilter(cm));
                lensFor = photo;
            }
            lens.getShader().setLocalMatrix(lensMx);
            c.drawPath(glyph, lens);
            // 3. veil: the picture's colour at the top, melting into creamy white toward the baseline; no outline, no shadow
            veil.setStyle(Paint.Style.FILL);
            c.drawPath(glyph, veil);
            c.restore();
        }

    }

    /**
     * A full-screen scene for StandBy and the screensaver: the photo, a centred glass clock and the horizon cut-out in
     * front of it. The three layers drift by different amounts (slowly, back and forth) for the depth effect, and the
     * scenes crossfade every {@code hold} ms.
     */
    static final class Stage extends View {
        private final long hold;
        private final Numerals numerals = new Numerals();
        private final TextPaint time = new TextPaint(Paint.ANTI_ALIAS_FLAG), date = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Matrix mx = new Matrix(), lensMx = new Matrix();
        private final SimpleDateFormat hm = new SimpleDateFormat("h:mm", Locale.US), day = new SimpleDateFormat("EEEE, d MMMM", Locale.US);
        private int idx, prevIdx = -1;
        private Bitmap bg, fg, pbg, pfg;
        private long since;
        private boolean loading;
        private static final long FADE = 1800;
        private final Runnable frame = new Runnable() {
            @Override public void run() {
                if (!isShown()) { postDelayed(this, 500); return; }
                invalidate();
                postDelayed(this, 33); // ~30 fps is plenty for a slow drift
            }
        };

        Stage(Context c, long holdMs) {
            super(c);
            hold = holdMs;
            idx = (int) (Math.random() * ALL.length);
            time.setTypeface(Ui.outfit(c.getAssets(), 800));
            time.setLetterSpacing(-0.04f);
            date.setTypeface(Ui.outfit(c.getAssets(), 500));
            date.setTextSize(Ui.dp(22));
            date.setColor(0xFFFFFFFF);
            date.setTextAlign(Paint.Align.CENTER);
            date.setShadowLayer(Ui.dp(12), 0, Ui.dp(1), 0x59000000);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(frame); load(idx, true); }
        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(frame); }

        private void load(int i, boolean first) {
            if (loading) return;
            loading = true;
            Ui.io.execute(() -> {
                Bitmap b = background(getContext(), i), f = foreground(getContext(), i);
                Ui.post(() -> {
                    loading = false;
                    if (b == null) return;
                    if (!first) { pbg = bg; pfg = fg; prevIdx = idx; }
                    idx = i; bg = b; fg = f; since = System.currentTimeMillis();
                });
            });
        }

        private void layer(Canvas c, Bitmap b, float shift, float alpha) {
            int w = getWidth(), h = getHeight();
            float s = 1.07f; // overscan so the drift never shows an edge
            mx.setScale(w * s / b.getWidth(), h * s / b.getHeight());
            mx.postTranslate(-w * (s - 1) / 2f + shift, -h * (s - 1) / 2f);
            bmp.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, alpha))));
            c.drawBitmap(b, mx, bmp);
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(0xFF000000);
            if (bg == null) return;
            long now = System.currentTimeMillis(), t = now - since;
            if (t > hold && !loading) load((idx + 1) % ALL.length, false);
            float fade = Math.min(1f, t / (float) FADE), k = Ui.screenW / 1920f;
            float ph = (float) Math.sin(now * 2 * Math.PI / 30000.0); // one slow sway every 30 s
            float sBg = ph * 14 * k, sClock = 0f, sFg = ph * 60 * k;
            int w = getWidth(), h = getHeight();
            boolean mix = fade < 1f && pbg != null;
            if (mix) layer(c, pbg, sBg, 1f);
            layer(c, bg, sBg, mix ? fade : 1f);
            // the clock sits on the current scene's line (blended from the previous one while fading)
            Object[] s = ALL[idx], p = mix && prevIdx >= 0 ? ALL[prevIdx] : s;
            float cy = h * (lerp((Float) p[2], (Float) s[2], fade)), size = h * (lerp((Float) p[3], (Float) s[3], fade));
            float dy = h * (lerp((Float) p[4], (Float) s[4], fade));
            String txt = hm.format(new Date(now));
            time.setTextSize(size);
            float tw = time.measureText(txt), base = cy + size * 0.36f, gx = (w - tw) / 2f + sClock;
            c.drawText(day.format(new Date(now)), w / 2f + sClock, dy, date);
            // the glass looks through to the photo as it really sits, a touch magnified
            float sc = 1.07f;
            lensMx.setScale(w * sc / bg.getWidth(), h * sc / bg.getHeight());
            lensMx.postTranslate(-w * (sc - 1) / 2f + sBg, -h * (sc - 1) / 2f);
            lensMx.postScale(1.03f, 1.03f, w / 2f + sClock, cy);
            numerals.draw(c, time, txt, gx, base, size, tw, bg, lensMx);
            if (mix && pfg != null) layer(c, pfg, sFg, 1f);
            if (fg != null) layer(c, fg, sFg, mix ? fade : 1f);
        }

        private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    }
}
