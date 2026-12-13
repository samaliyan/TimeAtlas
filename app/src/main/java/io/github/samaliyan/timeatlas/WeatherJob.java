package io.github.samaliyan.timeatlas;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Hourly background job that keeps the widget's weather current: refreshes the forecasts of the
 * widget's cities (only when they are out of date) and redraws the widget. It exists only while a
 * widget is placed and weather is switched on. No network requirement: when offline it still redraws
 * the widget for the new hour from the stored forecast.
 */
public final class WeatherJob extends JobService {
    private static final int ID = 7101;
    private volatile Thread thread;

    /** Schedules or cancels the job to match the settings and the placed widgets. */
    static void sync(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        Store s = new Store(c);
        boolean need = s.weatherOn() && s.widgetWeather() && WidgetProvider.hasWidgets(c);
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
                if (s.weatherOn()) WeatherRepo.get(this).refreshNow(s.widgetCities(s.cities()));
                WidgetProvider.updateAll(this);
            } finally {
                jobFinished(params, false);
            }
        }, "weather-job");
        thread.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Thread t = thread;
        if (t != null) t.interrupt();
        return true;
    }
}
