package io.github.samaliyan.timeatlas;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;

/** Home-screen widget. Redrawn only when the list, the settings or the widget size change. */
public final class WidgetProvider extends AppWidgetProvider {

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        Background.run(this, () -> {
            for (int id : ids) update(c, m, id);
            WeatherJob.sync(c);
            Reminders.scheduleNewDay(c);
        });
    }

    @Override public void onEnabled(Context c) {
        WeatherJob.sync(c);
    }

    @Override public void onDisabled(Context c) {
        WeatherJob.sync(c);
    }

    static boolean hasWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        return m != null && m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class)).length > 0;
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle newOptions) {
        update(c, m, id);
    }

    /** Redraws every placed widget (after the user changes cities, order, format or widget style). */
    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        for (int id : ids) update(c, m, id);
        Reminders.scheduleNewDay(c);
    }

    /**
     * After a style change: show the loading layout first, so launchers build the widget again instead of
     * applying the new settings on top of the old views (an "Auto" style keeps no old colours).
     */
    static void restyle(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        for (int id : m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class))) {
            try {
                m.updateAppWidget(id, new android.widget.RemoteViews(c.getPackageName(), R.layout.widget_loading));
            } catch (RuntimeException ignored) {
                // the real update below still runs
            }
            update(c, m, id);
        }
    }

    /** True when the id is one of this provider's widgets (a configure screen opened by another app is not). */
    static boolean owns(Context c, int id, Class<?> provider) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        android.appwidget.AppWidgetProviderInfo info = m != null ? m.getAppWidgetInfo(id) : null;
        return info != null && info.provider != null && info.provider.equals(new ComponentName(c, provider));
    }

    private static void update(Context c, AppWidgetManager m, int id) {
        try {
            m.updateAppWidget(id, WidgetRenderer.forWidget(c, m, id));
        } catch (RuntimeException e) {
            // A launcher that rejects an update must not crash the app; the next change will try again.
        }
    }
}
