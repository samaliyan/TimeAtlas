package io.github.samaliyan.timeatlas;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Reminders at a time in another city: stored as exact moments and scheduled with AlarmManager.
 * Also the (not exported) receiver of those alarms and of the widgets' new-day redraw.
 */
public final class Reminders extends BroadcastReceiver {
    private static final String ACTION = "io.github.samaliyan.timeatlas.REMINDER", EXTRA_ID = "id";
    private static final String DAY_ACTION = "io.github.samaliyan.timeatlas.NEW_DAY";

    static void add(Context c, Reminder r) {
        Store s = new Store(c);
        synchronized (Store.LOCK) {
            List<Reminder> l = s.reminders();
            l.add(r);
            s.setReminders(l);
        }
        schedule(c, r);
    }

    static void remove(Context c, long id) {
        Store s = new Store(c);
        synchronized (Store.LOCK) {
            List<Reminder> l = s.reminders();
            l.removeIf(r -> r.id == id);
            s.setReminders(l);
        }
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(pending(c, id));
    }

    /** Schedules every future reminder again (after a restart or an app update) and drops old ones. */
    static void rescheduleAll(Context c) {
        Store s = new Store(c);
        long now = System.currentTimeMillis();
        List<Reminder> keep = new ArrayList<>();
        synchronized (Store.LOCK) {
            for (Reminder r : s.reminders()) {
                if (r.atMillis < now - 3_600_000L) continue;
                keep.add(r);
            }
            s.setReminders(keep);
        }
        for (Reminder r : keep) schedule(c, r);
    }

    private static void schedule(Context c, Reminder r) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        long at = Math.max(r.notifyAt(), System.currentTimeMillis() + 1000);
        PendingIntent pi = pending(c, r.id);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);   // can be late in Doze (about 10–15 min)
    }

    private static PendingIntent pending(Context c, long id) {
        Intent i = new Intent(c, Reminders.class).setAction(ACTION).putExtra(EXTRA_ID, id);
        return PendingIntent.getBroadcast(c, (int) id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Widgets draw the Persian date (and the calendar widget its whole month) as plain text; only the time and
     * the Gregorian date update by themselves. So they are redrawn just after midnight where it matters.
     */
    static void scheduleNewDay(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Intent i = new Intent(c, Reminders.class).setAction(DAY_ACTION);
        PendingIntent pi = PendingIntent.getBroadcast(c, -2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Store s = new Store(c);
        List<City> shown = new ArrayList<>();
        List<City> all = s.cities();
        if (WidgetProvider.hasWidgets(c)) shown.addAll(s.widgetCities(all));
        if (CityClockProvider.hasWidgets(c)) shown.addAll(all);     // any city can be on a city widget
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        if (CalendarWidget.hasWidgets(c)) {                         // the calendar widget follows the phone's day
            ZoneId z = ZoneId.systemDefault();
            next = Instant.ofEpochMilli(now).atZone(z).toLocalDate().plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
        }
        for (City city : shown) {
            if (!s.showJalali(city)) continue;
            ZoneId z = ZoneId.of(city.zoneId);
            long m = Instant.ofEpochMilli(now).atZone(z).toLocalDate().plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
            next = Math.min(next, m);
        }
        if (next == Long.MAX_VALUE) {
            am.cancel(pi);
        } else if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExact(AlarmManager.RTC, next + 5_000L, pi);      // no wake-up needed: the screen is off
        } else {
            am.setWindow(AlarmManager.RTC, next + 5_000L, 60_000L, pi);   // Android may widen this to 10 minutes
        }
    }

    @Override public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (DAY_ACTION.equals(a)) {
            Background.run(this, () -> {
                WidgetProvider.updateAll(c);
                CityClockProvider.updateAll(c);
                CalendarWidget.updateAll(c);         // each reschedules the next one
            });
            return;
        }
        if (!ACTION.equals(a)) return;
        long id = intent.getLongExtra(EXTRA_ID, -1);
        Store s = new Store(c);
        Reminder r = null;
        for (Reminder x : s.reminders()) if (x.id == id) r = x;
        if (r == null) return;
        Notifier.post(c, Notifier.CH_REMINDERS, (int) id, r.title.isEmpty() ? c.getString(R.string.reminder) : r.title, describe(c, r, false));
        remove(c, id);
    }

    /**
     * "17:00 in Melbourne · 09:30 here". In the notification an early notice adds "in 10 min";
     * in the list it adds when the notice comes ("10 min before").
     */
    /** The reminder city's zone, read from its key ("zone|name"), so any city works, also one not in the city list. */
    static ZoneId zoneOf(Reminder r) {
        int bar = r.cityKey.indexOf('|');
        try {
            return ZoneId.of(bar > 0 ? r.cityKey.substring(0, bar) : r.cityKey);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String nameOf(Reminder r) {
        int bar = r.cityKey.indexOf('|');
        return bar >= 0 ? r.cityKey.substring(bar + 1) : r.cityKey;
    }

    static String describe(Context c, Reminder r, boolean forList) {
        Store s = new Store(c);
        boolean h24 = s.use24h();
        String when = "";
        ZoneId zone = zoneOf(r);
        if (zone != null) {
            ZonedDateTime there = Instant.ofEpochMilli(r.atMillis).atZone(zone);
            when = c.getString(R.string.reminder_in_city, TimeMath.time(there, h24), r.cityName.isEmpty() ? nameOf(r) : r.cityName);
        }
        ZonedDateTime here = Instant.ofEpochMilli(r.atMillis).atZone(ZoneId.systemDefault());
        String local = c.getString(R.string.reminder_here, TimeMath.time(here, h24));
        String lead = r.leadMinutes <= 0 ? ""
                : " · " + (forList ? c.getString(R.string.reminder_lead_list, r.leadMinutes) : c.getString(R.string.reminder_lead, r.leadMinutes));
        return (when.isEmpty() ? local : when + " · " + local) + lead;
    }
}
