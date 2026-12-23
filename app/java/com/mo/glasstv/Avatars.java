package com.mo.glasstv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Flat illustrated profile avatars (man, woman, boy, girl) drawn in a circle: coloured backdrop,
 * shoulders in a darker tone, a face, and hair that tells the four apart. No bitmaps.
 */
final class Avatars {
    static final String[] TYPES = {"man", "woman", "boy", "girl"};
    static final String[] NAMES = {"Man", "Woman", "Boy", "Girl"};
    private static final int SKIN = 0xFFF1C7A1, HAIR = 0xFF2B1D16, HAIR_GIRL = 0xFF5A3424;
    private static final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path path = new Path();
    private static final RectF r = new RectF();

    static boolean isKid(String type) { return "boy".equals(type) || "girl".equals(type); }

    static void draw(Canvas c, float cx, float cy, float rad, String type, int color) {
        c.save();
        path.reset();
        path.addCircle(cx, cy, rad, Path.Direction.CW);
        c.clipPath(path);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, cy - rad, 0, cy + rad, lighten(color, 1.18f), lighten(color, 0.82f), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(null);

        boolean kid = isKid(type), girl = "girl".equals(type), woman = "woman".equals(type);
        float head = rad * (kid ? 0.36f : 0.31f);
        float hy = cy - rad * (kid ? 0.06f : 0.12f);

        // long hair sits behind the head and shoulders
        if (woman) {
            p.setColor(HAIR);
            r.set(cx - head * 1.32f, hy - head * 1.15f, cx + head * 1.32f, hy + head * 2.3f);
            c.drawRoundRect(r, head, head, p);
        }
        if (girl) { // pigtails
            p.setColor(HAIR_GIRL);
            c.drawCircle(cx - head * 1.25f, hy + head * 0.15f, head * 0.5f, p);
            c.drawCircle(cx + head * 1.25f, hy + head * 0.15f, head * 0.5f, p);
        }

        // shoulders / shirt
        p.setColor(lighten(color, 0.55f));
        float sw = rad * (kid ? 0.62f : 0.78f), top = hy + head * (kid ? 1.05f : 1.15f);
        r.set(cx - sw, top, cx + sw, top + rad * 1.2f);
        c.drawRoundRect(r, sw * 0.7f, sw * 0.7f, p);
        // neck
        p.setColor(darken(SKIN));
        r.set(cx - head * 0.33f, hy + head * 0.6f, cx + head * 0.33f, top + head * 0.25f);
        c.drawRect(r, p);

        // face
        p.setColor(SKIN);
        c.drawCircle(cx, hy, head, p);

        // hair on top
        p.setColor(girl ? HAIR_GIRL : HAIR);
        if ("man".equals(type)) {
            r.set(cx - head * 1.02f, hy - head * 1.08f, cx + head * 1.02f, hy + head * 0.2f);
            c.drawArc(r, 180, 180, true, p);
        } else if (woman || girl) {
            r.set(cx - head * 1.05f, hy - head * 1.1f, cx + head * 1.05f, hy + head * 0.45f);
            c.drawArc(r, 170, 200, true, p);
        } else { // boy: spiky fringe
            path.reset();
            path.moveTo(cx - head * 1.02f, hy - head * 0.05f);
            float w = head * 2.04f / 5;
            for (int i = 0; i < 5; i++) {
                path.lineTo(cx - head * 1.02f + w * i + w / 2, hy - head * (i % 2 == 0 ? 1.3f : 1.05f));
                path.lineTo(cx - head * 1.02f + w * (i + 1), hy - head * 0.55f);
            }
            path.lineTo(cx + head * 1.02f, hy - head * 0.05f);
            path.close();
            c.drawPath(path, p);
        }

        // eyes and smile
        p.setColor(0xFF3A2A22);
        float ey = hy + head * 0.12f, ex = head * 0.36f, er = Math.max(1f, head * 0.09f);
        c.drawCircle(cx - ex, ey, er, p);
        c.drawCircle(cx + ex, ey, er, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, head * 0.08f));
        p.setStrokeCap(Paint.Cap.ROUND);
        r.set(cx - head * 0.32f, ey + head * 0.05f, cx + head * 0.32f, ey + head * 0.5f);
        c.drawArc(r, 20, 140, false, p);
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private static int lighten(int c, float f) {
        int r = Math.min(255, (int) (((c >> 16) & 255) * f)), g = Math.min(255, (int) (((c >> 8) & 255) * f)), b = Math.min(255, (int) ((c & 255) * f));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int darken(int c) { return lighten(c, 0.88f); }
}
