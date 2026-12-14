package io.github.samaliyan.timeatlas;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Single-city widget: an analog clock in the city's time zone (Android 12+; older versions show a
 * large digital clock), with the date, Persian date and weather. Each widget has its own city.
 */
public final class CityClockProvider extends AppWidgetProvider {

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        Background.run(this, () -> {
            for (int id : ids) update(c, m, id);
            WeatherJob.sync(c);
            Reminders.scheduleNewDay(c);
        });
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        update(c, m, id);
    }

    @Override public void onDeleted(Context c, int[] ids) {
        Store s = new Store(c);
        for (int id : ids) s.removeCityWidget(id);
    }

    @Override public void onEnabled(Context c) {
        WeatherJob.sync(c);
    }

    @Override public void onDisabled(Context c) {
        WeatherJob.sync(c);
    }

    static boolean hasWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        return m != null && m.getAppWidgetIds(new ComponentName(c, CityClockProvider.class)).length > 0;
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        for (int id : m.getAppWidgetIds(new ComponentName(c, CityClockProvider.class))) update(c, m, id);
        Reminders.scheduleNewDay(c);
    }

    static void update(Context c, AppWidgetManager m, int id) {
        try {
            m.updateAppWidget(id, build(c, id));
        } catch (RuntimeException e) {
            // a launcher that rejects an update must not crash the app
        }
    }

    /** The widget's city: the chosen one if it is still in the list, else the home city. */
    static City cityFor(Context c, int widgetId) {
        Store s = new Store(c);
        List<City> cities = s.cities();
        String key = s.cityWidgetCity(widgetId);
        if (key != null) for (City x : cities) if (x.key().equals(key)) return x;
        return s.home(cities);
    }

    static RemoteViews build(Context c, int widgetId) {
        Store s = new Store(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_city);
        City city = cityFor(c, widgetId);
        boolean analog = Build.VERSION.SDK_INT >= 31;
        // Every visibility is set on every update: launchers may apply an update on top of the old views.
        int[] ids = {R.id.city_name, R.id.city_time, R.id.city_day};
        for (int id : ids) v.setViewVisibility(id, city != null ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.city_empty, city != null ? View.GONE : View.VISIBLE);
        if (analog) v.setViewVisibility(R.id.city_analog, city != null ? View.VISIBLE : View.GONE);
        if (city == null) {
            for (int id : new int[]{R.id.city_jalali, R.id.city_wx, R.id.city_temp}) v.setViewVisibility(id, View.GONE);
        }
        if (city != null) {
            v.setTextViewText(R.id.city_name, s.label(city));
            int fmt = s.timeFormat();
            CharSequence f24 = fmt == Store.FMT_12 ? "h:mm a" : "HH:mm", f12 = fmt == Store.FMT_24 ? "HH:mm" : "h:mm a";
            v.setString(R.id.city_time, "setTimeZone", city.zoneId);
            v.setCharSequence(R.id.city_time, "setFormat24Hour", f24);
            v.setCharSequence(R.id.city_time, "setFormat12Hour", f12);
            boolean jal = s.showJalali(city);
            CharSequence dayFmt = jal ? "d MMM" : "EEE d MMM";      // room for the Persian date
            v.setString(R.id.city_day, "setTimeZone", city.zoneId);
            v.setCharSequence(R.id.city_day, "setFormat24Hour", dayFmt);
            v.setCharSequence(R.id.city_day, "setFormat12Hour", dayFmt);
            if (analog) v.setString(R.id.city_analog, "setTimeZone", city.zoneId);
            LocalDate today = LocalDate.now(ZoneId.of(city.zoneId));
            v.setViewVisibility(R.id.city_jalali, jal ? View.VISIBLE : View.GONE);
            if (jal) v.setTextViewText(R.id.city_jalali, "· " + Calendars.jalaliLabel(today, false));
            Weather.Forecast f = s.weatherOn() && s.widgetWeather() ? WeatherRepo.get(c).forecastNow(city) : null;
            Weather.Hour h = f != null ? f.at(System.currentTimeMillis()) : null;
            v.setViewVisibility(R.id.city_wx, h != null ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.city_temp, h != null ? View.VISIBLE : View.GONE);
            if (h != null) {
                v.setImageViewResource(R.id.city_wx, WeatherIcons.of(h.sky, h.day));
                v.setTextViewText(R.id.city_temp, Weather.temp(h.temp, s.imperial()));
                v.setContentDescription(R.id.city_temp, h.label() + " " + Weather.temp(h.temp, s.imperial()));
            }
        }
        applyStyle(v, s.cityWidgetStyle(widgetId), analog);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(android.R.id.background,
                PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    @android.annotation.TargetApi(31)
    private static void setClockIcons(RemoteViews v, int dial, int hour, int minute) {
        String pkg = v.getPackage();
        v.setIcon(R.id.city_analog, "setDial", android.graphics.drawable.Icon.createWithResource(pkg, dial));
        v.setIcon(R.id.city_analog, "setHourHand", android.graphics.drawable.Icon.createWithResource(pkg, hour));
        v.setIcon(R.id.city_analog, "setMinuteHand", android.graphics.drawable.Icon.createWithResource(pkg, minute));
    }

    private static void applyStyle(RemoteViews v, int style, boolean analog) {
        int bg, text, sub;
        switch (style) {
            case Store.WSTYLE_LIGHT: bg = R.drawable.widget_bg_light; text = 0xFF12161C; sub = 0xFF5F6874; break;
            case Store.WSTYLE_DARK: bg = R.drawable.widget_bg_dark; text = 0xFFF1F3F6; sub = 0xFFA3ABB7; break;
            case Store.WSTYLE_TRANSLUCENT: bg = R.drawable.widget_bg_translucent; text = 0xFFFFFFFF; sub = 0xE6FFFFFF; break;
            default:
                // "Auto": colours from resources follow the phone's dark mode (the widget is rebuilt on a style change)
                v.setInt(android.R.id.background, "setBackgroundResource", R.drawable.widget_bg);
                if (analog && Build.VERSION.SDK_INT >= 31) {
                    setClockIcons(v, R.drawable.clock_dial, R.drawable.clock_hand_hour, R.drawable.clock_hand_minute);
                }
                return;
        }
        v.setInt(android.R.id.background, "setBackgroundResource", bg);
        for (int id : new int[]{R.id.city_name, R.id.city_time, R.id.city_temp, R.id.city_empty}) v.setTextColor(id, text);
        for (int id : new int[]{R.id.city_day, R.id.city_jalali}) v.setTextColor(id, sub);
        if (analog && Build.VERSION.SDK_INT >= 31) {
            // Dial and hands in the style's colour (tinting is not applied by every launcher, so whole drawables).
            boolean light = style == Store.WSTYLE_LIGHT;
            setClockIcons(v, light ? R.drawable.clock_dial_black : R.drawable.clock_dial_white,
                    light ? R.drawable.clock_hand_hour_black : R.drawable.clock_hand_hour_white,
                    light ? R.drawable.clock_hand_minute_black : R.drawable.clock_hand_minute_white);
        }
    }
}
