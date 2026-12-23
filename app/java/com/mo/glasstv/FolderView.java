package com.mo.glasstv;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** An opened folder: the name above a frosted glass panel holding its apps, springing in from the centre. */
final class FolderView extends FrameLayout {
    private static final int COLS = 4;

    FolderView(MainActivity a, String name) {
        super(a);
        setBackgroundColor(0xB3000000);
        setClickable(true);
        setFocusable(false); // overlay
        setClipChildren(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        TextView title = Ui.text(a, 26, 0xFFFFFFFF, Ui.bold);
        title.setText(name);
        title.setPadding(0, 0, 0, Ui.dp(18));
        col.addView(title);

        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipChildren(false);
        panel.setPadding(Ui.dp(26), Ui.dp(22), Ui.dp(26), Ui.dp(6));
        Glass.Pane bg = new Glass.Pane(panel, false, 32);
        bg.tint = 0x3DFFFFFF;
        panel.setBackground(bg);
        List<Apps.App> apps = Folders.installed(a.P, name);
        LinearLayout row = null;
        View first = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % COLS == 0) {
                row = new LinearLayout(a);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, Ui.dp(86 + 40));
                panel.addView(row, rp);
            }
            Apps.App app = apps.get(i);
            Tile t = new Tile(a, app, null);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Ui.dp(152), Ui.dp(86));
            if (i % COLS != COLS - 1) tp.rightMargin = Ui.dp(22);
            row.addView(t, tp);
            t.setOnClickListener(v -> { a.closeAllOverlays(); a.launch(app); });
            t.setOnLongClickListener(v -> {
                a.dialog().setTitle(app.label).setItems(new String[]{"Remove from folder"}, (d, w) -> {
                    Folders.removeApp(a.P, name, app.pkg);
                    a.closeAllOverlays();
                    a.setTab(a.tab, true);
                    if (!Folders.installed(a.P, name).isEmpty()) a.openFolder(name);
                }).show();
                return true;
            });
            if (first == null) first = t;
        }
        col.addView(panel);
        addView(col, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        View f = first;
        if (f != null) post(f::requestFocus);
        panel.setScaleX(0.8f);
        panel.setScaleY(0.8f);
        panel.setAlpha(0f);
        panel.animate().scaleX(1).scaleY(1).alpha(1).setDuration(460)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
    }
}
