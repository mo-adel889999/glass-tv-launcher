package com.mo.glasstv;

import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * First-run setup, tvOS style: Welcome, Home screen and Accessibility, location, look, all set.
 * Black stage, one column, white focus plates, page dots. Run again from Settings.
 */
final class SetupWizard extends FrameLayout {
    private static final double[][] CITIES = {{30.0444, 31.2357}, {31.2001, 29.9187}, {30.0131, 31.2089}, {27.1783, 31.1859},
            {24.7136, 46.6753}, {21.4858, 39.1925}, {25.2048, 55.2708}, {29.3759, 47.9774}, {25.2854, 51.531}, {31.9539, 35.9106}};
    private static final String[] CITY_NAMES = {"Cairo", "Alexandria", "Giza", "Asyut", "Riyadh", "Jeddah", "Dubai", "Kuwait City", "Doha", "Amman"};
    private final MainActivity a;
    private final LinearLayout col;
    private final Dots dots;
    private int page;

    SetupWizard(MainActivity a) {
        super(a);
        this.a = a;
        setBackgroundColor(0xFF000000);
        setClickable(true);
        setFocusable(false); // focus belongs to the rows, never to the stage itself
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(col, new FrameLayout.LayoutParams(Ui.dp(460), -2, Gravity.CENTER));
        dots = new Dots(a);
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(Ui.dp(120), Ui.dp(14), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dp.bottomMargin = Ui.dp(28);
        addView(dots, dp);
        show(0);
    }

    private void show(int p) {
        page = p;
        dots.page = p;
        dots.invalidate();
        col.removeAllViews();
        col.setAlpha(0);
        col.setTranslationY(Ui.dp(12));
        col.animate().alpha(1).translationY(0).setDuration(380).start();
        switch (p) {
            case 0:
                head("Welcome", "Welcome to Glass TV · an Apple TV-style home screen");
                row("tv", 0xFF0A84FF, "Get Started", "Start setup", false, () -> show(1));
                break;
            case 1: {
                head("Home Screen & Accessibility", "Make Glass TV your home screen and turn on the service that catches the Home button.");
                boolean home = isDefault(), acc = HomeKeyService.inst != null;
                row("tv", 0xFF0A84FF, "Make Glass TV the Home Screen", home ? "Enabled" : "Press to enable", home, () -> {
                    try { a.startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception e) { a.toast("This device has no launcher chooser. Use tools/install.sh from a computer"); }
                });
                row("lock", 0xFF34C759, "Turn On Accessibility", acc ? "On (catches the Home button)" : "Settings ← Accessibility ← Glass TV", acc, () -> {
                    try { a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception ignored) { }
                });
                row(null, 0, "Continue", "", false, () -> show(2));
                break;
            }
            case 2: {
                head("Location", "For prayer times and weather. You can use your phone's location later from the phone page.");
                int sel = -1;
                for (int i = 0; i < CITIES.length; i++)
                    if (Math.abs(a.P.lat() - CITIES[i][0]) < 0.05 && Math.abs(a.P.lon() - CITIES[i][1]) < 0.05) sel = i;
                for (int i = 0; i < 5; i++) {
                    int k = i;
                    row(null, 0, CITY_NAMES[i], "", k == sel, () -> pick(k));
                }
                row(null, 0, "More cities…", "", false, () -> a.dialog().setItems(CITY_NAMES, (d, w) -> pick(w)).show());
                break;
            }
            case 3:
                head("Appearance", "You can change all of this later in Settings ← Appearance.");
                row("glass", 0xFF5E5CE6, "Liquid Glass", "Translucent glass", Glass.enabled, () -> { setGlass(true); show(3); });
                row("glass", 0xFF8E8E93, "Solid", "Faster on weaker devices", !Glass.enabled, () -> { setGlass(false); show(3); });
                row(null, 0, "Continue", "", false, () -> show(4));
                break;
            default: {
                Check ok = new Check(a);
                col.addView(ok, new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
                head("You're All Set", "Setup is done. You can run it again anytime from Settings.");
                row(null, 0, "Go to Home Screen", "", false, this::finish);
            }
        }
        postDelayed(() -> { for (int i = 0; i < col.getChildCount(); i++) if (col.getChildAt(i).isFocusable()) { col.getChildAt(i).requestFocus(); break; } }, 80);
    }

    private void pick(int i) {
        a.P.put("lat", String.valueOf(CITIES[i][0]));
        a.P.put("lon", String.valueOf(CITIES[i][1]));
        a.P.put("cityKey", "");
        a.refreshPrayer();
        show(3);
    }

    private void setGlass(boolean on) { Glass.enabled = on; a.P.put("glass", on); Glass.invalidateAll(); }

    private void finish() {
        a.P.put("setupDone", true);
        a.closeOverlay(this);
    }

    private boolean isDefault() {
        android.content.pm.ResolveInfo ri = a.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && a.getPackageName().equals(ri.activityInfo.packageName);
    }

    private void head(String title, String sub) {
        TextView t = Ui.text(a, 30, 0xFFFFFFFF, android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        t.setText(title);
        t.setGravity(Gravity.CENTER);
        t.setShadowLayer(0, 0, 0, 0);
        col.addView(t);
        TextView s = Ui.text(a, 12, 0x99FFFFFF, Ui.font);
        s.setText(sub);
        s.setGravity(Gravity.CENTER);
        s.setShadowLayer(0, 0, 0, 0);
        s.setPadding(0, Ui.dp(8), 0, Ui.dp(26));
        col.addView(s);
    }

    private void row(String glyph, int color, String title, String value, boolean check, Runnable click) {
        SettingsScreen.Row r = new SettingsScreen.Row(a, glyph, color, title, value, false, check);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(48));
        p.bottomMargin = Ui.dp(9);
        col.addView(r, p);
        r.setOnClickListener(v -> click.run());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) { if (page > 0) show(page - 1); else finish(); }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Re-check the Home / Accessibility state when the user comes back from Android settings. */
    void onResumed() { if (page == 1) show(1); }

    private static final class Dots extends View {
        int page;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dots(android.content.Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float gap = Ui.dp(14), x0 = getWidth() / 2f - gap * 2;
            for (int i = 0; i < 5; i++) {
                p.setColor(i == page ? 0xFFFFFFFF : 0x40FFFFFF);
                c.drawCircle(x0 + gap * i, getHeight() / 2f, Ui.dp(i == page ? 3.5f : 3), p);
            }
        }
    }

    private static final class Check extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Check(android.content.Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF30D158);
            c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(w * 0.08f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xFFFFFFFF);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(w * 0.3f, h * 0.52f);
            path.lineTo(w * 0.45f, h * 0.66f);
            path.lineTo(w * 0.72f, h * 0.36f);
            c.drawPath(path, p);
        }
    }
}
