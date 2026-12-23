package com.mo.glasstv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * StandBy (iPhone style) for an idle TV, four faces switched with Left / Right:
 *  Scene  - the Scene backgrounds with the horizon cut-out in front, a centred glass clock between them, drifting for depth.
 *  Photo  - your wallpapers full screen with a slow Ken Burns drift, a giant clock bottom-left, date, weather, prayer.
 *  Bold   - giant coloured numerals on black.
 *  Analog - a big analogue clock beside the date, weather and next prayer.
 * From 10 pm to 6 am the black faces (Bold, Analog) turn deep red so they do not light up a dark room, and the clock moves a few
 * pixels every minute so a TV panel never holds the same image. Any other key closes it.
 */
final class StandBy extends FrameLayout {
    static final String[] FACES = {"scene", "photo", "bold", "analog"};
    private static final int SCENE = 0, PHOTO = 1, BOLD = 2, ANALOG = 3;
    private final MainActivity a;
    private final ImageView[] photos = new ImageView[2];
    private int front, face;
    private final Face faceView;
    private final Scene.Stage stage;
    private final Random rnd = new Random();
    private List<String> srcs;
    private int srcIndex;
    private long dotsUntil;
    private float shiftX, shiftY;
    private boolean ticked;
    private android.animation.Animator drift;
    private final Runnable tick = new Runnable() {
        int lastMin = -1;
        @Override public void run() {
            Calendar now = Calendar.getInstance();
            int min = now.get(Calendar.MINUTE);
            if (min != lastMin) {
                lastMin = min;
                shiftX = (rnd.nextFloat() - 0.5f) * Ui.dp(16); // burn-in guard
                shiftY = (rnd.nextFloat() - 0.5f) * Ui.dp(12);
                if (face == PHOTO && ticked) nextPhoto(); // a new photo every minute
                ticked = true;
                applyNight();
            }
            faceView.invalidate();
            postDelayed(this, face == ANALOG || System.currentTimeMillis() < dotsUntil ? 1000 : 5000);
        }
    };

