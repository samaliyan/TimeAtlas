package io.github.samaliyan.timeatlas;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the calendar shows for a day: the three dates, Iran's occasions (and, if chosen, international
 * days and ancient festivals), holidays of the countries in the user's list, and the phone's own events.
 */
final class CalendarData {
    static final String[] FA_WEEKDAYS = {"شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه"};
    static final String[] EN_WEEKDAYS = {"Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri"};

    private static Occasions occasions;

    /** The occasion rules from assets (read once; about 570 rules). */
    static synchronized Occasions occasions(Context c) {
        if (occasions == null) {
            String tsv = "";
            try (InputStream in = c.getAssets().open("occasions.tsv")) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                tsv = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // an empty calendar is better than none
            }
            occasions = new Occasions(tsv);
        }
        return occasions;
    }

    /** Column of a date in a Saturday-first week (0 = Saturday … 6 = Friday). */
    static int column(LocalDate d) {
        return (d.getDayOfWeek().getValue() + 1) % 7;
    }

    static LocalDate weekStart(LocalDate d) {
        return d.minusDays(column(d));
    }

    /** Iran's calendar marks Fridays and official holidays in red. */
    static boolean red(Occasions occ, LocalDate d) {
        return column(d) == 6 || occ.isIranHoliday(d);
    }

    /** A holiday of another country, e.g. "Australia: Christmas Day". */
    static final class Foreign {
        final String country, name;

        Foreign(String country, String name) {
            this.country = country;
            this.name = name;
        }
    }

    /** One city per country (the first in the list, so its state's holidays are used). */
    static List<City> countries(List<City> cities) {
        Map<String, City> m = new LinkedHashMap<>();
        for (City c : cities) if (!c.countryCode.isEmpty() && !"IR".equals(c.countryCode) && !m.containsKey(c.countryCode)) m.put(c.countryCode, c);
        return new ArrayList<>(m.values());
    }

    static Map<LocalDate, List<Foreign>> foreign(Context c, List<City> cities, Set<String> hidden, LocalDate from, LocalDate to) {
        Map<LocalDate, List<Foreign>> out = new HashMap<>();
        HolidayRepo repo = HolidayRepo.get(c);
        for (City city : countries(cities)) {
            if (hidden.contains(city.countryCode)) continue;
            for (int y = from.getYear(); y <= to.getYear(); y++) {
                for (Calendars.Holiday h : repo.holidays(city, y)) {
                    if (h.date.isBefore(from) || h.date.isAfter(to)) continue;
                    out.computeIfAbsent(h.date, k -> new ArrayList<>()).add(new Foreign(city.countryName(), h.name));
                }
            }
        }
        return out;
    }

    /** An event from the phone's calendar. */
    static final class Event {
        final String title;
        final long begin;
        final boolean allDay;
        final int color;

        Event(String title, long begin, boolean allDay, int color) {
            this.title = title;
            this.begin = begin;
            this.allDay = allDay;
            this.color = color;
        }
    }

    static boolean canReadEvents(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Phone events per local day in [from, to]. Empty without permission or on any error. */
    static Map<LocalDate, List<Event>> events(Context c, LocalDate from, LocalDate to) {
        Map<LocalDate, List<Event>> out = new HashMap<>();
        if (!canReadEvents(c)) return out;
        ZoneId zone = ZoneId.systemDefault();
        long start = from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = to.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli();
        Uri.Builder b = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(b, start);
        ContentUris.appendId(b, end);
        String[] cols = {CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR};
        try (Cursor cur = c.getContentResolver().query(b.build(), cols, CalendarContract.Instances.VISIBLE + "=1", null,
                CalendarContract.Instances.BEGIN + " ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String title = cur.getString(0);
                long begin = cur.getLong(1), finish = cur.getLong(2);
                boolean allDay = cur.getInt(3) == 1;
                int color = cur.isNull(4) ? 0 : cur.getInt(4);
                // All-day events are stored in UTC; others in real time.
                ZoneId z = allDay ? ZoneOffset.UTC : zone;
                LocalDate d0 = Instant.ofEpochMilli(begin).atZone(z).toLocalDate();
                LocalDate d1 = Instant.ofEpochMilli(Math.max(begin, finish - 1)).atZone(z).toLocalDate();
                Event e = new Event(title == null || title.trim().isEmpty() ? "(No title)" : title.trim(), begin, allDay, color);
                // Only the visible days of a long event (a trip of several months still shows).
                LocalDate a = d0.isBefore(from) ? from : d0, b2 = d1.isAfter(to) ? to : d1;
                for (LocalDate d = a; !d.isAfter(b2); d = d.plusDays(1)) out.computeIfAbsent(d, k -> new ArrayList<>()).add(e);
            }
        } catch (RuntimeException ignored) {
            // a calendar provider that fails must not break the screen
        }
        return out;
    }

    /** "22 Azar 1405" / "13 December 2026" / "2 Jumada II 1448" for a day. */
    static String[] labels(LocalDate d) {
        int[] j = Calendars.toJalali(d);
        String fa = j[2] + " " + Calendars.JALALI_MONTHS[j[1] - 1] + " " + j[0];
        String gr = d.getDayOfMonth() + " " + d.getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + d.getYear();
        return new String[]{fa, gr, Calendars.hijriLabel(d)};
    }

    /**
     * The other calendars' months covered by a month: "Nov – Dec 2026  ·  Jumada I – II 1448" for a Persian
     * month, "Azar – Dey 1405  ·  …" for a Gregorian one. Years are written on both sides when they differ.
     */
    static String otherMonths(LocalDate first, LocalDate last, boolean greg) {
        String other;
        if (greg) {
            int[] a = Calendars.toJalali(first), b = Calendars.toJalali(last);
            other = span(Calendars.JALALI_MONTHS[a[1] - 1], a[0], Calendars.JALALI_MONTHS[b[1] - 1], b[0]);
        } else {
            other = span(first.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH), first.getYear(),
                    last.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH), last.getYear());
        }
        int[] h1 = Calendars.toHijri(first), h2 = Calendars.toHijri(last);
        String hijri = span(Calendars.HIJRI_MONTHS[h1[1] - 1], h1[0], Calendars.HIJRI_MONTHS[h2[1] - 1], h2[0]);
        return other + "  ·  " + hijri;
    }

    /** "Nov – Dec 2026", "Dec 2026 – Jan 2027", or "Rajab 1448" when both ends are the same month. */
    static String span(String m1, int y1, String m2, int y2) {
        if (y1 != y2) return m1 + " " + y1 + " – " + m2 + " " + y2;
        if (m1.equals(m2)) return m1 + " " + y2;
        return m1 + " – " + m2 + " " + y2;
    }

    static String time(long ms, boolean h24) {
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        return TimeMath.time(t, h24);
    }

    static <T> List<T> orEmpty(List<T> l) {
        return l != null ? l : Collections.emptyList();
    }
}
