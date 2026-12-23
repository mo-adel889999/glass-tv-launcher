package com.mo.glasstv;

import android.icu.util.IslamicCalendar;

import java.util.Calendar;

/**
 * Hijri date on the Umm al-Qura calendar (the ICU tables built into Android, no network), with an offset of a
 * day or two either way for local moon sighting. Also drives Ramadan mode (iftar / imsak on the prayer card)
 * and Friday, when Dhuhr is called Jumu'ah.
 */
final class Hijri {
    static final String[] MONTHS = {"Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani", "Jumada al-Awwal", "Jumada al-Thani",
            "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah"};

    static int offset(Prefs p) { try { return Integer.parseInt(p.str("hijriOffset", "0")); } catch (Exception e) { return 0; } }

    /** {year, month 0..11, day} for the given day, offset applied. */
    static int[] date(Prefs p, Calendar day) {
        Calendar d = (Calendar) day.clone();
        d.add(Calendar.DAY_OF_MONTH, offset(p));
        IslamicCalendar ic = new IslamicCalendar();
        ic.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
        ic.setTimeInMillis(d.getTimeInMillis());
        return new int[]{ic.get(IslamicCalendar.YEAR), ic.get(IslamicCalendar.MONTH), ic.get(IslamicCalendar.DAY_OF_MONTH)};
    }

    static int[] today(Prefs p) { return date(p, Calendar.getInstance()); }

    /** "7 جمادى الأولى 1448 هـ" */
    static String text(Prefs p) {
        int[] h = today(p);
        return h[2] + " " + MONTHS[h[1]] + " " + h[0] + " AH";
    }

    static boolean ramadan(Prefs p) { return p.bool("ramadanMode", true) && today(p)[1] == 8; }

    static boolean friday(Calendar day) { return day.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY; }

    /** The prayer's name for that day: Dhuhr is "الجمعة" on Fridays. */
    static String name(int prayer, Calendar day) {
        if (prayer == 2 && friday(day)) return "الجمعة";
        return prayer >= 0 && prayer < Prayer.NAMES.length ? Prayer.NAMES[prayer] : "Prayer";
    }

    static String name(int prayer) { return name(prayer, Calendar.getInstance()); }
}
