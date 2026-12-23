package com.mo.glasstv;

import android.content.Context;

import java.util.Calendar;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * Egypt's clock, independent of the box's time-zone database (ported from the TvHome launcher). Older boxes ship
 * tzdata from before Egypt brought daylight saving back in 2023, so owners set a fixed +3 zone (this box runs
 * Asia/Baghdad) that turns an hour wrong every winter. "auto" makes the launcher process use +2, and +3 from
 * 00:00 on the last Friday of April to 24:00 on the last Thursday of October (Law 24 of 2023); the clock, the
 * prayer times and the adhan alarm all read it. "system" leaves the box's zone alone.
 */
final class EgyptTime {
    static final String AUTO = "auto", SUMMER = "summer", WINTER = "winter", SYSTEM = "system";
    private static final int HOUR = 3600_000;
    private static TimeZone systemZone;

    /** Default: auto when the saved location is in Egypt, else the box's own zone. */
    static String mode(Prefs p) {
        boolean egypt = p.lat() > 21.5 && p.lat() < 32 && p.lon() > 24.5 && p.lon() < 37;
        return p.str("egyptTime", egypt ? AUTO : SYSTEM);
    }

    static TimeZone zone(String mode) {
        switch (mode) {
            case SUMMER: return new SimpleTimeZone(3 * HOUR, "Egypt/Summer");
            case WINTER: return new SimpleTimeZone(2 * HOUR, "Egypt/Winter");
            case SYSTEM: return null;
            default: return new SimpleTimeZone(2 * HOUR, "Egypt", Calendar.APRIL, -1, Calendar.FRIDAY, 0,
                    Calendar.OCTOBER, -1, Calendar.THURSDAY, 24 * HOUR, HOUR);
        }
    }

    /**
     * Keeps the box's own clock right too (other apps, the system bar), not just the launcher. A box with old
     * tzdata has no Egyptian summer time in Africa/Cairo (+2 all year), so owners pick a fixed +3 zone in summer.
     * In auto mode, when the box sits on one of those two zones, this moves it to Asia/Baghdad (+3) in summer and
     * Africa/Cairo (+2) in winter at the exact changeover, through the ADB bridge (shell may set the time zone),
     * and arms an alarm for the next changeover. A box whose tzdata already knows the rule just gets Africa/Cairo.
     */
    static void syncSystem(Context c) {
        Context app = c.getApplicationContext();
        if (!AUTO.equals(mode(Prefs.get(app)))) return;
        String sys = systemZoneId();
        if (!"Asia/Baghdad".equals(sys) && !"Africa/Cairo".equals(sys) && !"Etc/GMT-3".equals(sys) && !"Etc/GMT-2".equals(sys)) return;
        long now = System.currentTimeMillis();
        TimeZone egypt = zone(AUTO), cairo = TimeZone.getTimeZone("Africa/Cairo");
        boolean cairoKnowsDst = cairo.getOffset(now) == egypt.getOffset(now) && cairo.useDaylightTime();
        String want = cairoKnowsDst ? "Africa/Cairo" : egypt.getOffset(now) == 3 * HOUR ? "Asia/Baghdad" : "Africa/Cairo";
        if (!want.equals(sys) && !AdbBridge.send(app, "z " + want))
            Ui.main.postDelayed(() -> syncSystem(app), 30_000); // bridge still starting / waiting for "Allow"
        // next changeover: walk forward hour by hour until Egypt's offset changes
        long t = now - now % HOUR + HOUR;
        int off = egypt.getOffset(now);
        for (int i = 0; i < 24 * 200 && egypt.getOffset(t) == off; i++) t += HOUR;
        android.app.AlarmManager am = (android.app.AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(app, 43,
                new android.content.Intent(app, Adhan.class).setAction(Adhan.TZSYNC), android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        if (am != null) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, t + 1000, pi);
    }

    /** The box's configured zone (the process default may already be our own "Egypt" zone). */
    static String systemZoneId() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class, String.class).invoke(null, "persist.sys.timezone", "");
        } catch (Exception e) { return systemZone != null ? systemZone.getID() : ""; }
    }

    /** Makes the chosen zone the process default. Cheap; safe to call often. */
    static void apply(Context c) {
        TimeZone current = TimeZone.getDefault();
        if (systemZone == null || !current.getID().startsWith("Egypt")) systemZone = current;
        TimeZone z = zone(mode(Prefs.get(c)));
        TimeZone want = z != null ? z : systemZone;
        if (!want.getID().equals(current.getID()) || !want.hasSameRules(current)) TimeZone.setDefault(want);
    }
}
