package com.mo.glasstv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;

/**
 * tvOS-style app card: 16:9 rounded rectangle filled by the app banner. On focus it lifts with a
 * soft offset shadow, scales, leans toward the D-pad direction, catches one specular sweep and shows
 * its name underneath (motion after Kevsosmooth/glass-launcher FocusMotion, MIT).
 * With no app, it renders as a glass text button (Control Center, hints).
 */
final class Tile extends View {
    static int lastDir; // -1 left, +1 right, 0 vertical
    static boolean reducedMotion;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);

    final Apps.App app;
    private final String label;
    private final boolean card, locked;
    boolean iconLook; // dock tile: square, the app's icon centred on its colour instead of the wide banner
    boolean noName;   // the wide Keep watching card carries its own title: no name under it when focused
    private final Glass.Pane glass;
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
            sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
            bg = new Paint(Paint.ANTI_ALIAS_FLAG), top = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF r = new RectF(), rimR = new RectF();
    private final Matrix sm = new Matrix();
    private float sheen = -1, focusT, radius;
    private String shownLabel = "", shownName = "";
    private ValueAnimator sheenAnim, focusAnim;
    private LinearGradient sheenShader;

    Tile(Context c, Apps.App app, String label) {
        super(c);
        this.app = app;
        this.card = app != null;
        this.locked = card && Prefs.get(c).list("locked").contains(app.pkg); // tiles are rebuilt when locks change
        this.label = label != null ? label : app != null ? app.label : "";
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setFocusableInTouchMode(true);
        setClickable(true);
        setLongClickable(true);
        glass = new Glass.Pane(this, !card, 14);
        white.setColor(0xFFF5F5F7);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Ui.dp(1));
        text.setTypeface(Ui.bold);
        text.setTextSize(Ui.dp(13));
        name.setTypeface(Ui.bold);
        name.setTextSize(Ui.dp(12));
        name.setTextAlign(Paint.Align.CENTER);
        name.setColor(0xFFFFFFFF);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        setOnFocusChangeListener((v, f) -> onFocus(f));
        if (card) setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /**
     * A resting card is one cached image; only the one being focused, or settling back, draws live (its name sits
     * outside the card's bounds, which a layer would clip).
     */
    private void rest() {
        if (card) setLayerType(focusT == 0 && sheen < 0 && !isFocused() ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE, null);
    }

    private void onFocus(boolean f) {
        if (card) setLayerType(LAYER_TYPE_NONE, null);
        if (focusAnim != null) focusAnim.cancel();
        focusAnim = ValueAnimator.ofFloat(focusT, f ? 1 : 0).setDuration(reducedMotion ? 120 : f ? 280 : 200);
        focusAnim.setInterpolator(EASE_OUT);
        focusAnim.addUpdateListener(a -> { focusT = (float) a.getAnimatedValue(); invalidate(); });
        focusAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { rest(); }
        });
        focusAnim.start();
        animate().cancel();
        if (f && getContext() instanceof MainActivity) ((MainActivity) getContext()).onTileFocus(this);
        float s = card ? 1.12f : 1.06f;
        if (f) {
            setRotationY(reducedMotion ? 0 : lastDir * -8f);
            animate().scaleX(s).scaleY(s).rotationY(0)
                    .setDuration(reducedMotion ? 120 : 460).setInterpolator(EASE_OUT).start();
            if (!reducedMotion && card) startSheen();
        } else {
            animate().scaleX(1f).scaleY(1f).rotationY(0)
                    .setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
            if (sheenAnim != null) sheenAnim.cancel();
            sheen = -1;
        }
    }

    private void startSheen() {
        if (sheenAnim != null) sheenAnim.cancel();
        sheenAnim = ValueAnimator.ofFloat(0, 1).setDuration(820);
        sheenAnim.setStartDelay(120);
        sheenAnim.setInterpolator(EASE_OUT);
        sheenAnim.addUpdateListener(a -> { sheen = (float) a.getAnimatedValue(); invalidate(); });
        sheenAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { sheen = -1; invalidate(); }
        });
        sheenAnim.start();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        radius = card ? (iconLook ? h * 0.24f : Math.min(Ui.dp(14), h * 0.16f)) : h / 2f;
        r.set(0, 0, w, h);
        rimR.set(r);
        rimR.inset(rim.getStrokeWidth() / 2, rim.getStrokeWidth() / 2);
        clip.reset();
        clip.addRoundRect(r, radius, radius, Path.Direction.CW);
        sheenShader = new LinearGradient(0, 0, w * 0.45f, 0, new int[]{0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        sheenPaint.setShader(sheenShader);
        rim.setShader(new LinearGradient(0, 0, 0, h, 0x80FFFFFF, 0x10FFFFFF, Shader.TileMode.CLAMP));
        top.setShader(new LinearGradient(0, 0, 0, h * 0.55f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        if (card) {
            int c = app.color;
            bg.setShader(new LinearGradient(0, 0, 0, h, shade(c, 1.15f), shade(c, 0.55f), Shader.TileMode.CLAMP));
        }
        int pad = card ? 0 : Ui.dp(40);
        shownLabel = TextUtils.ellipsize(label, new TextPaint(text), Math.max(0, w - pad), TextUtils.TruncateAt.END).toString();
        shownName = TextUtils.ellipsize(label, name, w * 1.3f, TextUtils.TruncateAt.END).toString();
        invalidateOutline();
    }

    private static int shade(int c, float f) {
        int r = Math.min(255, (int) (((c >> 16) & 255) * f)), g = Math.min(255, (int) (((c >> 8) & 255) * f)), b = Math.min(255, (int) ((c & 255) * f));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (card) drawCard(c, w, h); else drawButton(c, w, h);
    }

    /**
     * The card face (banner or icon on a tint, corners already rounded) is rendered once per app and
     * size into a bitmap: no clipPath (stencil) and no drawable scaling on every frame, which the
     * Mali-450 GPU paid for on each animation step.
     */
    private android.graphics.Bitmap face(int w, int h) {
        android.graphics.Bitmap f = iconLook ? app.faceIcon : app.face;
        if (f != null && f.getWidth() == w && f.getHeight() == h) return f;
        android.graphics.Bitmap raw = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas rc = new Canvas(raw);
        Drawable banner = app.banner;
        if (iconLook) { // the icon on the app's colour; a banner is shown whole (fit) when there is no icon
            rc.drawRect(r, bg);
            Drawable d = app.icon != null ? app.icon : banner;
            if (d != null) {
                int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
                float fill = app.icon != null ? 0.66f : 0.84f;
                float s = Math.min(w * fill / iw, h * fill / ih);
                int dw = Math.round(iw * s), dh = Math.round(ih * s);
                d.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
                d.draw(rc);
            }
            banner = null;
        }
        if (banner != null) {
            int iw = Math.max(1, banner.getIntrinsicWidth()), ih = Math.max(1, banner.getIntrinsicHeight());
            float s = Math.max(w / (float) iw, h / (float) ih);
            int dw = Math.round(iw * s), dh = Math.round(ih * s);
            banner.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
            banner.draw(rc);
        } else {
            rc.drawRect(r, bg);
            Drawable icon = app.icon;
            if (icon != null) {
                int is = (int) (h * 0.5f);
                icon.setBounds((w - is) / 2, (h - is) / 2, (w + is) / 2, (h + is) / 2);
                icon.draw(rc);
            }
        }
        f = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(f).drawRoundRect(r, radius, radius, p);
        raw.recycle();
        if (iconLook) app.faceIcon = f; else app.face = f;
        return f;
    }

    private final Paint facePaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private void drawCard(Canvas c, int w, int h) {
        c.drawBitmap(face(w, h), 0, 0, facePaint);
        if (focusT > 0) {
            top.setAlpha((int) (255 * focusT));
            c.drawRoundRect(r, radius, radius, top);
        }
        if (sheen >= 0) {
            sm.setTranslate(-w * 0.6f + sheen * w * 1.8f, 0);
            sm.preSkew(-0.5f, 0);
            sheenShader.setLocalMatrix(sm);
            c.drawRoundRect(r, radius, radius, sheenPaint);
        }
        if (locked) {
            float br = Ui.dp(11), bx = w - Ui.dp(8) - br, by = Ui.dp(8) + br;
            white.setAlpha(235);
            c.drawCircle(bx, by, br, white);
            text.setColor(0xFF111114);
            Glyphs.draw(c, "lock", text, bx, by, Ui.dp(13));
        }
        rim.setAlpha((int) (110 + 145 * focusT));
        c.drawRoundRect(rimR, radius, radius, rim);
        if (focusT > 0.01f && !noName) {
            name.setAlpha((int) (255 * focusT));
            c.drawText(shownName, w / 2f, h + Ui.dp(12) + name.getTextSize() * focusT, name);
        }
    }

    private void drawButton(Canvas c, int w, int h) {
        glass.setBounds(0, 0, w, h);
        glass.draw(c);
        if (focusT > 0) {
            white.setAlpha((int) (255 * focusT));
            c.drawRoundRect(r, radius, radius, white);
        }
        text.setColor(focusT > 0.5f ? 0xFF111114 : 0xFFFFFFFF);
        c.drawText(shownLabel, (w - text.measureText(shownLabel)) / 2f, h / 2f + text.getTextSize() / 3f, text);
    }
}
