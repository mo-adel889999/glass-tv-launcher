package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Adhan notice in Liquid Glass: a card that drops in at the top centre over whatever is on screen (accessibility
 * overlay, never takes focus or keys), with a gold crescent, the prayer and its time, and a gold line that runs
 * out while it stays. At the prayer it plays a soft chime; "minutes before" reminders are silent.
 */
final class AdhanBanner extends LinearLayout {
    private static final PathInterpolator EASE = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private static final int GOLD = 0xFFFFD58A;
    private static AdhanBanner live;
    private final long stayMs;
    private final long shownAt = System.currentTimeMillis();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    /** minutesBefore = 0: the adhan itself; > 0: a reminder. */
    static void show(Context c, int prayer, int minutesBefore) {
        HomeKeyService s = HomeKeyService.inst;
        String name = Hijri.name(prayer);
        String title = minutesBefore > 0 ? minutesBefore + " min until Adhan: " + name : "Time for Adhan: " + name;
        boolean voice = minutesBefore == 0 && Adhan.recording(c) != null; // the adhan itself, played under the card
        if (minutesBefore == 0 && !voice) Adhan.chime(c);
        if (s == null) { // no overlay rights: the launcher's own toast, if it is up
            if (MainActivity.live != null) MainActivity.live.toast(title, 15000);
            return;
        }
        if (live != null) { Adhan.stopRecording(c); if (live != null) live.dismiss(); }
        Prefs p = Prefs.get(c);
        Prayer.configure(p);
        int[] t = Prayer.times(java.util.Calendar.getInstance(), p.lat(), p.lon());
        String city = p.str("cityName", "");
        String sub = (prayer >= 0 ? Prayer.fmt(t[prayer]) : "") + (city.isEmpty() ? "" : "  ·  " + city) + (voice ? "  ·  Press OK to stop Adhan" : "");
        if (voice) Adhan.silenceOthers(c); // before the card takes the keys, so the pause reaches the player in front
        live = new AdhanBanner(s, title, sub, voice ? 0 : minutesBefore > 0 ? 10_000 : 20_000, minutesBefore > 0);
        // while the adhan plays the card takes the remote (OK / Back stop it); otherwise it never steals keys
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = Ui.dp(26);
        lp.windowAnimations = 0;
        try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).addView(live, lp); } catch (Exception e) { live = null; if (voice) Adhan.resumeOthers(c); return; }
        if (voice) {
            AdhanBanner me = live;
            me.setFocusable(true);
            me.setFocusableInTouchMode(true);
            // the card takes the remote a moment late, so the pause key sent above reaches the player in front first
            Ui.main.postDelayed(() -> {
                if (live != me) return;
                try {
                    lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                    ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).updateViewLayout(me, lp);
                    me.requestFocus();
                } catch (Exception ignored) { }
            }, 450);
            if (!Adhan.playRecording(c, me::dismiss)) { me.dismiss(); Adhan.resumeOthers(c); } // card leaves when the adhan ends
        }
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == android.view.KeyEvent.ACTION_UP && (k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER
                || k == android.view.KeyEvent.KEYCODE_BACK)) Adhan.stopRecording(getContext()); // dismisses via the end callback
        return true; // while the adhan plays, nothing reaches the paused app
    }

    private AdhanBanner(Context c, String title, String sub, long stayMs, boolean reminder) {
        super(c);
        this.stayMs = stayMs;
        setWillNotDraw(false);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.dp(26), Ui.dp(14), Ui.dp(18), Ui.dp(18)); // Arabic: text on the left of the crescent, right-aligned
        setMinimumWidth(Ui.dp(460));
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1, Ui.dp(1.2f)));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        col.setGravity(Gravity.END);
        col.addView(label(c, title, 19, 0xFFFFFFFF, "sans-serif-medium"), new LayoutParams(-1, -2));
        TextView s = label(c, sub, 14, 0xD9FFFFFF, "sans-serif");
        s.setPadding(0, Ui.dp(3), 0, 0);
        col.addView(s, new LayoutParams(-1, -2));
        LayoutParams clp = new LayoutParams(0, -2, 1);
        clp.rightMargin = Ui.dp(16);
        addView(col, clp);
        addView(new Crescent(c, reminder), new LayoutParams(Ui.dp(52), Ui.dp(52)));

        setTranslationY(-Ui.dp(130));
        setAlpha(0f);
        animate().translationY(0).alpha(1f).setDuration(520).setInterpolator(EASE).start();
        postOnAnimation(new Runnable() { @Override public void run() { invalidate(); if (live == AdhanBanner.this) postOnAnimationDelayed(this, 120); } });
        if (stayMs > 0) postDelayed(this::dismiss, stayMs);
    }

    private static TextView label(Context c, String s, float size, int color, String face) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.dp(size));
        t.setTextColor(color);
        t.setTypeface(Typeface.create(face, Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setGravity(Gravity.RIGHT); // Arabic lines sit against the crescent
        return t;
    }

    void dismiss() {
        if (live == this) live = null;
        if (getParent() == null && !isAttachedToWindow()) return;
        animate().translationY(-Ui.dp(130)).alpha(0f).setDuration(380).setInterpolator(EASE).withEndAction(() -> {
            try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this); } catch (Exception ignored) { }
        }).start();
    }

    /** Smoked glass body, lit rim, and the gold line that runs out while the card stays. */
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = Ui.dp(26);
        r.set(0, 0, w, h);
        fill.setShader(new LinearGradient(0, 0, 0, h, 0xF2262629, 0xF2161618, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, fill);
        fill.setShader(new RadialGradient(w - Ui.dp(44), h / 2f, Ui.dp(120), 0x33FFD58A, 0x00FFD58A, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, fill); // warm glow behind the crescent
        fill.setShader(null);
        rim.setShader(new LinearGradient(0, 0, 0, h, 0x8CFFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
        float in = rim.getStrokeWidth() / 2;
        r.inset(in, in);
        c.drawRoundRect(r, rad - in, rad - in, rim);
        float left = stayMs > 0 ? 1f - Math.min(1f, (System.currentTimeMillis() - shownAt) / (float) stayMs) : 1f - Adhan.progress();
        float lw = (w - Ui.dp(52)) * left, y = h - Ui.dp(7);
        line.setColor(0x26FFFFFF);
        line.setStrokeWidth(Ui.dp(3));
        line.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(Ui.dp(26), y, w - Ui.dp(26), y, line);
        line.setColor(GOLD);
        c.drawLine(w - Ui.dp(26) - lw, y, w - Ui.dp(26), y, line);
    }

    /** Gold crescent and star on a soft disc; a reminder shows it dimmer. */
    private static final class Crescent extends View {
        private final boolean dim;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Crescent(Context c, boolean dim) { super(c); this.dim = dim; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2, cy = getHeight() / 2f, rr = w / 2;
            p.setShader(new LinearGradient(0, 0, 0, w, 0x40FFD58A, 0x14FFD58A, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rr, p);
            p.setShader(null);
            p.setColor(dim ? 0xCCFFD58A : GOLD);
            Glyphs.draw(c, "moon", p, cx - rr * 0.06f, cy + rr * 0.02f, rr * 1.15f);
            android.graphics.Path star = new android.graphics.Path();
            float sx = cx + rr * 0.34f, sy = cy - rr * 0.30f, so = rr * 0.17f, si = so * 0.42f;
            for (int i = 0; i < 10; i++) {
                double a = Math.PI / 5 * i - Math.PI / 2;
                float rad = i % 2 == 0 ? so : si;
                float x = sx + (float) Math.cos(a) * rad, y = sy + (float) Math.sin(a) * rad;
                if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
            }
            star.close();
            c.drawPath(star, p);
        }
    }
}
