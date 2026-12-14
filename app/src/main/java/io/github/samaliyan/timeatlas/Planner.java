package io.github.samaliyan.timeatlas;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Working hours, weekends, holidays, the meeting planner, clock changes, sunrise/sunset and
 * weather alerts. Pure Java, unit-tested.
 */
public final class Planner {
    private Planner() { }

    // ------------------------------------------------------------------ work week

    /** A city's working hours (minutes after midnight) and weekend days. */
    public static final class WorkWeek {
        public final int startMin, endMin;
        public final Set<DayOfWeek> weekend;

        public WorkWeek(int startMin, int endMin, Set<DayOfWeek> weekend) {
            this.startMin = Math.max(0, Math.min(24 * 60, startMin));
            this.endMin = Math.max(0, Math.min(24 * 60, endMin));
            this.weekend = weekend.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(weekend);
        }

        /** "540,1020,5,6": start, end, weekend day numbers (1 = Monday … 7 = Sunday). */
        public String encode() {
            StringBuilder sb = new StringBuilder().append(startMin).append(',').append(endMin);
            for (DayOfWeek d : weekend) sb.append(',').append(d.getValue());
            return sb.toString();
        }

        public static WorkWeek decode(String s, WorkWeek fallback) {
            if (s == null || s.isEmpty()) return fallback;
            try {
                String[] p = s.split(",");
                Set<DayOfWeek> we = EnumSet.noneOf(DayOfWeek.class);
                for (int i = 2; i < p.length; i++) we.add(DayOfWeek.of(Integer.parseInt(p[i].trim())));
                return new WorkWeek(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), we);
            } catch (RuntimeException e) {
                return fallback;
            }
        }
    }

    /** Countries whose weekend is not Saturday + Sunday. */
    private static final Map<String, Set<DayOfWeek>> WEEKENDS = new HashMap<>();
    static {
        Set<DayOfWeek> friSat = EnumSet.of(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY);
        for (String cc : new String[]{"SA", "QA", "KW", "BH", "OM", "JO", "EG", "IQ", "DZ", "LY", "SD", "YE", "IL",
                "PS", "BD", "MV", "SY"}) WEEKENDS.put(cc, friSat);
        WEEKENDS.put("IR", EnumSet.of(DayOfWeek.FRIDAY));
        WEEKENDS.put("AF", EnumSet.of(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY));
        WEEKENDS.put("NP", EnumSet.of(DayOfWeek.SATURDAY));
        WEEKENDS.put("BN", EnumSet.of(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY));
    }

    /** Default for a country: 9:00–17:00 and its usual weekend (the user can change both per city). */
    public static WorkWeek defaultWorkWeek(String countryCode) {
        Set<DayOfWeek> we = WEEKENDS.get(countryCode);
        return new WorkWeek(9 * 60, 17 * 60, we != null ? we : EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
    }

    // ------------------------------------------------------------------ states and overlap

    public enum State { WORK, AWAKE, NIGHT, OFF }

    /**
     * What a city is doing at a moment: at work, awake but not working, asleep, or a day off
     * (weekend or public holiday during working hours). Awake = 7:00–22:00.
     */
    public static State state(ZoneId zone, WorkWeek w, Set<LocalDate> holidays, long epochMillis) {
        ZonedDateTime t = Instant.ofEpochMilli(epochMillis).atZone(zone);
        int min = t.getHour() * 60 + t.getMinute();
        boolean inHours = w.startMin <= w.endMin ? (min >= w.startMin && min < w.endMin)
                : (min >= w.startMin || min < w.endMin);                       // night shifts
        if (inHours) {
            // A night shift after midnight belongs to the day it started on.
            LocalDate shiftDay = w.startMin > w.endMin && min < w.endMin ? t.toLocalDate().minusDays(1) : t.toLocalDate();
            boolean dayOff = w.weekend.contains(shiftDay.getDayOfWeek()) || (holidays != null && holidays.contains(shiftDay));
            return dayOff ? State.OFF : State.WORK;
        }
        return min >= 7 * 60 && min < 22 * 60 ? State.AWAKE : State.NIGHT;
    }

    /** A time window [start, end) in epoch ms. */
    public static final class Window {
        public final long start, end;

        Window(long start, long end) {
            this.start = start;
            this.end = end;
        }

        public long minutes() {
            return (end - start) / 60_000L;
        }
    }

    /** One city's inputs for the planner. */
    public static final class Member {
        final ZoneId zone;
        final WorkWeek week;
        final Set<LocalDate> holidays;

        public Member(ZoneId zone, WorkWeek week, Set<LocalDate> holidays) {
            this.zone = zone;
            this.week = week;
            this.holidays = holidays;
        }
    }

    /** Windows in [from, to) where every member is at work (15-minute resolution). */
    public static List<Window> overlap(List<Member> members, long from, long to) {
        List<Window> out = new ArrayList<>();
        if (members.isEmpty()) return out;
        long step = 15 * 60_000L, start = -1;
        for (long t = from; t < to; t += step) {
            boolean all = true;
            for (Member m : members) {
                if (state(m.zone, m.week, m.holidays, t) != State.WORK) {
                    all = false;
                    break;
                }
            }
            if (all && start < 0) start = t;
            if (!all && start >= 0) {
                out.add(new Window(start, t));
                start = -1;
            }
        }
        if (start >= 0) out.add(new Window(start, to));
        return out;
    }

    /**
     * If nobody shares working hours: the window that wakes the fewest people and, among those,
     * has the most people at work. Null when the range is shorter than half an hour; without members
     * the whole range is returned.
     */
    public static Window bestCompromise(List<Member> members, long from, long to) {
        long step = 30 * 60_000L;
        int n = (int) ((to - from) / step);
        int[] score = new int[n];
        int best = 0;
        for (int i = 0; i < n; i++) {
            long t = from + i * step;
            int working = 0, asleepCount = 0;
            for (Member m : members) {
                State st = state(m.zone, m.week, m.holidays, t);
                if (st == State.WORK) working++;
                if (st == State.NIGHT) asleepCount++;
            }
            score[i] = (members.size() - asleepCount) * 100 + working + 1;
            best = Math.max(best, score[i]);
        }
        if (best == 0) return null;
        // The longest continuous run with the best score.
        int bestStart = -1, bestLen = 0;
        for (int i = 0; i < n; ) {
            if (score[i] != best) {
                i++;
                continue;
            }
            int j = i;
            while (j < n && score[j] == best) j++;
            if (j - i > bestLen) {
                bestLen = j - i;
                bestStart = i;
            }
            i = j;
        }
        return new Window(from + bestStart * step, from + (bestStart + bestLen) * step);
    }

    // ------------------------------------------------------------------ clock changes

    /** The next daylight-saving change of a zone within {@code days}, or null. */
    public static ZoneOffsetTransition nextClockChange(ZoneId zone, long epochMillis, int days) {
        ZoneOffsetTransition t = zone.getRules().nextTransition(Instant.ofEpochMilli(epochMillis));
        if (t == null) return null;
        long ms = t.getInstant().toEpochMilli();
        return ms - epochMillis <= days * 24L * 3_600_000L ? t : null;
    }

    /** "Clocks go forward 1h on Sun 29 Mar" (local date of the change). */
    public static String clockChangeLabel(ZoneOffsetTransition t, ZoneId zone) {
        int diff = t.getOffsetAfter().getTotalSeconds() - t.getOffsetBefore().getTotalSeconds();
        String amount = TimeMath.diffLabel(Math.abs(diff)).replace(" ahead", "");
        ZonedDateTime local = t.getInstant().atZone(zone);
        return "Clocks go " + (diff > 0 ? "forward " : "back ") + amount + " on " + TimeMath.day(local);
    }

    // ------------------------------------------------------------------ sunrise / sunset

    /**
     * Sunrise and sunset (epoch ms) on a local date, from the sun position: the moments the sun's
     * centre crosses -0.833° (refraction + radius). {null, null} with a flag for polar day/night.
     * Result: {sunrise, sunset, polar(0 none, 1 all day, -1 all night)}.
     */
    public static long[] sunTimes(double lat, double lon, LocalDate date, ZoneId zone) {
        long start = date.atStartOfDay(zone).toInstant().toEpochMilli();
        long end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long rise = -1, set = -1;
        long step = 10 * 60_000L;
        double prev = Weather.sunElevation(lat, lon, start) + 0.833;
        boolean anyUp = prev > 0, anyDown = prev <= 0;
        for (long t = start + step; t <= end; t += step) {
            double cur = Weather.sunElevation(lat, lon, t) + 0.833;
            if (cur > 0) anyUp = true;
            else anyDown = true;
            if (prev <= 0 && cur > 0 && rise < 0) rise = refine(lat, lon, t - step, t, true);
            if (prev > 0 && cur <= 0 && set < 0) set = refine(lat, lon, t - step, t, false);
            prev = cur;
        }
        int polar = rise < 0 && set < 0 ? (anyUp && !anyDown ? 1 : -1) : 0;
        return new long[]{rise, set, polar};
    }

    private static long refine(double lat, double lon, long a, long b, boolean rising) {
        for (int i = 0; i < 20; i++) {
            long m = (a + b) / 2;
            boolean up = Weather.sunElevation(lat, lon, m) + 0.833 > 0;
            if (up == rising) b = m;
            else a = m;
        }
        return (a + b) / 2;
    }

    // ------------------------------------------------------------------ weather alerts

    /** Severe weather a majority of sources agree on for one local day. */
    public static List<String> weatherAlerts(Weather.Forecast f, ZoneId zone, LocalDate day) {
        if (f == null) return Collections.emptyList();
        long from = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        int thunder = 0, snow = 0, hours = 0;
        double rain = 0, max = Double.NEGATIVE_INFINITY, min = Double.POSITIVE_INFINITY, wind = 0;
        for (Weather.Hour h : f.hours.subMap(from, true, to, false).values()) {
            hours++;
            if (h.sources < 2) continue;                 // needs confirmation by more than one source
            if (h.sky == Weather.Sky.THUNDER) thunder++;
            if (h.sky == Weather.Sky.SNOW) snow++;
            if (h.rainChance() >= 60 && !Double.isNaN(h.precip)) rain += h.precip;
            max = Math.max(max, h.temp);
            min = Math.min(min, h.temp);
            if (!Double.isNaN(h.wind)) wind = Math.max(wind, h.wind);
        }
        List<String> out = new ArrayList<>();
        if (hours < 18) return out;
        if (thunder >= 2) out.add("Thunderstorms");
        if (snow >= 3) out.add("Snow");
        if (rain >= 20) out.add("Heavy rain");
        if (max >= 38) out.add("Extreme heat");
        if (min <= -12) out.add("Severe cold");
        if (wind >= 50) out.add("Strong wind");
        return out;
    }

    /** Start of the 15-minute slot containing the instant (for stable planner selection). */
    static long quarter(long ms) {
        return Math.floorDiv(ms, 15 * 60_000L) * 15 * 60_000L;
    }

    /** Minutes → "9:00" / "17:30" (24 h) for the working-hours editor. */
    static String hm(int minutes, boolean h24) {
        LocalTime t = LocalTime.of((minutes / 60) % 24, minutes % 60);
        return TimeMath.time(ZonedDateTime.of(LocalDate.of(2000, 1, 1), t, ZoneId.of("UTC")), h24);
    }
}
