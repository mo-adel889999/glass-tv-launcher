package com.mo.glasstv;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;

/**
 * The prayer chip's card: Hijri date, the next prayer with its countdown, today's six times (Ramadan: imsak and
 * iftar; Friday: Jumu'ah), and quick actions: Quran radio, mute the next adhan, try the adhan, prayer settings.
 */
final class PrayerPanel extends FrameLayout {
    private static final int GOLD = 0xFFFFD58A;
    private final MainActivity a;
    private final LinearLayout card;

    PrayerPanel(MainActivity a) {
        super(a);
        this.a = a;
        setBackgroundColor(0x66000000);
        setClickable(true);
        setFocusable(false); // overlay
        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(Ui.dp(26), Ui.dp(22), Ui.dp(26), Ui.dp(22));
        Glass.Pane bg = new Glass.Pane(card, false, 30);
        bg.tint = 0x8C1A1C22;
        card.setBackground(bg);
        addView(card, new FrameLayout.LayoutParams(Ui.dp(440), -2, Gravity.CENTER));
        build();
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().scaleX(1).scaleY(1).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(1.1f)).start();
    }

    private void build() {
        card.removeAllViews();
        Prefs P = a.P;
        Calendar today = Calendar.getInstance();
        boolean rm = Hijri.ramadan(P);
        String hijri;
        try { hijri = Hijri.text(P); } catch (Exception e) { hijri = ""; }
        TextView date = Ui.text(a, 12, 0xB3FFFFFF, Ui.font);
        date.setText((rm ? "Ramadan Kareem  ·  " : "") + hijri);
        card.addView(date);

        int[] n = Prayer.next(P);
        int h = n[2] / 60, m = n[2] % 60;
        String nm = Hijri.name(n[0], today);
        if (rm && n[0] == 4) nm = "الإفطار";
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // time on the left edge, name on the right edge
        TextView name = Ui.text(a, 30, 0xFFFFFFFF, Typeface.create("sans-serif", Typeface.BOLD));
        name.setText(nm);
        TextView time = Ui.text(a, 30, GOLD, Ui.font);
        time.setText(Prayer.fmt(n[1]));
        head.addView(time);
        head.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        head.addView(name);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = Ui.dp(6);
        card.addView(head, hp);
        TextView in = Ui.text(a, 13, GOLD, Ui.font);
        in.setText("in " + (h > 0 ? h + " h " : "") + m + " min");
        card.addView(in);

        // today's times, one per line; the next one in gold
        int[] t = Prayer.times(today, P.lat(), P.lon());
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(14);
        card.addView(list, lp);
        for (int i = 0; i < 6; i++) {
            boolean next = i == n[0] && n[2] < 1440 && t[i] >= today.get(Calendar.HOUR_OF_DAY) * 60 + today.get(Calendar.MINUTE);
            String label = Hijri.name(i, today);
            if (rm && i == 4) label = "المغرب (الإفطار)";
            list.addView(line(label, Prayer.fmt(t[i]), next));
            if (rm && i == 0) list.addView(line("الإمساك", Prayer.fmt(t[0] - 10), false));
        }

        // actions
        LinearLayout acts = new LinearLayout(a);
        acts.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, Ui.dp(40));
        ap.topMargin = Ui.dp(18);
        card.addView(acts, ap);
        boolean radioOn = QuranRadio.on();
        boolean skip = Adhan.skipNextSet(a);
        Tile radio = button(radioOn ? "Stop radio" : "Quran radio", () -> { QuranRadio.toggle(a); postDelayed(this::build, 300); });
        Tile mute = button(skip ? "Next muted ✓" : "Mute next", () -> { Adhan.skipNext(a, !skip); build(); });
        Tile more = button("Settings", () -> { a.closeOverlay(this); a.openSettings("prayer"); });
        for (Tile b : new Tile[]{radio, mute, more}) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -1, 1);
            bp.leftMargin = Ui.dp(4);
            bp.rightMargin = Ui.dp(4);
            acts.addView(b, bp);
        }
        post(radio::requestFocus);
    }

    private View line(String name, String time, boolean next) {
        LinearLayout r = new LinearLayout(a);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        r.setPadding(Ui.dp(4), Ui.dp(5), Ui.dp(4), Ui.dp(5));
        TextView n = Ui.text(a, 16, next ? GOLD : 0xE6FFFFFF, next ? Ui.bold : Ui.font);
        n.setText(name);
        TextView t = Ui.text(a, 16, next ? GOLD : 0xE6FFFFFF, Ui.font);
        t.setText(time);
        r.addView(t);
        r.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        r.addView(n);
        return r;
    }

    private Tile button(String label, Runnable click) {
        Tile b = new Tile(a, null, label);
        b.setOnClickListener(v -> click.run());
        return b;
    }
}
