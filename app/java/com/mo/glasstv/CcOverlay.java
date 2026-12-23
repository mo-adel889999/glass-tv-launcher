package com.mo.glasstv;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Control Center over any app (tvOS-style): Menu on the remote opens the same panel as an accessibility overlay
 * on top of whatever is playing; Menu or Back closes it, and the app underneath keeps running. Things that live
 * in the launcher (Settings, StandBy) bring Glass TV forward and open there.
 */
final class CcOverlay extends FrameLayout {
    private static CcOverlay live;
    private final HomeKeyService s;

    static boolean showing() { return live != null; }

    static void toggle(HomeKeyService s) {
        if (live != null) { live.close(); return; }
        live = new CcOverlay(s);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.windowAnimations = 0;
        try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).addView(live, lp); } catch (Exception e) { live = null; }
    }

    private CcOverlay(HomeKeyService s) {
        super(s);
        this.s = s;
        addView(new ControlCenter(s, new ControlCenter.Host() {
            @Override public void close() { CcOverlay.this.close(); }
            @Override public void toast(String t) { ControlCenter.say(s, t); }
            @Override public void confirm(String title, String message, String ok, Runnable onOk) {
                AlertDialog d = new AlertDialog.Builder(s, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setMessage(message)
                        .setPositiveButton(ok, (x, w) -> onOk.run()).setNegativeButton("Cancel", null).create();
                d.getWindow().setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
                d.show();
            }
            @Override public void launcher(String what) {
                CcOverlay.this.close();
                s.startActivity(new Intent(s, MainActivity.class).putExtra("open", what)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            }
        }), new FrameLayout.LayoutParams(-1, -1));
    }

    void close() {
        if (live != this) return;
        live = null;
        animate().alpha(0f).setDuration(160).withEndAction(() -> {
            try { ((WindowManager) s.getSystemService(Context.WINDOW_SERVICE)).removeView(this); } catch (Exception ignored) { }
        }).start();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_HOME) {
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
