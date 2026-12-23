package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioManager;
import android.view.KeyEvent;
import android.view.View;

/** tvOS-style volume slider: focus it, then Left/Right change the level and OK toggles mute. */
final class VolumeBar extends View {
    private final AudioManager am;
    private final Glass.Pane glass;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
            txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    VolumeBar(Context c) {
        super(c);
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        glass = new Glass.Pane(this, true, 0);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(2));
        ring.setColor(0xFFFFFFFF);
        txt.setTypeface(Ui.bold);
        txt.setTextSize(Ui.dp(12));
        txt.setTextAlign(Paint.Align.RIGHT);
        setOnFocusChangeListener((v, f) -> invalidate());
        setOnClickListener(v -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0); invalidate(); });
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, k == KeyEvent.KEYCODE_DPAD_RIGHT ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
            invalidate();
            return true;
        }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float rad = h / 2f;
        r.set(0, 0, w, h);
        glass.setBounds(0, 0, w, h);
        glass.draw(c);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC);
        float frac = muted ? 0 : VolumeHud.percent(getContext()) / 100f;
        c.save();
        c.clipRect(0, 0, h + (w - h) * frac, h);
        fill.setColor(0xFFF5F5F7);
        c.drawRoundRect(r, rad, rad, fill);
        c.restore();
        icon.setColor(frac > 0.08f ? 0xFF111114 : 0xFFFFFFFF);
        Glyphs.draw(c, muted || cur == 0 ? "mute" : "speaker", icon, h / 2f, h / 2f, Ui.dp(18));
        txt.setColor(frac > 0.9f ? 0xFF111114 : 0xFFFFFFFF);
        c.drawText(muted ? "Muted" : Math.round(frac * 100) + "%", w - Ui.dp(16), h / 2f + txt.getTextSize() / 3f, txt);
        if (isFocused()) {
            r.inset(Ui.dp(1), Ui.dp(1));
            ring.setColor(0xFF0A84FF);
            c.drawRoundRect(r, rad, rad, ring);
        }
    }
}
