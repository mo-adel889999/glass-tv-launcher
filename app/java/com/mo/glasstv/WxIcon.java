package com.mo.glasstv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Colour weather icons in the Apple Weather spirit: yellow sun, white clouds, blue rain. Drawn, not bitmaps. */
final class WxIcon {
    private static final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path path = new Path();
    private static final RectF r = new RectF();

    /** size = icon box in px, centred on (cx, cy). */
    static void draw(Canvas c, int code, boolean day, float cx, float cy, float size) {
        float u = size / 24f;
        c.save();
        c.translate(cx - 12 * u, cy - 12 * u);
        c.scale(u, u);
        p.setStyle(Paint.Style.FILL);
        if (code == 0) { if (day) sun(c, 12, 12, 5.2f); else moon(c, 12, 12, 7f); }
        else if (code <= 2) { if (day) sun(c, 15.5f, 8, 4f); else moon(c, 15.5f, 8, 5f); cloud(c, 10.5f, 15, 0.82f, 0xFFF2F4F8); }
        else if (code == 3) { cloud(c, 15, 10.5f, 0.6f, 0xFFB8BEC9); cloud(c, 11, 14.5f, 0.85f, 0xFFF2F4F8); }
        else if (code <= 48) { cloud(c, 12, 10, 0.8f, 0xFFD5DAE2); fog(c); }
        else if (code <= 67 || (code >= 80 && code <= 82)) { cloud(c, 12, 10, 0.85f, 0xFFE6E9EF); rain(c); }
        else if (code <= 77 || code == 85 || code == 86) { cloud(c, 12, 10, 0.85f, 0xFFE6E9EF); snow(c); }
        else { cloud(c, 12, 10, 0.85f, 0xFFC9CED8); bolt(c); }
        c.restore();
    }

    private static void sun(Canvas c, float x, float y, float rad) {
        p.setColor(0xFFFFD60A);
        c.drawCircle(x, y, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            c.drawLine(x + (float) Math.cos(a) * (rad + 1.8f), y + (float) Math.sin(a) * (rad + 1.8f),
                    x + (float) Math.cos(a) * (rad + 3.6f), y + (float) Math.sin(a) * (rad + 3.6f), p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static void moon(Canvas c, float x, float y, float rad) {
        path.reset();
        path.addCircle(x, y, rad, Path.Direction.CW);
        Path cut = new Path();
        cut.addCircle(x + rad * 0.55f, y - rad * 0.35f, rad * 0.85f, Path.Direction.CW);
        path.op(cut, Path.Op.DIFFERENCE);
        p.setColor(0xFFF4E9C1);
        c.drawPath(path, p);
    }

    /** Cloud made of three circles on a flat base. */
    private static void cloud(Canvas c, float x, float y, float s, int color) {
        p.setColor(color);
        c.drawCircle(x - 4.2f * s, y + 1.2f * s, 3.6f * s, p);
        c.drawCircle(x + 0.2f * s, y - 1.6f * s, 5.2f * s, p);
        c.drawCircle(x + 5f * s, y + 1f * s, 3.9f * s, p);
        r.set(x - 7.8f * s, y + 0.6f * s, x + 8.9f * s, y + 4.9f * s);
        c.drawRoundRect(r, 2.4f * s, 2.4f * s, p);
    }

    private static void rain(Canvas c) {
        p.setColor(0xFF4FC3F7);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 3; i++) c.drawLine(7.5f + i * 4.5f, 17.5f, 6.3f + i * 4.5f, 21.5f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void snow(Canvas c) {
        p.setColor(0xFFFFFFFF);
        for (int i = 0; i < 3; i++) c.drawCircle(7.5f + i * 4.5f, 19.5f + (i % 2), 1.4f, p);
    }

    private static void fog(Canvas c) {
        p.setColor(0xFFC9CED8);
        for (int i = 0; i < 2; i++) { r.set(5, 17f + i * 3.2f, 19, 18.6f + i * 3.2f); c.drawRoundRect(r, 1, 1, p); }
    }

    private static void bolt(Canvas c) {
        path.reset();
        path.moveTo(12.5f, 14);
        path.lineTo(8.8f, 19.5f);
        path.lineTo(11.6f, 19.5f);
        path.lineTo(10.4f, 23.5f);
        path.lineTo(15.4f, 17.4f);
        path.lineTo(12.4f, 17.4f);
        path.close();
        p.setColor(0xFFFFD60A);
        c.drawPath(path, p);
    }
}
