package com.mo.glasstv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Full-bleed top-shelf background with crossfade.
 * Fill-rate is the bottleneck on the MiBox's Mali-450 GPU, so the legibility shades are baked
 * into each image once (off the main thread) and a frame draws a single opaque bitmap,
 * or two only while crossfading.
 */
final class HeroView extends View {
    private static final int BW = 1280, BH = 720;
    private Bitmap cur, next;
    private Bitmap pendingSrc;
    private float fade = 1f;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint();
    private final Matrix mx = new Matrix();
    private ValueAnimator anim;
    private final java.util.WeakHashMap<Bitmap, Bitmap> baked = new java.util.WeakHashMap<>();
    float shade = 1f; // 1 = home, higher = darker for the APPS grid / second row

    HeroView(Context c) { super(c); }

    void show(Bitmap src) {
        if (src == null || src == pendingSrc) return;
        pendingSrc = src;
        Glass.setSourceAsync(src);
        Bitmap ready = baked.get(src);
        if (ready != null) { crossfade(ready); return; }
        Ui.io.execute(() -> {
            Bitmap b = bake(src);
            post(() -> {
                baked.put(src, b);
                if (pendingSrc == src) crossfade(b);
            });
        });
    }

    private void crossfade(Bitmap b) {
        if (b == next || (next == null && b == cur)) return;
        if (next != null) cur = next;
        next = b;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0, 1).setDuration(cur == null ? 1 : 300); // two full-screen images while it runs: keep it short (the Mali-450 pays for every pass)
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> { fade = (float) a.getAnimatedValue(); invalidate(); });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (next != null) { cur = next; next = null; fade = 1; invalidate(); }
            }
        });
        anim.start();
    }

    /** Scale-to-cover and burn in the top/left/bottom shades once. */
    private static Bitmap bake(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(BW, BH, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        float s = Math.max(BW / (float) src.getWidth(), BH / (float) src.getHeight());
        int dw = Math.round(src.getWidth() * s), dh = Math.round(src.getHeight() * s);
        c.drawBitmap(src, null, new Rect((BW - dw) / 2, (BH - dh) / 2, (BW + dw) / 2, (BH + dh) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        shades(c, BW, BH);
        return out;
    }

    /** The top, left and bottom legibility shades plus the wallpaper dim, burned into a picture of this size. */
    static void shades(Canvas c, int w, int h) {
        Paint p = new Paint(Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(0, 0, w * 0.4f, 0, 0x2E000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.26f, 0x59000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new LinearGradient(0, h * 0.5f, 0, h, 0x00000000, 0xB8000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        if (scrim > 0) c.drawColor(Math.min(200, scrim * 255 / 100) << 24); // Appearance > wallpaper dim
    }

    static int scrim; // percent

    /** Re-bake the current picture (after the scrim setting changes). */
    void refresh() {
        baked.clear();
        Bitmap s = pendingSrc;
        pendingSrc = null;
        show(s);
    }

    boolean hasPicture() { return pendingSrc != null; }

    /** Kept for call sites; parallax drift was removed because every step repainted the full screen. */
    void driftTo(float f) { }

    void setShade(float s) {
        if (s == shade) return;
        shade = s;
        dim.setColor(((int) Math.min(200, Math.max(0, (s - 1f) * 255))) << 24);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (cur == null && next == null) { c.drawColor(0xFF0B0B10); return; }
        mx.setScale(w / (float) BW, h / (float) BH);
        if (cur != null && (next == null || fade < 1f)) { bmp.setAlpha(255); c.drawBitmap(cur, mx, bmp); }
        if (next != null) { bmp.setAlpha((int) (255 * fade)); c.drawBitmap(next, mx, bmp); }
        if (shade > 1f) c.drawRect(0, 0, w, h, dim);
    }
}