    StandBy(MainActivity a) {
        super(a);
        this.a = a;
        setBackgroundColor(0xFF000000);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(a);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            photos[i] = v;
            addView(v, new LayoutParams(-1, -1));
        }
        stage = new Scene.Stage(a, 25_000);
        addView(stage, new LayoutParams(-1, -1));
        faceView = new Face();
        addView(faceView, new LayoutParams(-1, -1));
        if (!a.P.bool("sbSceneDone", false)) { a.P.put("sbSceneDone", true); a.P.put("standbyFace", "scene"); } // the new face opens first, once
        String f = a.P.str("standbyFace", "scene");
        for (int i = 0; i < FACES.length; i++) if (FACES[i].equals(f)) face = i;
        post(this::requestFocus);
        Ui.io.execute(() -> {
            List<String> s = Wallpapers.sources(a);
            post(() -> { srcs = s; srcIndex = s.isEmpty() ? 0 : rnd.nextInt(s.size()); showFace(false); });
        });
        post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(tick);
        if (drift != null) drift.cancel();
    }

    /** Left / Right from MainActivity. */
    void switchFace(int dir) {
        face = (face + dir + FACES.length) % FACES.length;
        a.P.put("standbyFace", FACES[face]);
        dotsUntil = System.currentTimeMillis() + 2500;
        showFace(true);
        removeCallbacks(tick);
        post(tick);
    }

    private void showFace(boolean animate) {
        boolean photo = face == PHOTO;
        stage.setVisibility(face == SCENE ? VISIBLE : GONE);
        if (photo && photos[front].getDrawable() == null) nextPhoto();
        for (ImageView v : photos) if (!photo) v.animate().alpha(0f).setDuration(animate ? 300 : 0).start();
        if (photo && photos[front].getDrawable() != null) photos[front].animate().alpha(1f).setDuration(animate ? 500 : 0).start();
        faceView.setAlpha(animate ? 0f : 1f);
        faceView.animate().alpha(1f).setDuration(animate ? 400 : 0).start();
        faceView.invalidate();
    }

    /** Crossfade to the next wallpaper and start its slow drift. */
    private void nextPhoto() {
        if (srcs == null || srcs.isEmpty()) return;
        String src = srcs.get(srcIndex % srcs.size());
        srcIndex++;
        Ui.io.execute(() -> {
            Bitmap b = Wallpapers.load(a, src, 1920);
            if (b == null) return;
            post(() -> {
                if (face != PHOTO) return;
                ImageView back = photos[1 - front], old = photos[front];
                back.setImageBitmap(b);
                back.animate().alpha(1f).setDuration(1400).setInterpolator(null).start();
                old.animate().alpha(0f).setDuration(1400).setInterpolator(null).start();
                // Ken Burns: one long linear drift; transform-only, so the GPU just re-composites one bitmap
                if (drift != null) drift.cancel();
                float dx = (rnd.nextBoolean() ? 1 : -1) * Ui.dp(26), dy = (rnd.nextBoolean() ? 1 : -1) * Ui.dp(14);
                drift = android.animation.ObjectAnimator.ofPropertyValuesHolder(back,
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.09f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.09f),
                        android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, dx),
                        android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, dy));
                drift.setDuration(62_000);
                drift.setInterpolator(new LinearInterpolator());
                drift.start();
                front = 1 - front;
                applyNight();
            });
        });
    }

    /** Night red (10 pm to 6 am) is for the black faces only (Bold, Analog); the Photo face keeps its colours. */
    boolean night() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return face != PHOTO && face != SCENE && a.P.bool("standbyNight", true) && (h >= 22 || h < 6);
    }

    /** Photos are never tinted (kept for call sites; night red applies to the drawn faces). */
    private void applyNight() {
        for (ImageView v : photos) v.setColorFilter(null);
    }

    /** All the drawn content of the Photo, Bold and Analog faces (the Scene face is the Stage view). */
    private final class Face extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG), big = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int scrimH = -1;
        private final Paint scrim = new Paint();

        Face() { super(StandBy.this.getContext()); }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            boolean red = night();
            int fg = red ? 0xFFB3261E : 0xFFFFFFFF, dim = red ? 0xFF7A1A14 : 0xBFFFFFFF;
            Calendar now = Calendar.getInstance();
            c.save();
            c.translate(shiftX, shiftY);
            if (face == PHOTO) photoFace(c, w, h, now, red, fg, dim);
            else if (face == BOLD) boldFace(c, w, h, now, red, fg, dim);
            else if (face == ANALOG) analogFace(c, w, h, now, red, fg, dim);
            c.restore();
            if (System.currentTimeMillis() < dotsUntil) dots(c, w, h, red);
        }

        private void text(float size, int weight, int color) {
            t.setTypeface(Ui.outfit(getContext().getAssets(), weight));
            t.setTextSize(Ui.dp(size));
            t.setColor(color);
            t.setTextAlign(Paint.Align.LEFT);
            t.setShadowLayer(0, 0, 0, 0);
        }

        // ---- Photo: giant clock bottom-left over a soft corner scrim ----
        private void photoFace(Canvas c, int w, int h, Calendar now, boolean red, int fg, int dim) {
            if (scrimH != h) {
                scrim.setShader(new RadialGradient(0, h, Math.max(w, h) * 0.75f, new int[]{0x99000000, 0x4D000000, 0x00000000},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                scrimH = h;
            }
            c.drawRect(-Ui.dp(20), -Ui.dp(20), w + Ui.dp(20), h + Ui.dp(20), scrim);
            float x = Ui.dp(72), base = h - Ui.dp(138); // info lines stay clear of TV overscan
            big.setTypeface(Ui.outfit(getContext().getAssets(), 600));
            big.setTextSize(Ui.dp(196));
            big.setLetterSpacing(-0.025f);
            String hm = new SimpleDateFormat("h:mm", Locale.US).format(now.getTime());
            if (red) { big.setColor(fg); big.setShadowLayer(0, 0, 0, 0); c.drawText(hm, x, base, big); }
            else BigClock.draw(c, this, hm, x, base, big, true);
            text(26, 500, fg);
            t.setShadowLayer(red ? 0 : Ui.dp(10), 0, Ui.dp(1), 0x73000000);
            c.drawText(new SimpleDateFormat("EEEE, d MMMM", Locale.US).format(now.getTime()), x + Ui.dp(8), base - Ui.dp(196) * 0.74f - Ui.dp(18), t);
            info(c, x + Ui.dp(8), base + Ui.dp(44), red, fg, dim);
        }

        // ---- Bold: numerals filling the screen ----
        private void boldFace(Canvas c, int w, int h, Calendar now, boolean red, int fg, int dim) {
            big.setTypeface(Ui.outfit(getContext().getAssets(), 700));
            big.setLetterSpacing(-0.03f);
            big.setShadowLayer(0, 0, 0, 0);
            String hm = new SimpleDateFormat("h:mm", Locale.US).format(now.getTime());
            big.setTextSize(h * 0.62f);
            float tw = big.measureText(hm);
            if (tw > w * 0.86f) { big.setTextSize(big.getTextSize() * w * 0.86f / tw); tw = big.measureText(hm); }
            float x = (w - tw) / 2f, base = h / 2f + big.getTextSize() * 0.36f;
            int[] g = red ? new int[]{0xFFB3261E, 0xFF7A1A14} : palette(now.get(Calendar.HOUR_OF_DAY));
            big.setShader(new LinearGradient(0, base - big.getTextSize() * 0.74f, 0, base, g[0], g[1], Shader.TileMode.CLAMP));
            c.drawText(hm, x, base, big);
            big.setShader(null);
            text(24, 500, dim);
            c.drawText(new SimpleDateFormat("EEEE, d MMMM", Locale.US).format(now.getTime()), x + Ui.dp(10), base - big.getTextSize() * 0.74f - Ui.dp(22), t);
            info(c, x + Ui.dp(10), base + Ui.dp(52), red, fg, dim);
        }

        /** Numeral colours by time of day: dawn peach, day sky, sunset amber, night lavender. */
        private int[] palette(int hour) {
            if (hour >= 5 && hour < 9) return new int[]{0xFFFFD8B8, 0xFFFF8E72};
            if (hour >= 9 && hour < 16) return new int[]{0xFFBFE6FF, 0xFF4FA3FF};
            if (hour >= 16 && hour < 19) return new int[]{0xFFFFE08A, 0xFFFF7A3D};
            return new int[]{0xFFE2D9FF, 0xFF8B7CFF};
        }

        // ---- Analog: the classic face with the info column ----
        private void analogFace(Canvas c, int w, int h, Calendar now, boolean red, int fg, int dim) {
            int accent = red ? 0xFFB3261E : 0xFFFF9F0A;
            float half = w / 2f, cx = half / 2f + Ui.dp(30), cy = h / 2f, rad = Math.min(half, h) * 0.38f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(red ? 0xFF1A0402 : 0xFF121214);
            c.drawCircle(cx, cy, rad, p);
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 60; i++) {
                double ang = Math.PI * 2 * i / 60;
                boolean major = i % 5 == 0;
                float r1 = rad * (major ? 0.84f : 0.89f), r2 = rad * 0.93f;
                p.setColor(major ? fg : (red ? 0xFF4A0F0B : 0x59FFFFFF));
                p.setStrokeWidth(Ui.dp(major ? 3 : 1.2f));
                c.drawLine(cx + (float) Math.sin(ang) * r1, cy - (float) Math.cos(ang) * r1, cx + (float) Math.sin(ang) * r2, cy - (float) Math.cos(ang) * r2, p);
            }
            text(0, 600, fg);
            t.setTextSize(rad * 0.15f);
            t.setTextAlign(Paint.Align.CENTER);
            for (int n = 1; n <= 12; n++) {
                double ang = Math.PI * 2 * n / 12;
                c.drawText(String.valueOf(n), cx + (float) Math.sin(ang) * rad * 0.68f, cy - (float) Math.cos(ang) * rad * 0.68f + t.getTextSize() / 3, t);
            }
            float sec = now.get(Calendar.SECOND), min = now.get(Calendar.MINUTE) + sec / 60f, hr = now.get(Calendar.HOUR) + min / 60f;
            hand(c, cx, cy, hr / 12f, rad * 0.5f, Ui.dp(7), fg);
            hand(c, cx, cy, min / 60f, rad * 0.78f, Ui.dp(5), fg);
            hand(c, cx, cy, sec / 60f, rad * 0.86f, Ui.dp(2), accent);
            p.setStyle(Paint.Style.FILL);
            p.setColor(accent);
            c.drawCircle(cx, cy, Ui.dp(5), p);
            float rx = half + Ui.dp(40), y = h / 2f - Ui.dp(110);
            text(22, 600, accent);
            c.drawText(new SimpleDateFormat("EEEE", Locale.US).format(now.getTime()).toUpperCase(Locale.US), rx, y, t);
            text(120, 300, fg);
            c.drawText(String.valueOf(now.get(Calendar.DAY_OF_MONTH)), rx - Ui.dp(4), y + Ui.dp(112), t);
            text(22, 400, dim);
            c.drawText(new SimpleDateFormat("MMMM yyyy", Locale.US).format(now.getTime()), rx, y + Ui.dp(146), t);
            info(c, rx, y + Ui.dp(200), red, fg, dim);
        }

        /** One line: weather icon + temperature + condition, then the next prayer under it. */
        private void info(Canvas c, float x, float y, boolean red, int fg, int dim) {
            Weather.Data d = Weather.data;
            float lineX = x;
            if (d != null) {
                if (!red) { WxIcon.draw(c, d.code, d.day, x + Ui.dp(14), y - Ui.dp(8), Ui.dp(30)); lineX = x + Ui.dp(38); }
                text(24, 500, fg);
                if (!red && face == PHOTO) t.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x73000000);
                c.drawText(d.temp + "°  " + Weather.describe(d.code), lineX, y, t);
                y += Ui.dp(36);
            }
            if (a.P.bool("prayer", true)) {
                int[] n = Prayer.next(a.P);
                int hh = n[2] / 60, mm = n[2] % 60;
                text(19, 500, red ? fg : 0xFFFFD58A);
                if (!red && face == PHOTO) t.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x73000000);
                c.drawText(Hijri.name(n[0]) + "  " + Prayer.fmt(n[1]) + "  ·  in " + (hh > 0 ? hh + " h " : "") + mm + " min", x, y, t);
            }
        }

        private void dots(Canvas c, int w, int h, boolean red) {
            float r0 = Ui.dp(4), gap = Ui.dp(14), x0 = w / 2f - gap * (FACES.length - 1) / 2f, y = h - Ui.dp(28);
            for (int i = 0; i < FACES.length; i++) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(i == face ? (red ? 0xFFB3261E : 0xFFFFFFFF) : (red ? 0xFF4A0F0B : 0x59FFFFFF));
                c.drawCircle(x0 + i * gap, y, r0, p);
            }
        }

        private void hand(Canvas c, float cx, float cy, float frac, float len, float width, int color) {
            double ang = Math.PI * 2 * frac;
            p.setColor(color);
            p.setStrokeWidth(width);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(cx - (float) Math.sin(ang) * len * 0.12f, cy + (float) Math.cos(ang) * len * 0.12f,
                    cx + (float) Math.sin(ang) * len, cy - (float) Math.cos(ang) * len, p);
        }
    }
}
