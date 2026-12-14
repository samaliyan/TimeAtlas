package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Settings: time format, theme, home city, widget, updates, about. Only what is needed. */
public final class SettingsActivity extends Activity {
    private Ui ui;
    private Store store;
    private LinearLayout content;
    private Updater updater;
    private int themeAtStart;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        ui = Ui.of(this);
        ui.applyWindow(this);
        themeAtStart = store.theme();
        updater = new Updater(this, ui);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), ui.dp(8), ui.dp(16), ui.dp(8));
        ImageButton back = ui.iconButton(Icons.Kind.BACK, ui.text, getString(R.string.back));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.line(22, ui.text, Ui.MEDIUM);
        title.setText(R.string.settings);
        title.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(title);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, ui.dp(24));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        build();
    }

    @Override protected void onDestroy() {
        updater.destroy();
        super.onDestroy();
    }

    private void build() {
        content.removeAllViews();
        final List<City> cities = store.cities();
        final City home = store.home(cities);

        section(R.string.section_display);
        String[] fmts = {getString(R.string.phone_setting), getString(R.string.fmt_12), getString(R.string.fmt_24)};
        item(getString(R.string.time_format), fmts[store.timeFormat()], v -> choose(R.string.time_format, fmts, store.timeFormat(), i -> {
            store.setTimeFormat(i);
            WidgetProvider.updateAll(this);
            CityClockProvider.updateAll(this);
            build();
        }));
        String[] themes = {getString(R.string.phone_setting), getString(R.string.theme_light), getString(R.string.theme_dark)};
        item(getString(R.string.theme), themes[store.theme()], v -> choose(R.string.theme, themes, store.theme(), i -> {
            store.setTheme(i);
            if (i != themeAtStart) recreate();
            else build();
        }));
        item(getString(R.string.home_city), home != null ? store.label(home) : getString(R.string.home_city_none), v -> {
            if (cities.isEmpty()) return;
            String[] names = new String[cities.size()];
            int sel = 0;
            for (int i = 0; i < cities.size(); i++) {
                names[i] = store.label(cities.get(i));
                if (cities.get(i).equals(home)) sel = i;
            }
            choose(R.string.home_city, names, sel, i -> {
                store.setHome(cities.get(i));
                CityClockProvider.updateAll(this);
                build();
            });
        });
        String[] jal = {getString(R.string.persian_off), getString(R.string.persian_iran), getString(R.string.persian_all)};
        item(getString(R.string.persian_date), jal[store.jalali()], v -> choose(R.string.persian_date, jal, store.jalali(), i -> {
            store.setJalali(i);
            WidgetProvider.updateAll(this);
            CityClockProvider.updateAll(this);
            build();
        }));

        section(R.string.section_weather);
        toggle(getString(R.string.weather_show), getString(R.string.weather_show_hint), store.weatherOn(), on -> {
            store.setWeatherOn(on);
            WidgetProvider.updateAll(this);
            CityClockProvider.updateAll(this);
            WeatherJob.sync(this);
            build();                                   // the severe-weather alert depends on this
        });
        String[] units = {getString(R.string.units_metric), getString(R.string.units_imperial)};
        item(getString(R.string.units), units[store.imperial() ? 1 : 0], v -> choose(R.string.units, units, store.imperial() ? 1 : 0, i -> {
            store.setImperial(i == 1);
            WidgetProvider.updateAll(this);
            CityClockProvider.updateAll(this);
            build();
        }));

        section(R.string.alerts);
        toggle(getString(R.string.alert_dst), getString(R.string.alert_dst_hint), store.dstAlerts(), on -> {
            store.setDstAlerts(on);
            WeatherJob.sync(this);
            if (on) notificationsCheck();
        });
        if (store.weatherOn()) toggle(getString(R.string.alert_weather), getString(R.string.alert_weather_hint), store.weatherAlerts(), on -> {
            store.setWeatherAlerts(on);
            WeatherJob.sync(this);
            if (on) notificationsCheck();
        });

        section(R.string.section_widget);
        item(getString(R.string.widget_settings), getString(R.string.widget_settings_hint),
                v -> startActivity(new Intent(this, WidgetConfigActivity.class)));
        item(getString(R.string.city_widget_add), getString(R.string.city_widget_add_hint), v -> pin(CityClockProvider.class));
        item(getString(R.string.calendar_widget_add), getString(R.string.calendar_widget_add_hint), v -> pin(CalendarWidget.class));

        section(R.string.section_updates);
        toggle(getString(R.string.auto_update), getString(R.string.auto_update_hint), store.autoUpdate(), store::setAutoUpdate);
        item(getString(R.string.check_now), getString(R.string.version_value, updater.versionName(), updater.versionCode()),
                v -> updater.check(false));

        section(R.string.section_about);
        item(getString(R.string.weather_data), getString(R.string.weather_data_hint), v ->
                new AlertDialog.Builder(this, ui.dialogTheme())
                        .setTitle(R.string.weather_data)
                        .setMessage(R.string.weather_data_long)
                        .setPositiveButton("Open-Meteo", (d, w) -> open("https://open-meteo.com/"))
                        .setNeutralButton("MET Norway", (d, w) -> open("https://api.met.no/"))
                        .setNegativeButton(android.R.string.ok, null)
                        .show());
        item(getString(R.string.holiday_data), getString(R.string.holiday_data_hint), v ->
                new AlertDialog.Builder(this, ui.dialogTheme())
                        .setTitle(R.string.holiday_data)
                        .setMessage(R.string.holidays_attribution)
                        .setPositiveButton(R.string.open_website, (d, w) -> open("https://date.nager.at/"))
                        .setNegativeButton(android.R.string.ok, null)
                        .show());
        item(getString(R.string.source_code), Updater.REPO_URL.replace("https://", ""), v -> open(Updater.REPO_URL));
    }

    /** Turning an alert on is pointless if the app may not notify; ask (Android 13+) or explain. */
    private void notificationsCheck() {
        if (Notifier.allowed(this)) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 && !store.askedNotificationPermission()) Notifier.askOnce(this, store);
        else Dialogs.notificationsOff(this, ui);
    }

    /** Asks the launcher to place a widget (Android 8+ launchers); otherwise explains how to add it. */
    private void pin(Class<?> provider) {
        android.appwidget.AppWidgetManager awm = android.appwidget.AppWidgetManager.getInstance(this);
        boolean ok;
        try {
            ok = awm != null && awm.isRequestPinAppWidgetSupported()
                    && awm.requestPinAppWidget(new android.content.ComponentName(this, provider), null, null);
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) Toast.makeText(this, R.string.widget_add_manual, Toast.LENGTH_LONG).show();
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ building blocks

    interface IntChoice { void on(int i); }
    interface BoolChoice { void on(boolean b); }

    private void choose(int titleRes, String[] items, int selected, IntChoice cb) {
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(titleRes)
                .setSingleChoiceItems(items, selected, (d, which) -> {
                    d.dismiss();
                    cb.on(which);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void section(int titleRes) {
        TextView t = ui.line(13, ui.accent, Ui.MEDIUM);
        t.setText(titleRes);
        t.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(8));
        content.addView(t);
    }

    private void item(String title, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(12));
        row.setMinimumHeight(ui.dp(64));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ui.ripple(null, 0));
        row.setOnClickListener(click);
        TextView t = ui.text(16, ui.text, Ui.REGULAR);
        t.setText(title);
        TextView s = ui.text(13, ui.sub, Ui.REGULAR);
        s.setText(value);
        s.setLineSpacing(0, 1.15f);
        row.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(4);
        row.addView(s, lp);
        content.addView(row);
    }

    private void toggle(String title, String hint, boolean on, BoolChoice cb) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(24), ui.dp(12), ui.dp(20), ui.dp(12));
        row.setMinimumHeight(ui.dp(64));
        row.setBackground(ui.ripple(null, 0));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = ui.text(16, ui.text, Ui.REGULAR);
        t.setText(title);
        TextView s = ui.text(13, ui.sub, Ui.REGULAR);
        s.setText(hint);
        texts.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(4);
        texts.addView(s, lp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Switch sw = new Switch(this);
        sw.setChecked(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{ui.accent, ui.dark ? 0xFFB8BEC8 : 0xFFFFFFFF}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{ui.accent & 0x80FFFFFF, ui.dark ? 0xFF3A414C : 0xFFC5CBD3}));
        sw.setOnCheckedChangeListener((b, c) -> cb.on(c));
        sw.setContentDescription(title);
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        content.addView(row);
    }
}
