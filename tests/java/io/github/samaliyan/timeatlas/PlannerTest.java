package io.github.samaliyan.timeatlas;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tests: Jalali + Iranian lunar calendars, Iran's holidays, Nager.Date parsing, planner, clock changes, sun, alerts. */
public final class PlannerTest {
    private static int passed = 0, failed = 0;

    public static void main(String[] args) throws Exception {
        jalali();
        hijri();
        iranHolidays();
        nager();
        planner();
        clockChanges();
        sun();
        alerts();
        reminders();
        labels();
        auditFixes();
        occasions();
        System.out.println("\nPlanner passed: " + passed + "   Failed: " + failed);
        if (failed > 0) System.exit(1);
    }

    static void jalali() {
        String[][] known = {   // Gregorian, Jalali (well-known dates: Nowruz and others)
                {"2026-12-13", "1405-9-22"}, {"2026-03-21", "1405-1-1"}, {"2025-03-21", "1404-1-1"},
                {"2024-03-20", "1403-1-1"}, {"2023-03-21", "1402-1-1"}, {"2027-03-21", "1406-1-1"},
                {"2028-03-20", "1407-1-1"}, {"2026-03-20", "1404-12-29"}, {"2025-03-20", "1403-12-30"},
                {"1979-02-11", "1357-11-22"}, {"2000-01-01", "1378-10-11"}, {"2026-09-23", "1405-7-1"},
        };
        for (String[] k : known) {
            int[] j = Calendars.toJalali(LocalDate.parse(k[0]));
            check((j[0] + "-" + j[1] + "-" + j[2]).equals(k[1]), "Jalali of " + k[0] + " = " + k[1] + " (got " + j[0] + "-" + j[1] + "-" + j[2] + ")");
        }
        // Round trip over 60 years, every day.
        int bad = 0;
        for (LocalDate d = LocalDate.of(1990, 1, 1); d.isBefore(LocalDate.of(2050, 1, 1)); d = d.plusDays(1)) {
            int[] j = Calendars.toJalali(d);
            if (!Calendars.fromJalali(j[0], j[1], j[2]).equals(d) || j[1] < 1 || j[1] > 12 || j[2] < 1 || j[2] > 31) bad++;
        }
        check(bad == 0, "Jalali round trip 1990–2050 (" + bad + " errors)");
        check(Calendars.jalaliLabel(LocalDate.of(2026, 12, 13), false).equals("\u2067۲۲ آذر\u2069"), "label without year");
        check(Calendars.jalaliLabel(LocalDate.of(2026, 12, 13), true).equals("\u2067۲۲ آذر ۱۴۰۵\u2069"), "label with year");
        check(Calendars.fa(1405).equals("۱۴۰۵") && Calendars.fa(0).equals("۰"), "Persian digits");
        check(Calendars.jalaliMonth(1405, 1).equals("\u2067فروردین ۱۴۰۵\u2069"), "Persian month title");
        check(Calendars.hijriLabel(LocalDate.of(2025, 6, 27)).equals("\u2067۱ محرم ۱۴۴۷\u2069"), "Hijri label in Persian");
        check(Calendars.hijriLabel(LocalDate.of(2040, 1, 1)).endsWith("\u2069 ≈"), "approximate Hijri marked outside the Persian text");
        int march = Calendars.monthIndex(LocalDate.of(2027, 3, 15), true);
        check(Calendars.monthFirst(march, true).equals(LocalDate.of(2027, 3, 1)) && Calendars.monthLast(march, true).equals(LocalDate.of(2027, 3, 31)), "Gregorian month index");
        check(Calendars.monthInOthers(march, true).startsWith("\u2067۱۰ اسفند ۱۴۰۵ – ۱۱ فروردین ۱۴۰۶\u2069"),
                "March 2027 in Persian (" + Calendars.monthInOthers(march, true) + ")");
        check(Calendars.monthOtherShort(march, true).equals("\u2067اسفند – فروردین\u2069"), "March 2027 short Persian");
        int esfand = Calendars.monthIndex(LocalDate.of(2027, 3, 1), false);
        check(Calendars.monthFirst(esfand, false).equals(LocalDate.of(2027, 2, 20)), "Esfand 1405 starts 20 Feb 2027 (" + Calendars.monthFirst(esfand, false) + ")");
        check(Calendars.monthInOthers(esfand, false).startsWith("20 Feb – 20 Mar 2027"), "Esfand 1405 in Gregorian (" + Calendars.monthInOthers(esfand, false) + ")");
        check(Calendars.monthOtherShort(esfand, false).equals("Feb – Mar"), "Esfand short Gregorian");
        int dey = Calendars.monthIndex(LocalDate.of(2026, 12, 25), false);
        check(Calendars.monthInOthers(dey, false).startsWith("22 Dec 2026 – 20 Jan 2027"), "Dey across years (" + Calendars.monthInOthers(dey, false) + ")");
        check(Calendars.monthFirst(Calendars.monthIndex(LocalDate.of(2027, 1, 5), false) + 1, false).equals(Calendars.fromJalali(1405, 11, 1)), "next Persian month");
        check(Calendars.monthsFromNow(0).equals("This month") && Calendars.monthsFromNow(1).equals("Next month") && Calendars.monthsFromNow(-1).equals("Last month"), "months from now: near");
        check(Calendars.monthsFromNow(3).equals("In 3 months") && Calendars.monthsFromNow(-14).equals("1 year, 2 months ago") && Calendars.monthsFromNow(24).equals("In 2 years"),
                "months from now: far (" + Calendars.monthsFromNow(-14) + ")");
        LocalDate t0 = LocalDate.of(2026, 12, 20);
        check(Calendars.fromToday(t0, t0).equals("Today"), "from today: today");
        check(Calendars.fromToday(t0, t0.plusDays(1)).equals("Tomorrow"), "from today: tomorrow");
        check(Calendars.fromToday(t0, t0.minusDays(1)).equals("Yesterday"), "from today: yesterday");
        check(Calendars.fromToday(t0, t0.plusDays(12)).equals("In 12 days"), "from today: in 12 days");
        check(Calendars.fromToday(t0, t0.minusDays(3)).equals("3 days ago"), "from today: 3 days ago");
        check(Calendars.fromToday(t0, LocalDate.of(2028, 1, 24)).equals("In 400 days  ·  1 year, 1 month, 4 days"),
                "from today: 400 days (" + Calendars.fromToday(t0, LocalDate.of(2028, 1, 24)) + ")");
        check(Calendars.fromToday(t0, LocalDate.of(2025, 12, 20)).equals("365 days ago  ·  1 year"),
                "from today: a year ago (" + Calendars.fromToday(t0, LocalDate.of(2025, 12, 20)) + ")");
        check(Calendars.otherMonths(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), true)
                .startsWith("\u2067آذر – دی ۱۴۰۵\u2069"), "other months in Persian (" + Calendars.otherMonths(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), true) + ")");
        // Week start: Saturday (default), Sunday, Monday.
        LocalDate fri = LocalDate.of(2026, 12, 18), sat = fri.plusDays(1), mon = fri.plusDays(3);
        Week.use(java.time.DayOfWeek.SATURDAY);
        check(Week.column(sat) == 0 && Week.column(fri) == 6 && Week.start(mon).equals(sat), "Saturday week");
        Week.use(java.time.DayOfWeek.MONDAY);
        check(Week.column(mon) == 0 && Week.column(fri) == 4 && Week.start(sat).equals(mon.minusDays(7))
                && Week.dayAt(6) == java.time.DayOfWeek.SUNDAY, "Monday week");
        Week.use(java.time.DayOfWeek.SUNDAY);
        check(Week.column(sat) == 6 && Week.dayAt(0) == java.time.DayOfWeek.SUNDAY
                && Week.enShort(java.time.DayOfWeek.SUNDAY).equals("Sun") && Week.faName(java.time.DayOfWeek.SATURDAY).equals("شنبه"), "Sunday week");
        Week.use(java.time.DayOfWeek.SATURDAY);
    }

    static void hijri() {
        // From the CC0 "qamari" data (official Iranian month starts).
        check(Arrays.equals(Calendars.toHijri(LocalDate.of(2026, 3, 21)), new int[]{1447, 10, 1, 1}), "1 Shawwal 1447 = 21 Mar 2026");
        check(Arrays.equals(Calendars.toHijri(LocalDate.of(2025, 6, 27)), new int[]{1447, 1, 1, 1}), "1 Muharram 1447");
        check(Calendars.toHijri(LocalDate.of(2005, 1, 1))[3] == 0 && Calendars.toHijri(LocalDate.of(2020, 1, 1))[3] == 1, "outside the table (before 1430) → approximate; 2020 is in it");
        int[] t = Calendars.toHijri(LocalDate.of(2020, 1, 1));
        check(t[0] == 1441 && t[1] == 5, "tabular fallback is close (" + t[0] + "/" + t[1] + "/" + t[2] + ")");
        int bad = 0;
        for (int y = 1447; y <= 1449; y++) for (int m = 1; m <= 12; m++) {
            int len = Calendars.hijriMonthLength(y, m);
            if (len != 29 && len != 30) bad++;
        }
        check(bad == 0, "every official month has 29 or 30 days");
    }

    /** The official calendars as published (ISNA / University of Tehran) — date and weekday must match. */
    static void iranHolidays() {
        String[][] official = {
                // 1405
                {"1405-1-1", "SATURDAY", "Nowruz"}, {"1405-1-13", "THURSDAY", "Nature Day"},
                {"1405-4-3", "WEDNESDAY", "Tasua"}, {"1405-4-4", "THURSDAY", "Ashura"},
                {"1405-5-13", "TUESDAY", "Arbaeen"}, {"1405-5-21", "WEDNESDAY", "Death of the Prophet and Imam Hasan"},
                {"1405-5-22", "THURSDAY", "Martyrdom of Imam Reza"}, {"1405-5-30", "FRIDAY", "Martyrdom of Imam Hasan Askari"},
                {"1405-11-4", "SUNDAY", "Birth of Imam Mahdi"}, {"1405-11-22", "THURSDAY", "Revolution Day"},
                {"1405-12-9", "SUNDAY", "Martyrdom of Imam Ali"}, {"1405-12-19", "WEDNESDAY", "Eid al-Fitr"},
                {"1405-12-20", "THURSDAY", "Eid al-Fitr holiday"}, {"1405-12-29", "SATURDAY", "Oil Nationalization Day"},
                // 1406
                {"1406-1-12", "THURSDAY", "Islamic Republic Day"}, {"1406-1-13", "FRIDAY", "Nature Day"},
                {"1406-1-14", "SATURDAY", "Martyrdom of Imam Sadiq"}, {"1406-2-27", "MONDAY", "Eid al-Adha"},
                {"1406-3-4", "TUESDAY", "Eid al-Ghadir"}, {"1406-3-14", "FRIDAY", "Death of Imam Khomeini"},
                {"1406-3-15", "SATURDAY", "15 Khordad uprising"}, {"1406-3-24", "MONDAY", "Tasua"},
                {"1406-3-25", "TUESDAY", "Ashura"}, {"1406-5-3", "SUNDAY", "Arbaeen"},
                {"1406-5-11", "MONDAY", "Death of the Prophet and Imam Hasan"}, {"1406-5-12", "TUESDAY", "Martyrdom of Imam Reza"},
                {"1406-5-20", "WEDNESDAY", "Martyrdom of Imam Hasan Askari"}, {"1406-5-29", "FRIDAY", "Birth of the Prophet and Imam Sadiq"},
                {"1406-8-11", "TUESDAY", "Martyrdom of Fatimah"}, {"1406-9-21", "SUNDAY", "Birth of Imam Ali"},
                {"1406-10-5", "SUNDAY", "Mab'ath"}, {"1406-10-23", "THURSDAY", "Birth of Imam Mahdi"},
                {"1406-11-22", "FRIDAY", "Revolution Day"}, {"1406-12-8", "SUNDAY", "Eid al-Fitr"},
                {"1406-12-9", "MONDAY", "Eid al-Fitr holiday"},
        };
        for (String[] o : official) {
            String[] p = o[0].split("-");
            LocalDate d = Calendars.fromJalali(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
            check(d.getDayOfWeek().name().equals(o[1]), o[0] + " is a " + o[1] + " (" + d.getDayOfWeek() + ")");
            boolean found = false, exact = false;
            for (Calendars.Holiday h : Calendars.iranHolidays(d.getYear())) {
                if (h.date.equals(d) && h.name.equals(o[2])) {
                    found = true;
                    exact = !h.approximate;
                }
            }
            check(found && exact, "official holiday " + o[0] + " " + o[2] + (found ? "" : " missing"));
        }
        // No unexpected extra days: 1405 has these 26 distinct holiday days.
        Set<LocalDate> days1405 = new HashSet<>();
        LocalDate a = Calendars.fromJalali(1405, 1, 1), b = Calendars.fromJalali(1406, 1, 1);
        for (int y = a.getYear(); y <= b.getYear(); y++)
            for (Calendars.Holiday h : Calendars.iranHolidays(y)) if (!h.date.isBefore(a) && h.date.isBefore(b)) days1405.add(h.date);
        check(days1405.size() >= 25 && days1405.size() <= 27, "about 25 holiday days in 1405 (" + days1405.size() + ")");
        boolean approx = false;
        for (Calendars.Holiday h : Calendars.iranHolidays(2030)) if (h.approximate) approx = true;
        check(approx, "lunar holidays beyond the official table are marked approximate");
    }

    static void nager() throws Exception {
        String v4 = read("tests/fixtures/nager_v4_AU_2027.json"), v3 = read("tests/fixtures/nager_v3_AU_2027.json");
        List<Calendars.Holiday> vic4 = Holidays.parse(v4, "AU-VIC"), vic3 = Holidays.parse(v3, "AU-VIC"), nat = Holidays.parse(v4, null);
        check(has(vic4, "2027-11-02", "Melbourne Cup") && has(vic3, "2027-11-02", "Melbourne Cup"), "Melbourne Cup for Victoria (v4 and v3)");
        check(!has(nat, "2027-11-02", "Melbourne Cup"), "Melbourne Cup is not national");
        check(has(nat, "2027-01-26", "Australia Day") && has(nat, "2027-12-25", "Christmas Day"), "national holidays");
        check(!has(Holidays.parse(v4, "AU-WA"), "2027-03-08", "Labour Day") && has(Holidays.parse(v4, "AU-WA"), "2027-03-01", "Labour Day"),
                "Labour Day differs by state");
        Set<LocalDate> d3 = dates(vic3);
        boolean agree = true;
        for (LocalDate d : dates(vic4)) if (d.getDayOfWeek().getValue() < 6 && !d3.contains(d)) agree = false;
        check(agree, "v3 and v4 agree on weekday holidays for Victoria");
        check(has(vic3, "2027-12-27", "Christmas Day"), "v3 gives the day actually off (Christmas on a Saturday → Monday)");
        List<Calendars.Holiday> eng = Holidays.parse(read("tests/fixtures/nager_v3_GB_2027.json"), "GB-ENG");
        check(has(eng, "2027-01-01", "New Year's Day") && !has(eng, "2027-11-30", "Saint Andrew's Day"), "England vs Scotland");
        check(Holidays.parse("", null).isEmpty() && Holidays.parse("[]", null).isEmpty(), "empty answers");
        check(Holidays.region(new City("Melbourne", "AU", "Australia/Melbourne")).equals("AU-VIC"), "Melbourne → AU-VIC");
        check(Holidays.region(new City("Canberra", "AU", "Australia/Sydney")).equals("AU-ACT"), "Canberra → AU-ACT");
        check(Holidays.region(new City("Tehran", "IR", "Asia/Tehran")) == null, "no region for Tehran");
    }

    static void planner() {
        ZoneId teh = ZoneId.of("Asia/Tehran"), mel = ZoneId.of("Australia/Melbourne"), ny = ZoneId.of("America/New_York");
        Planner.WorkWeek iran = Planner.defaultWorkWeek("IR"), au = Planner.defaultWorkWeek("AU");
        check(iran.weekend.equals(EnumSet.of(DayOfWeek.FRIDAY)) && au.weekend.equals(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)),
                "default weekends");
        check(Planner.defaultWorkWeek("SA").weekend.contains(DayOfWeek.FRIDAY), "Saudi weekend Fri+Sat");
        Planner.WorkWeek back = Planner.WorkWeek.decode(iran.encode(), au);
        check(back.startMin == 540 && back.endMin == 1020 && back.weekend.equals(iran.weekend), "work week round trip");
        check(Planner.WorkWeek.decode("garbage", au) == au && Planner.WorkWeek.decode(null, au) == au, "bad stored value → default");
        long tue10teh = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, teh).toInstant().toEpochMilli();
        check(Planner.state(teh, iran, null, tue10teh) == Planner.State.WORK, "Tehran Tuesday 10:00 at work");
        check(Planner.state(mel, au, null, tue10teh) == Planner.State.AWAKE, "Melbourne 17:30 awake, after work");
        check(Planner.state(ny, Planner.defaultWorkWeek("US"), null, tue10teh) == Planner.State.NIGHT, "New York 01:30 asleep");
        long fri = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, teh).toInstant().toEpochMilli();
        check(Planner.state(teh, iran, null, fri) == Planner.State.OFF, "Friday is off in Tehran");
        Set<LocalDate> hol = new HashSet<>(Collections.singletonList(LocalDate.of(2026, 12, 15)));
        check(Planner.state(teh, iran, hol, tue10teh) == Planner.State.OFF, "public holiday is off");
        // Tehran + Melbourne on Tue 15 Dec 2026: Melbourne 9–17 = Tehran 01:30–09:30, Tehran 9–17 → overlap 09:00–09:30 Tehran.
        long dayStart = ZonedDateTime.of(2026, 12, 15, 0, 0, 0, 0, teh).toInstant().toEpochMilli();
        List<Planner.Member> m = Arrays.asList(new Planner.Member(teh, iran, null), new Planner.Member(mel, au, null));
        List<Planner.Window> w = Planner.overlap(m, dayStart, dayStart + 24 * 3_600_000L);
        check(w.size() == 1, "one shared window (" + w.size() + ")");
        ZonedDateTime ws = Instant.ofEpochMilli(w.get(0).start).atZone(teh), we = Instant.ofEpochMilli(w.get(0).end).atZone(teh);
        check(ws.toLocalTime().equals(LocalTime.of(9, 0)) && we.toLocalTime().equals(LocalTime.of(9, 30)) && w.get(0).minutes() == 30,
                "overlap is 09:00–09:30 Tehran (" + ws.toLocalTime() + "–" + we.toLocalTime() + ")");
        List<Planner.Member> three = new ArrayList<>(m);
        three.add(new Planner.Member(ny, Planner.defaultWorkWeek("US"), null));
        check(Planner.overlap(three, dayStart, dayStart + 24 * 3_600_000L).isEmpty(), "no time when all three work");
        Planner.Window c = Planner.bestCompromise(three, dayStart, dayStart + 24 * 3_600_000L);
        check(c != null && c.minutes() >= 30, "a compromise exists when nobody overlaps");
        int maxAsleep = 0;
        for (long t = c.start; t < c.end; t += 15 * 60_000L) {
            int asleep = 0;
            for (Planner.Member x : three) if (Planner.state(x.zone, x.week, null, t) == Planner.State.NIGHT) asleep++;
            maxAsleep = Math.max(maxAsleep, asleep);
        }
        check(maxAsleep <= 1, "the compromise wakes at most one of the three (" + maxAsleep + ")");
        Planner.Window easy = Planner.bestCompromise(m, dayStart, dayStart + 24 * 3_600_000L);
        check(easy != null && Planner.state(teh, iran, null, easy.start) != Planner.State.NIGHT
                && Planner.state(mel, au, null, easy.start) != Planner.State.NIGHT, "with two cities nobody is woken");
        check(Planner.hm(540, true).equals("09:00") && Planner.hm(1020, false).equals("5:00 PM"), "hours label");
    }

    static void clockChanges() {
        ZoneId mel = ZoneId.of("Australia/Melbourne"), teh = ZoneId.of("Asia/Tehran"), lon = ZoneId.of("Europe/London");
        long apr1 = ZonedDateTime.of(2026, 4, 1, 12, 0, 0, 0, mel).toInstant().toEpochMilli();
        ZoneOffsetTransition t = Planner.nextClockChange(mel, apr1, 7);
        check(t != null && Planner.clockChangeLabel(t, mel).equals("Clocks go back 1h on Sun 5 Apr"),
                "Melbourne clock change label (" + (t == null ? null : Planner.clockChangeLabel(t, mel)) + ")");
        check(Planner.nextClockChange(mel, apr1, 2) == null, "not within 2 days");
        check(Planner.nextClockChange(teh, apr1, 400) == null, "Iran has no clock changes any more");
        long mar25 = ZonedDateTime.of(2026, 3, 25, 12, 0, 0, 0, lon).toInstant().toEpochMilli();
        ZoneOffsetTransition l = Planner.nextClockChange(lon, mar25, 7);
        check(l != null && Planner.clockChangeLabel(l, lon).equals("Clocks go forward 1h on Sun 29 Mar"), "London spring forward");
        ZoneOffsetTransition lh = Planner.nextClockChange(ZoneId.of("Australia/Lord_Howe"), apr1, 7);
        check(lh != null && Planner.clockChangeLabel(lh, ZoneId.of("Australia/Lord_Howe")).contains("back 30m"), "Lord Howe 30-minute change");
    }

    static void sun() {
        ZoneId teh = ZoneId.of("Asia/Tehran"), lon = ZoneId.of("Europe/London");
        long[] s = Planner.sunTimes(35.6944, 51.4215, LocalDate.of(2026, 6, 21), teh);
        near(s[0], ZonedDateTime.of(2026, 6, 21, 4, 48, 0, 0, teh), "Tehran sunrise 21 Jun ≈ 04:48 (no DST since 2022)");
        near(s[1], ZonedDateTime.of(2026, 6, 21, 19, 24, 0, 0, teh), "Tehran sunset 21 Jun ≈ 19:24");
        long[] l = Planner.sunTimes(51.5085, -0.1257, LocalDate.of(2026, 12, 21), lon);
        near(l[0], ZonedDateTime.of(2026, 12, 21, 8, 4, 0, 0, lon), "London sunrise 21 Dec ≈ 08:04");
        near(l[1], ZonedDateTime.of(2026, 12, 21, 15, 53, 0, 0, lon), "London sunset 21 Dec ≈ 15:53");
        long[] tromso = Planner.sunTimes(69.65, 18.96, LocalDate.of(2026, 6, 21), ZoneId.of("Europe/Oslo"));
        check(tromso[2] == 1 && tromso[0] < 0, "midnight sun in Tromsø");
        long[] winter = Planner.sunTimes(69.65, 18.96, LocalDate.of(2026, 12, 21), ZoneId.of("Europe/Oslo"));
        check(winter[2] == -1, "polar night in Tromsø");
    }

    static void near(long ms, ZonedDateTime expected, String what) {
        long diff = Math.abs(ms - expected.toInstant().toEpochMilli()) / 60_000L;
        check(ms > 0 && diff <= 4, what + " (off by " + diff + " min)");
    }

    static void alerts() {
        ZoneId z = ZoneId.of("Asia/Dubai");
        LocalDate day = LocalDate.of(2026, 12, 20);
        long start = day.atStartOfDay(z).toInstant().toEpochMilli();
        Weather.Series a = new Weather.Series("A"), b = new Weather.Series("B"), c = new Weather.Series("C");
        for (int i = 0; i < 24; i++) {
            long t = start + i * Weather.HOUR;
            boolean storm = i >= 14 && i <= 17;
            Weather.Point p = new Weather.Point(storm ? 30 : 41, storm ? 6 : 0, 40, 20, storm ? Weather.Sky.THUNDER : Weather.Sky.CLEAR);
            a.hours.put(t, p);
            b.hours.put(t, p);
            c.hours.put(t, new Weather.Point(40, 0, 40, 20, Weather.Sky.CLEAR));
        }
        Weather.Forecast f = new Weather.Forecast(25.2, 55.3, Arrays.asList(a, b, c));
        List<String> al = Planner.weatherAlerts(f, z, day);
        check(al.contains("Thunderstorms") && al.contains("Heavy rain") && al.contains("Extreme heat"), "alerts found " + al);
        check(!al.contains("Snow") && !al.contains("Strong wind"), "no false alerts");
        Weather.Forecast one = new Weather.Forecast(25.2, 55.3, Collections.singletonList(a));
        check(!Planner.weatherAlerts(one, z, day).contains("Thunderstorms"), "a single source never raises an alert");
        check(Planner.weatherAlerts(f, z, day.plusDays(5)).isEmpty(), "no data → no alert");
        check(Planner.weatherAlerts(null, z, day).isEmpty(), "no forecast → no alert");
    }

    static void reminders() {
        Reminder r = new Reminder(7, "Call\twith team", 1_800_000_000_000L, 10, "Australia/Melbourne|Melbourne", "Melbourne");
        List<Reminder> back = Reminder.decode(Reminder.encode(Arrays.asList(r, new Reminder(3, "A", 1_700_000_000_000L, 0, "", ""))));
        check(back.size() == 2 && back.get(0).id == 3 && back.get(1).title.equals("Call with team"), "reminders round trip, sorted by time");
        check(back.get(1).notifyAt() == 1_800_000_000_000L - 600_000L, "lead time");
        check(Reminder.decode("x\ny\t1").isEmpty() && Reminder.decode(null).isEmpty(), "damaged reminders ignored");
    }

    // ------------------------------------------------------------------ helpers

    static boolean has(List<Calendars.Holiday> l, String date, String name) {
        for (Calendars.Holiday h : l) if (h.date.toString().equals(date) && h.name.equals(name)) return true;
        return false;
    }

    static Set<LocalDate> dates(List<Calendars.Holiday> l) {
        Set<LocalDate> s = new HashSet<>();
        for (Calendars.Holiday h : l) s.add(h.date);
        return s;
    }

    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
    }

    static void check(boolean ok, String what) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static void labels() {
        City tehran = new City("Tehran", "IR", "Asia/Tehran"), mel = new City("Melbourne", "AU", "Australia/Melbourne");
        java.util.List<City> l = java.util.Arrays.asList(tehran, mel);
        java.time.Instant at = java.time.Instant.parse("2026-12-14T06:30:00Z");
        String plain = TimeMath.shareText(l, tehran, at, true);
        check(plain.equals(TimeMath.shareText(l, tehran, at, true, c -> c.name)), "share text: default names unchanged");
        String named = TimeMath.shareText(l, tehran, at, true, c -> c == mel ? "Office" : c.name);
        check(named.contains("Office  17:30") && !named.contains("Melbourne"), "share text uses the user's names: " + named.replace('\n', '|'));
        check(named.contains("Tehran  10:00"), "share text aligns to the longest name");
    }

    static void auditFixes() {
        // Night shift 22:00–06:00 in Tehran (Friday off): Thursday night works, Friday night is off.
        ZoneId teh = ZoneId.of("Asia/Tehran");
        Planner.WorkWeek night = new Planner.WorkWeek(22 * 60, 6 * 60, java.util.EnumSet.of(java.time.DayOfWeek.FRIDAY));
        long friEarly = java.time.ZonedDateTime.of(2026, 12, 18, 3, 0, 0, 0, teh).toInstant().toEpochMilli();   // Fri 03:00
        long satEarly = java.time.ZonedDateTime.of(2026, 12, 19, 3, 0, 0, 0, teh).toInstant().toEpochMilli();   // Sat 03:00
        long friLate = java.time.ZonedDateTime.of(2026, 12, 18, 23, 0, 0, 0, teh).toInstant().toEpochMilli();   // Fri 23:00
        check(Planner.state(teh, night, null, friEarly) == Planner.State.WORK, "night shift: Thursday's shift continues Friday 03:00");
        check(Planner.state(teh, night, null, friLate) == Planner.State.OFF, "night shift: Friday's shift is a day off");
        check(Planner.state(teh, night, null, satEarly) == Planner.State.OFF, "night shift: Saturday 03:00 belongs to Friday's shift (off)");

        // Holiday answers: only a real list counts (v3 retired → v4 must be asked).
        check(!Holidays.isHolidayList("[]"), "empty array is not a holiday list");
        check(!Holidays.isHolidayList("{\"message\":\"deprecated\"}"), "an object is not a holiday list");
        check(!Holidays.isHolidayList("<html>"), "HTML is not a holiday list");
        check(!Holidays.isHolidayList(""), "nothing is not a holiday list");
        check(Holidays.isHolidayList("[{\"date\":\"2027-01-01\",\"name\":\"New Year\"}]"), "a dated entry is a list");

        // Iran holidays: every lunar holiday of a Gregorian year, also when three Hijri years touch it.
        for (int y = 2025; y <= 2045; y++) {
            int ashura = 0;
            for (Calendars.Holiday h : Calendars.iranHolidays(y)) if (h.name.equals("Ashura")) ashura++;
            int expected = 0;                       // independent count: every 10 Muharram that falls in y
            for (LocalDate d = LocalDate.of(y, 1, 1); d.getYear() == y; d = d.plusDays(1)) {
                int[] h = Calendars.toHijri(d);
                if (h[1] == 1 && h[2] == 10) expected++;
            }
            check(ashura == expected && expected >= 1, "Ashura in " + y + ": " + ashura + " of " + expected);
        }
    }

    static void occasions() throws Exception {
        String tsv = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/assets/occasions.tsv")), "UTF-8");
        Occasions occ = new Occasions(tsv);
        check(occ.size() > 550, "occasions loaded: " + occ.size());
        // Iran's holidays from the occasions data match the holiday list used on the main screen.
        for (int y = 2025; y <= 2028; y++) {
            java.util.Set<LocalDate> a = new java.util.TreeSet<>(), b = new java.util.TreeSet<>();
            for (java.util.Map.Entry<LocalDate, java.util.List<Occasions.Occasion>> e : occ.year(y).entrySet())
                for (Occasions.Occasion o : e.getValue()) if (o.holiday && o.group == Occasions.Group.IRAN) a.add(e.getKey());
            for (Calendars.Holiday h : Calendars.iranHolidays(y)) b.add(h.date);
            java.util.Set<LocalDate> onlyA = new java.util.TreeSet<>(a), onlyB = new java.util.TreeSet<>(b);
            onlyA.removeAll(b);
            onlyB.removeAll(a);
            check(a.equals(b), y + ": occasions holidays = main-screen holidays (only occasions " + onlyA + ", only list " + onlyB + ")");
        }
        String[][] known = {   // date, part of the title
                {"2026-03-17", "چهارشنبه‌سوری"}, {"2026-03-20", "قدس"}, {"2026-09-13", "برنامه‌نویس"},
                {"2026-11-27", "بلک فرایدی"}, {"2026-10-02", "قالیشویان"}, {"2026-03-17", "همسایگان"},
                {"2026-12-21", "یلدا"}, {"2024-03-12", "چهارشنبه‌سوری"}, {"2029-11-23", "بلک فرایدی"},
                {"2035-03-13", "چهارشنبه‌سوری"}, {"2027-03-21", "نوروز"}, {"2026-06-25", "عاشورا"},
        };
        for (String[] k : known) {
            boolean found = false;
            for (Occasions.Occasion o : occ.on(LocalDate.parse(k[0]))) found |= o.title.contains(k[1]);
            check(found, "occasion on " + k[0] + ": " + k[1]);
        }
        check(occ.isIranHoliday(LocalDate.of(2026, 3, 21)) && !occ.isIranHoliday(LocalDate.of(2026, 12, 21)), "Nowruz is a holiday, Yalda is not");
        check(Calendars.jalaliMonthLength(1403, 12) == 30 && Calendars.jalaliMonthLength(1404, 12) == 29, "Esfand length in leap / normal years");
        check(Calendars.hijriLabel(LocalDate.of(2030, 1, 1)).endsWith("≈"), "calculated Hijri dates are marked");
        // The official table now starts at 1430: earlier holidays follow Iran's real dates.
        check(Calendars.hijriExact(LocalDate.of(2009, 1, 1)) && !Calendars.hijriExact(LocalDate.of(2008, 12, 1)), "Hijri table covers 1430–1449");
        boolean ashura2024 = false;
        for (Calendars.Holiday h : Calendars.iranHolidays(2024)) ashura2024 |= h.name.equals("Ashura") && h.date.equals(LocalDate.of(2024, 7, 16)) && !h.approximate;
        check(ashura2024, "Ashura 1446 is Tuesday 16 July 2024 (26 Tir 1403), as in Iran's calendar");
        boolean adha2025 = false;
        for (Calendars.Holiday h : Calendars.iranHolidays(2025)) adha2025 |= h.date.equals(LocalDate.of(2025, 6, 6));
        check(adha2025, "Eid al-Adha 1446 is Friday 6 June 2025");
        // Day by day the Hijri date runs on without gaps or repeats across both ends of the table.
        LocalDate d0 = LocalDate.of(2008, 11, 1);
        int[] prev = Calendars.toHijri(d0);
        boolean continuous = true;
        for (LocalDate d = d0.plusDays(1); d.isBefore(LocalDate.of(2029, 1, 1)); d = d.plusDays(1)) {
            int[] h = Calendars.toHijri(d);
            boolean next = (h[0] == prev[0] && h[1] == prev[1] && h[2] == prev[2] + 1)
                    || (h[2] == 1 && (h[1] == prev[1] + 1 && h[0] == prev[0] || h[1] == 1 && prev[1] == 12 && h[0] == prev[0] + 1));
            if (!next || !Calendars.fromHijri(h[0], h[1], h[2], new boolean[1]).equals(d)) {
                continuous = false;
                System.out.println("  break at " + d);
                break;
            }
            prev = h;
        }
        check(continuous, "Hijri dates continuous 2008–2028 and round-trip");
        check(Calendars.hijriLabel(LocalDate.of(2026, 12, 13)).endsWith("۱۴۴۸\u2069"), "Hijri label: " + Calendars.hijriLabel(LocalDate.of(2026, 12, 13)));
        int total = 0;
        for (int y = 2020; y <= 2040; y++) total += occ.year(y).size();
        check(total > 20 * 250, "occasions every year 2020–2040 (" + total + " days)");
    }
}
