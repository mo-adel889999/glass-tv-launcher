package com.mo.glasstv;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Fake frosted glass without RenderEffect (API 28): one tiny pre-blurred copy of the hero,
 * sampled by every panel at its own screen position. Technique adapted from
 * B0redDev/glass-launcher (MIT) and Kevsosmooth/glass-launcher (MIT).
 */
final class Glass {
    static final int BW = 96, BH = 54;
    static volatile Bitmap blur;
    static int version;
    static boolean enabled = true;
    private static final List<WeakReference<View>> hosts = new ArrayList<>();

    /** Off the main thread: scaling a 1280x720 picture and blurring it took a frame or two of UI time per change. */
    static void setSourceAsync(Bitmap src) {
        if (src == null) return;
        Ui.io.execute(() -> {
            Bitmap small = blurred(src);
            Ui.post(() -> { blur = small; version++; invalidateAll(); });
        });
    }

    static void setSource(Bitmap src) {
        if (src == null) return;
        blur = blurred(src);
        version++;
        invalidateAll();
    }

    private static Bitmap blurred(Bitmap src) {
        Bitmap small = Bitmap.createBitmap(BW, BH, Bitmap.Config.ARGB_8888);
        // Liquid Glass reads saturated: boost color a little before blurring
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setSaturation(1.4f);
        p.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        new Canvas(small).drawBitmap(src, null, new Rect(0, 0, BW, BH), p);
        Art.boxBlur(small, 2, 3);
        return small;
    }

    static void register(View v) { hosts.add(new WeakReference<>(v)); }

    static void invalidateAll() {
        for (Iterator<WeakReference<View>> it = hosts.iterator(); it.hasNext(); ) {
            View v = it.next().get();
            if (v == null) it.remove(); else v.invalidate();
        }
    }

    /** Drawable that paints the glass behind its host view. */
    static final class Pane extends Drawable {
        private final View host;
        private final boolean pill;
        private final float radius;
        int tint = 0x1FFFFFFF;
        int solid = 0xF0262629;
        boolean noBlur; // over another app the wallpaper blur would not match what is behind: plain smoked glass
        private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final int[] loc = new int[2];
        private final RectF r = new RectF();
        private int shaderVersion = -1, rimH = -1;

        Pane(View host, boolean pill, float radiusDp) {
            this.host = host;
            this.pill = pill;
            this.radius = Ui.dp(radiusDp);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, Ui.dp(1)));
            register(host);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            r.set(b);
            float rad = pill ? b.height() / 2f : radius;
            Bitmap bl = blur;
            if (enabled && bl != null && !noBlur) {
                if (shaderVersion != version) {
                    shaderPaint.setShader(new BitmapShader(bl, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                    shaderVersion = version;
                }
                host.getLocationOnScreen(loc);
                m.setScale(Ui.screenW / (float) BW, Ui.screenH / (float) BH);
                m.postTranslate(-loc[0], -loc[1]);
                shaderPaint.getShader().setLocalMatrix(m);
                c.drawRoundRect(r, rad, rad, shaderPaint);
                fill.setColor(tint);
            } else fill.setColor(solid);
            c.drawRoundRect(r, rad, rad, fill);
            if (rimH != b.height()) {
                rim.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0x99FFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
                gloss.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * 0.5f, 0x24FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                rimH = b.height();
            }
            if (enabled) c.drawRoundRect(r, rad, rad, gloss);
            r.inset(rim.getStrokeWidth() / 2, rim.getStrokeWidth() / 2);
            c.drawRoundRect(r, rad, rad, rim);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
