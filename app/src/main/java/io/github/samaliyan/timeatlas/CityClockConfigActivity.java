package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RemoteViews;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Settings of one single-city widget: which city and which style, with a live preview. */
public final class CityClockConfigActivity extends Activity {
    private Ui ui;
    private Store store;
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private String cityKey;
    private int style, styleAtStart;
    private FrameLayout preview;
    private LinearLayout styleRow;
    private final List<RadioButton> radios = new ArrayList<>();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = Ui.of(this);
        ui.applyWindow(this);
        store = new Store(this);
        Bundle extras = getIntent().getExtras();
        if (extras != null) widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID || !WidgetProvider.owns(this, widgetId, CityClockProvider.class)) {
            finish();                         // only our own city widgets can be set up here
            return;
        }
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));   // back keeps the widget
        List<City> cities = store.cities();
        // No city chosen yet = follows the home city (also when the home city changes later).
        cityKey = store.cityWidgetCity(widgetId);
        if (cityKey != null && CityClockProvider.cityFor(this, widgetId) == null) cityKey = null;
        style = store.cityWidgetStyle(widgetId);
        styleAtStart = style;
        final City home = store.home(cities);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), ui.dp(8), ui.dp(16), ui.dp(8));
        ImageButton back = ui.iconButton(Icons.Kind.BACK, ui.text, getString(R.string.back));
        back.setOnClickListener(v -> done());
        bar.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.line(22, ui.text, Ui.MEDIUM);
        title.setText(R.string.city_widget_title);
        title.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView doneBtn = ui.pill(getString(R.string.done), true);
        doneBtn.setOnClickListener(v -> done());
        bar.addView(doneBtn);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(24));
        sv.addView(c);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        c.addView(label(R.string.widget_preview));
        preview = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable wall = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                ui.dark ? new int[]{0xFF2B3A55, 0xFF101828} : new int[]{0xFF9DB8E8, 0xFF5B7FC0});
        wall.setCornerRadius(ui.dp(24));
        preview.setBackground(wall);
        preview.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24));
        c.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(240)));

        c.addView(label(R.string.widget_style));
        styleRow = new LinearLayout(this);
        int[] names = {R.string.style_auto, R.string.style_light, R.string.style_dark, R.string.style_translucent};
        for (int i = 0; i < names.length; i++) {
            final int st = i;
            TextView b = ui.pill(getString(names[i]), false);
            b.setPadding(ui.dp(4), 0, ui.dp(4), 0);
            b.setMinWidth(0);
            b.setOnClickListener(v -> {
                style = st;
                changed();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(40), 1);
            if (i > 0) lp.leftMargin = ui.dp(8);
            styleRow.addView(b, lp);
        }
        c.addView(styleRow);

        c.addView(label(R.string.city_widget_city));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(ui.round(ui.surface, 20));
        for (City city : cities) box.addView(cityRow(city, cityKey == null ? city.equals(home) : city.key().equals(cityKey)));
        c.addView(box);
        if (cities.isEmpty()) {
            TextView none = ui.text(14, ui.sub, Ui.REGULAR);
            none.setText(R.string.widget_no_cities);
            none.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
            box.addView(none);
        }
        setContentView(root);
        changed();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        done();
    }

    private View cityRow(final City city, boolean checked) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4));
        row.setMinimumHeight(ui.dp(56));
        row.setBackground(ui.ripple(null, 0));
        TextView n = ui.line(16, ui.text, Ui.REGULAR);
        n.setText(store.label(city));
        row.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        RadioButton rb = new RadioButton(this);
        int[][] states = {{android.R.attr.state_checked}, {}};
        rb.setButtonTintList(new ColorStateList(states, new int[]{ui.accent, ui.sub}));
        rb.setChecked(checked);
        rb.setContentDescription(store.label(city));
        rb.setClickable(false);
        radios.add(rb);
        row.addView(rb);
        row.setOnClickListener(v -> {
            cityKey = city.key();
            for (RadioButton r : radios) r.setChecked(r == rb);
            changed();
        });
        return row;
    }

    private TextView label(int res) {
        TextView t = ui.line(13, ui.accent, Ui.MEDIUM);
        t.setText(res);
        t.setPadding(ui.dp(4), ui.dp(20), 0, ui.dp(10));
        return t;
    }

    private void changed() {
        store.setCityWidget(widgetId, cityKey, style);
        for (int i = 0; i < styleRow.getChildCount(); i++) {
            TextView b = (TextView) styleRow.getChildAt(i);
            boolean on = i == style;
            b.setTextColor(on ? ui.onAccent : ui.accent);
            b.setBackground(ui.ripple(ui.round(on ? ui.accent : ui.accentSoft, 20), 20));
        }
        preview.removeAllViews();
        try {
            RemoteViews rv = CityClockProvider.build(this, widgetId);
            View v = rv.apply(this, preview);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.dp(180), ui.dp(190), Gravity.CENTER);
            preview.addView(v, lp);
        } catch (RuntimeException e) {
            // preview is a convenience only
        }
    }

    private void done() {
        store.setCityWidget(widgetId, cityKey, style);
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        if (m != null) {
            if (style != styleAtStart) {     // build the widget again so no old colours stay (see WidgetProvider.restyle)
                try {
                    m.updateAppWidget(widgetId, new RemoteViews(getPackageName(), R.layout.widget_loading));
                } catch (RuntimeException ignored) {
                    // the real update below still runs
                }
            }
            CityClockProvider.update(this, m, widgetId);
        }
        Reminders.scheduleNewDay(this);
        finish();
    }

    @Override protected void onPause() {
        super.onPause();
        if (isFinishing()) return;
        // Left with Home instead of Done: the settings are already saved; draw the widget with them.
        store.setCityWidget(widgetId, cityKey, style);
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        if (m != null) CityClockProvider.update(this, m, widgetId);
    }
}
