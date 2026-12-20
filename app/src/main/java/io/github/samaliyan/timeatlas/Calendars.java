package io.github.samaliyan.timeatlas;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Persian (Jalali) and Iranian lunar (Hijri) calendars. Pure Java, unit-tested.
 *
 * <p>Jalali: the standard arithmetic of the astronomical Persian calendar (Borkowski / jalaali-js
 * method with the leap-year break table), exact for years 1178–3177.
 *
 * <p>Hijri: Iran's official month starts (Calendar Center of the University of Tehran), taken from the
 * public-domain "qamari" dataset (github.com/roozbehp/qamari, CC0; 1430–1447, with the observed starts of
 * Ramadan and Shawwal where they differed from the printed calendar) and, for months after it ends,
 * worked out from the official 1405 and 1406 holiday calendars (every published date and weekday is
 * checked in PlannerTest; e.g. Rajab 1449 has 30 days so that 15 Sha'ban is Thursday 23 Dey 1406).
 * Outside that table the arithmetic (tabular) Islamic calendar is used and marked approximate,
 * because real dates depend on the sighting of the moon.
 */
public final class Calendars {
    private Calendars() { }

    // ------------------------------------------------------------------ Jalali

    static final String[] JALALI_MONTHS = {"فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"};

    /** A number in Persian digits: 1405 → "۱۴۰۵". */
    public static String fa(int n) {
        String s = String.valueOf(n);
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            b.append(ch >= '0' && ch <= '9' ? (char) ('۰' + (ch - '0')) : ch);
        }
        return b.toString();
    }

    /**
     * Persian text kept right-to-left inside an English line (Unicode isolate), so "Mon · ۲۳ آذر" never comes
     * out with the day and month swapped.
     */
    public static String rtl(String s) {
        return "\u2067" + s + "\u2069";
    }

    /** "آذر ۱۴۰۵" (right-to-left isolated). */
    public static String jalaliMonth(int y, int m) {
        return rtl(JALALI_MONTHS[m - 1] + " " + fa(y));
    }
    private static final int[] BREAKS = {-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097,
            2192, 2262, 2324, 2394, 2456, 3178};

    /** {year, month (1-12), day}. */
    public static int[] toJalali(LocalDate g) {
        int gy = g.getYear();
        int jdn = g2d(gy, g.getMonthValue(), g.getDayOfMonth());
        int jy = gy - 621;
        int[] r = jalCal(jy);
        int jdn1f = g2d(gy, 3, r[2]);
        int k = jdn - jdn1f;
        if (k >= 0) {
            if (k <= 185) return new int[]{jy, 1 + k / 31, k % 31 + 1};
            k -= 186;
        } else {
            jy -= 1;
            k += 179;
            if (r[0] == 1) k += 1;
        }
        return new int[]{jy, 7 + k / 30, k % 30 + 1};
    }

    public static LocalDate fromJalali(int jy, int jm, int jd) {
        int[] r = jalCal(jy);
        int jdn = g2d(r[1], 3, r[2]) + (jm - 1) * 31 - (jm / 7) * (jm - 7) + jd - 1;
        return LocalDate.ofEpochDay(jdn - EPOCH_JDN);
    }

    /** Days in a Jalali month (Esfand has 30 in leap years). */
    public static int jalaliMonthLength(int jy, int jm) {
        if (jm <= 6) return 31;
        if (jm <= 11) return 30;
        return (int) (fromJalali(jy + 1, 1, 1).toEpochDay() - fromJalali(jy, 12, 1).toEpochDay());
    }

    static final String[] HIJRI_MONTHS = {"محرم", "صفر", "ربیع‌الاول", "ربیع‌الثانی", "جمادی‌الاول", "جمادی‌الثانی",
            "رجب", "شعبان", "رمضان", "شوال", "ذی‌القعده", "ذی‌الحجه"};

    /** "۲ جمادی‌الثانی ۱۴۴۸", with "≈" when calculated beyond the official table. */
    public static String hijriLabel(LocalDate g) {
        int[] h = toHijri(g);
        return rtl(fa(h[2]) + " " + HIJRI_MONTHS[h[1] - 1] + " " + fa(h[0])) + (hijriExact(g) ? "" : " ≈");
    }

    /** "۲۲ آذر ۱۴۰۵" (right-to-left isolated). */
    public static String jalaliLabel(LocalDate g, boolean withYear) {
        int[] j = toJalali(g);
        return rtl(fa(j[2]) + " " + JALALI_MONTHS[j[1] - 1] + (withYear ? " " + fa(j[0]) : ""));
    }

    /** {leap (0 = leap year, i.e. remainder), gregorian year, March day of Farvardin 1}. */
    private static int[] jalCal(int jy) {
        int bl = BREAKS.length, gy = jy + 621, leapJ = -14, jp = BREAKS[0], jump = 0;
        if (jy < jp || jy >= BREAKS[bl - 1]) throw new IllegalArgumentException("Jalali year out of range: " + jy);
        for (int i = 1; i < bl; i++) {
            int jm = BREAKS[i];
            jump = jm - jp;
            if (jy < jm) break;
            leapJ = leapJ + div(jump, 33) * 8 + div(mod(jump, 33), 4);
            jp = jm;
        }
        int n = jy - jp;
        leapJ = leapJ + div(n, 33) * 8 + div(mod(n, 33) + 3, 4);
        if (mod(jump, 33) == 4 && jump - n == 4) leapJ += 1;
        int leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150;
        int march = 20 + leapJ - leapG;
        if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33;
        int leap = mod(mod(n + 1, 33) - 1, 4);
        if (leap == -1) leap = 4;
        return new int[]{leap, gy, march};
    }

    private static final int EPOCH_JDN = 2440588;     // 1970-01-01

    private static int g2d(int gy, int gm, int gd) {
        return (int) (LocalDate.of(gy, gm, gd).toEpochDay() + EPOCH_JDN);
    }

    /** Truncating division and remainder, exactly as in the reference algorithm. */
    private static int div(int a, int b) {
        return a / b;
    }

    private static int mod(int a, int b) {
        return a % b;
    }

    // ------------------------------------------------------------------ Iranian Hijri

    /** First month in the table and the Gregorian start of each following month (official Iranian). */
    private static final int TABLE_YEAR = 1430, TABLE_MONTH = 1;
    private static final String[] MONTH_STARTS = {
            // 1430 (qamari / Calendar Center)
            "2008-12-29", "2009-01-28", "2009-02-27", "2009-03-28", "2009-04-26", "2009-05-26",
            "2009-06-24", "2009-07-24", "2009-08-22", "2009-09-20", "2009-10-20", "2009-11-19",
            // 1431 (qamari / Calendar Center)
            "2009-12-18", "2010-01-17", "2010-02-16", "2010-03-17", "2010-04-16", "2010-05-15",
            "2010-06-14", "2010-07-13", "2010-08-12", "2010-09-10", "2010-10-09", "2010-11-08",
            // 1432 (qamari / Calendar Center)
            "2010-12-07", "2011-01-06", "2011-02-05", "2011-03-06", "2011-04-05", "2011-05-05",
            "2011-06-04", "2011-07-03", "2011-08-02", "2011-08-31", "2011-09-29", "2011-10-29",
            // 1433 (qamari / Calendar Center)
            "2011-11-27", "2011-12-26", "2012-01-25", "2012-02-23", "2012-03-24", "2012-04-23",
            "2012-05-23", "2012-06-21", "2012-07-21", "2012-08-19", "2012-09-18", "2012-10-17",
            // 1434 (qamari / Calendar Center)
            "2012-11-16", "2012-12-15", "2013-01-13", "2013-02-12", "2013-03-13", "2013-04-12",
            "2013-05-12", "2013-06-10", "2013-07-10", "2013-08-09", "2013-09-07", "2013-10-07",
            // 1435 (qamari / Calendar Center)
            "2013-11-05", "2013-12-04", "2014-01-03", "2014-02-01", "2014-03-03", "2014-04-01",
            "2014-05-01", "2014-05-30", "2014-06-29", "2014-07-29", "2014-08-28", "2014-09-26",
            // 1436 (qamari / Calendar Center)
            "2014-10-26", "2014-11-24", "2014-12-24", "2015-01-22", "2015-02-20", "2015-03-22",
            "2015-04-20", "2015-05-20", "2015-06-18", "2015-07-18", "2015-08-16", "2015-09-15",
            // 1437 (qamari / Calendar Center)
            "2015-10-15", "2015-11-13", "2015-12-13", "2016-01-12", "2016-02-10", "2016-03-11",
            "2016-04-09", "2016-05-08", "2016-06-07", "2016-07-06", "2016-08-04", "2016-09-03",
            // 1438 (qamari / Calendar Center)
            "2016-10-03", "2016-11-01", "2016-12-01", "2016-12-31", "2017-01-30", "2017-02-28",
            "2017-03-30", "2017-04-28", "2017-05-27", "2017-06-26", "2017-07-25", "2017-08-23",
            // 1439 (qamari / Calendar Center)
            "2017-09-22", "2017-10-21", "2017-11-20", "2017-12-20", "2018-01-19", "2018-02-18",
            "2018-03-19", "2018-04-18", "2018-05-17", "2018-06-15", "2018-07-15", "2018-08-13",
            // 1440 (qamari / Calendar Center)
            "2018-09-11", "2018-10-11", "2018-11-09", "2018-12-09", "2019-01-08", "2019-02-07",
            "2019-03-08", "2019-04-07", "2019-05-07", "2019-06-05", "2019-07-04", "2019-08-03",
            // 1441 (qamari / Calendar Center)
            "2019-09-01", "2019-09-30", "2019-10-30", "2019-11-28", "2019-12-28", "2020-01-27",
            "2020-02-25", "2020-03-26", "2020-04-25", "2020-05-24", "2020-06-23", "2020-07-22",
            // 1442 (qamari / Calendar Center)
            "2020-08-21", "2020-09-19", "2020-10-18", "2020-11-17", "2020-12-16", "2021-01-15",
            "2021-02-13", "2021-03-15", "2021-04-14", "2021-05-13", "2021-06-12", "2021-07-12",
            // 1443 (qamari / Calendar Center)
            "2021-08-10", "2021-09-08", "2021-10-08", "2021-11-07", "2021-12-06", "2022-01-04",
            "2022-02-03", "2022-03-04", "2022-04-03", "2022-05-03", "2022-06-01", "2022-07-01",
            // 1444 (qamari / Calendar Center)
            "2022-07-30", "2022-08-29", "2022-09-28", "2022-10-27", "2022-11-26", "2022-12-25",
            "2023-01-23", "2023-02-22", "2023-03-23", "2023-04-22", "2023-05-21", "2023-06-20",
            // 1445 (qamari / Calendar Center)
            "2023-07-19", "2023-08-18", "2023-09-17", "2023-10-17", "2023-11-15", "2023-12-15",
            "2024-01-13", "2024-02-11", "2024-03-12", "2024-04-10", "2024-05-10", "2024-06-08",
            // 1446 (qamari / Calendar Center)
            "2024-07-07", "2024-08-06", "2024-09-05", "2024-10-05", "2024-11-03", "2024-12-03",
            "2025-01-02", "2025-01-31", "2025-03-02", "2025-03-31", "2025-04-29", "2025-05-28",
            // 1447 (qamari / Calendar Center)
            "2025-06-27", "2025-07-26", "2025-08-25", "2025-09-24", "2025-10-23", "2025-11-22",
            "2025-12-22", "2026-01-21", "2026-02-19", "2026-03-21",
            // 1447/11 … 1448/12 and 1449, from the official 1405 and 1406 calendars
            "2026-04-19", "2026-05-18",
            "2026-06-16", "2026-07-16", "2026-08-14", "2026-09-13", "2026-10-12", "2026-11-11",
            "2026-12-11", "2027-01-10", "2027-02-08", "2027-03-10", "2027-04-08", "2027-05-08",
            "2027-06-06", "2027-07-06", "2027-08-04", "2027-09-02", "2027-10-02", "2027-10-31",
            "2027-11-30", "2027-12-30", "2028-01-28", "2028-02-27", "2028-03-28", "2028-04-26",
            "2028-05-25"   // end of the table (1450/1)
    };
    private static final long[] STARTS = new long[MONTH_STARTS.length];
    static {
        for (int i = 0; i < MONTH_STARTS.length; i++) STARTS[i] = LocalDate.parse(MONTH_STARTS[i]).toEpochDay();
    }

    /** Iranian Hijri date {year, month, day, exact (1) or approximate (0)}. */
    /** True when the Hijri date of a day comes from the official table (else it is calculated). */
    public static boolean hijriExact(LocalDate g) {
        long e = g.toEpochDay();
        return e >= STARTS[0] && e < STARTS[STARTS.length - 1];
    }

    public static int[] toHijri(LocalDate g) {
        long d = g.toEpochDay();
        if (d >= STARTS[0] && d < STARTS[STARTS.length - 1]) {
            int i = 0;
            while (STARTS[i + 1] <= d) i++;
            int idx = (TABLE_MONTH - 1) + i;
            return new int[]{TABLE_YEAR + idx / 12, idx % 12 + 1, (int) (d - STARTS[i]) + 1, 1};
        }
        int[] t = tabular(d);
        return new int[]{t[0], t[1], t[2], 0};
    }

    /** Gregorian date of a Hijri date, or null when it is not in a month that exists. */
    public static LocalDate fromHijri(int hy, int hm, int hd, boolean[] exactOut) {
        int idx = (hy - TABLE_YEAR) * 12 + (hm - TABLE_MONTH);
        if (idx >= 0 && idx < STARTS.length - 1) {
            long len = STARTS[idx + 1] - STARTS[idx];
            if (hd > len) return null;
            if (exactOut != null) exactOut[0] = true;
            return LocalDate.ofEpochDay(STARTS[idx] + hd - 1);
        }
        if (exactOut != null) exactOut[0] = false;
        long start = tabularToEpoch(hy, hm, 1);
        long next = hm == 12 ? tabularToEpoch(hy + 1, 1, 1) : tabularToEpoch(hy, hm + 1, 1);
        if (hd > next - start) return null;
        return LocalDate.ofEpochDay(start + hd - 1);
    }

    public static int hijriMonthLength(int hy, int hm) {
        boolean[] ex = new boolean[1];
        LocalDate a = fromHijri(hy, hm, 1, ex), b = hm == 12 ? fromHijri(hy + 1, 1, 1, ex) : fromHijri(hy, hm + 1, 1, ex);
        return (int) ChronoUnit.DAYS.between(a, b);
    }

    // Tabular (civil) Islamic calendar: epoch 1 Muharram 1 AH = 16 July 622 (Julian) = JDN 1948440.
    private static long tabularToEpoch(int y, int m, int d) {
        long jdn = d + (long) Math.ceil(29.5 * (m - 1)) + (y - 1) * 354L + (long) Math.floor((3 + 11.0 * y) / 30) + 1948440 - 1;
        return jdn - EPOCH_JDN;
    }

    private static int[] tabular(long epochDay) {
        long jdn = epochDay + EPOCH_JDN;
        int y = (int) Math.floor((30.0 * (jdn - 1948440) + 10646) / 10631);
        int m = (int) Math.min(12, Math.ceil((jdn - (29 + tabularToEpoch(y, 1, 1) + EPOCH_JDN)) / 29.5) + 1);
        if (m < 1) m = 1;
        int d = (int) (jdn - (tabularToEpoch(y, m, 1) + EPOCH_JDN)) + 1;
        return new int[]{y, m, d};
    }

    // ------------------------------------------------------------------ Iran's public holidays

    /** A public holiday. {@code approximate}: a lunar date outside the official table. */
    public static final class Holiday {
        public final LocalDate date;
        public final String name;
        public final boolean approximate;

        Holiday(LocalDate date, String name, boolean approximate) {
            this.date = date;
            this.name = name;
            this.approximate = approximate;
        }
    }

    /** Fixed Persian-calendar holidays (month, day, name). Rules from the official calendar (CC0 data). */
    private static final Object[][] IRAN_SOLAR = {
            {1, 1, "Nowruz"}, {1, 2, "Nowruz"}, {1, 3, "Nowruz"}, {1, 4, "Nowruz"},
            {1, 12, "Islamic Republic Day"}, {1, 13, "Nature Day"},
            {3, 14, "Death of Imam Khomeini"}, {3, 15, "15 Khordad uprising"},
            {11, 22, "Revolution Day"}, {12, 29, "Oil Nationalization Day"},
    };
    /** Lunar holidays (Hijri month, day, name); day 0 = last day of the month. */
    private static final Object[][] IRAN_LUNAR = {
            {1, 9, "Tasua"}, {1, 10, "Ashura"}, {2, 20, "Arbaeen"},
            {2, 28, "Death of the Prophet and Imam Hasan"}, {2, 0, "Martyrdom of Imam Reza"},
            {3, 8, "Martyrdom of Imam Hasan Askari"}, {3, 17, "Birth of the Prophet and Imam Sadiq"},
            {6, 3, "Martyrdom of Fatimah"}, {7, 13, "Birth of Imam Ali"}, {7, 27, "Mab'ath"},
            {8, 15, "Birth of Imam Mahdi"}, {9, 21, "Martyrdom of Imam Ali"},
            {10, 1, "Eid al-Fitr"}, {10, 2, "Eid al-Fitr holiday"}, {10, 25, "Martyrdom of Imam Sadiq"},
            {12, 10, "Eid al-Adha"}, {12, 18, "Eid al-Ghadir"},
    };

    /** Iran's official holidays in a Gregorian year (several can fall on the same day). */
    public static List<Holiday> iranHolidays(int year) {
        List<Holiday> out = new ArrayList<>();
        int[] a = toJalali(LocalDate.of(year, 1, 1));
        for (int jy = a[0]; jy <= a[0] + 1; jy++) {
            for (Object[] h : IRAN_SOLAR) {
                LocalDate d = fromJalali(jy, (Integer) h[0], (Integer) h[1]);
                if (d.getYear() == year) out.add(new Holiday(d, (String) h[2], false));
            }
        }
        int hy0 = toHijri(LocalDate.of(year, 1, 1))[0];
        for (int hy = hy0; hy <= hy0 + 2; hy++) {          // up to three Hijri years touch one Gregorian year
            for (Object[] h : IRAN_LUNAR) {
                int m = (Integer) h[0], day = (Integer) h[1];
                if (day == 0) day = hijriMonthLength(hy, m);
                boolean[] exact = new boolean[1];
                LocalDate d = fromHijri(hy, m, day, exact);
                if (d != null && d.getYear() == year) out.add(new Holiday(d, (String) h[2], !exact[0]));
            }
        }
        out.sort((x, y) -> x.date.compareTo(y.date));
        return out;
    }

    /**
     * The other calendars' months covered by a month: "Nov – Dec 2026  ·  Jumada I – II 1448" for a Persian
     * month, "Azar – Dey 1405  ·  …" for a Gregorian one. Years are written on both sides when they differ.
     */
    static String otherMonths(LocalDate first, LocalDate last, boolean greg) {
        String other;
        if (greg) {
            int[] a = toJalali(first), b = toJalali(last);
            other = rtl(faSpan(JALALI_MONTHS[a[1] - 1], a[0], JALALI_MONTHS[b[1] - 1], b[0]));
        } else {
            other = span(first.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH), first.getYear(),
                    last.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH), last.getYear());
        }
        int[] h1 = toHijri(first), h2 = toHijri(last);
        String hijri = rtl(faSpan(HIJRI_MONTHS[h1[1] - 1], h1[0], HIJRI_MONTHS[h2[1] - 1], h2[0]));
        return other + "  ·  " + hijri;
    }

    /** {@link #span} in Persian digits: "آذر – دی ۱۴۰۵". */
    static String faSpan(String m1, int y1, String m2, int y2) {
        if (y1 != y2) return m1 + " " + fa(y1) + " – " + m2 + " " + fa(y2);
        if (m1.equals(m2)) return m1 + " " + fa(y2);
        return m1 + " – " + m2 + " " + fa(y2);
    }

    /** "Nov – Dec 2026", "Dec 2026 – Jan 2027", or "Rajab 1448" when both ends are the same month. */
    static String span(String m1, int y1, String m2, int y2) {
        if (y1 != y2) return m1 + " " + y1 + " – " + m2 + " " + y2;
        if (m1.equals(m2)) return m1 + " " + y2;
        return m1 + " – " + m2 + " " + y2;
    }

    /**
     * How far a day is from today, for the date ruler: "Today", "Tomorrow", "Yesterday", "In 12 days",
     * "3 days ago"; from 30 days on also in years, months and days: "In 400 days · 1 year, 1 month, 4 days".
     */
    static String fromToday(LocalDate today, LocalDate d) {
        long n = d.toEpochDay() - today.toEpochDay();
        if (n == 0) return "Today";
        if (n == 1) return "Tomorrow";
        if (n == -1) return "Yesterday";
        long a = Math.abs(n);
        String days = a + " days";
        String s = n > 0 ? "In " + days : days + " ago";
        if (a < 30) return s;
        java.time.Period p = java.time.Period.between(n > 0 ? today : d, n > 0 ? d : today);
        StringBuilder b = new StringBuilder();
        unit(b, p.getYears(), "year");
        unit(b, p.getMonths(), "month");
        unit(b, p.getDays(), "day");
        return s + "  ·  " + b;
    }

    private static void unit(StringBuilder b, int n, String name) {
        if (n == 0) return;
        if (b.length() > 0) b.append(", ");
        b.append(n).append(' ').append(name).append(n == 1 ? "" : "s");
    }

    // ------------------------------------------------------------------ months (the ruler in year view)

    /** A month as one number: year × 12 + month − 1, in the Gregorian or the Persian calendar. */
    static int monthIndex(LocalDate d, boolean greg) {
        if (greg) return d.getYear() * 12 + d.getMonthValue() - 1;
        int[] j = toJalali(d);
        return j[0] * 12 + j[1] - 1;
    }

    /** First day of a month given by {@link #monthIndex}. */
    static LocalDate monthFirst(int index, boolean greg) {
        int y = Math.floorDiv(index, 12), m = Math.floorMod(index, 12) + 1;
        return greg ? LocalDate.of(y, m, 1) : fromJalali(y, m, 1);
    }

    /** Last day of a month given by {@link #monthIndex}. */
    static LocalDate monthLast(int index, boolean greg) {
        return monthFirst(index + 1, greg).minusDays(1);
    }

    /**
     * The same days in the other calendar: for a Gregorian month "۱۰ اسفند ۱۴۰۵ – ۱۱ فروردین ۱۴۰۶", for a Persian
     * month "20 Feb – 20 Mar 2027"; then the Hijri months: "رمضان – شوال ۱۴۴۸".
     */
    static String monthInOthers(int index, boolean greg) {
        LocalDate a = monthFirst(index, greg), b = monthLast(index, greg);
        String other;
        if (greg) {
            int[] x = toJalali(a), y = toJalali(b);
            String from = fa(x[2]) + " " + JALALI_MONTHS[x[1] - 1] + (x[0] != y[0] ? " " + fa(x[0]) : "");
            other = rtl(from + " – " + fa(y[2]) + " " + JALALI_MONTHS[y[1] - 1] + " " + fa(y[0]));
        } else {
            java.time.format.TextStyle t = java.time.format.TextStyle.SHORT;
            String from = a.getDayOfMonth() + " " + a.getMonth().getDisplayName(t, java.util.Locale.ENGLISH) + (a.getYear() != b.getYear() ? " " + a.getYear() : "");
            other = from + " – " + b.getDayOfMonth() + " " + b.getMonth().getDisplayName(t, java.util.Locale.ENGLISH) + " " + b.getYear();
        }
        int[] h1 = toHijri(a), h2 = toHijri(b);
        return other + "  ·  " + rtl(faSpan(HIJRI_MONTHS[h1[1] - 1], h1[0], HIJRI_MONTHS[h2[1] - 1], h2[0]));
    }

    /** Short names of the other calendar's months a month touches: "اسفند – فروردین" or "Feb – Mar". */
    static String monthOtherShort(int index, boolean greg) {
        LocalDate a = monthFirst(index, greg), b = monthLast(index, greg);
        if (greg) {
            String m1 = JALALI_MONTHS[toJalali(a)[1] - 1], m2 = JALALI_MONTHS[toJalali(b)[1] - 1];
            return rtl(m1.equals(m2) ? m1 : m1 + " – " + m2);
        }
        java.time.format.TextStyle t = java.time.format.TextStyle.SHORT;
        String m1 = a.getMonth().getDisplayName(t, java.util.Locale.ENGLISH), m2 = b.getMonth().getDisplayName(t, java.util.Locale.ENGLISH);
        return m1.equals(m2) ? m1 : m1 + " – " + m2;
    }

    /** "This month", "Next month", "Last month", "In 3 months", "3 months ago" (with years from 12 months on). */
    static String monthsFromNow(int diff) {
        if (diff == 0) return "This month";
        if (diff == 1) return "Next month";
        if (diff == -1) return "Last month";
        int a = Math.abs(diff);
        String s = a + " months";
        if (a >= 12) {
            StringBuilder b = new StringBuilder();
            unit(b, a / 12, "year");
            unit(b, a % 12, "month");
            s = b.toString();
        }
        return diff > 0 ? "In " + s : s + " ago";
    }
}
