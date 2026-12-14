package io.github.samaliyan.timeatlas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart, an app update, a clock or time-zone change, or when exact alarms are allowed again: schedules reminders, the hourly job and the widgets' new-day redraw again. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                && !"android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(a)
                && !Intent.ACTION_TIMEZONE_CHANGED.equals(a) && !Intent.ACTION_TIME_CHANGED.equals(a)) return;
        if (Intent.ACTION_TIMEZONE_CHANGED.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a)) {
            // Another day may have begun: redraw the date-based widgets and plan the next midnight.
            Background.run(this, () -> {
                WidgetProvider.updateAll(c);
                CityClockProvider.updateAll(c);
                CalendarWidget.updateAll(c);
            });
            return;
        }
        final boolean updated = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        Background.run(this, () -> {
            if (updated) {
                WidgetProvider.restyle(c);
                CalendarWidget.rebuildAll(c);
                CityClockProvider.updateAll(c);
            }
            Reminders.rescheduleAll(c);
            WeatherJob.sync(c);
            Reminders.scheduleNewDay(c);
        });
    }
}
