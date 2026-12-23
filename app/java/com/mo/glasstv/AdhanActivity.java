package com.mo.glasstv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Calendar;

/**
 * The full adhan in Glass TV's look: the wallpaper frosted behind a warm dark scrim, the prayer's name large with
 * a slow golden glow, the time and city, today's five prayers with this one lit, the recording's progress, and a
 * focused "Stop" button. Opens over any app in its own task, so that app returns when it closes. Other media is
 * paused, the volume is set for the adhan and put back exactly afterwards. OK, Back or Home stop it; it closes by
 * itself when the recording ends.
 */
public class AdhanActivity extends Activity {
    static volatile boolean running;
    private static final PathInterpolator EASE = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private static final int GOLD = 0xFFFFD58A;
    private static final long MAX_MS = 12 * 60_000L;
    private boolean closing;
    private Progress progress;
    private final Runnable timeout = this::close;

    static void open(Context c, int prayer) {
        c.startActivity(new Intent(c, AdhanActivity.class).putExtra("prayer", prayer).putExtra("home", MainActivity.inFront)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        EgyptTime.apply(this);
        Ui.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int prayer = getIntent().getIntExtra("prayer", -1);
        Prefs p = Prefs.get(this);
        Prayer.configure(p);

        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.addView(new Backdrop(this), new FrameLayout.LayoutParams(-1, -1));
        Glow glow = new Glow(this);
        root.addView(glow, new FrameLayout.LayoutParams(-1, -1));

        int[] t = Prayer.times(Calendar.getInstance(), p.lat(), p.lon());
        String city = p.str("cityName", "");
        String name = prayer >= 0 && prayer < Prayer.NAMES.length ? Hijri.name(prayer) : "الأذان";
        int side = Ui.dp(84);

        // top bar: what is happening on the right, where and when on the left
        LinearLayout top = rtlRow();
        top.setPadding(side, Ui.dp(52), side, 0);
        TextView title = text("حان الآن موعد أذان", 26, 0xE6FFE9C2, CAIRO_SEMI);
        title.setGravity(Gravity.RIGHT);
        top.addView(text((prayer >= 0 ? ar(Prayer.fmt(t[prayer])) : "") + (city.isEmpty() ? "" : "   •   " + city), 26, 0xFFFFFFFF, CAIRO_SEMI));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // middle: the prayer large on the right, today's times on the left
        LinearLayout row = rtlRow();
        row.setPadding(side, 0, side, 0);
        root.addView(row, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.RIGHT);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1.3f));
        TextView big = text(name, 150, GOLD, RUQAA);
        big.setGravity(Gravity.RIGHT);
        big.setShadowLayer(Ui.dp(28), 0, Ui.dp(6), 0x80000000);
        big.setIncludeFontPadding(false);
        big.setPadding(0, Ui.dp(6), Ui.dp(10), Ui.dp(10));
        big.addOnLayoutChangeListener((v, l, tp, r, bt, ol, ot, or, ob) -> {
            big.getPaint().setShader(new LinearGradient(0, 0, 0, bt - tp, new int[]{0xFFFFF6E0, 0xFFFFD58A, 0xFFC9963F}, null, Shader.TileMode.CLAMP));
            big.invalidate();
        });
        col.addView(big);
        col.addView(new Ornament(this), new LinearLayout.LayoutParams(Ui.dp(420), Ui.dp(30)));
        TextView call = text("حيَّ على الصلاة  ·  حيَّ على الفلاح", 24, 0xB3FFE9C2, CAIRO);
        call.setGravity(Gravity.RIGHT);
        call.setPadding(0, Ui.dp(12), 0, 0);
        col.addView(call);

