package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Top-bar prayer capsule beside the weather button: a gold crescent, the next prayer and its time, and the time
 * left, in short ("بعد 5س 9د"). Replaces the big prayer card; opens PrayerPanel for the whole day.
 */
final class PrayerChip extends View {
    static final int W = 136; // dp
    private static final int GOLD = 0xFFFFD58A;
    private final Glass.Pane glass;
    private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG), left = new Paint(Paint.ANTI_ALIAS_FLAG),
            g = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    PrayerChip(Context c) {
        super(c);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        glass = new Glass.Pane(this, true, 0);
        glass.tint = 0x59121419;
        name.setTypeface(Ui.bold);
        name.setTextSize(Ui.dp(13));
        name.setColor(0xFFFFFFFF);
        name.setTextAlign(Paint.Align.RIGHT);
        left.setTypeface(Ui.font);
        left.setTextSize(Ui.dp(11));
        left.setColor(GOLD);
        left.setTextAlign(Paint.Align.RIGHT);
        g.setColor(GOLD);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(2));
        ring.setColor(0xFFFFFFFF);
        setOnFocusChangeListener((v, f) -> { animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(220).start(); invalidate(); });
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        glass.setBounds(0, 0, w, h);
        glass.draw(c);
        Prefs p = Prefs.get(getContext());
        int[] n = Prayer.next(p);
        String nm = Hijri.name(n[0]);
        if (n[0] == 4 && Hijri.ramadan(p)) nm = "الإفطار";
        String hm = Prayer.fmt(n[1]);
        int hh = n[2] / 60, mm = n[2] % 60;
        // crescent on the right (Arabic reads from there), text right-aligned beside it
        float cx = w - h / 2f;
        Glyphs.draw(c, "moon", g, cx, h / 2f, h * 0.40f);
        float x = w - h + Ui.dp(2);
        c.drawText(nm + "  " + hm.substring(0, hm.indexOf(' ')), x, h * 0.46f, name);
        c.drawText("in " + (hh > 0 ? hh + "h " : "") + mm + "m", x, h * 0.78f, left);
        if (isFocused()) { r.set(Ui.dp(1), Ui.dp(1), w - Ui.dp(1), h - Ui.dp(1)); c.drawRoundRect(r, h / 2f, h / 2f, ring); }
    }
}
