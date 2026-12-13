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
 * public-domain "qamari" dataset (github.com/roozbehp/qamari, CC0) and, for months after it ends,
 * worked out from the official 1405 and 1406 holiday calendars (every published date and weekday is
 * checked in PlannerTest; e.g. Rajab 1449 has 30 days so that 15 Sha'ban is Thursday 23 Dey 1406).
 * Outside that table the arithmetic (tabular) Islamic calendar is used and marked approximate,
 * because real dates depend on the sighting of the moon.
 */
public final class Calendars {
    private Calendars() { }

    // ------------------------------------------------------------------ Jalali

    static final String[] JALALI_MONTHS = {"Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar",
            "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"};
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

    static final String[] HIJRI_MONTHS = {"Muharram", "Safar", "Rabi' I", "Rabi' II", "Jumada I", "Jumada II",
            "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qa'dah", "Dhu al-Hijjah"};

    /** "2 Jumada II 1448", with "≈" when calculated beyond the official table. */
    public static String hijriLabel(LocalDate g) {
        int[] h = toHijri(g);
        return h[2] + " " + HIJRI_MONTHS[h[1] - 1] + " " + h[0] + (hijriExact(g) ? "" : " ≈");
    }

    /** "22 Azar 1405". */
    public static String jalaliLabel(LocalDate g, boolean withYear) {
        int[] j = toJalali(g);
        return j[2] + " " + JALALI_MONTHS[j[1] - 1] + (withYear ? " " + j[0] : "");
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
    private static final int TABLE_YEAR = 1447, TABLE_MONTH = 1;
    private static final String[] MONTH_STARTS = {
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
}
