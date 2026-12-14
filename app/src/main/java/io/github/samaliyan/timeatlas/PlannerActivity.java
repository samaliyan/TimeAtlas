package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Meeting planner: one day of the home city, with every city's working hours as a bar. Shows when
 * everyone is at work (or the least bad time), lets the user pick a time and send it to the main screen.
 */
public final class PlannerActivity extends Activity {
    static final String EXTRA_TIME = "time";        // in: moment shown on the main screen (-1 = now)
    static final String RESULT_TIME = "picked";     // out: chosen moment

    private Store store;
    private Ui ui;
    private boolean h24;
    private List<City> cities;
    private City home;
    private ZoneId homeZone;
    private LocalDate date;
    private long selected = -1;

    private TextView dateLabel, summaryTitle, summaryBody, useBtn;
    private DayBarsView bars;
    private HolidayRepo holidays;
    private final Runnable holidaysChanged = this::update;
    private List<Planner.Window> overlap = new ArrayList<>();
    private Planner.Window best;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        ui = Ui.of(this);
        ui.applyWindow(this);
        h24 = store.use24h();
        cities = store.cities();
        home = store.home(cities);
        homeZone = ZoneId.of(home != null ? home.zoneId : ZoneId.systemDefault().getId());
        holidays = HolidayRepo.get(this);

