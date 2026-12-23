package com.mo.glasstv;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional: routes the remote's Home key to Glass TV when Xiaomi's PatchWall keeps grabbing it,
 * and gives the sleep timer a lock-screen action. Idea from cleanyourtv / Kevsosmooth (MIT).
 */
public class HomeKeyService extends AccessibilityService {
    static HomeKeyService inst;

    private android.content.BroadcastReceiver volRx;

    @Override protected void onServiceConnected() {
        inst = this;
        // every media volume change (remote, phone, apps) brings up the Glass pill over the box's own panel
        volRx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent i) {
                int stream = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", 3);
                if (stream != 3) return;
                boolean adhan = AdhanActivity.running || android.os.SystemClock.uptimeMillis() < Adhan.quietUntil;
                if ("android.media.VOLUME_CHANGED_ACTION".equals(i.getAction()) && !adhan) // the adhan's own level is not a 5% step
                    VolumeHud.stepped(HomeKeyService.this, i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1),
                            i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1));
                if (getSharedPreferences("glass", MODE_PRIVATE).getBoolean("glassVolume", true)) VolumeHud.show(HomeKeyService.this);
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        registerReceiver(volRx, f);
        VolumeHud.prepare(this);
        KeyWatch.start(this);
        RamCleaner.start(this);
        Resume.start(this);
        // Android announces the power dialog (close-system-dialogs, reason "globalactions") just before drawing it:
        // open the Glass menu right then, so the system dialog is never seen; powerDialog() dismisses it underneath
        powerRx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent i) {
                if (!"globalactions".equals(i.getStringExtra("reason"))) return;
                if (android.os.SystemClock.uptimeMillis() - restartAt < 6000) return; // our own Restart
                PowerMenu.show(HomeKeyService.this);
            }
        };
        registerReceiver(powerRx, new android.content.IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
    }

    private android.content.BroadcastReceiver powerRx;

    @Override public boolean onUnbind(Intent i) {
        inst = null;
        KeyWatch.stop();
        RamCleaner.stop();
        Resume.stop();
        if (volRx != null) { try { unregisterReceiver(volRx); } catch (Exception ignored) { } volRx = null; }
        if (powerRx != null) { try { unregisterReceiver(powerRx); } catch (Exception ignored) { } powerRx = null; }
        return super.onUnbind(i);
    }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (Keys.filter(this, e)) return true; // press / hold set in Settings > Button Remap
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
            // Glass volume pill instead of Android's panel (Settings > Sound can switch it off)
            if (!getSharedPreferences("glass", MODE_PRIVATE).getBoolean("glassVolume", true)) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN)
                VolumeHud.adjust(this, k == KeyEvent.KEYCODE_VOLUME_UP ? "up" : k == KeyEvent.KEYCODE_VOLUME_DOWN ? "down" : "mute", 1);
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU && !MainActivity.inFront && !PowerMenu.showing() && ccEverywhere()) {
            // Control Center over any app. The press that opens it is ours (down and up); while it is open,
            // Menu goes to the panel, which closes on it.
            if (CcOverlay.showing() && !menuOpening) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && !CcOverlay.showing()) { CcOverlay.toggle(this); menuOpening = true; }
            if (e.getAction() == KeyEvent.ACTION_UP) menuOpening = false;
            return true;
        }
        if (k != KeyEvent.KEYCODE_HOME || PowerMenu.showing()) return false;
        if (e.getAction() == KeyEvent.ACTION_UP)
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        return true;
    }

    /**
     * Phone-screen touch: x/y/x2/y2 are 0..1 of the TV screen. "tap", "long" (600 ms) or "swipe".
     * Gestures reach any app, unlike key events (Android 9 blocks key injection across apps).
     */
    boolean gesture(String type, float x, float y, float x2, float y2, long ms) {
        android.graphics.Point size = new android.graphics.Point();
        ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealSize(size);
        float ax = clamp(x) * (size.x - 1), ay = clamp(y) * (size.y - 1);
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(ax, ay);
        long dur;
        if ("swipe".equals(type)) {
            p.lineTo(clamp(x2) * (size.x - 1), clamp(y2) * (size.y - 1));
            dur = Math.max(80, Math.min(1500, ms));
        } else dur = "long".equals(type) ? 650 : 40;
        android.accessibilityservice.GestureDescription g = new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, dur)).build();
        return dispatchGesture(g, null, null);
    }

    // ---------------- mouse pointer for browsers (phone trackpad) ----------------
    // The service draws its own arrow in an accessibility overlay and moves it with the finger; a tap on the pad
    // is a touch gesture under the arrow, two fingers are a scroll gesture. No shell bridge, works in any app.

    private View pointer;
    private android.view.WindowManager.LayoutParams pointerLp;
    private float px = -1, py = -1;
    private final Runnable hidePointer = () -> { if (pointer != null) pointer.setVisibility(View.GONE); };

    private android.graphics.Point screen() {
        android.graphics.Point size = new android.graphics.Point();
        ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealSize(size);
        return size;
    }

    /** Moves the arrow by dx/dy screen pixels and shows it (it hides after a few idle seconds). */
    void pointer(float dx, float dy) {
        android.graphics.Point size = screen();
        if (px < 0) { px = size.x / 2f; py = size.y / 2f; }
        px = Math.max(0, Math.min(size.x - 1, px + dx));
        py = Math.max(0, Math.min(size.y - 1, py + dy));
        android.view.WindowManager wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
        try {
            if (pointer == null) {
                pointer = new Arrow(this);
                int s = Ui.dp(30);
                pointerLp = new android.view.WindowManager.LayoutParams(s, s, android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        android.graphics.PixelFormat.TRANSLUCENT);
                pointerLp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                wm.addView(pointer, pointerLp);
            }
            pointerLp.x = Math.round(px) - Ui.dp(2);
            pointerLp.y = Math.round(py) - Ui.dp(2);
            pointer.setVisibility(View.VISIBLE);
            wm.updateViewLayout(pointer, pointerLp);
        } catch (Exception ignored) { }
        Ui.main.removeCallbacks(hidePointer);
        Ui.main.postDelayed(hidePointer, 5000);
    }

    /** A tap where the arrow is. */
    boolean click() {
        if (px < 0) pointer(0, 0);
        android.graphics.Point size = screen();
        pointer(0, 0);
        return gesture("tap", px / size.x, py / size.y, 0, 0, 0);
    }

    // ---------------- two-finger scroll: a touch drag that follows the fingers live, a fling on release ----------------
    // Each phone frame extends the same stroke (continueStroke keeps the finger down), so the page moves with the
    // fingers like a Mac trackpad instead of jumping a tick at a time; a fast release ends with a short quick
    // stroke, which the app reads as a fling.

    private android.accessibilityservice.GestureDescription.StrokeDescription stroke;
    private float sy, pendingDy, pendingFling;
    private boolean scrollBusy, pendingEnd;

    /** dy in screen pixels, natural direction: fingers down -> finger drag down -> page scrolls up. */
    void scroll(float dy) { pendingDy += dy; pump(); }

    /** Fingers lifted; v is the release speed in screen px per ms (0 = no fling). */
    void scrollEnd(float v) { pendingEnd = true; pendingFling = v; pump(); }

    private void pump() {
        if (scrollBusy) return;
        if (stroke == null && pendingDy == 0) { if (pendingEnd) { pendingEnd = false; pendingFling = 0; } return; }
        if (stroke == null) { if (px < 0) pointer(0, 0); sy = py; pointer(0, 0); }
        android.graphics.Point size = screen();
        float lo = Ui.dp(30), hi = size.y - Ui.dp(30);
        float dy = pendingDy;
        pendingDy = 0;
        float ny = Math.max(lo, Math.min(hi, sy + dy));
        boolean edge = ny != sy + dy; // ran out of screen: lift here and start again from the arrow on the next frame
        boolean end = pendingEnd || edge;
        long dur = 40;
        if (pendingEnd && Math.abs(pendingFling) > 0.4f) { // fling: a short fast stroke in the direction of travel
            float extra = Math.max(-size.y * 0.5f, Math.min(size.y * 0.5f, pendingFling * 220));
            ny = Math.max(lo, Math.min(hi, ny + extra));
            dur = 90;
        } else if (end) dur = 30;
        if (!end && ny == sy) return; // nothing to add yet
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(px, sy);
        p.lineTo(px, ny == sy ? ny + 0.5f : ny);
        android.accessibilityservice.GestureDescription.StrokeDescription s = stroke == null
                ? new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, dur, !end)
                : stroke.continueStroke(p, 0, dur, !end);
        stroke = end ? null : s;
        sy = ny;
        if (end) { pendingEnd = false; pendingFling = 0; }
        scrollBusy = true;
        boolean ok = dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(s).build(),
                new android.accessibilityservice.AccessibilityService.GestureResultCallback() {
                    @Override public void onCompleted(android.accessibilityservice.GestureDescription g) { scrollBusy = false; pump(); }
                    @Override public void onCancelled(android.accessibilityservice.GestureDescription g) { scrollBusy = false; stroke = null; pump(); }
                }, null);
        if (!ok) { scrollBusy = false; stroke = null; }
    }

    /** Mouse wheel under the arrow: positive ticks scroll the page up (a finger dragging down). */
    boolean wheel(int ticks) {
        if (px < 0 || ticks == 0) return false;
        android.graphics.Point size = screen();
        float d = Math.min(size.y * 0.45f, Math.abs(ticks) * Ui.dp(90)) * Math.signum(ticks);
        float y1 = Math.max(Ui.dp(40), Math.min(size.y - Ui.dp(40), py - d / 2)), y2 = Math.max(Ui.dp(40), Math.min(size.y - Ui.dp(40), py + d / 2));
        pointer(0, 0);
        return gesture("swipe", px / size.x, y1 / size.y, px / size.x, y2 / size.y, 160);
    }

    /** A white arrow with a dark edge, like the system pointer. */
    private static final class Arrow extends View {
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG), edge = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        Arrow(android.content.Context c) {
            super(c);
            fill.setColor(0xFFFFFFFF);
            edge.setColor(0xCC000000);
            edge.setStyle(android.graphics.Paint.Style.STROKE);
            edge.setStrokeWidth(Ui.dp(1.5f));
            edge.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float s = getWidth() / 30f;
            path.reset();
            path.moveTo(2 * s, 2 * s); path.lineTo(2 * s, 24 * s); path.lineTo(8 * s, 18.5f * s); path.lineTo(12 * s, 27 * s);
            path.lineTo(16 * s, 25 * s); path.lineTo(12 * s, 17 * s); path.lineTo(20 * s, 17 * s); path.close();
            c.drawPath(path, fill);
            c.drawPath(path, edge);
        }
    }

    /** Root of the app window on screen: the active window, else the largest application window. */
    android.view.accessibility.AccessibilityNodeInfo appRoot() {
        android.view.accessibility.AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r != null && r.getPackageName() != null && !"com.android.systemui".contentEquals(r.getPackageName())) return r;
        android.view.accessibility.AccessibilityNodeInfo best = null;
        long bestArea = -1;
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                android.graphics.Rect b = new android.graphics.Rect();
                w.getBoundsInScreen(b);
                long area = (long) b.width() * b.height();
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root != null && area > bestArea) { bestArea = area; best = root; }
            }
        } catch (Exception ignored) { }
        return best != null ? best : r;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    /** Package of the app in front (from window changes); the phone page shows its name over video. */
    static volatile String frontPkg = "";

    /** Current front app; asks the active window when no window change has been seen yet (e.g. after an update). */
    static String front() {
        HomeKeyService s = inst;
        if (s != null) {
            try {
                android.view.accessibility.AccessibilityNodeInfo root = s.appRoot();
                if (root != null && root.getPackageName() != null) {
                    String p = root.getPackageName().toString();
                    root.recycle();
                    if (!p.equals("com.android.systemui") && !p.equals(s.getPackageName())) frontPkg = p;
                }
            } catch (Exception ignored) { }
        }
        return frontPkg;
    }

    private boolean menuOpening;

    /** Menu opens Control Center over other apps too (Settings > Button Remap); apps that need Menu keep it. */
    private boolean ccEverywhere() {
        if (!getSharedPreferences("glass", MODE_PRIVATE).getBoolean("ccEverywhere", true)) return false;
        String f = front();
        return !f.equals("ar.tvplayer.tv"); // TiviMate uses Menu for its own options
    }

    /** Set by PowerMenu's Restart: the next system power dialog gets its Restart button pressed. */
    static volatile long restartAt;
    private static final String[] RESTART = {"Restart", "Reboot", "إعادة التشغيل", "إعادة تشغيل"};
    private static final String[] POWER = {"Power off", "Shut down", "Screenshot", "إيقاف التشغيل", "إيقاف", "لقطة شاشة"};

    /**
     * The system power dialog (long-press Power): press Restart for PowerMenu, otherwise swap it for PowerMenu.
     * Recognised by its window class first (no IPC, so the Glass menu covers it within a frame); the text
     * search is only the fallback for ROMs that name the dialog differently.
     */
    private boolean powerDialog(AccessibilityEvent e, String pkg) {
        if (!pkg.equals("android") && !pkg.equals("com.android.systemui")) return false;
        String cls = e.getClassName() == null ? "" : e.getClassName().toString();
        boolean byClass = cls.contains("GlobalActions") || cls.contains("ActionsDialog");
        boolean restarting = android.os.SystemClock.uptimeMillis() - restartAt < 6000;
        if (byClass && !restarting) { swapPowerDialog(); return true; }
        android.view.accessibility.AccessibilityNodeInfo root = e.getSource();
        if (root == null) return false;
        android.view.accessibility.AccessibilityNodeInfo restart = find(root, RESTART);
        if (restart == null && find(root, POWER) == null) return false;
        if (restart != null && restarting) {
            restartAt = 0;
            for (android.view.accessibility.AccessibilityNodeInfo n = restart; n != null; n = n.getParent())
                if (n.isClickable()) { n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); break; }
            return true;
        }
        swapPowerDialog();
        return true;
    }

    /** Glass menu on top first, then dismiss the system dialog without a key (Back would reach our focused menu). */
    private void swapPowerDialog() {
        PowerMenu.show(this);
        sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
    }

    private static android.view.accessibility.AccessibilityNodeInfo find(android.view.accessibility.AccessibilityNodeInfo root, String[] words) {
        for (String w : words) {
            java.util.List<android.view.accessibility.AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(w);
            if (l != null && !l.isEmpty()) return l.get(0);
        }
        return null;
    }

    /** Earliest sign of the system power dialog: its window ("ActionsDialog") joins the window list. */
    private void windowsChanged() {
        if (PowerMenu.showing() || android.os.SystemClock.uptimeMillis() - restartAt < 6000) return;
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                CharSequence t = w.getTitle();
                if (t != null && (t.toString().contains("ActionsDialog") || t.toString().contains("GlobalActions"))) { swapPowerDialog(); return; }
            }
        } catch (Exception ignored) { }
    }

    // ---------------- text fields: the phone trackpad becomes a keyboard while one has focus ----------------

    /** True while an editable field has input focus in the app in front; the phone page is told on every change. */
    static volatile boolean editing;

    private void editChanged(AccessibilityEvent e) {
        boolean now = false;
        try {
            android.view.accessibility.AccessibilityNodeInfo n = e.getSource();
            if (n != null) {
                now = n.isEditable() && (n.isFocused() || e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED
                        || e.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED || e.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED);
                if (!now && !n.isEditable()) { // focus went to a button or a list: the keyboard goes away
                    android.view.accessibility.AccessibilityNodeInfo f = field();
                    now = f != null;
                    if (f != null) f.recycle();
                }
                n.recycle();
            }
        } catch (Exception ignored) { }
        setEditing(now);
    }

    private void setEditing(boolean now) {
        if (now == editing) return;
        editing = now;
        PhoneServer.push("e " + (now ? 1 : 0));
    }

    /** The focused editable node, or null. The caller recycles it. */
    android.view.accessibility.AccessibilityNodeInfo field() {
        try {
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return null;
            android.view.accessibility.AccessibilityNodeInfo f = root.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT);
            root.recycle();
            if (f == null) return null;
            if (f.isEditable()) return f;
            f.recycle();
        } catch (Exception ignored) { }
        return null;
    }

    /** Text in the focused field ("" when none). */
    String fieldText() {
        android.view.accessibility.AccessibilityNodeInfo f = field();
        if (f == null) return "";
        CharSequence t = f.getText();
        // the hint is reported as text on Android 9 when the field is empty
        String out = t == null || (android.os.Build.VERSION.SDK_INT >= 26 && f.isShowingHintText()) ? "" : t.toString();
        f.recycle();
        return out;
    }

    /** Replaces the field's text (the phone mirrors what the user types). */
    boolean setFieldText(String text) {
        android.view.accessibility.AccessibilityNodeInfo f = field();
        if (f == null) return false;
        android.os.Bundle b = new android.os.Bundle();
        b.putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = f.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        f.recycle();
        return ok;
    }

    /** Pastes the phone's clipboard text at the cursor (the box's clipboard gets it, then a paste action). */
    boolean paste(String text) {
        android.view.accessibility.AccessibilityNodeInfo f = field();
        if (f == null) return false;
        boolean ok = false;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Glass TV", text));
            ok = f.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_PASTE);
        } catch (Exception ignored) { }
        if (!ok) { // no paste support: append instead
            CharSequence t = f.getText();
            String cur = t == null || (android.os.Build.VERSION.SDK_INT >= 26 && f.isShowingHintText()) ? "" : t.toString();
            android.os.Bundle b = new android.os.Bundle();
            b.putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cur + text);
            ok = f.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        }
        f.recycle();
        return ok;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED || type == AccessibilityEvent.TYPE_VIEW_CLICKED
                || type == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            if (e.getPackageName() == null || !e.getPackageName().toString().equals(getPackageName())) editChanged(e);
            return;
        }
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) { windowsChanged(); return; }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        if (editing) Ui.main.postDelayed(() -> { android.view.accessibility.AccessibilityNodeInfo f = field(); setEditing(f != null); if (f != null) f.recycle(); }, 400);
        String p = e.getPackageName().toString();
        try { if (powerDialog(e, p)) return; } catch (Exception ignored) { }
        // our own windows (capture approval, dialogs) never count: Glass TV in front is tracked by MainActivity.inFront
        if (p.equals(getPackageName())) { PhoneServer.push("b 0"); return; }
        if (p.equals("com.android.systemui") || p.startsWith("com.android.inputmethod") || p.contains("keyboard")) return;
        if (p.equals(SHAHID)) { shahidOpen = true; Ui.main.removeCallbacks(closeShahid); }
        else if (shahidOpen && isScreen(p, e.getClassName())) leftShahid();
        if (!p.equals(frontPkg)) PhoneServer.push("b " + (Browsers.is(this, p) ? 1 : 0)); // the phone trackpad becomes a mouse in browsers
        frontPkg = p;
    }

    // Shahid brings itself to the front (its own screensaver starts activities from the background, which
    // Android 9 allows) and even replaces its own player. Closing it on leaving stops the first of the two.
    private static final String SHAHID = "net.mbc.shahidTV";
    private static boolean shahidOpen;
    private static final Runnable closeShahid = () -> {
        HomeKeyService s = inst;
        if (s == null || !shahidOpen) return;
        shahidOpen = false;
        AdbBridge.forceStop(s, SHAHID);
    };

    /** A real screen of another app; not a toast or popup, nor the voice search / permission prompt over Shahid. */
    private boolean isScreen(String pkg, CharSequence cls) {
        if (cls == null || pkg.contains("packageinstaller") || pkg.contains("katniss")) return false;
        try { getPackageManager().getActivityInfo(new android.content.ComponentName(pkg, cls.toString()), 0); return true; }
        catch (Exception ex) { return false; }
    }

    /** Another app (or Glass TV home) is in front: close Shahid shortly, after Continue Watching has read it. */
    static void leftShahid() {
        if (!shahidOpen) return;
        Ui.main.removeCallbacks(closeShahid);
        Ui.main.postDelayed(closeShahid, 3000);
    }

    @Override public void onInterrupt() { }
}
