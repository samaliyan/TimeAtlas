package io.github.samaliyan.timeatlas;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.util.List;

/**
 * Hourly background job: keeps widgets current (weather, Persian date) and sends alerts for clock
 * changes and severe weather. It exists only while something needs it (a widget, or alerts switched
 * on). No network requirement: offline it still redraws widgets from stored data.
 */
public final class WeatherJob extends JobService {
    private static final int ID = 7101;
    private volatile Thread thread;

    /** Schedules or cancels the job to match the settings and the placed widgets. */
    static void sync(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        Store s = new Store(c);
        // Alerts only count when the app may notify; otherwise nothing would use the hourly work.
        boolean alerts = Notifier.allowed(c) && (s.dstAlerts() || (s.weatherOn() && s.weatherAlerts()));
        boolean need = WidgetProvider.hasWidgets(c) || CityClockProvider.hasWidgets(c) || alerts;
        JobInfo pending = js.getPendingJob(ID);
        if (need && pending == null) {
            js.schedule(new JobInfo.Builder(ID, new ComponentName(c, WeatherJob.class))
                    .setPeriodic(Weather.HOUR, 15 * 60_000L)
                    .setPersisted(true)
                    .build());
        } else if (!need && pending != null) {
            js.cancel(ID);
        }
    }

    @Override public boolean onStartJob(final JobParameters params) {
        thread = new Thread(() -> {
            try {
                Store s = new Store(this);
                List<City> cities = s.cities();
                // All cities when alerts are on or a city widget exists (it can show any city), else the widget's.
                boolean all = (s.weatherAlerts() && Notifier.allowed(this)) || CityClockProvider.hasWidgets(this);
                if (s.weatherOn()) WeatherRepo.get(this).refreshNow(all ? cities : s.widgetCities(cities));
                if (Thread.currentThread().isInterrupted()) return;     // the system stopped the job
                WidgetProvider.updateAll(this);
                CityClockProvider.updateAll(this);
                CalendarWidget.updateAll(this);     // also brings back the right colours after a dark-mode switch
                alerts(this, s, cities);
                WeatherRepo.prune(this);
                HolidayRepo.prune(this);
            } catch (Throwable t) {
                // A background failure must never take the app down; the next hourly run tries again.
                android.util.Log.w("TimeAtlas", "background job failed", t);
            } finally {
                jobFinished(params, false);
            }
        }, "weather-job");
        thread.start();
        return true;
    }

    /** Clock changes within 3 days and severe weather tomorrow; each alert is sent once. */
    static void alerts(Context c, Store s, List<City> cities) {
        if (!Notifier.allowed(c)) return;            // not marked as sent: they come once notifications are on
        long now = System.currentTimeMillis();
        if (s.dstAlerts()) {
            for (City city : cities) {
                ZoneId z = ZoneId.of(city.zoneId);
                ZoneOffsetTransition t = Planner.nextClockChange(z, now, 3);
                if (t == null || !s.markNotified("dst|" + city.zoneId + "|" + t.getInstant().getEpochSecond())) continue;
                Notifier.post(c, Notifier.CH_ALERTS, ("dst" + city.zoneId).hashCode(),
                        c.getString(R.string.alert_dst_title, s.label(city)), Planner.clockChangeLabel(t, z));
            }
        }
        if (s.weatherOn() && s.weatherAlerts()) {
            WeatherRepo repo = WeatherRepo.get(c);
            for (City city : cities) {
                ZoneId z = ZoneId.of(city.zoneId);
                LocalDate tomorrow = LocalDate.now(z).plusDays(1);
                List<String> list = Planner.weatherAlerts(repo.forecastNow(city), z, tomorrow);
                if (list.isEmpty() || !s.markNotified("wx|" + city.key() + "|" + tomorrow + "|" + list)) continue;
                Notifier.post(c, Notifier.CH_ALERTS, ("wx" + city.key()).hashCode(),
                        c.getString(R.string.alert_weather_title, s.label(city)),
                        c.getString(R.string.alert_weather_text, String.join(", ", list)));
            }
        }
    }

    @Override public boolean onStopJob(JobParameters params) {
        Thread t = thread;
        if (t != null) t.interrupt();
        return true;
    }
}
