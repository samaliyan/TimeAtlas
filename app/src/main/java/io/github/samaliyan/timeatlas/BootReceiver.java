package io.github.samaliyan.timeatlas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart or an app update: schedules reminders, the hourly job and the widgets' new-day redraw again. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        Reminders.rescheduleAll(c);
        WeatherJob.sync(c);
        Reminders.scheduleNewDay(c);
    }
}
