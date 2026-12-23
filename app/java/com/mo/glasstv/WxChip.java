package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Top-left weather button: a glass circle with the condition icon and temperature; opens WeatherPanel. */
final class WxChip extends View {
    private final Glass.Pane glass;
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);

    WxChip(Context c) {
        super(c);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        glass = new Glass.Pane(this, true, 0);
        glass.tint = 0x59121419;
        t.setTypeface(Ui.bold);
        t.setTextSize(Ui.dp(10));
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(2));
        ring.setColor(0xFFFFFFFF);
        setOnFocusChangeListener((v, f) -> { animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f).setDuration(220).start(); invalidate(); });
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        glass.setBounds(0, 0, w, h);
        glass.draw(c);
        Weather.Data d = Weather.data;
        if (d != null) {
            WxIcon.draw(c, d.code, d.day, w / 2f, h * 0.38f, h * 0.42f);
            c.drawText(d.temp + "°", w / 2f, h * 0.84f, t);
        }
        if (isFocused()) c.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f - Ui.dp(1), ring);
    }
}