        long at = getIntent().getLongExtra(EXTRA_TIME, -1);
        if (saved != null) at = saved.getLong("sel", at);
        long base = at >= 0 ? at : System.currentTimeMillis();
        date = Instant.ofEpochMilli(base).atZone(homeZone).toLocalDate();
        if (at >= 0) selected = Planner.quarter(at);
        setContentView(build());
        update();
        Bundle b = DialogKeeper.restored(saved);
        if (b != null) {
            if ("date".equals(b.getString("type"))) pickDate(b);
            else if ("hours".equals(b.getString("type"))) {
                for (City c : cities) {
                    if (c.key().equals(b.getString("city"))) Dialogs.workHours(this, ui, store, c, h24, b, dialogs, this::update);
                }
            }
        }
    }

    private final DialogKeeper dialogs = new DialogKeeper();

    @Override protected void onDestroy() {
        dialogs.close();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        holidays.addListener(holidaysChanged);
        holidays.refresh(cities);
    }

    @Override protected void onPause() {
        super.onPause();
        holidays.removeListener(holidaysChanged);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("sel", selected >= 0 ? selected : date.atTime(12, 0).atZone(homeZone).toInstant().toEpochMilli());
        dialogs.save(out);
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), ui.dp(8), ui.dp(16), ui.dp(4));
        ImageButton back = ui.iconButton(Icons.Kind.BACK, ui.text, getString(R.string.back));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.line(22, ui.text, Ui.MEDIUM);
        title.setText(R.string.planner);
        title.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24));
        sv.addView(c);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        if (cities.size() < 2) {
            TextView t = ui.text(15, ui.sub, Ui.REGULAR);
            t.setText(R.string.planner_need_two);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.dp(16), ui.dp(48), ui.dp(16), 0);
            c.addView(t);
            return root;
        }

        // Day switcher (the home city's date)
        LinearLayout dayRow = new LinearLayout(this);
        dayRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton prev = ui.iconButton(Icons.Kind.CHEVRON_LEFT, ui.text, getString(R.string.previous_day));
        prev.setOnClickListener(v -> moveDay(-1));
        ImageButton next = ui.iconButton(Icons.Kind.CHEVRON_RIGHT, ui.text, getString(R.string.next_day));
        next.setOnClickListener(v -> moveDay(1));
        dateLabel = ui.line(17, ui.text, Ui.MEDIUM);
        dateLabel.setGravity(Gravity.CENTER);
        dateLabel.setPadding(0, ui.dp(10), 0, ui.dp(10));
        dateLabel.setBackground(ui.ripple(null, 12));
        dateLabel.setOnClickListener(v -> pickDate());
        dayRow.addView(prev, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        dayRow.addView(dateLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        dayRow.addView(next, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        c.addView(dayRow);

        // Result
        LinearLayout sum = new LinearLayout(this);
        sum.setOrientation(LinearLayout.VERTICAL);
        sum.setBackground(ui.ripple(ui.round(ui.surface, 20), 20));
        sum.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
        sum.setOnClickListener(v -> selectResult());
        summaryTitle = ui.line(15, ui.accent, Ui.MEDIUM);
        summaryBody = ui.text(17, ui.text, Ui.REGULAR);
        summaryBody.setLineSpacing(0, 1.15f);
        sum.addView(summaryTitle);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ui.dp(4);
        sum.addView(summaryBody, blp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ui.dp(8);
        c.addView(sum, slp);

        // Bars
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.round(ui.surface, 20));
        card.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(12));
        TextView axis = ui.line(12, ui.sub, Ui.REGULAR);
        axis.setText(getString(R.string.planner_times_in, home != null ? store.label(home) : ""));
        axis.setPadding(ui.dp(4), 0, 0, 0);
        card.addView(axis);
        bars = new DayBarsView(this, ui);
        bars.setListener(new DayBarsView.Listener() {
            @Override public void onTimePicked(long ms) {
                selected = ms;
                useBtn.setEnabled(true);
                useBtn.setAlpha(1f);
            }

            @Override public void onCityClicked(int i) {
                Dialogs.workHours(PlannerActivity.this, ui, store, cities.get(i), h24, null, dialogs, PlannerActivity.this::update);
            }
        });
        card.addView(bars, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(legend());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = ui.dp(12);
        c.addView(card, clp);

        TextView hint = ui.text(13, ui.sub, Ui.REGULAR);
        hint.setText(R.string.planner_hint);
        hint.setLineSpacing(0, 1.15f);
        hint.setPadding(ui.dp(4), ui.dp(12), ui.dp(4), 0);
        c.addView(hint);

        // Bottom action
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        useBtn = ui.pill(getString(R.string.planner_use), true);
        useBtn.setOnClickListener(v -> use());
        bottom.addView(useBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(48)));
        root.addView(bottom);
        return root;
    }

    private View legend() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(ui.dp(4), ui.dp(10), 0, 0);
        Planner.State[] states = {Planner.State.WORK, Planner.State.AWAKE, Planner.State.NIGHT, Planner.State.OFF};
        for (Planner.State s : states) {
            View dot = new View(this);
            dot.setBackground(ui.round(bars.colorFor(s), 4));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ui.dp(12), ui.dp(12));
            dlp.rightMargin = ui.dp(5);
            l.addView(dot, dlp);
            TextView t = ui.line(12, ui.sub, Ui.REGULAR);
            t.setText(bars.stateName(s));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.rightMargin = ui.dp(14);
            l.addView(t, tlp);
        }
        return l;
    }

    private void moveDay(int d) {
        goTo(date.plusDays(d));
    }

    private void pickDate() {
        pickDate(null);
    }

    private void pickDate(Bundle was) {
        DatePickerDialog dp = new DatePickerDialog(this, ui.pickerTheme(), (v, y, m, d) -> goTo(LocalDate.of(y, m + 1, d)),
                date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        if (was != null) dp.updateDate(was.getInt("y"), was.getInt("m"), was.getInt("d"));
        dp.show();
        dialogs.track(dp, () -> {
            Bundle st = DialogKeeper.of("date");
            st.putInt("y", dp.getDatePicker().getYear());
            st.putInt("m", dp.getDatePicker().getMonth());
            st.putInt("d", dp.getDatePicker().getDayOfMonth());
            return st;
        });
    }

    /** Another day, keeping the chosen clock time (also across a daylight-saving change). */
    private void goTo(LocalDate newDate) {
        java.time.LocalTime keep = selected >= 0 ? Instant.ofEpochMilli(selected).atZone(homeZone).toLocalTime() : null;
        date = newDate;
        if (keep != null) {
            long t = TimeMath.resolveLocal(date, keep, homeZone).time.toInstant().toEpochMilli();
            selected = Planner.quarter(Math.max(dayStart(), Math.min(t, dayEnd() - 1)));
        }
        update();
    }

    private long dayStart() {
        return date.atStartOfDay(homeZone).toInstant().toEpochMilli();
    }

    private long dayEnd() {
        return date.plusDays(1).atStartOfDay(homeZone).toInstant().toEpochMilli();
    }

    /** Recomputes bars and the result for the current day (also after holidays or working hours change). */
    private void update() {
        if (bars == null) return;
        long from = dayStart(), to = dayEnd();
        List<DayBarsView.Line> lines = new ArrayList<>();
        List<Planner.Member> members = new ArrayList<>();
        for (City c : cities) {
            ZoneId z = ZoneId.of(c.zoneId);
            Set<LocalDate> hol = new HashSet<>();
            for (int y = date.getYear() - 1; y <= date.getYear() + 1; y++) hol.addAll(holidays.dates(c, y));
            Planner.WorkWeek w = store.workWeek(c);
            lines.add(new DayBarsView.Line(store.label(c), z, w, hol));
            members.add(new Planner.Member(z, w, hol));
        }
        overlap = Planner.overlap(members, from, to);
        best = overlap.isEmpty() ? Planner.bestCompromise(members, from, to) : null;
        if (selected < from || selected >= to) {
            selected = -1;
            Planner.Window w = !overlap.isEmpty() ? overlap.get(0) : best;
            if (w != null) selected = w.start;
        }
        bars.setData(from, to, homeZone, h24, lines, overlap, best);
        bars.setSelected(selected);

        ZonedDateTime d = Instant.ofEpochMilli(from).atZone(homeZone);
        String dayText = TimeMath.dayWithYear(d);
        if (home != null && store.showJalali(home)) dayText += "  ·  " + Calendars.jalaliLabel(date, false);
        dateLabel.setText(dayText);

        if (!overlap.isEmpty()) {
            summaryTitle.setText(R.string.planner_overlap);
            StringBuilder sb = new StringBuilder();
            for (Planner.Window w : overlap) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(range(w));
            }
            summaryBody.setText(sb);
        } else if (best != null) {
            summaryTitle.setText(getString(R.string.planner_no_overlap));
            int outside = 0;
            for (Planner.Member m : members) {
                if (Planner.state(m.zone, m.week, m.holidays, best.start) != Planner.State.WORK) outside++;
            }
            summaryBody.setText(getString(R.string.planner_best) + ": " + range(best) + "\n"
                    + getString(R.string.planner_outside, outside, members.size()));
        }
        useBtn.setEnabled(selected >= 0);
        useBtn.setAlpha(selected >= 0 ? 1f : 0.5f);
    }

    /** "10:00 – 11:30 in London (1h 30m)", in the home city's clock. */
    private String range(Planner.Window w) {
        ZonedDateTime a = Instant.ofEpochMilli(w.start).atZone(homeZone), b = Instant.ofEpochMilli(w.end).atZone(homeZone);
        long min = w.minutes();
        String len = min >= 60 ? (min / 60) + "h" + (min % 60 != 0 ? " " + (min % 60) + "m" : "") : min + "m";
        String where = home != null ? " " + getString(R.string.in_city, store.label(home)) : "";
        return TimeMath.time(a, h24) + " – " + TimeMath.time(b, h24) + where + "  (" + len + ")";
    }

    private void selectResult() {
        Planner.Window w = !overlap.isEmpty() ? overlap.get(0) : best;
        if (w == null) return;
        selected = w.start;
        bars.setSelected(selected);
        useBtn.setEnabled(true);
        useBtn.setAlpha(1f);
    }

    private void use() {
        if (selected < 0) return;
        setResult(RESULT_OK, new Intent().putExtra(RESULT_TIME, selected));
        finish();
    }
}
