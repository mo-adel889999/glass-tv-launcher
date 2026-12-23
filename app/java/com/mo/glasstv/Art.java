package com.mo.glasstv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.io.InputStream;

/** Bitmap tricks that stand in for real blur on API 28: tiny copies, box blur, color grading. */
final class Art {

    /** In-place box blur on a small ARGB_8888 bitmap. */
    static void boxBlur(Bitmap b, int r, int passes) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h], tmp = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int p = 0; p < passes; p++) {
            pass(px, tmp, w, h, r, true);
            pass(tmp, px, w, h, r, false);
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static void pass(int[] in, int[] out, int w, int h, int r, boolean horiz) {
        int lines = horiz ? h : w, len = horiz ? w : h;
        for (int l = 0; l < lines; l++) {
            for (int i = 0; i < len; i++) {
                int a = 0, rr = 0, g = 0, bb = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int j = Math.min(len - 1, Math.max(0, i + k));
                    int c = in[horiz ? l * w + j : j * w + l];
                    a += c >>> 24; rr += (c >> 16) & 255; g += (c >> 8) & 255; bb += c & 255; n++;
                }
                out[horiz ? l * w + i : i * w + l] = (a / n) << 24 | (rr / n) << 16 | (g / n) << 8 | (bb / n);
            }
        }
    }

    /** Shrink, blur, saturate. Stretching the result back with filtering reads as a heavy blur. */
    static Bitmap soft(Bitmap src, int w, int h, float saturation, float bright) {
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(saturation);
        ColorMatrix sc = new ColorMatrix();
        sc.setScale(bright, bright, bright, 1);
        cm.postConcat(sc);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        c.drawBitmap(src, null, new android.graphics.Rect(0, 0, w, h), p);
        boxBlur(small, 2, 2);
        return small;
    }

    /** Wallpaper washed with an app's color: the "ambient" top shelf for apps without trending art. */
    static Bitmap tint(Bitmap wall, int color) {
        Bitmap out = Bitmap.createBitmap(640, 360, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        c.drawBitmap(wall, null, new android.graphics.Rect(0, 0, 640, 360), new Paint(Paint.FILTER_BITMAP_FLAG));
        Paint p = new Paint();
        p.setColor((color & 0x00FFFFFF) | 0x2E000000);
        c.drawRect(0, 0, 640, 360, p);
        return out;
    }

    static Bitmap softFromDrawable(Drawable d) {
        if (d == null) return null;
        return soft(Apps.render(d, 160, 90), 48, 27, 1.5f, 0.8f);
    }

    static int dominant(Drawable d) {
        if (d == null) return 0xFF3A3A40;
        try {
            Bitmap b = Apps.render(d, 8, 8);
            long r = 0, g = 0, bl = 0, n = 0;
            for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) {
                int c = b.getPixel(x, y);
                if ((c >>> 24) < 128) continue;
                r += (c >> 16) & 255; g += (c >> 8) & 255; bl += c & 255; n++;
            }
            if (n == 0) return 0xFF3A3A40;
            return 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (bl / n);
        } catch (Exception e) { return 0xFF3A3A40; }
    }

    /** Decode a file sampled down to roughly maxW wide, RGB_565 to halve memory. */
    static Bitmap decode(File f, int maxW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = sample(o.outWidth, maxW);
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    static Bitmap decode(InputStream in) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeStream(in, null, o);
    }

    private static int sample(int w, int maxW) {
        int s = 1;
        while (w / (s * 2) >= maxW) s *= 2;
        return s;
    }

    /** Vivid time-of-day grade: more saturation always; dawn rose, sunset amber, night cool but bright. */
    static Bitmap grade(Bitmap src, int hour) {
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(1.35f);
        float[] tint;
        if (hour >= 5 && hour < 8) tint = new float[]{1.08f, 1.0f, 1.0f, 14, 6, 10};
        else if (hour >= 8 && hour < 16) tint = new float[]{1.06f, 1.06f, 1.06f, 4, 4, 4};
        else if (hour >= 16 && hour < 19) tint = new float[]{1.1f, 1.02f, 0.92f, 16, 6, 0};
        else tint = new float[]{0.9f, 0.95f, 1.05f, 0, 4, 18};
        cm.postConcat(new ColorMatrix(new float[]{tint[0], 0, 0, 0, tint[3], 0, tint[1], 0, 0, tint[4], 0, 0, tint[2], 0, tint[5], 0, 0, 0, 1, 0}));
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.RGB_565);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        new Canvas(out).drawBitmap(src, 0, 0, p);
        return out;
    }
}
