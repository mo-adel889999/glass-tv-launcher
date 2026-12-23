package com.mo.glasstv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Apple Weather style card: place, big temperature, condition, high/low, a 6-hour strip and a
 * 5-day list whose bars sit on one shared temperature scale with a blue-to-orange gradient.
 */
final class WeatherPanel extends FrameLayout {
    WeatherPanel(MainActivity a) {
        super(a);
        setBackgroundColor(0x66000000);
        setClickable(true);
        setFocusable(false); // overlay
        Card card = new Card(a);
        Glass.Pane bg = new Glass.Pane(card, false, 30);
        bg.tint = 0x8C1A1C22;
        card.setBackground(bg);
        card.setFocusable(true);
        card.setDefaultFocusHighlightEnabled(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(400), Ui.dp(452), Gravity.CENTER);
        addView(card, lp);
        post(card::requestFocus);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().scaleX(1).scaleY(1).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(1.1f)).start();
        Weather.refresh(a.P, s -> card.invalidate());
    }

    static final class Card extends View {
        private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(), bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Card(android.content.Context c) {
            super(c);
            t.setTextAlign(Paint.Align.CENTER);
            line.setColor(0x26FFFFFF);
        }

        private void text(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf, Paint.Align al) {
            t.setTextSize(Ui.dp(size));
            t.setColor(color);
            t.setTypeface(tf);
            t.setTextAlign(al);
            c.drawText(s, x, y, t);
        }

        private static int tempColor(int deg) {
            if (deg <= 5) return 0xFF5AC8FA;
            if (deg <= 15) return 0xFF64D2FF;
            if (deg <= 22) return 0xFF7EE787;
            if (deg <= 28) return 0xFFFFD60A;
            if (deg <= 34) return 0xFFFF9F0A;
            return 0xFFFF453A;
        }

        @Override protected void onDraw(Canvas c) {
            Weather.Data d = Weather.data;
            int w = getWidth();
            float cx = w / 2f, pad = Ui.dp(22);
            if (d == null) {
                text(c, "Loading weather…", cx, getHeight() / 2f, 15, 0xCCFFFFFF, Ui.font, Paint.Align.CENTER);
                return;
            }
            float y = Ui.dp(34);
            text(c, d.city.isEmpty() ? "Your location" : d.city, cx, y, 17, 0xFFFFFFFF, Ui.bold, Paint.Align.CENTER);
            y += Ui.dp(56);
            text(c, d.temp + "°", cx + Ui.dp(8), y, 56, 0xFFFFFFFF, Ui.light, Paint.Align.CENTER);
            y += Ui.dp(22);
            text(c, Weather.describe(d.code), cx, y, 14, 0xE6FFFFFF, Ui.font, Paint.Align.CENTER);
            y += Ui.dp(18);
            text(c, "H: " + d.hi + "°   L: " + d.lo + "°", cx, y, 12, 0xB3FFFFFF, Ui.font, Paint.Align.CENTER);

            // hourly strip
            y += Ui.dp(22);
            c.drawRect(pad, y, w - pad, y + 1, line);
            y += Ui.dp(18);
            text(c, "Hourly forecast", w - pad, y, 10, 0x99FFFFFF, Ui.bold, Paint.Align.RIGHT);
            text(c, "Humidity " + d.humidity + "%  ·  Wind " + d.wind + " km/h", pad, y, 10, 0x99FFFFFF, Ui.font, Paint.Align.LEFT);
            float colW = (w - pad * 2) / 6f;
            for (int i = 0; i < 6; i++) {
                if (d.hLabel[i] == null) continue;
                float x = w - pad - colW * i - colW / 2; // right-to-left: "now" on the right
                text(c, d.hLabel[i], x, y + Ui.dp(20), 11, 0xCCFFFFFF, i == 0 ? Ui.bold : Ui.font, Paint.Align.CENTER);
                WxIcon.draw(c, d.hCode[i], d.hDay[i], x, y + Ui.dp(38), Ui.dp(22));
                text(c, d.hTemp[i] + "°", x, y + Ui.dp(66), 13, 0xFFFFFFFF, Ui.bold, Paint.Align.CENTER);
            }

            // 5-day list
            y += Ui.dp(80);
            c.drawRect(pad, y, w - pad, y + 1, line);
            y += Ui.dp(18);
            text(c, "5-day forecast", w - pad, y, 10, 0x99FFFFFF, Ui.bold, Paint.Align.RIGHT);
            int lo = 99, hi = -99;
            for (int i = 0; i < 5; i++) { lo = Math.min(lo, d.dMin[i]); hi = Math.max(hi, d.dMax[i]); }
            if (hi == lo) hi = lo + 1;
            float barL = pad + Ui.dp(44), barR = w - pad - Ui.dp(150);
            bar.setShader(new LinearGradient(barL, 0, barR, 0,
                    new int[]{tempColor(lo), tempColor((lo + hi) / 2), tempColor(hi)}, null, Shader.TileMode.CLAMP));
            Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
            track.setColor(0x33FFFFFF);
            for (int i = 0; i < 5; i++) {
                if (d.dName[i] == null) continue;
                float ry = y + Ui.dp(14) + i * Ui.dp(30);
                text(c, d.dName[i], w - pad, ry + Ui.dp(5), 13, 0xFFFFFFFF, i == 0 ? Ui.bold : Ui.font, Paint.Align.RIGHT);
                float ix = w - pad - Ui.dp(96);
                WxIcon.draw(c, d.dCode[i], true, ix, ry - (d.dRain[i] >= 20 ? Ui.dp(3) : 0), Ui.dp(20));
                if (d.dRain[i] >= 20) text(c, d.dRain[i] + "%", ix, ry + Ui.dp(13), 8.5f, 0xFF64D2FF, Ui.bold, Paint.Align.CENTER);
                text(c, d.dMax[i] + "°", barL - Ui.dp(10), ry + Ui.dp(5), 13, 0xFFFFFFFF, Ui.bold, Paint.Align.RIGHT);
                text(c, d.dMin[i] + "°", barR + Ui.dp(10), ry + Ui.dp(5), 13, 0x99FFFFFF, Ui.font, Paint.Align.LEFT);
                float h = Ui.dp(5);
                r.set(barL, ry - h / 2, barR, ry + h / 2);
                c.drawRoundRect(r, h / 2, h / 2, track);
                // RTL bar: warm (max) on the left, cool (min) on the right
                float x1 = barL + (barR - barL) * (hi - d.dMax[i]) / (float) (hi - lo);
                float x2 = barL + (barR - barL) * (hi - d.dMin[i]) / (float) (hi - lo);
                r.set(x1, ry - h / 2, Math.max(x1 + h, x2), ry + h / 2);
                c.save();
                c.scale(-1, 1, (barL + barR) / 2f, 0); // gradient runs cool→warm left→right; mirror it for RTL
                RectF m = new RectF(barL + barR - r.right, r.top, barL + barR - r.left, r.bottom);
                c.drawRoundRect(m, h / 2, h / 2, bar);
                c.restore();
                if (i == 0) { // today: current temperature dot
                    float xd = barL + (barR - barL) * (hi - Math.max(d.dMin[0], Math.min(d.dMax[0], d.temp))) / (float) (hi - lo);
                    Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                    dot.setColor(0xFFFFFFFF);
                    c.drawCircle(xd, ry, h * 0.9f, dot);
                }
            }
            text(c, "Open-Meteo  ·  Updated " + Weather.updated(), cx, getHeight() - Ui.dp(16), 9.5f, 0x80FFFFFF, Ui.font, Paint.Align.CENTER);
        }
    }
}
