package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Small focusable glass control: a round icon button or a text tab.
 * Icons are authored on a 24-unit grid with one stroke weight (SF Symbols-like), drawn at 15dp
 * inside a Liquid Glass circle. Focus turns the circle white and the glyph dark.
 */
final class Chip extends View {
    static final int TEXT = 0, ASSIST = 1, CONTROLS = 3, PROFILE = 4, PLUS = 5, PHONE = 6, SETTINGS = 7;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    final int kind;
    String label;
    int color = 0xFF4F8EF7; // profile avatar color
    String avatar = "man";
    boolean selected;
    boolean onLight; // sits on the light tab bar: black bold text, dark focus pill
    private final Glass.Pane glass;
    private final boolean bare;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), t = new RectF();
    private final Path path = new Path();

    Chip(Context c, int kind, String label, boolean bare) {
        super(c);
        this.kind = kind;
        this.label = label;
        this.bare = bare;
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        setLongClickable(true);
        glass = new Glass.Pane(this, true, 0);
        p.setTypeface(Ui.bold);
        p.setTextSize(Ui.dp(13));
        p.setTextAlign(Paint.Align.CENTER);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        setOnFocusChangeListener((v, f) -> {
            animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f)
                    .setDuration(f ? 320 : 200).setInterpolator(EASE_OUT).start();
            invalidate();
        });
    }

    int measureWidth() {
        return kind == TEXT ? (int) (p.measureText(label) + Ui.dp(28)) : Ui.dp(36);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        boolean f = isFocused();
        if (kind == PROFILE) {
            Avatars.draw(c, w / 2f, h / 2f, Math.min(w, h) / 2f, avatar, color);
            if (f) { fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(Ui.dp(2)); fill.setColor(0xFFFFFFFF);
                c.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f - Ui.dp(1), fill); fill.setStyle(Paint.Style.FILL); }
            return;
        } else if (onLight) {
            if (f || selected) { fill.setColor(f ? 0xFF1C1C1E : 0x24000000); c.drawRoundRect(r, h / 2f, h / 2f, fill); }
        } else if (!bare || f || selected) {
            if (f) { fill.setColor(0xFFF5F5F7); c.drawRoundRect(r, h / 2f, h / 2f, fill); }
            else if (selected) { fill.setColor(0x4DFFFFFF); c.drawRoundRect(r, h / 2f, h / 2f, fill); }
            else { glass.setBounds(0, 0, w, h); glass.draw(c); }
        }
        int col = onLight ? (f ? 0xFFFFFFFF : 0xFF111114) : f ? 0xFF1C1C1E : 0xFFFFFFFF;
        p.setColor(col);
        if (kind == TEXT) {
            p.setStyle(Paint.Style.FILL);
            // Outfit here is a light single-weight file: use the system bold so labels read black and heavy
            p.setTypeface(onLight ? android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) : Ui.bold);
            c.drawText(label, w / 2f, h / 2f + p.getTextSize() / 3f, p);
            return;
        }
        // 24-unit icon grid drawn at 15dp, centred
        float s = Ui.dp(15) / 24f, ox = (w - 24 * s) / 2f, oy = (h - 24 * s) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        p.setStrokeWidth(2f);
        p.setStyle(Paint.Style.STROKE);
        switch (kind) {
            case ASSIST: // sparkle: the assistant
                p.setStyle(Paint.Style.FILL);
                star(c, 10, 13, 9);
                star(c, 19.5f, 4.5f, 3.5f);
                break;
            case CONTROLS: // two toggles: Control Center
                t.set(2, 4, 22, 11); c.drawRoundRect(t, 3.5f, 3.5f, p);
                t.set(2, 13, 22, 20); c.drawRoundRect(t, 3.5f, 3.5f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(18.5f, 7.5f, 2.2f, p);
                c.drawCircle(5.5f, 16.5f, 2.2f, p);
                break;
            case SETTINGS: // gear (same drawing as the Settings icons)
                c.restore();
                Glyphs.draw(c, "gear", p, w / 2f, h / 2f, Ui.dp(18));
                return;
            case PROFILE: // initial on the avatar (focused: dark on white)
                p.setStyle(Paint.Style.FILL);
                p.setTextSize(17);
                c.drawText(label == null || label.isEmpty() ? "?" : label.substring(0, 1).toUpperCase(), 12, 18, p);
                p.setTextSize(Ui.dp(12));
                break;
            case PLUS:
                c.drawLine(5, 12, 19, 12, p);
                c.drawLine(12, 5, 12, 19, p);
                break;
            case PHONE: // phone with signal arcs: phone remote
                t.set(4, 2, 14, 22); c.drawRoundRect(t, 2.5f, 2.5f, p);
                c.drawLine(8, 18.5f, 10, 18.5f, p);
                t.set(14, 7, 22, 15); c.drawArc(t, -55, 110, false, p);
                break;
        }
        c.restore();
    }

    /** Four-point star with concave sides. */
    private void star(Canvas c, float cx, float cy, float rr) {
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
