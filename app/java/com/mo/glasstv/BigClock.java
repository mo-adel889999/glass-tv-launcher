package com.mo.glasstv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Home-screen clock in the iOS 26/27 lock-screen manner: the date in a calm line, then the time in huge
 * Liquid Glass numerals (the frosted wallpaper seen through the digits, a light gradient and a bright rim,
 * lifted by a soft shadow). Appearance > Clock picks Glass, Solid or Off.
 */
final class BigClock extends View {
    private final TextPaint date = new TextPaint(Paint.ANTI_ALIAS_FLAG), time = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final SimpleDateFormat hm = new SimpleDateFormat("h:mm", Locale.US), day = new SimpleDateFormat("EEEE, d MMMM", Locale.US);
    private String shown = "";
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            String now = hm.format(new Date());
            if (!now.equals(shown)) { shown = now; invalidate(); }
            postDelayed(this, 1000);
        }
    };
    String style = "glass";

    BigClock(Context c) {
        super(c);
        date.setTypeface(Ui.outfit(c.getAssets(), 500));
        date.setTextSize(Ui.dp(21));
        date.setColor(0xF2FFFFFF);
        date.setShadowLayer(Ui.dp(10), 0, Ui.dp(1), 0x66000000);
        time.setTypeface(Ui.outfit(c.getAssets(), 600));
        time.setTextSize(Ui.dp(118));
        time.setLetterSpacing(-0.02f);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (getVisibility() == VISIBLE) post(tick); }
    /** A hidden clock (the Scene home draws its own) does not wake up every second. */
    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (changed != this || !isAttachedToWindow()) return;
        removeCallbacks(tick);
        if (visibility == VISIBLE) post(tick);
    }
    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(tick); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(Ui.dp(460), Math.round(Ui.dp(34) + time.getTextSize() * 0.86f + Ui.dp(16)));
    }

    @Override protected void onDraw(Canvas c) {
        Date now = new Date();
        float x = Ui.dp(4);
        c.drawText(day.format(now), x + Ui.dp(4), Ui.dp(24), date);
        float base = Ui.dp(34) + time.getTextSize() * 0.74f;
        draw(c, this, hm.format(now), x, base, time, "solid".equals(style));
    }

    // ---------------- glass numerals (shared with StandBy) ----------------

    private static final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
            frost = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Matrix m = new Matrix();
    private static final int[] loc = new int[2];
    private static int shaderFor = -1;
    /** How milky the glass is (1 = the lock-screen clock); the Scene clock lowers it so the picture shows through. */
    static float frostScale = 1f;
    /** The Scene clock: the picture shows through nearly untouched. */
    static boolean seeThrough;
    private static final ColorMatrixColorFilter clear;
    private static final android.graphics.ColorFilter lifted;
    static {
        ColorMatrix cm = new ColorMatrix(new float[]{ // lift the wallpaper inside the digits: brighter, a little desaturated
                1.15f, 0, 0, 0, 38, 0, 1.15f, 0, 0, 38, 0, 0, 1.15f, 0, 38, 0, 0, 0, 1, 0});
        glass.setColorFilter(new ColorMatrixColorFilter(cm));
        ColorMatrix cl = new ColorMatrix(new float[]{ // see-through: the picture as it is, barely lifted
                1f, 0, 0, 0, 6, 0, 1f, 0, 0, 6, 0, 0, 1f, 0, 6, 0, 0, 0, 1, 0});
        clear = new ColorMatrixColorFilter(cl);
        lifted = glass.getColorFilter();
        rim.setStyle(Paint.Style.STROKE);
    }

    /**
     * Draw text as Liquid Glass at (x, baseline) with p's typeface/size. solid = plain white with the same shadow
     * (for photos and when Glass is off). Must run on the main thread (shared paints).
     */
    static void draw(Canvas c, View host, String s, float x, float baseline, TextPaint p, boolean solid) {
        float size = p.getTextSize(), top = baseline - size * 0.74f;
        for (Paint q : new Paint[]{shadow, glass, frost, rim}) {
            q.setTypeface(p.getTypeface());
            q.setTextSize(size);
            q.setLetterSpacing(p.getLetterSpacing());
        }
        Bitmap bl = Glass.blur;
        // brighter wallpaper behind the digits = a deeper shadow and more frost, so glass never washes out
        float lum = solid || bl == null ? 0.3f : luminanceBehind(host, bl);
        float k = Math.max(0f, Math.min(1f, (lum - 0.25f) / 0.4f));
        shadow.setColor(0x2E000000);
        shadow.setShadowLayer(size * (0.16f + 0.06f * k), 0, size * 0.035f, Math.round(0x59 + 0x40 * k) << 24);
        c.drawText(s, x, baseline, shadow);
        if (solid || bl == null || (!Glass.enabled && !seeThrough)) { // the Scene clock is one cheap draw: it stays glass even with Glass effects off
            frost.setShader(null);
            frost.setColor(0xF7FFFFFF);
            c.drawText(s, x, baseline, frost);
            return;
        }
        if (shaderFor != Glass.version) {
            glass.setShader(new BitmapShader(bl, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            shaderFor = Glass.version;
        }
        host.getLocationOnScreen(loc);
        m.setScale(Ui.screenW / (float) Glass.BW, Ui.screenH / (float) Glass.BH);
        m.postTranslate(-loc[0], -loc[1]);
        glass.getShader().setLocalMatrix(m);
        glass.setColorFilter(seeThrough ? clear : lifted);
        c.drawText(s, x, baseline, glass);
        frost.setColor(0xFFFFFFFF);
        frost.setShader(new LinearGradient(0, top, 0, baseline, Math.round((0x9E + 0x30 * k) * frostScale) << 24 | 0xFFFFFF,
                Math.round((0x47 + 0x38 * k) * frostScale) << 24 | 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawText(s, x, baseline, frost);
        rim.setStrokeWidth(Math.max(1.5f, size * 0.012f));
        rim.setShader(new LinearGradient(0, top, 0, baseline, 0xF2FFFFFF, 0x33FFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(outline(s, x, baseline, rim), rim);
    }

    /** Mean relative luminance of the blurred wallpaper under the host view. */
    private static float luminanceBehind(View host, Bitmap bl) {
        host.getLocationOnScreen(loc);
        int x0 = Math.max(0, loc[0] * Glass.BW / Ui.screenW), y0 = Math.max(0, loc[1] * Glass.BH / Ui.screenH);
        int x1 = Math.min(Glass.BW, (loc[0] + host.getWidth()) * Glass.BW / Ui.screenW + 1), y1 = Math.min(Glass.BH, (loc[1] + host.getHeight()) * Glass.BH / Ui.screenH + 1);
        if (x1 <= x0 || y1 <= y0) return 0.3f;
        double sum = 0;
        int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            int p = bl.getPixel(x, y);
            sum += (0.2126 * ((p >> 16) & 255) + 0.7152 * ((p >> 8) & 255) + 0.0722 * (p & 255)) / 255.0;
            n++;
        }
        return (float) (sum / n);
    }

    private static final android.graphics.Path raw = new android.graphics.Path(), merged = new android.graphics.Path(), none = new android.graphics.Path();
    private static String outlineKey = "";

    /** Glyph outline with overlapping contours merged (Outfit's "4" is built from overlapping shapes), so the rim has no seams. */
    private static android.graphics.Path outline(String s, float x, float baseline, Paint p) {
        String key = s + "|" + x + "|" + baseline + "|" + p.getTextSize() + "|" + p.getTypeface();
        if (!key.equals(outlineKey)) {
            raw.reset();
            p.getTextPath(s, 0, s.length(), x, baseline, raw);
            merged.reset();
            if (!merged.op(raw, none, android.graphics.Path.Op.UNION)) merged.set(raw);
            outlineKey = key;
        }
        return merged;
    }
}
