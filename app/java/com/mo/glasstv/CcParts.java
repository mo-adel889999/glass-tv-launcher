package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Control Center modules in the macOS layout: translucent graphite modules on a dark panel, white text everywhere,
 * a coloured disc marks a control that is on. Focus = lighter module + white ring (+ a small lift for standalone modules).
 */
final class CcParts {
    static final float R = 14; // module corner radius, dp
    static final int MOD = 0x1CFFFFFF, MOD_EDGE = 0x17FFFFFF, FOCUS = 0x40FFFFFF, BLUE = 0xFF0A84FF, INDIGO = 0xFF5E5CE6,
            DISC_OFF = 0x2EFFFFFF, SUB = 0xA6FFFFFF;
    private static final PathInterpolator EASE = new PathInterpolator(0.16f, 1f, 0.3f, 1f);

    /** Background for a module that groups several rows (Wi-Fi / Bluetooth / Screen Share). */
    static Drawable group() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(MOD);
        g.setCornerRadius(Ui.dp(R));
        g.setStroke(Math.max(1, Ui.dp(1)), MOD_EDGE);
        return g;
    }

    abstract static class Base extends View {
        boolean on;
        final boolean boxed; // standalone module (own background, lifts on focus) vs a row inside a group
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), ic = new Paint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG), sp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();

        Base(Context c, boolean boxed) {
            super(c);
            this.boxed = boxed;
            setFocusable(true); setDefaultFocusHighlightEnabled(false); setClickable(true); setLongClickable(true);
            edge.setStyle(Paint.Style.STROKE);
            tp.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            tp.setTextSize(Ui.dp(12.5f));
            tp.setColor(0xFFFFFFFF);
            sp.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
            sp.setTextSize(Ui.dp(10.5f));
            sp.setColor(SUB);
            setOnFocusChangeListener((v, f) -> {
                if (this.boxed) animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(f ? 240 : 160).setInterpolator(EASE).start();
                invalidate();
            });
        }

        /** Module fill (boxed) or focus plate (row), plus the focus ring. */
        void bg(Canvas c) {
            float rad = Ui.dp(boxed ? R : R - 4);
            r.set(0, 0, getWidth(), getHeight());
            boolean f = isFocused();
            if (boxed || f) {
                fill.setColor(f ? FOCUS : MOD);
                c.drawRoundRect(r, rad, rad, fill);
            }
            if (!boxed && !f) return;
            edge.setStrokeWidth(f ? Ui.dp(2) : Math.max(1, Ui.dp(1)));
            edge.setColor(f ? 0xFFFFFFFF : MOD_EDGE);
            float in = edge.getStrokeWidth() / 2;
            r.inset(in, in);
            c.drawRoundRect(r, rad - in, rad - in, edge);
        }

        void disc(Canvas c, String glyph, float cx, float cy, float d, int onColor) {
            fill.setColor(on ? onColor : DISC_OFF);
            c.drawCircle(cx, cy, d / 2, fill);
            ic.setColor(0xFFFFFFFF);
            Glyphs.draw(c, glyph, ic, cx, cy, d * 0.56f);
        }

        String fit(String s, TextPaint p, float w) { return TextUtils.ellipsize(s, p, Math.max(0, w), TextUtils.TruncateAt.END).toString(); }
    }

    /** Disc + title + status line ("Etisalat 4G", "On", "45 min left"). */
    static final class Toggle extends Base {
        final String glyph, title;
        final int onColor;
        String detail = "";

        Toggle(Context c, String glyph, String title, int onColor, boolean boxed) {
            super(c, boxed);
            this.glyph = glyph; this.title = title; this.onColor = onColor;
        }

        void set(boolean on, String detail) { this.on = on; this.detail = detail == null ? "" : detail; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            bg(c);
            float d = Ui.dp(30), cx = Ui.dp(boxed ? 12 : 8) + d / 2, cy = h / 2f;
            disc(c, glyph, cx, cy, d, onColor);
            float x = cx + d / 2 + Ui.dp(9), maxW = w - x - Ui.dp(8);
            boolean two = !detail.isEmpty();
            c.drawText(fit(title, tp, maxW), x, cy + (two ? -Ui.dp(2) : Ui.dp(4.5f)), tp);
            if (two) c.drawText(fit(detail, sp, maxW), x, cy + Ui.dp(13), sp);
        }
    }

    /** Square module: disc on top, label under it (StandBy, Turn Off). */
    static final class Square extends Base {
        final String glyph, label;

        Square(Context c, String glyph, String label) { super(c, true); this.glyph = glyph; this.label = label; }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            bg(c);
            float d = Ui.dp(32);
            disc(c, glyph, w / 2f, h * 0.42f, d, BLUE);
            sp.setColor(0xFFFFFFFF);
            sp.setTextAlign(Paint.Align.CENTER);
            c.drawText(fit(label, sp, w - Ui.dp(8)), w / 2f, h * 0.42f + d / 2 + Ui.dp(16), sp);
            sp.setTextAlign(Paint.Align.LEFT);
            sp.setColor(SUB);
        }
    }

    /** Small round button (header gear). */
    static final class Round extends Base {
        final String glyph;

        Round(Context c, String glyph) { super(c, false); this.glyph = glyph; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rr = Math.min(w, h) / 2f;
            boolean f = isFocused();
            fill.setColor(f ? 0xFFFFFFFF : MOD);
            c.drawCircle(w / 2, h / 2, rr, fill);
            ic.setColor(f ? 0xFF1C1C1E : 0xFFFFFFFF);
            Glyphs.draw(c, glyph, ic, w / 2, h / 2, rr * 1.1f);
        }
    }

    /** Now Playing: artwork, title and app; OK play/pause, Left/Right seek 10 s. */
    static final class NowPlaying extends Base {
        Drawable icon;
        String title = "Not Playing", app = "";
        boolean playing, active;
        Runnable onPlay, onBack, onFwd;

        NowPlaying(Context c) { super(c, true); setOnClickListener(v -> { if (onPlay != null) onPlay.run(); }); }

        @Override public boolean onKeyDown(int k, KeyEvent e) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && active && onBack != null) { onBack.run(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT && active && onFwd != null) { onFwd.run(); return true; }
            return super.onKeyDown(k, e);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            bg(c);
            float s = Ui.dp(44), top = (h - s) / 2, left = Ui.dp(10);
            r.set(left, top, left + s, top + s);
            fill.setColor(0x26FFFFFF);
            c.drawRoundRect(r, Ui.dp(10), Ui.dp(10), fill);
            if (icon != null) {
                int is = (int) (s * 0.74f), ix = (int) r.centerX(), iy = (int) r.centerY();
                icon.setBounds(ix - is / 2, iy - is / 2, ix + is / 2, iy + is / 2);
                icon.draw(c);
            } else {
                ic.setColor(0x80FFFFFF);
                Glyphs.draw(c, "note", ic, r.centerX(), r.centerY(), s * 0.5f);
            }
            float x = r.right + Ui.dp(10), right = w - Ui.dp(100);
            float cy = h / 2f;
            c.drawText(fit(title, tp, right - x), x, cy - Ui.dp(2), tp);
            c.drawText(fit(app.isEmpty() ? "Glass TV" : app, sp, right - x), x, cy + Ui.dp(13), sp);
            ic.setColor(active ? 0xFFFFFFFF : 0x59FFFFFF);
            Glyphs.draw(c, "rew", ic, w - Ui.dp(80), cy, Ui.dp(16));
            Glyphs.draw(c, playing ? "pause" : "play", ic, w - Ui.dp(50), cy, Ui.dp(20));
            Glyphs.draw(c, "ff", ic, w - Ui.dp(20), cy, Ui.dp(16));
        }
    }

    /** Sound: title and level on top, a thick macOS slider below; Left/Right change volume, OK mutes. */
    static final class Sound extends Base {
        private final android.media.AudioManager am;

        Sound(Context c) {
            super(c, true);
            am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            setOnClickListener(v -> { am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_TOGGLE_MUTE, 0); invalidate(); });
        }

        @Override public boolean onKeyDown(int k, KeyEvent e) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                        k == KeyEvent.KEYCODE_DPAD_RIGHT ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER, 0);
                invalidate();
                return true;
            }
            return super.onKeyDown(k, e);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            bg(c);
            int max = Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)), cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
            boolean muted = am.isStreamMute(android.media.AudioManager.STREAM_MUSIC);
            float frac = muted ? 0 : VolumeHud.percent(getContext()) / 100f;
            float pad = Ui.dp(12);
            c.drawText("Sound", pad, Ui.dp(22), tp);
            sp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(muted ? "Muted" : Math.round(frac * 100) + "%", w - pad, Ui.dp(22), sp);
            sp.setTextAlign(Paint.Align.LEFT);
            float th = Ui.dp(22), y0 = h - pad - th, x0 = pad, x1 = w - pad;
            fill.setColor(0x33FFFFFF);
            r.set(x0, y0, x1, y0 + th);
            c.drawRoundRect(r, th / 2, th / 2, fill);
            float fw = Math.max(th, (x1 - x0) * frac);
            fill.setColor(0xFFFFFFFF);
            r.set(x0, y0, x0 + fw, y0 + th);
            c.drawRoundRect(r, th / 2, th / 2, fill);
            ic.setColor(0xFF6E6E73); // always sits on the white knob
            Glyphs.draw(c, muted || cur == 0 ? "mute" : "speaker", ic, x0 + th * 0.62f, y0 + th / 2, th * 0.62f);
        }
    }
}
