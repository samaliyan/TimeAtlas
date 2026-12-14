package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Forecast for one city: the chosen moment (or now), the next 48 hours, 10 days, and what each
 * source says, so the user can see how well the sources agree.
 */
public final class WeatherActivity extends Activity implements WeatherRepo.Listener {
    static final String EXTRA_CITY = "city", EXTRA_TIME = "time";

    private Ui ui;
    private Store store;
    private WeatherRepo repo;
    private City city;
    private ZoneId zone;
    private long chosenMs;          // -1 = now
    private boolean h24, imperial;
    private LinearLayout content;
    private ImageButton refreshBtn;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = Ui.of(this);
        ui.applyWindow(this);
        store = new Store(this);
        repo = WeatherRepo.get(this);
        String key = getIntent().getStringExtra(EXTRA_CITY);
        chosenMs = getIntent().getLongExtra(EXTRA_TIME, -1);
        for (City c : store.cities()) if (c.key().equals(key)) city = c;
        if (city == null) {
            finish();
            return;
        }
        zone = ZoneId.of(city.zoneId);
        h24 = store.use24h();
        imperial = store.imperial();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(4));
        ImageButton back = ui.iconButton(Icons.Kind.BACK, ui.text, getString(R.string.back));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.line(22, ui.text, Ui.MEDIUM);
        title.setText(store.label(city));
        title.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        refreshBtn = ui.iconButton(Icons.Kind.REFRESH, ui.text, getString(R.string.weather_refresh));
        refreshBtn.setOnClickListener(v -> repo.refresh(java.util.Collections.singletonList(city), true));
        bar.addView(refreshBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (city == null) return;
        repo.addListener(this);
        repo.refresh(java.util.Collections.singletonList(city), false);
        build();
    }

    @Override protected void onPause() {
        super.onPause();
        if (repo != null) repo.removeListener(this);
    }

    @Override public void onWeatherChanged() {
        build();
    }

    // ------------------------------------------------------------------ content

    private void build() {
        content.removeAllViews();
        boolean busy = repo.isBusy();
        refreshBtn.setEnabled(!busy);
        refreshBtn.setAlpha(busy ? 0.35f : 1f);
        WeatherRepo.Place place = repo.place(city);
        Weather.Forecast f = place != null ? place.forecast : null;
        long now = System.currentTimeMillis();
        long at = chosenMs >= 0 ? chosenMs : now;

        if (place == null || f == null || f.isEmpty()) {
            TextView t = ui.text(15, ui.sub, Ui.REGULAR);
            t.setGravity(Gravity.CENTER);
            t.setLineSpacing(0, 1.2f);
            t.setPadding(ui.dp(16), ui.dp(48), ui.dp(16), ui.dp(16));
            t.setText(busy ? R.string.weather_loading : place == null ? R.string.weather_no_location : R.string.weather_unavailable);
            content.addView(t);
            if (place != null) {
                addSun(place, at);
                addSources(place, null, at);
            }
            addFooter();
            return;
        }

        Weather.Hour h = f.at(at);
        addHero(f, h, at, now);
        addSun(place, at);
        addHours(f, chosenMs >= 0 ? at : now);
        addDays(f, now);
        addSources(place, h, at);
        addFooter();
    }

    private void addHero(Weather.Forecast f, Weather.Hour h, long at, long now) {
        LinearLayout card = card();
        ZonedDateTime t = Instant.ofEpochMilli(at).atZone(zone);
        TextView when = ui.line(13, ui.sub, Ui.REGULAR);
        when.setText(chosenMs >= 0 ? TimeMath.day(t) + ", " + TimeMath.time(t, h24)
                : getString(R.string.weather_now_at, TimeMath.time(t, h24)));
        card.addView(when);
        if (h == null) {
            TextView none = ui.text(15, ui.text, Ui.REGULAR);
            none.setText(R.string.weather_out_of_range);
            none.setPadding(0, ui.dp(12), 0, ui.dp(4));
            card.addView(none);
            content.addView(card, cardParams(8));
            return;
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(8), 0, ui.dp(8));
        ImageView icon = new ImageView(this);
        icon.setImageResource(WeatherIcons.of(h.sky, h.day));
        icon.setContentDescription(h.label());
        row.addView(icon, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)));
        TextView temp = ui.text(52, ui.text, Ui.LIGHT);
        temp.setText(Weather.temp(h.temp, imperial));
        temp.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        row.addView(temp);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView label = ui.text(18, ui.text, Ui.MEDIUM);
        label.setText(h.label());
        right.addView(label);
        Weather.Day d = dayOf(f, at);
        if (d != null) {
            TextView hl = ui.text(14, ui.sub, Ui.REGULAR);
            hl.setText(getString(R.string.weather_high_low, Weather.temp(d.max, imperial), Weather.temp(d.min, imperial)));
            LinearLayout.LayoutParams lp = wrap();
            lp.topMargin = ui.dp(4);
            right.addView(hl, lp);
        }
        row.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(row);

        TextView facts = ui.text(14, ui.sub, Ui.REGULAR);
        facts.setLineSpacing(0, 1.2f);
        facts.setText(getString(R.string.weather_facts, h.rainChance() + "%", Weather.precip(h.precip, imperial),
                Weather.wind(h.wind, imperial), Double.isNaN(h.humidity) ? "–" : Math.round(h.humidity) + "%"));
        card.addView(facts);
        card.addView(agreementLine(h.agreement, h.sources, h.spread), topMargin(10));
        content.addView(card, cardParams(8));
    }

    /** Sunrise, sunset and day length on the shown date (computed from the sun's position, no network). */
    private void addSun(WeatherRepo.Place place, long at) {
        LocalDate date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate();
        long[] sun = Planner.sunTimes(place.lat, place.lon, date, zone);
        LinearLayout card = card();
        if (sun[2] != 0) {
            TextView t = ui.text(15, ui.text, Ui.REGULAR);
            t.setText(sun[2] > 0 ? R.string.polar_day : R.string.polar_night);
            card.addView(t);
            content.addView(card, cardParams(8));
            return;
        }
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        String rise = sun[0] >= 0 ? TimeMath.time(Instant.ofEpochMilli(sun[0]).atZone(zone), h24) : "–";
        String set = sun[1] >= 0 ? TimeMath.time(Instant.ofEpochMilli(sun[1]).atZone(zone), h24) : "–";
        String len = "–";
        if (sun[0] >= 0 && sun[1] >= 0) {
            long min = Math.floorMod((sun[1] - sun[0]) / 60_000L, 24 * 60L);
            len = getString(R.string.daylight_value, (int) (min / 60), (int) (min % 60));
        }
        row.addView(sunColumn(Icons.Kind.SUNRISE, R.string.sunrise, rise), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(sunColumn(Icons.Kind.SUNSET, R.string.sunset, set), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(sunColumn(null, R.string.daylight, len), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(row);
        content.addView(card, cardParams(8));
    }

    private View sunColumn(Icons.Kind icon, int label, String value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.of(icon, ui.sun));
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18));
            ilp.rightMargin = ui.dp(5);
            top.addView(iv, ilp);
        }
        TextView l = ui.line(13, ui.sub, Ui.REGULAR);
        l.setText(label);
        top.addView(l);
        col.addView(top);
        TextView v = ui.line(18, ui.text, Ui.REGULAR);
        Ui.tabular(v);
        v.setText(value);
        col.addView(v, topMargin(4));
        col.setContentDescription(getString(label) + " " + value);
        return col;
    }

    /** Green / amber / red dot with a plain sentence on how well the sources agree. */
    private View agreementLine(Weather.Agreement a, int sources, double spread) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        int color;
        String text;
        switch (a) {
            case HIGH:
                color = 0xFF2EAD5F;
                text = getResources().getQuantityString(R.plurals.agree_high, sources, sources);
                break;
            case MEDIUM:
                color = 0xFFE0A030;
                long within = Math.max(1, Math.round(spread / 2 * (imperial ? 1.8 : 1)));
                text = getResources().getQuantityString(R.plurals.agree_medium, sources, sources, within);
                break;
            case LOW:
                color = 0xFFE0603A;
                text = getResources().getQuantityString(R.plurals.agree_low, sources, sources);
                break;
            default:
                color = ui.sub;
                text = getString(R.string.agree_single);
        }
        dot.setBackground(ui.round(color, 5));
        l.addView(dot, new LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)));
        TextView t = ui.text(13, ui.text, Ui.REGULAR);
        t.setText(text);
        t.setPadding(ui.dp(8), 0, 0, 0);
        l.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return l;
    }

    private int hourScrollX;

    private void addHours(Weather.Forecast f, long from) {
        List<Weather.Hour> hs = f.hoursFrom(from, 48);
        if (hs.isEmpty()) return;
        content.addView(section(R.string.weather_hours));
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        // A refresh rebuilds the screen: keep the strip where the user scrolled it.
        final int keep = hourScrollX;
        hsv.setOnScrollChangeListener((v, x, y, ox, oy) -> hourScrollX = x);
        hsv.post(() -> hsv.scrollTo(keep, 0));
        hsv.setBackground(ui.round(ui.surface, 20));
        LinearLayout strip = new LinearLayout(this);
        strip.setPadding(ui.dp(6), ui.dp(12), ui.dp(6), ui.dp(12));
        long nowHour = Math.floorDiv(System.currentTimeMillis(), Weather.HOUR) * Weather.HOUR;
        for (Weather.Hour h : hs) {
            ZonedDateTime t = Instant.ofEpochMilli(h.start).atZone(zone);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView time = ui.line(12, t.getHour() == 0 ? ui.text : ui.sub, t.getHour() == 0 ? Ui.MEDIUM : Ui.REGULAR);
            time.setText(h.start == nowHour ? getString(R.string.now)
                    : t.getHour() == 0 ? TimeMath.weekday(t) : TimeMath.hourLabel(t, h24));
            col.addView(time);
            ImageView ic = new ImageView(this);
            ic.setImageResource(WeatherIcons.of(h.sky, h.day));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28));
            ilp.topMargin = ui.dp(8);
            col.addView(ic, ilp);
            TextView temp = ui.line(15, ui.text, Ui.MEDIUM);
            temp.setText(Weather.temp(h.temp, imperial));
            col.addView(temp, topMargin(6));
            TextView rain = ui.line(11, 0xFF4F8FEA, Ui.REGULAR);
            rain.setText(h.rainChance() >= 20 ? h.rainChance() + "%" : " ");
            col.addView(rain, topMargin(4));
            col.setContentDescription(TimeMath.time(t, h24) + ", " + h.label() + ", " + Weather.temp(h.temp, imperial)
                    + ", " + getString(R.string.weather_rain_chance, h.rainChance()));
            strip.addView(col, new LinearLayout.LayoutParams(ui.dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        hsv.addView(strip);
        content.addView(hsv, cardParams(0));
    }

    private void addDays(Weather.Forecast f, long now) {
        List<Weather.Day> days = f.days(zone, now);
        if (days.isEmpty()) return;
        content.addView(section(R.string.weather_days));
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (Weather.Day d : days) {
            lo = Math.min(lo, d.min);
            hi = Math.max(hi, d.max);
        }
        LinearLayout card = card();
        card.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4));
        for (Weather.Day d : days) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ui.dp(48));
            TextView name = ui.line(15, ui.text, Ui.REGULAR);
            name.setText(Weather.dayName(d.date, zone, now));
            row.addView(name, new LinearLayout.LayoutParams(ui.dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));
            ImageView ic = new ImageView(this);
            ic.setImageResource(WeatherIcons.of(d.sky, true));
            row.addView(ic, new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)));
            TextView rain = ui.line(12, 0xFF4F8FEA, Ui.REGULAR);
            rain.setText(d.rainChance >= 20 ? d.rainChance + "%" : "");
            rain.setGravity(Gravity.CENTER);
            row.addView(rain, new LinearLayout.LayoutParams(ui.dp(44), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView min = ui.line(14, ui.sub, Ui.REGULAR);
            min.setText(Weather.temp(d.min, imperial));
            min.setGravity(Gravity.END);
            Ui.tabular(min);
            row.addView(min, new LinearLayout.LayoutParams(ui.dp(38), ViewGroup.LayoutParams.WRAP_CONTENT));
            RangeBar bar = new RangeBar(this, lo, hi, d.min, d.max, ui.line, ui.accent);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ui.dp(6), 1);
            blp.leftMargin = ui.dp(8);
            blp.rightMargin = ui.dp(8);
            row.addView(bar, blp);
            TextView max = ui.line(14, ui.text, Ui.MEDIUM);
            max.setText(Weather.temp(d.max, imperial));
            Ui.tabular(max);
            row.addView(max, new LinearLayout.LayoutParams(ui.dp(38), ViewGroup.LayoutParams.WRAP_CONTENT));
            View flag = new View(this);
            boolean unsure = d.agreement == Weather.Agreement.LOW;
            flag.setBackground(unsure ? ui.round(0xFFE0603A, 3) : null);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ui.dp(6), ui.dp(6));
            flp.leftMargin = ui.dp(4);
            row.addView(flag, flp);
            row.setContentDescription(name.getText() + ", " + d.sky.label(true, d.precip / 24) + ", "
                    + getString(R.string.weather_high_low, Weather.temp(d.max, imperial), Weather.temp(d.min, imperial))
                    + (d.rainChance >= 20 ? ", " + getString(R.string.weather_rain_chance, d.rainChance) : "")
                    + (unsure ? ", " + getString(R.string.agree_low_short) : ""));
            card.addView(row);
        }
        content.addView(card, cardParams(0));
        TextView note = ui.text(12, ui.sub, Ui.REGULAR);
        note.setText(R.string.weather_days_note);
        note.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), 0);
        content.addView(note);
    }

    /** One line per source: its own value for the shown hour, or why it is missing. */
    private void addSources(WeatherRepo.Place p, Weather.Hour consensus, long at) {
        content.addView(section(R.string.weather_sources));
        LinearLayout card = card();
        card.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(6));
        long hour = Math.floorDiv(at, Weather.HOUR) * Weather.HOUR;
        List<Weather.Series> series = new ArrayList<>(p.om);
        if (p.met != null) series.add(p.met);
        for (String name : WeatherSources.allSourceNames()) {
            Weather.Series s = null;
            for (Weather.Series x : series) if (x.source.equals(name)) s = x;
            boolean isMet = name.equals(WeatherSources.MET);
            String err = isMet ? p.metError : p.omError;
            long fetched = isMet ? p.metAt : p.omAt;
            Weather.Point pt = s != null ? s.at(hour) : null;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ui.dp(46));
            TextView n = ui.line(15, ui.text, Ui.REGULAR);
            n.setText(name);
            row.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView v = ui.line(14, ui.sub, Ui.REGULAR);
            v.setGravity(Gravity.END);
            if (pt != null && !Double.isNaN(pt.temp)) {
                boolean outlier = consensus != null && Math.abs(pt.temp - consensus.temp) > 3;
                String cond = pt.sky != null ? pt.sky.label(consensus == null || consensus.day, pt.precip) : "";
                v.setText(cond.isEmpty() ? Weather.temp(pt.temp, imperial) : getString(R.string.source_value, cond, Weather.temp(pt.temp, imperial)));
                v.setTextColor(outlier ? 0xFFE0603A : ui.text);
            } else if (s == null && err != null) {
                v.setText(R.string.source_unreachable);
            } else if (s == null && fetched == 0) {
                v.setText(repo.isBusy() ? getString(R.string.weather_loading_short) : "–");
            } else {
                v.setText(R.string.source_no_data);
            }
            row.addView(v);
            card.addView(row);
        }
        content.addView(card, cardParams(0));
        String upd = updatedText(p);
        if (upd != null) {
            TextView u = ui.text(12, ui.sub, Ui.REGULAR);
            u.setText(upd);
            u.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), 0);
            content.addView(u);
        }
    }

    private String updatedText(WeatherRepo.Place p) {
        long last = Math.max(p.omAt, p.met != null ? p.metAt : 0);
        if (last <= 0) return null;
        ZonedDateTime t = Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault());
        long mins = (System.currentTimeMillis() - last) / 60_000L;
        String ago = mins < 2 ? getString(R.string.just_now) : mins < 120 ? getString(R.string.minutes_ago, mins)
                : getString(R.string.hours_ago, mins / 60);
        return getString(R.string.weather_updated, TimeMath.time(t, h24), ago);
    }

    private void addFooter() {
        TextView t = ui.text(12, ui.sub, Ui.REGULAR);
        t.setLineSpacing(0, 1.2f);
        t.setText(R.string.weather_attribution);
        t.setPadding(ui.dp(4), ui.dp(20), ui.dp(4), 0);
        content.addView(t);
    }

    // ------------------------------------------------------------------ helpers

    /** The local day of {@code at} in the city, if the forecast covers it. */
    private Weather.Day dayOf(Weather.Forecast f, long at) {
        List<Weather.Day> days = f.days(zone, at);
        if (days.isEmpty()) return null;
        Weather.Day d = days.get(0);
        return d.date.equals(Instant.ofEpochMilli(at).atZone(zone).toLocalDate()) ? d : null;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(ui.round(ui.surface, 20));
        c.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        return c;
    }

    private LinearLayout.LayoutParams cardParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(topDp);
        return lp;
    }

    private TextView section(int res) {
        TextView t = ui.line(13, ui.accent, Ui.MEDIUM);
        t.setText(res);
        t.setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(8));
        return t;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams topMargin(int dp) {
        LinearLayout.LayoutParams lp = wrap();
        lp.topMargin = ui.dp(dp);
        return lp;
    }

    /** Day temperature range drawn on the scale of the whole 10 days. */
    private static final class RangeBar extends View {
        private final double lo, hi, min, max;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        RangeBar(Context c, double lo, double hi, double min, double max, int trackColor, int fillColor) {
            super(c);
            this.lo = lo;
            this.hi = hi;
            this.min = min;
            this.max = max;
            track.setColor(trackColor);
            fill.setColor(fillColor);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, track);
            double span = Math.max(1, hi - lo);
            float a = (float) ((min - lo) / span * w), b = (float) ((max - lo) / span * w);
            r.set(a, 0, Math.max(b, a + h), h);
            c.drawRoundRect(r, rad, rad, fill);
        }
    }
}
