package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Control Center tile. Big: icon disc + title + live state ("On", "Connected", "45 min").
 * Small: icon over a short label. An active tile turns white with a blue icon disc, like tvOS.
 */
final class Toggle extends View {
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    final boolean big;
    String glyph, title, state = "";
    boolean on;
    private final Glass.Pane glass;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG), sp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    Toggle(Context c, String glyph, String title, boolean big) {
        super(c);
        this.glyph = glyph;
        this.title = title;
        this.big = big;
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        setLongClickable(true);
        glass = new Glass.Pane(this, true, 0);
        tp.setTypeface(Ui.bold);
        tp.setTextSize(Ui.dp(11));
        sp.setTypeface(Ui.font);
        sp.setTextSize(Ui.dp(9.5f));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(2));
        ring.setColor(0xFFFFFFFF);
        setOnFocusChangeListener((v, f) -> {
            animate().scaleX(f ? 1.1f : 1f).scaleY(f ? 1.1f : 1f).setDuration(f ? 300 : 180).setInterpolator(EASE_OUT).start();
            invalidate();
        });
    }

    void set(boolean on, String state) {
        this.on = on;
        this.state = state == null ? "" : state;
        invalidate();
    }

    /**
     * Compact tvOS Control Center button: a 44dp circle (white with a blue glyph when on, glass when
     * off), the label under it, and for live toggles a small state line ("Connected", "On").
     */
    @Override protected void onDraw(Canvas c) {
        int w = getWidth();
        float d = Ui.dp(44), cx = w / 2f, cy = Ui.dp(4) + d / 2;
        r.set(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2);
        if (on) { fill.setColor(0xFFF5F5F7); c.drawOval(r, fill); }
        else { glass.setBounds((int) r.left, (int) r.top, (int) r.right, (int) r.bottom); glass.draw(c); }
        if (isFocused()) {
            ring.setColor(0xFFFFFFFF);
            r.inset(-Ui.dp(3), -Ui.dp(3));
            c.drawOval(r, ring);
        }
        icon.setColor(on ? 0xFF0A84FF : 0xFFFFFFFF);
        Glyphs.draw(c, glyph, icon, cx, cy, Ui.dp(20));
        tp.setColor(0xFFFFFFFF);
        tp.setTextAlign(Paint.Align.CENTER);
        sp.setTextAlign(Paint.Align.CENTER);
        float ty = cy + d / 2 + Ui.dp(15);
        String main = !big && !state.isEmpty() ? state : title;
        c.drawText(TextUtils.ellipsize(main, tp, w - Ui.dp(4), TextUtils.TruncateAt.END).toString(), cx, ty, tp);
        if (big && !state.isEmpty()) {
            sp.setColor(0x99FFFFFF);
            c.drawText(TextUtils.ellipsize(state, sp, w - Ui.dp(4), TextUtils.TruncateAt.END).toString(), cx, ty + Ui.dp(13), sp);
        }
    }
}
