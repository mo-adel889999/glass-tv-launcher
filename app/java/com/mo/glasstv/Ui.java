package com.mo.glasstv;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared UI helpers: units, fonts, threads. */
final class Ui {
    static float density = 2f;
    static int screenW = 1920, screenH = 1080;
    static Typeface font = Typeface.SANS_SERIF, bold = Typeface.DEFAULT_BOLD, light = Typeface.SANS_SERIF;
    static final Handler main = new Handler(Looper.getMainLooper());
    static final ExecutorService io = Executors.newFixedThreadPool(3);
    private static boolean ready;
    private static String fontName = "";

    static void init(Context c) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        Prefs p = Prefs.get(c);
        float scale = 1f;
        try { scale = Float.parseFloat(p.str("uiScale", "1")); } catch (Exception ignored) { }
        density = m.density * Math.max(0.8f, Math.min(1.25f, scale)); // Appearance > UI size
        screenW = Math.max(m.widthPixels, m.heightPixels);
        screenH = Math.min(m.widthPixels, m.heightPixels);
        String f = p.str("font", "outfit");
        if (ready && f.equals(fontName)) return;
        ready = true;
        fontName = f;
        if ("system".equals(f)) {
            font = Typeface.create("sans-serif", Typeface.NORMAL);
            bold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            light = Typeface.create("sans-serif-light", Typeface.NORMAL);
            return;
        }
        try {
            Typeface t = Typeface.createFromAsset(c.getAssets(), "fonts/outfit.ttf");
            font = Typeface.create(t, Typeface.NORMAL);
            bold = Typeface.create(t, Typeface.BOLD);
            light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        } catch (Exception ignored) { }
    }

    static int dp(float v) { return Math.round(v * density); }

    /** The keyboard's DONE (or Enter) presses the dialog's confirm button. */
    static void doneSubmits(android.widget.EditText e, android.app.AlertDialog d) {
        // one line, so the keyboard offers DONE; setInputType keeps password masking (setSingleLine would drop it)
        int t = e.getInputType();
        if ((t & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) e.setInputType(t & ~android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        e.setOnEditorActionListener((v, id, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER && ev.getAction() == android.view.KeyEvent.ACTION_DOWN;
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_DONE && !enter) return false;
            android.widget.Button ok = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
            if (ok != null) ok.performClick();
            return true;
        });
    }

    private static final java.util.Map<Integer, Typeface> outfit = new java.util.HashMap<>();

    /** Outfit (bundled variable font) at a given weight, for the big clocks; system sans if it can't load. */
    static Typeface outfit(android.content.res.AssetManager am, int weight) {
        Typeface t = outfit.get(weight);
        if (t != null) return t;
        try { t = new Typeface.Builder(am, "fonts/outfit.ttf").setFontVariationSettings("'wght' " + weight).build(); }
        catch (Exception e) { t = null; }
        if (t == null) t = Typeface.create(weight >= 600 ? "sans-serif-black" : "sans-serif-medium", Typeface.NORMAL);
        outfit.put(weight, t);
        return t;
    }

    static TextView text(Context c, float sizeDp, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(sizeDp)); // follows the UI size setting
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        t.setShadowLayer(dp(6), 0, dp(1), 0x66000000);
        t.setGravity(Gravity.START);
        return t;
    }

    static void post(Runnable r) { main.post(r); }
}
