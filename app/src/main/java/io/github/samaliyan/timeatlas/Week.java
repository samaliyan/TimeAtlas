package io.github.samaliyan.timeatlas;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** The calendar's week: which day it starts on (a setting) and the weekday names. Plain Java, unit-tested. */
final class Week {
    private Week() {
    }

    private static final String[] FA_WEEKDAYS = {"شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه"};
    private static final String[] EN_WEEKDAYS = {"Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri"};

    /** First day of the week in the calendar and its widget (Saturday, Sunday or Monday; a setting). */
    private static volatile DayOfWeek first = DayOfWeek.SATURDAY;

    static void use(DayOfWeek d) {
        first = d == null ? DayOfWeek.SATURDAY : d;
    }

    /** Column of a date in the week (0 = the first day of the week … 6). */
    static int column(LocalDate d) {
        return (d.getDayOfWeek().getValue() - first.getValue() + 7) % 7;
    }

    /** Day of the week shown in a column. */
    static DayOfWeek dayAt(int col) {
        return first.plus(col);
    }

    static String enShort(DayOfWeek d) {
        return EN_WEEKDAYS[(d.getValue() + 1) % 7];
    }

    static String faName(DayOfWeek d) {
        return FA_WEEKDAYS[(d.getValue() + 1) % 7];
    }

    static LocalDate start(LocalDate d) {
        return d.minusDays(column(d));
    }
}
