package com.mo.glasstv;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Offline prayer times. Default: Egyptian General Authority of Survey (Fajr 19.5°, Isha 17.5°, Shafi Asr);
 * Umm al-Qura, MWL and Karachi selectable in Settings.
 * Formulas from the public PrayTimes.org algorithm.
 */
final class Prayer {
    static final String[] NAMES = {"الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"};
    static final String[] METHODS = {"egypt", "makkah", "mwl", "karachi"};
    static final String[] METHOD_NAMES = {"Egyptian Authority", "Umm al-Qura (Makkah)", "Muslim World League", "Karachi"};
    // Fajr angle, Isha angle (or minutes after Maghrib when > 60), Asr shadow factor
    static double fajrAngle = 19.5, ishaAngle = 17.5, asrFactor = 1;

    static void configure(Prefs p) {
        switch (p.str("prayerMethod", "egypt")) {
            case "makkah": fajrAngle = 18.5; ishaAngle = 90; break; // Isha = Maghrib + 90 min
            case "mwl": fajrAngle = 18; ishaAngle = 17; break;
            case "karachi": fajrAngle = 18; ishaAngle = 18; break;
            default: fajrAngle = 19.5; ishaAngle = 17.5;
        }
        asrFactor = "hanafi".equals(p.str("asr", "shafi")) ? 2 : 1;
    }

    /** Minutes after local midnight for the six times on the given day. */
    static int[] times(Calendar day, double lat, double lng) {
        double tz = TimeZone.getDefault().getOffset(day.getTimeInMillis()) / 3600000.0;
        double jd = julian(day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH)) - lng / (15 * 24.0);
        double fajr = angleTime(jd, fajrAngle, 5 / 24.0, lat, true);
        double sunrise = angleTime(jd, 0.833, 6 / 24.0, lat, true);
        double dhuhr = midDay(jd, 12 / 24.0);
        double decl = sun(jd + 13 / 24.0)[0];
        double asrAngle = -darccot(asrFactor + Math.tan(Math.toRadians(Math.abs(lat - decl))));
        double asr = angleTime(jd, asrAngle, 13 / 24.0, lat, false);
        double maghrib = angleTime(jd, 0.833, 18 / 24.0, lat, false);
        double isha = ishaAngle > 60 ? maghrib + ishaAngle / 60.0 : angleTime(jd, ishaAngle, 18 / 24.0, lat, false);
        double[] t = {fajr, sunrise, dhuhr, asr, maghrib, isha};
        int[] out = new int[6];
        for (int i = 0; i < 6; i++) out[i] = (int) Math.round(((t[i] + tz - lng / 15.0) % 24 + 24) % 24 * 60);
        return out;
    }

    /** Index and minute of the next prayer (skips sunrise); index -1 means tomorrow's Fajr. */
    static int[] next(Prefs p) {
        Calendar now = Calendar.getInstance();
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int[] t = times(now, p.lat(), p.lon());
        for (int i = 0; i < 6; i++) if (i != 1 && t[i] > m) return new int[]{i, t[i], t[i] - m};
        Calendar tm = (Calendar) now.clone();
        tm.add(Calendar.DAY_OF_MONTH, 1);
        int f = times(tm, p.lat(), p.lon())[0];
        return new int[]{0, f, f + 1440 - m};
    }

    static String fmt(int minutes) {
        int h = minutes / 60, mm = minutes % 60;
        boolean pm = h >= 12;
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return String.format("%d:%02d %s", h12, mm, pm ? "PM" : "AM");
    }

    private static double julian(int y, int m, int d) {
        if (m <= 2) { y -= 1; m += 12; }
        double a = Math.floor(y / 100.0), b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    /** {declination, equation of time} */
    private static double[] sun(double jd) {
        double D = jd - 2451545.0;
        double g = fix(357.529 + 0.98560028 * D, 360);
        double q = fix(280.459 + 0.98564736 * D, 360);
        double L = fix(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g), 360);
        double e = 23.439 - 0.00000036 * D;
        double RA = fix(Math.toDegrees(Math.atan2(dcos(e) * dsin(L), dcos(L))) / 15, 24);
        double decl = Math.toDegrees(Math.asin(dsin(e) * dsin(L)));
        return new double[]{decl, q / 15 - RA};
    }

    private static double midDay(double jd, double t) { return fix(12 - sun(jd + t)[1], 24); }

    private static double angleTime(double jd, double angle, double t, double lat, boolean ccw) {
        double decl = sun(jd + t)[0], noon = midDay(jd, t);
        double v = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat));
        double T = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, v)))) / 15;
        return noon + (ccw ? -T : T);
    }

    private static double dsin(double d) { return Math.sin(Math.toRadians(d)); }
    private static double dcos(double d) { return Math.cos(Math.toRadians(d)); }
    private static double darccot(double x) { return Math.toDegrees(Math.atan(1 / x)); }
    private static double fix(double a, double b) { a = a - b * Math.floor(a / b); return a < 0 ? a + b : a; }
}
