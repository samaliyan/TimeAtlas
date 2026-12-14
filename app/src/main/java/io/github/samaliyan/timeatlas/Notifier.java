package io.github.samaliyan.timeatlas;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Notification channels and posting. Reminders are important; alerts are normal. */
final class Notifier {
    private Notifier() { }

    static final String CH_REMINDERS = "reminders", CH_ALERTS = "alerts";

    static void ensureChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel r = new NotificationChannel(CH_REMINDERS, c.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH);
        r.setDescription(c.getString(R.string.channel_reminders_hint));
        NotificationChannel a = new NotificationChannel(CH_ALERTS, c.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT);
        a.setDescription(c.getString(R.string.channel_alerts_hint));
        nm.createNotificationChannel(r);
        nm.createNotificationChannel(a);
    }

    static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    /** Asks once for permission to notify (Android 13+). */
    static void askOnce(Activity a, Store store) {
        if (Build.VERSION.SDK_INT < 33 || store.askedNotificationPermission()) return;
        store.setAskedNotificationPermission();
        if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
        }
    }

    static void post(Context c, String channel, int id, String title, String text) {
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        post(c, channel, id, title, text, PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    /** Same, opening {@code pi} when tapped. */
    static void post(Context c, String channel, int id, String title, String text, PendingIntent pi) {
        if (!allowed(c)) return;
        ensureChannels(c);
        Notification n = new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(CH_REMINDERS.equals(channel) ? Notification.CATEGORY_REMINDER : Notification.CATEGORY_STATUS)
                .build();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(id, n);
    }
}
