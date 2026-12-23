package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A round Liquid Glass shortcut button for the Scene home (separate icons in each top corner, no plate). */
final class Orb extends View {
    static final int SIZE = 40; // dp
    private String glyph;
    private boolean lit;
    private int tint = 0xFFFFFFFF, badgeColor;
    private String badge;
    private final Paint ic = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), fillP = new Paint(Paint.ANTI_ALIAS_FLAG), bp = new Paint(Paint.ANTI_ALIAS_FLAG);

    Orb(Context c, String glyph, Runnable action) {
        super(c);
        this.glyph = glyph;
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(1.5f));
        ring.setColor(0xFFFFFFFF);
        ic.setColor(0xFFFFFFFF);
        ic.setShadowLayer(Ui.dp(5), 0, Ui.dp(1), 0x99000000); // no backing plate: the shadow keeps the glyph readable on any photo
        // the glyph's strokes each carry a blurred shadow, which cost the render thread most of every frame while
        // something else on the home moved: drawn once per state, then composited
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setOnClickListener(v -> action.run());
        setOnFocusChangeListener((v, f) -> {
            v.animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f).setDuration(160).start();
            invalidate();
        });
    }

    void glyph(String g) { glyph = g; invalidate(); }

    /** On state (radio playing, sleep timer set): a soft glass bead stays behind the glyph. */
    void lit(boolean on) { if (lit != on) { lit = on; invalidate(); } }

    /**
     * The live state: glyph colour, an optional count / mark in a small bubble, and the bead behind it. A change pops the
     * icon once (no running animation: the Mali-450 redraws the whole screen for every frame).
     */
    void state(int tint, String badge, int badgeColor, boolean lit) {
        boolean same = this.tint == tint && this.lit == lit && java.util.Objects.equals(this.badge, badge) && this.badgeColor == badgeColor;
        this.tint = tint; this.badge = badge; this.badgeColor = badgeColor; this.lit = lit;
        invalidate();
        if (!same && isAttachedToWindow()) {
            float rest = isFocused() ? 1.12f : 1f;
            animate().scaleX(1.22f).scaleY(1.22f).setDuration(110).withEndAction(() -> animate().scaleX(rest).scaleY(rest).setDuration(180).start()).start();
        }
    }

    void onLong(Runnable r) { setOnLongClickListener(v -> { r.run(); return true; }); }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        if (isFocused()) { // a lit glass bead inside the bar
            fillP.setColor(0x4DFFFFFF);
            c.drawCircle(cx, cy, cx, fillP);
            c.drawCircle(cx, cy, cx - ring.getStrokeWidth() / 2, ring);
        }
        ic.setColor(tint);
        if (badge != null) Glyphs.draw(c, glyph, ic, cx - Ui.dp(4), cy + Ui.dp(4), getWidth() * 0.46f); // leave the corner to the count
        else Glyphs.draw(c, glyph, ic, cx, cy, getWidth() * 0.5f);
        if (badge != null) { // a clear count: big enough to read from the sofa
            float r = Ui.dp(10.5f), bx = getWidth() - r, by = r;
            bp.setStyle(Paint.Style.FILL);
            bp.setColor(badgeColor);
            c.drawCircle(bx, by, r, bp);
            bp.setStyle(Paint.Style.STROKE);
            bp.setStrokeWidth(Ui.dp(1.5f));
            bp.setColor(0xFFFFFFFF);
            c.drawCircle(bx, by, r - Ui.dp(0.75f), bp);
            bp.setStyle(Paint.Style.FILL);
            bp.setTextAlign(Paint.Align.CENTER);
            bp.setTypeface(Ui.bold);
            bp.setTextSize(Ui.dp(14));
            c.drawText(badge, bx, by + Ui.dp(5), bp);
        }
    }
}
