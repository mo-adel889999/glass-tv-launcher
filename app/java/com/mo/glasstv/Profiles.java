package com.mo.glasstv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Account picker: just the accounts as illustrated avatars, shown on wake when there is more than one. */
final class Profiles extends FrameLayout {
    private static final int[] COLORS = {0xFF4F8EF7, 0xFFF2994A, 0xFF27AE60, 0xFFEB5757, 0xFF9B51E0, 0xFF2D9CDB, 0xFFF2C94C};

    Profiles(MainActivity a) {
        super(a);
        setBackgroundColor(0xB0000000);
        setClickable(true);
        setFocusable(false); // overlay
        setClipChildren(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        JSONArray ps = a.P.profiles();
        View first = null;
        for (int i = 0; i < ps.length(); i++) {
            JSONObject o = ps.optJSONObject(i);
            String name = o.optString("name");
            Avatar av = new Avatar(a, name, COLORS[o.optInt("color", i) % COLORS.length], type(o));
            row.addView(av, lp());
            av.setOnClickListener(v -> {
                if (a.P.isKids() && !name.equals(a.P.profile())) a.withPin(() -> pick(a, name));
                else pick(a, name);
            });
            av.setOnLongClickListener(v -> {
                if (a.P.isKids()) return true;
                a.dialog().setTitle("Delete " + name + "?").setPositiveButton("Delete", (d, w) -> {
                    a.P.removeProfile(name);
                    a.closeAllOverlays();
                    a.showProfiles();
                }).setNegativeButton("Cancel", null).show();
                return true;
            });
            if (name.equals(a.P.profile())) first = av;
        }
        if (!a.P.isKids()) {
            Avatar add = new Avatar(a, "+", 0x44FFFFFF, null);
            row.addView(add, lp());
            add.setOnClickListener(v -> addDialog(a));
        }
        col.addView(row);
        addView(col, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        View f = first != null ? first : row.getChildAt(0);
        post(f::requestFocus);
    }

    static int color(int i) { return COLORS[Math.abs(i) % COLORS.length]; }

    /** Avatar type stored with the profile; older profiles fall back to boy for kids, man otherwise. */
    static String type(JSONObject o) {
        String t = o.optString("avatar", "");
        return t.isEmpty() ? (o.optBoolean("kids") ? "boy" : "man") : t;
    }

    private LinearLayout.LayoutParams lp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(96), Ui.dp(130));
        p.setMargins(Ui.dp(14), 0, Ui.dp(14), 0);
        return p;
    }

    private static void pick(MainActivity a, String name) {
        a.P.setProfile(name);
        a.onProfileChanged();
    }

    private static void addDialog(MainActivity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setHint("Name");
        android.widget.RadioGroup g = new android.widget.RadioGroup(a);
        g.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < Avatars.TYPES.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(a);
            rb.setId(1000 + i);
            rb.setText(Avatars.NAMES[i]);
            g.addView(rb);
        }
        g.check(1000);
        TextView note = new TextView(a);
        note.setText("Boy and Girl are kids' accounts (locked with a PIN)");
        note.setTextSize(12);
        l.addView(e);
        l.addView(g);
        l.addView(note);
        a.dialog().setTitle("New profile").setView(l).setPositiveButton("Add", (d, w) -> {
            String n = e.getText().toString().trim();
            if (n.isEmpty()) return;
            String type = Avatars.TYPES[Math.max(0, g.getCheckedRadioButtonId() - 1000)];
            a.P.addProfile(n, Avatars.isKid(type), type);
            a.closeAllOverlays();
            a.showProfiles();
        }).setNegativeButton("Cancel", null).show();
    }

    static final class Avatar extends View {
        private final String name, type;
        private final int color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Avatar(Context c, String name, int color, String type) {
            super(c);
            this.name = name;
            this.color = color;
            this.type = type;
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setClickable(true);
            setLongClickable(true);
            p.setTypeface(Ui.bold);
            p.setTextAlign(Paint.Align.CENTER);
            setOnFocusChangeListener((v, f) -> {
                animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(220).start();
                invalidate();
            });
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), r = w / 2f - Ui.dp(4);
            p.setStyle(Paint.Style.FILL);
            if (type == null) { // "add" button
                p.setColor(color);
                c.drawCircle(w / 2, r + Ui.dp(4), r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dp(3));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(0xFFFFFFFF);
                c.drawLine(w / 2 - r * 0.32f, r + Ui.dp(4), w / 2 + r * 0.32f, r + Ui.dp(4), p);
                c.drawLine(w / 2, r + Ui.dp(4) - r * 0.32f, w / 2, r + Ui.dp(4) + r * 0.32f, p);
            } else Avatars.draw(c, w / 2, r + Ui.dp(4), r, type, color);
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dp(3));
                p.setColor(0xFFFFFFFF);
                c.drawCircle(w / 2, r + Ui.dp(4), r, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (type == null) return;
            p.setTextSize(Ui.dp(13));
            p.setColor(isFocused() ? 0xFFFFFFFF : 0xBBFFFFFF);
            c.drawText(name, w / 2, getHeight() - Ui.dp(8), p);
        }
    }
}
