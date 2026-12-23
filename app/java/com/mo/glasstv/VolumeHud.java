package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;

/**
 * Glass volume pill that replaces the box's volume panel. Android TV routes the remote's volume keys straight to audio
 * (they never reach apps or accessibility), and the box then shows its own vertical panel (a SYSTEM_DIALOG at the right
 * edge). HomeKeyService hears every volume change and shows this accessibility overlay exactly over that panel:
 * overlays sit above system dialogs, so only the Glass pill is seen. Geometry is in the system's dp, not our UI scale,
 * because it has to line up with the system window.
 */
final class VolumeHud extends View {
    private static VolumeHud live;
    private static final PathInterpolator EASE = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private final AudioManager am;
    private final float sd; // system density
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ic = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Runnable hide = this::hide;
    private boolean attached;

    private VolumeHud(Context c) {
        super(c);
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        sd = c.getResources().getDisplayMetrics().density;
        tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tp.setTextSize(15 * sd);
        tp.setColor(0xFFFFFFFF);
        tp.setTextAlign(Paint.Align.CENTER);
    }

    /** Change the media volume ("up" / "down" / "mute", n steps). The change broadcast brings up the pill. */
    static void adjust(Context c, String dir, int n) {
        Ui.post(() -> {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            int flags = HomeKeyService.inst != null ? 0 : AudioManager.FLAG_SHOW_UI;
            if ("mute".equals(dir)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, flags);
            else for (int i = 0; i < Math.max(1, n); i++)
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, "up".equals(dir) ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, flags);
        });
    }

    /** Attach the (hidden) pill once, so a volume change only has to make it visible: no window to create while the box's panel is already coming up. */
    static void prepare(HomeKeyService s) {
        if (live != null) live.detach();
        live = new VolumeHud(s);
        live.attach(s);
    }

    // ---------------- 5% steps ----------------
    // The box has 15 real levels (~6.7% each) and the remote's keys never reach apps, so a press is seen as a
    // one-level change: it is turned into exactly 5% of a virtual level, and the real level is put back to the
    // one nearest that percentage. Bigger jumps (another app setting the volume) just re-sync.
    static volatile int pct = -1;
    private static int expect = -1;
    private static long expectUntil;

    /** From VOLUME_CHANGED (music stream): prev and cur are real levels. */
    static void stepped(Context c, int prev, int cur) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        long now = android.os.SystemClock.uptimeMillis();
        if (cur == expect && now < expectUntil) { expect = -1; return; } // our own correction coming back
        if (prev < 0 || cur < 0 || Math.abs(cur - prev) != 1) { pct = snap(cur, max); save(c); return; }
        if (pct < 0 || Math.abs(Math.round(pct * max / 100f) - prev) > 1) pct = snap(prev, max); // re-sync
        pct = Math.round(pct / 5f) * 5; // values saved by older builds may sit between steps
        pct = Math.max(0, Math.min(100, pct + (cur > prev ? 5 : -5)));
        if (pct > 0 && pct < 100 && Math.round(pct * max / 100f) == 0) pct = 5;
        int want = Math.round(pct * max / 100f);
        // compare with the level as it is now: while a key repeats, the box may already be a step further
        int real = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (want != real) {
            expect = want;
            expectUntil = now + 1500;
            am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0);
        }
        save(c);
    }

    /** A real level as a multiple of 5%, so steps always land on ... 90, 95, 100. */
    private static int snap(int level, int max) { return Math.round(level * 20f / max) * 5; }

    private static void save(Context c) { Prefs.get(c).put("volPct", String.valueOf(pct)); }

    /** Percentage to show: the 5% value while it still matches the real level, else the real level. */
    static int percent(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (pct < 0) try { pct = Integer.parseInt(Prefs.get(c).str("volPct", "-1")); } catch (Exception ignored) { }
        if (cur >= max) return 100; // the box's top level is always 100%, its bottom 0%
        if (cur <= 0) return 0;
        return pct >= 0 && Math.round(pct * max / 100f) == cur ? pct : snap(cur, max);
    }

    static void show(HomeKeyService s) {
        if (AdhanActivity.running || android.os.SystemClock.uptimeMillis() < Adhan.quietUntil) return;
        if (live == null) prepare(s);
        live.pop(s);
    }

    private void attach(HomeKeyService s) {
        // the box's panel: 60 x 267 dp window, right edge, vertically centred; ours is a hair larger on every side
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Math.round(66 * sd), Math.round(287 * sd),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        lp.windowAnimations = 0;
        setVisibility(INVISIBLE);
        try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).addView(this, lp); attached = true; }
        catch (Exception ignored) { }
    }

    private void detach() {
        try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this); } catch (Exception ignored) { }
        attached = false;
    }

    private void pop(HomeKeyService s) {
        if (!attached) attach(s);
        animate().cancel();
        setAlpha(1f);
        setVisibility(VISIBLE);
        invalidate();
        removeCallbacks(hide);
        postDelayed(hide, 3300); // the box's panel stays ~2.5 s after the last change
    }

    private void hide() {
        animate().alpha(0f).setDuration(220).setInterpolator(EASE).withEndAction(() -> setVisibility(INVISIBLE)).start();
    }

    @Override protected void onDraw(Canvas c) {
        float w = 52 * sd, h = getHeight(), x0 = 1 * sd; // wider than the box's panel, which overshoots as it slides in
        r.set(x0, 1 * sd, x0 + w, h - 1 * sd);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF232326); // opaque: nothing of the system panel shows through
        c.drawRoundRect(r, w / 2, w / 2, fill);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(Math.max(1, sd));
        fill.setColor(0x2EFFFFFF);
        c.drawRoundRect(r, w / 2, w / 2, fill);
        fill.setStyle(Paint.Style.FILL);

        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC) || cur == 0;
        float frac = muted ? 0 : percent(getContext()) / 100f, cx = r.centerX();
        ic.setColor(0xFFFFFFFF);
        Glyphs.draw(c, muted ? "mute" : "speaker", ic, cx, r.top + 26 * sd, 20 * sd);
        c.drawText(muted ? "0" : String.valueOf(Math.round(frac * 100)), cx, r.bottom - 18 * sd, tp);
        float tw = 8 * sd, t0 = r.top + 50 * sd, t1 = r.bottom - 42 * sd;
        fill.setColor(0x38FFFFFF);
        r.set(cx - tw / 2, t0, cx + tw / 2, t1);
        c.drawRoundRect(r, tw / 2, tw / 2, fill);
        if (frac > 0) {
            fill.setColor(0xFFFFFFFF);
            r.set(cx - tw / 2, t1 - Math.max(tw, (t1 - t0) * frac), cx + tw / 2, t1);
            c.drawRoundRect(r, tw / 2, tw / 2, fill);
        }
    }
}
