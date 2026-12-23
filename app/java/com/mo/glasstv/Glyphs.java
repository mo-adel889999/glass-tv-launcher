package com.mo.glasstv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Line icons on a 24-unit grid, one 2-unit stroke (SF Symbols-like). Caller sets color. */
final class Glyphs {
    private static final RectF r = new RectF();
    private static final Path path = new Path();

    static void draw(Canvas c, String id, Paint p, float cx, float cy, float sizePx) {
        float s = sizePx / 24f;
        c.save();
        c.translate(cx - 12 * s, cy - 12 * s);
        c.scale(s, s);
        Paint.Style st = p.getStyle();
        float sw = p.getStrokeWidth();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (id) {
            case "wifi":
                arc(c, p, 12, 19, 15, 225, 90); arc(c, p, 12, 19, 10, 225, 90); arc(c, p, 12, 19, 5, 225, 90);
                dot(c, p, 12, 19, 1.6f); break;
            case "bt":
                path.reset(); path.moveTo(7, 7.5f); path.lineTo(17, 16.5f); path.lineTo(12, 21); path.lineTo(12, 3);
                path.lineTo(17, 7.5f); path.lineTo(7, 16.5f); c.drawPath(path, p); break;
            case "glass":
                r.set(3, 3, 21, 21); c.drawRoundRect(r, 6, 6, p);
                c.drawLine(7, 8, 10, 5.5f, p); break;
            case "moon": { // filled crescent
                p.setStyle(Paint.Style.FILL);
                Path m = new Path(); m.addCircle(12, 12, 8.5f, Path.Direction.CW);
                Path cut = new Path(); cut.addCircle(16.5f, 8.5f, 7.2f, Path.Direction.CW);
                m.op(cut, Path.Op.DIFFERENCE); c.drawPath(m, p); break; }
            case "clock":
                c.drawCircle(12, 12, 9, p); c.drawLine(12, 12, 12, 7, p); c.drawLine(12, 12, 15.5f, 14, p); break;
            case "timer":
                c.drawCircle(12, 13.5f, 8, p); c.drawLine(12, 13.5f, 12, 9.5f, p); c.drawLine(10, 2.5f, 14, 2.5f, p); c.drawLine(18.5f, 6.5f, 19.8f, 5.2f, p); break;
            case "memory":
                r.set(5, 5, 19, 19); c.drawRoundRect(r, 2, 2, p);
                for (int i = 0; i < 3; i++) { float x = 9 + i * 3; c.drawLine(x, 2, x, 5, p); c.drawLine(x, 19, x, 22, p); }
                r.set(9, 9, 15, 15); c.drawRect(r, p); break;
            case "photo":
                r.set(3, 5, 21, 19); c.drawRoundRect(r, 2.5f, 2.5f, p);
                path.reset(); path.moveTo(4, 17); path.lineTo(9, 11.5f); path.lineTo(13, 15.5f); path.lineTo(16, 13); path.lineTo(20, 17); c.drawPath(path, p);
                dot(c, p, 16, 9, 1.4f); break;
            case "person":
                c.drawCircle(12, 8, 4, p); arc(c, p, 12, 22, 8, 200, 140); break;
            case "phone":
                r.set(7, 2, 17, 22); c.drawRoundRect(r, 2.5f, 2.5f, p); c.drawLine(11, 18.5f, 13, 18.5f, p); break;
            case "sparkle":
                p.setStyle(Paint.Style.FILL); star(c, p, 10, 13, 9); star(c, p, 19.5f, 4.5f, 3.5f); break;
            case "motion":
                path.reset(); path.moveTo(2, 9); path.cubicTo(6, 5, 9, 13, 13, 9); path.cubicTo(16, 6, 19, 9, 22, 8); c.drawPath(path, p);
                path.reset(); path.moveTo(2, 16); path.cubicTo(6, 12, 9, 20, 13, 16); path.cubicTo(16, 13, 19, 16, 22, 15); c.drawPath(path, p); break;
            case "gauge":
                arc(c, p, 12, 15, 9, 180, 180); c.drawLine(12, 15, 16, 9, p); dot(c, p, 12, 15, 1.5f); break;
            case "eyeoff":
                path.reset(); path.moveTo(2, 12); path.quadTo(12, 3, 22, 12); path.quadTo(12, 21, 2, 12); c.drawPath(path, p);
                c.drawCircle(12, 12, 3, p); c.drawLine(4, 4, 20, 20, p); break;
            case "lock":
                r.set(5, 10.5f, 19, 21); c.drawRoundRect(r, 2.5f, 2.5f, p); arc(c, p, 12, 10.5f, 4.5f, 180, 180);
                c.drawLine(7.5f, 10.5f, 7.5f, 10.5f, p); break;
            case "key":
                c.drawCircle(7.5f, 12, 4.5f, p); c.drawLine(12, 12, 21, 12, p); c.drawLine(18, 12, 18, 15.5f, p); c.drawLine(21, 12, 21, 15, p); break;
            case "grid":
                for (int gx = 0; gx < 2; gx++) for (int gy = 0; gy < 2; gy++) { r.set(4 + gx * 9.5f, 4 + gy * 9.5f, 10.5f + gx * 9.5f, 10.5f + gy * 9.5f); c.drawRoundRect(r, 2f, 2f, p); }
                break;
            case "airplay":
                r.set(2.5f, 4, 21.5f, 16); c.drawRoundRect(r, 2.5f, 2.5f, p);
                p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(12, 14); path.lineTo(17.5f, 21); path.lineTo(6.5f, 21); path.close(); c.drawPath(path, p); break;
            case "tv":
                r.set(2.5f, 4, 21.5f, 17); c.drawRoundRect(r, 2.5f, 2.5f, p); c.drawLine(8, 21, 16, 21, p); break;
            case "screen":
                r.set(2.5f, 4, 21.5f, 17); c.drawRoundRect(r, 2.5f, 2.5f, p); c.drawLine(8, 21, 16, 21, p);
                c.drawLine(12, 7.5f, 12, 13, p); c.drawLine(9.5f, 10, 12, 7.5f, p); c.drawLine(14.5f, 10, 12, 7.5f, p); break;
            case "play":
                p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(7, 4.5f); path.lineTo(19.5f, 12); path.lineTo(7, 19.5f); path.close(); c.drawPath(path, p); break;
            case "pause":
                p.setStyle(Paint.Style.FILL); r.set(6, 4.5f, 10, 19.5f); c.drawRoundRect(r, 1.2f, 1.2f, p); r.set(14, 4.5f, 18, 19.5f); c.drawRoundRect(r, 1.2f, 1.2f, p); break;
            case "rew":
                p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(12, 6); path.lineTo(3, 12); path.lineTo(12, 18); path.close();
                path.moveTo(21, 6); path.lineTo(12, 12); path.lineTo(21, 18); path.close(); c.drawPath(path, p); break;
            case "ff":
                p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(3, 6); path.lineTo(12, 12); path.lineTo(3, 18); path.close();
                path.moveTo(12, 6); path.lineTo(21, 12); path.lineTo(12, 18); path.close(); c.drawPath(path, p); break;
            case "gear":
                c.drawCircle(12, 12, 3.2f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(12 + (float) Math.cos(a) * 6.5f, 12 + (float) Math.sin(a) * 6.5f, 12 + (float) Math.cos(a) * 9.5f, 12 + (float) Math.sin(a) * 9.5f, p);
                }
                c.drawCircle(12, 12, 6.5f, p); break;
            case "power":
                arc(c, p, 12, 13, 8, 300, 300); c.drawLine(12, 3, 12, 11, p); break;
            case "restart":
                arc(c, p, 12, 13, 8, -80, 310); c.drawLine(6.9f, 6.9f, 3.2f, 6.9f, p); c.drawLine(6.9f, 6.9f, 6.4f, 10.6f, p); break;
            case "note":
                dot(c, p, 8.5f, 17.5f, 3); dot(c, p, 17.5f, 15.5f, 3);
                path.reset(); path.moveTo(11.3f, 17.5f); path.lineTo(11.3f, 6); path.lineTo(20.3f, 4); path.lineTo(20.3f, 15.5f); c.drawPath(path, p); break;
            case "speaker":
                path.reset(); path.moveTo(3, 9); path.lineTo(7, 9); path.lineTo(12, 4.5f); path.lineTo(12, 19.5f); path.lineTo(7, 15); path.lineTo(3, 15); path.close(); c.drawPath(path, p);
                arc(c, p, 13, 12, 4, -50, 100); arc(c, p, 13, 12, 8, -50, 100); break;
            case "mute":
                path.reset(); path.moveTo(3, 9); path.lineTo(7, 9); path.lineTo(12, 4.5f); path.lineTo(12, 19.5f); path.lineTo(7, 15); path.lineTo(3, 15); path.close(); c.drawPath(path, p);
                c.drawLine(16, 9, 22, 15, p); c.drawLine(22, 9, 16, 15, p); break;
        }
        p.setStyle(st);
        p.setStrokeWidth(sw);
        c.restore();
    }

    private static void arc(Canvas c, Paint p, float cx, float cy, float rr, float start, float sweep) {
        r.set(cx - rr, cy - rr, cx + rr, cy + rr);
        c.drawArc(r, start, sweep, false, p);
    }

    private static void dot(Canvas c, Paint p, float x, float y, float rr) {
        Paint.Style st = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, rr, p);
        p.setStyle(st);
    }

    private static void star(Canvas c, Paint p, float cx, float cy, float rr) {
        float k = rr * 0.22f;
        path.reset();
        path.moveTo(cx, cy - rr);
        path.quadTo(cx + k, cy - k, cx + rr, cy);
        path.quadTo(cx + k, cy + k, cx, cy + rr);
        path.quadTo(cx - k, cy + k, cx - rr, cy);
        path.quadTo(cx - k, cy - k, cx, cy - rr);
        path.close();
        c.drawPath(path, p);
    }
}
