package io.github.samaliyan.timeatlas;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Iran's official occasions and holidays, international days and ancient Iranian festivals
 * (assets/occasions.tsv, from the official calendar of the University of Tehran via persian-calendar/events, CC0).
 * Rules on the Persian, Hijri and Gregorian calendars are turned into dates per Gregorian year.
 */
public final class Occasions {
    public enum Group { IRAN, WORLD, ANCIENT }

    public static final class Occasion {
        public final LocalDate date;
        public final String title;
        public final Group group;
        public final boolean holiday, approximate;

        Occasion(LocalDate date, String title, Group group, boolean holiday, boolean approximate) {
            this.date = date;
            this.title = title;
            this.group = group;
            this.holiday = holiday;
            this.approximate = approximate;
        }
    }

    private static final class Rule {
        Group group;
        char calendar;
        String rule, title;
        int month, day, nth, weekday, offset, year;
        boolean holiday;
    }

    private final List<Rule> rules = new ArrayList<>();
    private final Map<Integer, Map<LocalDate, List<Occasion>>> years = new HashMap<>();

    /** Reads the tab-separated rules (see tools/build_occasions.py). Bad lines are skipped. */
    public Occasions(String tsv) {
        for (String line : tsv.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 11) continue;
            try {
                Rule r = new Rule();
                r.group = "I".equals(f[0]) ? Group.IRAN : "W".equals(f[0]) ? Group.WORLD : Group.ANCIENT;
                r.calendar = f[1].charAt(0);
                r.rule = f[2];
                r.month = Integer.parseInt(f[3]);
                r.day = Integer.parseInt(f[4]);
                r.nth = Integer.parseInt(f[5]);
                r.weekday = Integer.parseInt(f[6]);
                r.offset = Integer.parseInt(f[7]);
                r.year = Integer.parseInt(f[8]);
                r.holiday = "1".equals(f[9]);
                r.title = f[10].trim();
                if (r.month < 1 || r.month > 12 || r.title.isEmpty()) continue;
                rules.add(r);
            } catch (RuntimeException ignored) {
                // skip a malformed line
            }
        }
    }

    public int size() {
        return rules.size();
    }

    /** Occasions on a day, holidays first. */
    public List<Occasion> on(LocalDate d) {
        List<Occasion> l = year(d.getYear()).get(d);
        return l != null ? l : Collections.emptyList();
    }

    /** True when Iran has an official holiday on the day (Fridays are not included). */
    public boolean isIranHoliday(LocalDate d) {
        for (Occasion o : on(d)) if (o.holiday && o.group == Group.IRAN) return true;
        return false;
    }

    /** Every occasion of a Gregorian year, by date. */
    public synchronized Map<LocalDate, List<Occasion>> year(int gy) {
        Map<LocalDate, List<Occasion>> m = years.get(gy);
        if (m != null) return m;
        m = new HashMap<>();
        for (Rule r : rules) for (Occasion o : dates(r, gy)) m.computeIfAbsent(o.date, k -> new ArrayList<>()).add(o);
        for (List<Occasion> l : m.values()) l.sort((a, b) -> Boolean.compare(b.holiday, a.holiday));
        if (years.size() > 6) years.clear();          // a few years are enough while browsing
        years.put(gy, m);
        return m;
    }

    private static List<Occasion> dates(Rule r, int gy) {
        List<Occasion> out = new ArrayList<>();
        switch (r.calendar) {
            case 'P': {
                int jy0 = Calendars.toJalali(LocalDate.of(gy, 1, 1))[0];
                for (int jy = jy0; jy <= jy0 + 1; jy++) {
                    if (r.year != 0 && r.year != jy) continue;
                    LocalDate d = persian(r, jy);
                    if (d != null && d.getYear() == gy) out.add(new Occasion(d, r.title, r.group, r.holiday, false));
                }
                break;
            }
            case 'H': {
                int hy0 = Calendars.toHijri(LocalDate.of(gy, 1, 1))[0];
                for (int hy = hy0; hy <= hy0 + 2; hy++) {       // up to three Hijri years touch one Gregorian year
                    boolean[] exact = {true};
                    LocalDate d = hijri(r, hy, exact);
                    if (d != null && d.getYear() == gy) out.add(new Occasion(d, r.title, r.group, r.holiday, !exact[0]));
                }
                break;
            }
            default: {
                LocalDate d = gregorian(r, gy);
                if (d != null) out.add(new Occasion(d, r.title, r.group, r.holiday, false));
            }
        }
        return out;
    }

    /** Source weekday numbers: 0 = Saturday … 6 = Friday. */
    static DayOfWeek weekday(int w) {
        return DayOfWeek.SATURDAY.plus(w);
    }

    private static LocalDate persian(Rule r, int jy) {
        int len = Calendars.jalaliMonthLength(jy, r.month);
        switch (r.rule) {
            case "simple":
            case "single event":
                return r.day >= 1 && r.day <= len ? Calendars.fromJalali(jy, r.month, r.day) : null;
            case "end of month":
                return Calendars.fromJalali(jy, r.month, len);
            case "nth weekday of month": {
                LocalDate d = nth(Calendars.fromJalali(jy, r.month, 1), len, r.nth, weekday(r.weekday));
                return d == null ? null : d.plusDays(r.offset);
            }
            case "last weekday of month":
                return last(Calendars.fromJalali(jy, r.month, len), weekday(r.weekday)).plusDays(r.offset);
            default:
                return null;
        }
    }

    private static LocalDate hijri(Rule r, int hy, boolean[] exact) {
        int len = Calendars.hijriMonthLength(hy, r.month);
        switch (r.rule) {
            case "simple":
            case "single event":
                if (r.year != 0 && r.year != hy) return null;
                return r.day >= 1 && r.day <= len ? Calendars.fromHijri(hy, r.month, r.day, exact) : null;
            case "end of month":
                return Calendars.fromHijri(hy, r.month, len, exact);
            case "nth weekday of month": {
                LocalDate first = Calendars.fromHijri(hy, r.month, 1, exact);
                LocalDate d = first == null ? null : nth(first, len, r.nth, weekday(r.weekday));
                return d == null ? null : d.plusDays(r.offset);
            }
            case "last weekday of month": {
                LocalDate end = Calendars.fromHijri(hy, r.month, len, exact);
                return end == null ? null : last(end, weekday(r.weekday)).plusDays(r.offset);
            }
            default:
                return null;
        }
    }

    private static LocalDate gregorian(Rule r, int gy) {
        if (r.year != 0 && r.year != gy) return null;
        LocalDate first = LocalDate.of(gy, r.month, 1);
        int len = first.lengthOfMonth();
        switch (r.rule) {
            case "simple":
            case "single event":
                return r.day >= 1 && r.day <= len ? LocalDate.of(gy, r.month, r.day) : null;
            case "end of month":
                return first.withDayOfMonth(len);
            case "nth weekday of month": {
                LocalDate d = nth(first, len, r.nth, weekday(r.weekday));
                return d == null ? null : d.plusDays(r.offset);
            }
            case "last weekday of month":
                return last(first.withDayOfMonth(len), weekday(r.weekday)).plusDays(r.offset);
            case "nth day from": {
                LocalDate d = LocalDate.of(gy, r.month, Math.max(1, r.day)).plusDays(r.nth - 1);
                return d.getYear() == gy ? d : null;
            }
            default:
                return null;
        }
    }

    private static LocalDate nth(LocalDate first, int len, int n, DayOfWeek w) {
        int shift = (w.getValue() - first.getDayOfWeek().getValue() + 7) % 7;
        int day = 1 + shift + (n - 1) * 7;
        return n >= 1 && day <= len ? first.plusDays(day - 1) : null;
    }

    private static LocalDate last(LocalDate end, DayOfWeek w) {
        int back = (end.getDayOfWeek().getValue() - w.getValue() + 7) % 7;
        return end.minusDays(back);
    }
}