        // bottom bar: the recording's progress across, Stop at the far end
        LinearLayout bottom = rtlRow();
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(side, 0, side - Ui.dp(12), Ui.dp(52));
        bottom.setClipToPadding(false);
        progress = new Progress(this);
        bottom.addView(progress, new LinearLayout.LayoutParams(0, Ui.dp(4), 1));
        TextView stop = text("إيقاف الأذان", 20, 0xFFFFFFFF, CAIRO_SEMI);
        stop.setFocusable(true);
        stop.setClickable(true);
        stop.setPadding(Ui.dp(40), 0, Ui.dp(40), 0);
        stop.setGravity(Gravity.CENTER);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(Ui.dp(26));
        stop.setBackground(pill);
        stop.setOnFocusChangeListener((v, f) -> {
            pill.setColor(f ? GOLD : 0x2EFFFFFF);
            pill.setStroke(Math.max(1, Ui.dp(1)), f ? 0x00000000 : 0x55FFD58A);
            stop.setTextColor(f ? 0xFF2A1C08 : 0xFFFFFFFF);
            stop.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(220).setInterpolator(EASE).start();
        });
        stop.setOnClickListener(v -> close());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, Ui.dp(52));
        blp.leftMargin = Ui.dp(36);
        blp.rightMargin = Ui.dp(12); // room for the focus zoom
        bottom.addView(stop, blp);
        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        top.setAlpha(0f);
        top.animate().alpha(1f).setDuration(700).start();
        bottom.setAlpha(0f);
        bottom.animate().alpha(1f).setStartDelay(400).setDuration(700).start();

        // today's five prayers, a glass card, this one lit
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        card.setPadding(Ui.dp(14), Ui.dp(18), Ui.dp(14), Ui.dp(18));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0x47000000);
        sb.setStroke(Math.max(1, Ui.dp(1)), 0x40FFD58A);
        sb.setCornerRadius(Ui.dp(26));
        card.setBackground(sb);
        TextView head = text("مواقيت اليوم", 18, 0xB3FFE9C2, CAIRO_SEMI);
        head.setPadding(0, 0, 0, Ui.dp(10));
        card.addView(head);
        for (int i : Adhan.FIVE) {
            boolean now = i == prayer;
            LinearLayout line = rtlRow();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(Ui.dp(22), Ui.dp(10), Ui.dp(22), Ui.dp(10));
            if (now) { GradientDrawable g = new GradientDrawable(); g.setColor(0x33FFD58A); g.setStroke(Math.max(1, Ui.dp(1)), 0x80FFD58A); g.setCornerRadius(Ui.dp(16)); line.setBackground(g); }
            line.addView(text(ar(Prayer.fmt(t[i])), 22, now ? 0xFFFFFFFF : 0x99FFFFFF, now ? CAIRO_SEMI : CAIRO));
            TextView n = text(Hijri.name(i), 22, now ? GOLD : 0xD9FFFFFF, now ? CAIRO_SEMI : CAIRO);
            n.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            line.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 0.7f);
        clp.rightMargin = Ui.dp(60);
        row.addView(card, 0, clp); // left of the prayer
        card.setAlpha(0f);
        card.setTranslationX(-Ui.dp(24));
        card.animate().alpha(1f).translationX(0).setStartDelay(250).setDuration(700).setInterpolator(EASE).start();

        setContentView(root);
        stop.requestFocus();
        col.setAlpha(0f);
        col.setTranslationY(Ui.dp(18));
        col.animate().alpha(1f).translationY(0).setDuration(700).setInterpolator(EASE).start();

        File audio = Adhan.recording(this);
        if (audio == null) { close(); return; }
        play(audio);
        Ui.main.postDelayed(timeout, MAX_MS);
    }

    private static final String RUQAA = "aref_ruqaa_bold", CAIRO = "cairo_regular", CAIRO_SEMI = "cairo_semibold";
    private static final java.util.Map<String, Typeface> FACES = new java.util.HashMap<>();

    /** Bundled fonts (assets/fonts, SIL OFL); the system sans if one is missing. */
    private Typeface face(String name) {
        Typeface f = FACES.get(name);
        if (f == null) {
            try { f = Typeface.createFromAsset(getAssets(), "fonts/" + name + ".ttf"); } catch (Exception e) { f = Typeface.create("sans-serif", Typeface.NORMAL); }
            FACES.put(name, f);
        }
        return f;
    }

    private LinearLayout rtlRow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // children added left to right
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** "5:04 AM" -> "5:04 ص". */
    private static String ar(String time) { return time.replace(" AM", " ص").replace(" PM", " م"); }

    private TextView text(String s, float size, int color, String face) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.dp(size));
        t.setTextColor(color);
        t.setTypeface(face(face));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(true);
        return t;
    }

    private void play(File f) {
        if (!Adhan.playRecording(this, () -> { if (!closing) close(); })) close();
        progress.track(true);
    }

    private void close() {
        if (closing) return;
        closing = true;
        Ui.main.removeCallbacks(timeout);
        if (progress != null) progress.track(false);
        Adhan.stopRecording(this); // volume back, paused apps resume
        // our own task closes onto whatever task is next; if it came up over the home screen, go back there
        // our own task closes onto the app underneath (still on the same screen); over the home screen, go back there
        if (getIntent().getBooleanExtra("home", false))
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        finish();
        overridePendingTransition(0, android.R.anim.fade_out);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_UP && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) { close(); return true; }
        return super.dispatchKeyEvent(e);
    }

    private boolean userLeft;

    @Override protected void onUserLeaveHint() { userLeft = true; close(); }

    /** Another app took the screen (one still starting up when the adhan fired): the adhan comes back on top. */
    @Override protected void onStop() {
        super.onStop();
        if (closing || userLeft || !Adhan.playing()) { close(); return; }
        Ui.main.postDelayed(() -> {
            if (!closing && Adhan.playing()) startActivity(new Intent(this, AdhanActivity.class).putExtras(getIntent())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        }, 300);
    }

    /** The wallpaper, frosted, under a warm dark scrim. */
    private static final class Backdrop extends View {
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG), scrim = new Paint(), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        Backdrop(Context c) {
            super(c);
            if (Glass.blur == null) Ui.io.execute(() -> { Bitmap w = Wallpapers.current(c); if (w != null) Ui.post(() -> { Glass.setSource(w); invalidate(); }); });
        }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            Bitmap b = Glass.blur;
            if (b != null) c.drawBitmap(b, null, new Rect(0, 0, w, h), p); else c.drawColor(0xFF0B0B10);
            scrim.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xB3140F08, 0x99000000, 0xE6000000}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, scrim);
            // faint lattice of eight-pointed stars, fading towards the centre so the text stays clean
            float step = Ui.dp(120);
            for (float y = step / 2; y < h; y += step)
                for (float x = step / 2; x < w; x += step) {
                    float dx = (x - w / 2) / (w / 2), dy = (y - h / 2) / (h / 2);
                    float d = Math.min(1f, (float) Math.sqrt(dx * dx + dy * dy));
                    int a = (int) (22 * d * d * d);
                    if (a > 2) star(c, line, x, y, step * 0.32f, (a << 24) | 0xFFD58A, Paint.Style.STROKE, Math.max(1, Ui.dp(1)));
                }
        }
    }

    /** Gold rule under the name: two fading lines meeting an eight-pointed star (Rub el Hizb). */
    private static final class Ornament extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Ornament(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = h * 0.42f;
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, cx - r * 1.6f, 0, 0x00FFD58A, 0xCCFFD58A, Shader.TileMode.CLAMP));
            c.drawRect(0, cy - Ui.dp(1) / 2f, cx - r * 1.6f, cy + Ui.dp(1) / 2f + 1, p);
            p.setShader(new LinearGradient(cx + r * 1.6f, 0, w, 0, 0xCCFFD58A, 0x00FFD58A, Shader.TileMode.CLAMP));
            c.drawRect(cx + r * 1.6f, cy - Ui.dp(1) / 2f, w, cy + Ui.dp(1) / 2f + 1, p);
            p.setShader(null);
            star(c, p, cx, cy, r, GOLD, Paint.Style.STROKE, Math.max(1.5f, Ui.dp(1.5f)));
            p.setStyle(Paint.Style.FILL);
            p.setColor(GOLD);
            c.drawCircle(cx, cy, r * 0.22f, p);
            c.drawCircle(cx - r * 2.2f, cy, r * 0.12f, p);
            c.drawCircle(cx + r * 2.2f, cy, r * 0.12f, p);
        }
    }

    /** Two overlapping squares: the eight-pointed star. */
    static void star(Canvas c, Paint p, float cx, float cy, float r, int color, Paint.Style style, float stroke) {
        p.setStyle(style);
        p.setStrokeWidth(stroke);
        p.setColor(color);
        float s = r * 0.72f;
        c.drawRect(cx - s, cy - s, cx + s, cy + s, p);
        c.save();
        c.rotate(45, cx, cy);
        c.drawRect(cx - s, cy - s, cx + s, cy + s, p);
        c.restore();
    }

    /** A slow golden glow behind the name (breathing, 3.2 s). */
    private static final class Glow extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Glow(Context c) {
            super(c);
            setAlpha(0.55f);
            animate().alpha(1f).setDuration(1600).withEndAction(new Runnable() {
                boolean up;
                @Override public void run() {
                    if (!isAttachedToWindow()) return; // the page closed: stop breathing
                    up = !up;
                    animate().alpha(up ? 0.55f : 1f).setDuration(1600).withEndAction(this).start();
                }
            }).start();
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setShader(new RadialGradient(w / 2, h * 0.42f, h * 0.5f, 0x4DFFC46B, 0x00FFC46B, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
        }
    }

    /** Thin glass track with the recording's progress in gold, filling right to left. */
    private static final class Progress extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private boolean on;
        Progress(Context c) { super(c); }
        void track(boolean t) { on = t; postInvalidateOnAnimation(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), f = Adhan.progress();
            r.set(0, 0, w, h);
            p.setColor(0x2EFFFFFF);
            c.drawRoundRect(r, h / 2, h / 2, p);
            r.set(w - w * f, 0, w, h);
            p.setColor(GOLD);
            c.drawRoundRect(r, h / 2, h / 2, p);
            if (on) postInvalidateDelayed(250);
        }
    }
}
