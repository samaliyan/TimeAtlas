package io.github.samaliyan.timeatlas;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Calendar: week, month and year, in Persian or Gregorian months. Every day shows its Persian, Gregorian and
 * Hijri date, Iran's official occasions and holidays (plus international days and ancient festivals if chosen),
 * holidays of the countries in the user's list and events from the phone's calendar. Swipe or use the arrows
 * to move; "Today" comes back; a converter turns any Persian, Gregorian or Hijri date into the others.
 */
public final class CalendarActivity extends Activity {
    static final String EXTRA_DATE = "date";
    private static final int VIEW_WEEK = 0, VIEW_MONTH = 1, VIEW_YEAR = 2, REQ_CALENDAR = 42;

    private Store store;
    private Ui ui;
    private boolean h24;
    private Occasions occ;
    private List<City> cities;
    private int view = VIEW_MONTH;
    private LocalDate selected;
    private boolean greg;

    private LinearLayout content, tabs;
    private TextView title, subtitle;
    private ScrollView scroll;
    private MonthView monthView;
    private LinearLayout dayCardSlot;
    private DateRulerView dateRuler;
    private YearView yearView;        // the year on screen (year view only)
    private int yearShown;
    private TextView rulerFrom, rulerMain, rulerOther;
    private GestureDetector swipe;
    private int red, amber;
    private final Runnable holidaysChanged = () -> {
        dropCache();
        render();
    };
    // Holidays and phone events of the days on screen, kept while only the selected day changes.
    private LocalDate cacheFrom, cacheTo;
    private Map<LocalDate, List<CalendarData.Foreign>> cacheForeign;
    private Map<LocalDate, List<CalendarData.Event>> cacheEvents;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        ui = Ui.of(this);
        ui.applyWindow(this);
        getWindow().setNavigationBarColor(ui.panel);           // continues the ruler panel
        h24 = store.use24h();
        occ = CalendarData.occasions(this);
        cities = store.cities();
        greg = store.calGregorian();
        Week.use(store.calWeekStart());
        if (saved == null) store.calPhoneHintOpened();       // not again after a rotation
        selected = today();
        String d = getIntent().getStringExtra(EXTRA_DATE);
        if (saved != null) {
            d = saved.getString("sel", d);
            view = saved.getInt("view", VIEW_MONTH);
        }
        if (d != null) {
            try {
                selected = LocalDate.parse(d);
            } catch (RuntimeException ignored) {
                // keep today
            }
        }
        monthView = new MonthView(this, ui);
        red = monthView.red();
        amber = monthView.amber();
        monthView.setListener(new MonthView.Listener() {
            @Override public void onDay(LocalDate d) {
                selectInMonth(d);
            }

            @Override public void onMove(int direction) {
                move(direction);
            }
        });
        setContentView(build());
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (Math.abs(dx) < ui.dp(80) || Math.abs(dx) < Math.abs(dy) * 1.5f || Math.abs(vx) < 600) return false;
                move(dx < 0 ? 1 : -1);          // swipe left = next
                return true;
            }
        });
        Bundle b = DialogKeeper.restored(saved);
        if (b != null && "convert".equals(b.getString("type"))) convertDialog(b);
    }

    // Past midnight (or after a clock change) "today" moves: draw the calendar again.
    private final android.content.BroadcastReceiver dayChanged = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            render();
        }
    };

    @Override protected void onResume() {
        super.onResume();
        android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_DATE_CHANGED);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(dayChanged, f);
        h24 = store.use24h();
        cities = store.cities();
        if (store.calPhone() && !CalendarData.canReadEvents(this)) store.setCalPhone(false);   // access taken back
        dropCache();
        HolidayRepo.get(this).addListener(holidaysChanged);
        HolidayRepo.get(this).refresh(cities);
        render();
    }

    @Override protected void onPause() {
        super.onPause();
        unregisterReceiver(dayChanged);
        HolidayRepo.get(this).removeListener(holidaysChanged);
    }

    private final DialogKeeper dialogs = new DialogKeeper();

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("sel", selected.toString());
        out.putInt("view", view);
        dialogs.save(out);
    }

    @Override protected void onDestroy() {
        dialogs.close();
        super.onDestroy();
    }

    private boolean onRulerTouch;      // a gesture that started on the date ruler is not a month swipe

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && dateRuler != null) {
            int[] at = new int[2];
            dateRuler.getLocationOnScreen(at);
            float y = ev.getRawY();
            onRulerTouch = y >= at[1] && y <= at[1] + dateRuler.getHeight();
        }
        if (onRulerTouch) return super.dispatchTouchEvent(ev);
        boolean flung = swipe != null && swipe.onTouchEvent(ev);
        if (flung && ev.getActionMasked() == MotionEvent.ACTION_UP) {
            ev.setAction(MotionEvent.ACTION_CANCEL);     // a swipe is not also a tap on the row under the finger
        }
        return super.dispatchTouchEvent(ev);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.systemDefault());
    }

    // ------------------------------------------------------------------ layout

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);

        // Header (bar, tabs, title) on the surface colour with rounded lower corners; the content sits on the
        // slightly darker background, cards have a hairline edge and the ruler panel a faint blue tint.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable hbg = new android.graphics.drawable.GradientDrawable();
        hbg.setColor(ui.surface);
        float hr = ui.dp(24);
        hbg.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        header.setBackground(hbg);
        header.setElevation(ui.dp(2));
        header.setPadding(0, 0, 0, ui.dp(4));
        root.addView(header);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(4));
        ImageButton back = ui.iconButton(Icons.Kind.BACK, ui.text, getString(R.string.back));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView t = ui.line(22, ui.text, Ui.MEDIUM);
        t.setText(R.string.calendar);
        t.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView todayBtn = ui.pill(getString(R.string.today), false);
        todayBtn.setOnClickListener(v -> {
            selected = today();
            dateRuler.jumpTo(selected);
            render();
        });
        bar.addView(todayBtn);
        TextView convert = ui.pill(getString(R.string.convert), false);
        convert.setContentDescription(getString(R.string.convert_date));
        convert.setOnClickListener(v -> convertDialog());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = ui.dp(8);
        bar.addView(convert, clp);
        ImageButton more = ui.iconButton(Icons.Kind.MORE, ui.text, getString(R.string.more_options));
        more.setOnClickListener(this::options);
        bar.addView(more, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        header.addView(bar);

        // Week / Month / Year
        tabs = new LinearLayout(this);
        tabs.setPadding(ui.dp(16), ui.dp(2), ui.dp(16), ui.dp(6));
        int[] names = {R.string.week, R.string.month, R.string.year};
        for (int i = 0; i < 3; i++) {
            final int v = i;
            TextView b = ui.pill(getString(names[i]), false);
            b.setOnClickListener(x -> {
                view = v;
                render();
                scroll.scrollTo(0, 0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
            if (i > 0) lp.leftMargin = ui.dp(8);
            tabs.addView(b, lp);
        }
        header.addView(tabs);

        // ‹ title ›
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        ImageButton prev = ui.iconButton(Icons.Kind.CHEVRON_LEFT, ui.text, getString(R.string.previous));
        prev.setOnClickListener(v -> move(-1));
        ImageButton next = ui.iconButton(Icons.Kind.CHEVRON_RIGHT, ui.text, getString(R.string.next));
        next.setOnClickListener(v -> move(1));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        mid.setBackground(ui.ripple(null, 12));
        mid.setPadding(0, ui.dp(4), 0, ui.dp(4));
        mid.setOnClickListener(v -> convertDialog());
        title = ui.line(20, ui.text, Ui.MEDIUM);
        title.setGravity(Gravity.CENTER);
        subtitle = ui.line(13, ui.sub, Ui.REGULAR);
        subtitle.setGravity(Gravity.CENTER);
        mid.addView(title);
        mid.addView(subtitle);
        nav.addView(prev, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        nav.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        nav.addView(next, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        header.addView(nav);

        scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(rulerPanel());
        return root;
    }

    /**
     * Bottom panel, like the main screen's time ruler: drag the days left or right and the Persian, Gregorian
     * and Hijri date, the weekday and the distance from today change at once. A tap on the dates opens the
     * converter for typing an exact date.
     */
    private View rulerPanel() {
        boolean wide = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setColor(ui.panel);
        float r = ui.dp(28);
        bgd.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        p.setBackground(bgd);
        p.setElevation(ui.dp(8));
        p.setPadding(0, ui.dp(6), 0, ui.dp(2));

        // Kept small so the day card above stays in sight: the date with its weekday and the distance from
        // today, then the other two calendars.
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(ui.dp(20), ui.dp(2), ui.dp(20), 0);
        text.setBackground(ui.ripple(null, 0));
        text.setOnClickListener(v -> convertDialog());
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        rulerMain = ui.line(16, ui.text, Ui.MEDIUM);
        rulerMain.setPadding(0, 0, ui.dp(8), 0);
        top.addView(rulerMain, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rulerFrom = ui.line(13, ui.accent, Ui.MEDIUM);
        top.addView(rulerFrom);
        text.addView(top);
        rulerOther = ui.line(12, ui.sub, Ui.REGULAR);
        if (!wide) text.addView(rulerOther);
        p.addView(text);

        dateRuler = new DateRulerView(this);
        dateRuler.setColors(ui.text, ui.sub, ui.dark ? ui.edge : 0xFFD5DCE6, ui.accent, ui.panelMark, red, ui.panel);
        dateRuler.setRed(d -> CalendarData.red(occ, d));
        dateRuler.setGregorian(greg);
        dateRuler.setMonths(view == VIEW_YEAR);
        dateRuler.setDate(selected);
        dateRuler.setListener(this::onRuler);
        p.addView(dateRuler, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(DateRulerView.HEIGHT_DP)));
        showRulerDate(selected);
        return p;
    }

    /** The ruler moved to a day: the panel follows at once, the calendar when it is cheap or the ruler stops. */
    private void onRuler(LocalDate d, boolean settled) {
        showRulerDate(d);
        if (dateRuler.isMonths()) {
            // Year view: the chosen month is marked in the grid while the ruler moves; another year is drawn as
            // soon as the ruler reaches it.
            LocalDate target = sameDay(d, selected);
            if (target.equals(selected)) return;
            int idx = Calendars.monthIndex(target, greg);
            if (view == VIEW_YEAR && yearView != null && Math.floorDiv(idx, 12) == yearShown) {
                selected = target;
                yearView.setSelected(Math.floorMod(idx, 12));
                showMonthInYear();
            } else if (settled || liveOk()) {
                selected = target;
                render();
            }
            return;
        }
        boolean sameMonth = view == VIEW_MONTH && monthStart(d).equals(monthStart(selected));
        if (settled) {
            if (d.equals(selected)) return;
            if (sameMonth) selectInMonth(d);
            else {
                selected = d;
                render();
                scroll.scrollTo(0, 0);
            }
        } else if (sameMonth) {
            selectInMonth(d);
        } else if (liveOk()) {
            selected = d;                       // the calendar moves with the ruler, also into the next month or week
            render();
        }
    }

    /** Scrolls the year grid so the chosen month's block is not hidden (under the ruler panel or above). */
    private void showMonthInYear() {
        final YearView yv = yearView;
        scroll.post(() -> {
            if (yv != yearView || view != VIEW_YEAR || yv.getParent() == null) return;
            int m = greg ? selected.getMonthValue() - 1 : Calendars.toJalali(selected)[1] - 1;
            int base = yv.getTop() + ((View) yv.getParent()).getTop();
            int top = base + yv.blockTop(m), bottom = base + yv.blockBottom(m);
            int y = scroll.getScrollY(), h = scroll.getHeight();
            if (bottom > y + h) scroll.smoothScrollTo(0, bottom - h + ui.dp(8));
            else if (top < y) scroll.smoothScrollTo(0, Math.max(0, top - ui.dp(8)));
        });
    }

    private long lastLive;

    /** While the ruler flies, the calendar is redrawn at most every 120 ms (the last stop always is). */
    private boolean liveOk() {
        long now = android.os.SystemClock.uptimeMillis();
        if (dateRuler.isFlinging() && now - lastLive < 120) return false;
        lastLive = now;
        return true;
    }

    /** The first day {@code first} of a month, moved to the day of the month of {@code like} where it exists. */
    private LocalDate sameDay(LocalDate first, LocalDate like) {
        int day = greg ? like.getDayOfMonth() : Calendars.toJalali(like)[2];
        return first.plusDays(Math.min(day, monthLength(first)) - 1);
    }

    private void showRulerDate(LocalDate d) {
        if (rulerMain == null) return;
        if (dateRuler != null && dateRuler.isMonths()) {
            // Year view: a whole month and the same days in the other calendars.
            int idx = Calendars.monthIndex(d, greg);
            int[] j = Calendars.toJalali(d);
            String name = greg ? d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear() : Calendars.jalaliMonth(j[0], j[1]);
            String others = Calendars.monthInOthers(idx, greg);
            boolean wideM = rulerOther.getParent() == null;
            rulerMain.setText(wideM ? name + "  ·  " + others : name);
            rulerMain.setTextColor(ui.text);
            rulerOther.setText(others);
            rulerFrom.setText(Calendars.monthsFromNow(idx - Calendars.monthIndex(today(), greg)));
            return;
        }
        String[] lab = CalendarData.labels(d);
        // "In 400 days" next to the date; "1 year, 1 month, 4 days" after the other calendars.
        String[] from = Calendars.fromToday(today(), d).split("  ·  ", 2);
        rulerFrom.setText(from[0]);
        boolean wide = rulerOther.getParent() == null;
        String other = greg ? lab[0] + "  ·  " + lab[2] : lab[1] + "  ·  " + lab[2];
        android.text.SpannableStringBuilder main = new android.text.SpannableStringBuilder(greg ? lab[1] : lab[0]);
        int at = main.length();
        main.append("   ").append(d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        if (wide) main.append("  ·  ").append(other);
        main.setSpan(new android.text.style.ForegroundColorSpan(ui.sub), at, main.length(), 0);
        main.setSpan(new android.text.style.RelativeSizeSpan(0.82f), at, main.length(), 0);
        main.setSpan(new android.text.style.TypefaceSpan("sans-serif"), at, main.length(), 0);
        rulerMain.setText(main);
        rulerOther.setText(other + (from.length > 1 ? "  ·  " + from[1] : ""));
        rulerMain.setTextColor(CalendarData.red(occ, d) ? red : ui.text);
    }

    // ------------------------------------------------------------------ navigation

    /** Previous (-1) or next (+1) week, month or year; the selected day keeps its place where it can. */
    private void move(int dir) {
        if (view == VIEW_WEEK) selected = selected.plusWeeks(dir);
        else if (view == VIEW_MONTH) selected = shiftMonth(selected, dir);
        else selected = shiftYear(selected, dir);
        render();
        scroll.scrollTo(0, 0);
    }

    private LocalDate shiftMonth(LocalDate d, int dir) {
        if (greg) return d.plusMonths(dir);
        int[] j = Calendars.toJalali(d);
        int m = j[1] - 1 + dir, y = j[0] + Math.floorDiv(m, 12);
        m = Math.floorMod(m, 12) + 1;
        return Calendars.fromJalali(y, m, Math.min(j[2], Calendars.jalaliMonthLength(y, m)));
    }

    private LocalDate shiftYear(LocalDate d, int dir) {
        if (greg) return d.plusYears(dir);
        int[] j = Calendars.toJalali(d);
        int y = j[0] + dir;
        return Calendars.fromJalali(y, j[1], Math.min(j[2], Calendars.jalaliMonthLength(y, j[1])));
    }

    /** First day and length of the month (in the chosen calendar) that contains d. */
    private LocalDate monthStart(LocalDate d) {
        if (greg) return d.withDayOfMonth(1);
        int[] j = Calendars.toJalali(d);
        return Calendars.fromJalali(j[0], j[1], 1);
    }

    private int monthLength(LocalDate first) {
        if (greg) return first.lengthOfMonth();
        int[] j = Calendars.toJalali(first);
        return Calendars.jalaliMonthLength(j[0], j[1]);
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView b = (TextView) tabs.getChildAt(i);
            boolean on = i == view;
            b.setTextColor(on ? ui.onAccent : ui.accent);
            b.setBackground(ui.ripple(ui.round(on ? ui.accent : ui.accentSoft, 20), 20));
        }
        content.removeAllViews();
        if (dateRuler != null) {
            dateRuler.setGregorian(greg);
            dateRuler.setMonths(view == VIEW_YEAR);
            dateRuler.setDate(selected);
            if (!dateRuler.isBusy()) showRulerDate(selected);
        }
        addPhoneHint();
        if (view == VIEW_WEEK) renderWeek();
        else if (view == VIEW_MONTH) renderMonth();
        else renderYear();
    }

    private void renderMonth() {
        LocalDate first = monthStart(selected);
        int len = monthLength(first);
        LocalDate last = first.plusDays(len - 1);
        title.setText(monthName(first));
        subtitle.setText(Calendars.otherMonths(first, last, greg));

        LocalDate gridStart = Week.start(first);
        List<LocalDate> days = new ArrayList<>();
        boolean[] in = new boolean[42], isRed = new boolean[42];
        String[] p = new String[42], s = new String[42], spoken = new String[42];
        int[] dots = new int[42];
        fill(gridStart, gridStart.plusDays(41));
        Map<LocalDate, List<CalendarData.Foreign>> foreign = cacheForeign;
        Map<LocalDate, List<CalendarData.Event>> events = cacheEvents;
        for (int i = 0; i < 42; i++) {
            LocalDate d = gridStart.plusDays(i);
            days.add(d);
            in[i] = !d.isBefore(first) && !d.isAfter(last);
            int jd = Calendars.toJalali(d)[2];
            p[i] = greg ? String.valueOf(d.getDayOfMonth()) : Calendars.fa(jd);
            s[i] = greg ? Calendars.fa(jd) : String.valueOf(d.getDayOfMonth());
            isRed[i] = CalendarData.red(occ, d);
            int m = 0;
            if (!shown(occ.on(d)).isEmpty()) m |= MonthView.DOT_OCCASION;
            if (foreign.containsKey(d)) m |= MonthView.DOT_FOREIGN;
            if (events.containsKey(d)) m |= MonthView.DOT_EVENT;
            dots[i] = m;
            spoken[i] = spokenDay(d, shown(occ.on(d)), CalendarData.orEmpty(foreign.get(d)), CalendarData.orEmpty(events.get(d)));
        }
        monthView.setData(days, in, p, s, spoken, isRed, dots, today(), selected);
        if (monthView.getParent() != null) ((ViewGroup) monthView.getParent()).removeView(monthView);
        LinearLayout card = card();
        card.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(4));
        card.addView(monthView);
        content.addView(card, params(0));
        addLegend(false);

        dayCardSlot = new LinearLayout(this);
        dayCardSlot.setOrientation(LinearLayout.VERTICAL);
        dayCardSlot.addView(dayCard(selected, foreign, events, true));
        content.addView(dayCardSlot, params(10));

        // Everything this month, day by day.
        TextView h = section(R.string.this_month);
        content.addView(h);
        LinearLayout list = card();
        boolean any = false;
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            List<Occasions.Occasion> o = shown(occ.on(d));
            List<CalendarData.Foreign> f = CalendarData.orEmpty(foreign.get(d));
            List<CalendarData.Event> e = CalendarData.orEmpty(events.get(d));
            if (o.isEmpty() && f.isEmpty() && e.isEmpty()) continue;
            any = true;
            final LocalDate day = d;
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            block.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
            block.setBackground(ui.ripple(null, 12));
            block.setOnClickListener(v -> {
                selected = day;
                render();
                scroll.smoothScrollTo(0, 0);
            });
            TextView dl = ui.line(13, CalendarData.red(occ, d) ? red : ui.accent, Ui.MEDIUM);
            String[] lab = CalendarData.labels(d);
            dl.setText(Week.enShort(d.getDayOfWeek()) + "  ·  " + (greg ? lab[1] : lab[0]));
            block.addView(dl);
            addItems(block, o, f, e);
            list.addView(block);
        }
        if (!any) {
            TextView none = ui.text(14, ui.sub, Ui.REGULAR);
            none.setText(R.string.nothing_this_month);
            none.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
            list.addView(none);
        }
        content.addView(list, params(0));
        addSource();
    }

    /** A tap on a day of the shown month: only the selection and the day card change. */
    private void selectInMonth(LocalDate day) {
        if (view != VIEW_MONTH || dayCardSlot == null || !monthStart(day).equals(monthStart(selected))) {
            selected = day;
            render();
            return;
        }
        selected = day;
        if (dateRuler != null && !dateRuler.isBusy()) {
            dateRuler.setDate(day);
            showRulerDate(day);
        }
        monthView.setSelected(day);
        dayCardSlot.removeAllViews();
        dayCardSlot.addView(dayCard(day, cacheForeign, cacheEvents, true));
    }

    private void renderWeek() {
        LocalDate start = Week.start(selected), end = start.plusDays(6);
        String[] a = CalendarData.labels(start), b = CalendarData.labels(end);
        int[] ja = Calendars.toJalali(start), jb = Calendars.toJalali(end);
        if (greg) {
            title.setText(range(start.getDayOfMonth(), start.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), start.getYear(),
                    end.getDayOfMonth(), end.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), end.getYear()));
            subtitle.setText(a[0] + " – " + b[0]);
        } else {
            title.setText(Calendars.rtl(faRange(ja[2], Calendars.JALALI_MONTHS[ja[1] - 1], ja[0], jb[2], Calendars.JALALI_MONTHS[jb[1] - 1], jb[0])));
            subtitle.setText(range(start.getDayOfMonth(), start.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), start.getYear(),
                    end.getDayOfMonth(), end.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), end.getYear()));
        }
        fill(start, end);
        Map<LocalDate, List<CalendarData.Foreign>> foreign = cacheForeign;
        Map<LocalDate, List<CalendarData.Event>> events = cacheEvents;
        for (int i = 0; i < 7; i++) content.addView(dayCard(start.plusDays(i), foreign, events, false), params(i == 0 ? 0 : 8));
        addLegend(true);
        addSource();
    }

    private void renderYear() {
        String[] names = new String[12];
        LocalDate[] firsts = new LocalDate[12];
        int[] lengths = new int[12];
        int current = -1;
        LocalDate today = today();
        if (greg) {
            int y = selected.getYear();
            title.setText(String.valueOf(y));
            int[] j1 = Calendars.toJalali(LocalDate.of(y, 1, 1)), j2 = Calendars.toJalali(LocalDate.of(y, 12, 31));
            subtitle.setText(Calendars.rtl(Calendars.fa(j1[0]) + " – " + Calendars.fa(j2[0])));
            for (int m = 0; m < 12; m++) {
                firsts[m] = LocalDate.of(y, m + 1, 1);
                lengths[m] = firsts[m].lengthOfMonth();
                names[m] = firsts[m].getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
                if (today.getYear() == y && today.getMonthValue() == m + 1) current = m;
            }
        } else {
            int y = Calendars.toJalali(selected)[0];
            title.setText(Calendars.fa(y));
            subtitle.setText(Calendars.fromJalali(y, 1, 1).getYear() + " – " + Calendars.fromJalali(y, 12, 1).getYear());
            int[] tj = Calendars.toJalali(today);
            for (int m = 0; m < 12; m++) {
                firsts[m] = Calendars.fromJalali(y, m + 1, 1);
                lengths[m] = Calendars.jalaliMonthLength(y, m + 1);
                names[m] = Calendars.JALALI_MONTHS[m];
                if (tj[0] == y && tj[1] == m + 1) current = m;
            }
        }
        YearView yv = new YearView(this, ui);
        yearView = yv;
        yearShown = greg ? selected.getYear() : Calendars.toJalali(selected)[0];
        int sel = greg ? selected.getMonthValue() - 1 : Calendars.toJalali(selected)[1] - 1;
        yv.setData(names, firsts, lengths, current, sel, occ, today, !greg);
        showMonthInYear();                     // the chosen month (the ruler's) is always in sight
        yv.setListener(new YearView.Listener() {
            @Override public void onMonth(int m) {
                LocalDate f = firsts[m];
                selected = today.getYear() == f.getYear() && monthStart(today).equals(f) ? today : f;
                view = VIEW_MONTH;
                render();
                scroll.scrollTo(0, 0);
            }

            @Override public void onMove(int direction) {
                move(direction);
            }
        });
        LinearLayout card = card();
        card.setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(4));
        card.addView(yv);
        content.addView(card, params(0));
        TextView hint = ui.text(13, ui.sub, Ui.REGULAR);
        hint.setText(R.string.year_hint);
        hint.setPadding(ui.dp(6), ui.dp(10), ui.dp(6), 0);
        content.addView(hint);
        HolidayRepo.get(this).ensure(cities, greg ? selected.getYear() : firsts[11].getYear());
    }

    /** {@link #range} in Persian digits: "۲۲ – ۲۸ آذر ۱۴۰۵". */
    private static String faRange(int d1, String m1, int y1, int d2, String m2, int y2) {
        String a = Calendars.fa(d1), b = Calendars.fa(d2);
        if (y1 != y2) return a + " " + m1 + " " + Calendars.fa(y1) + " – " + b + " " + m2 + " " + Calendars.fa(y2);
        if (!m1.equals(m2)) return a + " " + m1 + " – " + b + " " + m2 + " " + Calendars.fa(y2);
        return a + " – " + b + " " + m2 + " " + Calendars.fa(y2);
    }

    /** "22 – 28 Dec 2026", or across months / years. */
    private static String range(int d1, String m1, int y1, int d2, String m2, int y2) {
        if (y1 != y2) return d1 + " " + m1 + " " + y1 + " – " + d2 + " " + m2 + " " + y2;
        if (!m1.equals(m2)) return d1 + " " + m1 + " – " + d2 + " " + m2 + " " + y2;
        return d1 + " – " + d2 + " " + m2 + " " + y2;
    }

    private String monthName(LocalDate first) {
        if (greg) return first.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + first.getYear();
        int[] j = Calendars.toJalali(first);
        return Calendars.jalaliMonth(j[0], j[1]);
    }

    /** A day with its three dates and everything on it. */
    private View dayCard(LocalDate d, Map<LocalDate, List<CalendarData.Foreign>> foreign,
                         Map<LocalDate, List<CalendarData.Event>> events, boolean selectedCard) {
        LinearLayout card = card();
        card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        boolean now = d.equals(today());
        if (now && !selectedCard) card.setBackground(ui.outline(ui.surface, ui.accent, 20));
        boolean isRed = CalendarData.red(occ, d);
        String[] lab = CalendarData.labels(d);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView wd = ui.line(13, isRed ? red : ui.sub, Ui.MEDIUM);
        wd.setText(d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + (now ? "  ·  " + getString(R.string.today) : ""));
        top.addView(wd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView wdFa = ui.line(13, isRed ? red : ui.sub, Ui.MEDIUM);
        wdFa.setText(Week.faName(d.getDayOfWeek()));
        top.addView(wdFa);
        card.addView(top);

        TextView main = ui.text(20, isRed ? red : ui.text, Ui.MEDIUM);
        main.setText(greg ? lab[1] : lab[0]);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = ui.dp(2);
        card.addView(main, mlp);
        TextView other = ui.text(13, ui.sub, Ui.REGULAR);
        other.setText((greg ? lab[0] : lab[1]) + "  ·  " + lab[2]);
        card.addView(other);

        List<Occasions.Occasion> o = shown(occ.on(d));
        List<CalendarData.Foreign> f = CalendarData.orEmpty(foreign.get(d));
        List<CalendarData.Event> e = CalendarData.orEmpty(events.get(d));
        if (o.isEmpty() && f.isEmpty() && e.isEmpty()) {
            if (selectedCard) {
                TextView none = ui.text(14, ui.sub, Ui.REGULAR);
                none.setText(R.string.no_occasions);
                none.setPadding(0, ui.dp(8), 0, 0);
                card.addView(none);
            }
        } else {
            View div = new View(this);
            div.setBackgroundColor(ui.line);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
            dlp.topMargin = ui.dp(10);
            dlp.bottomMargin = ui.dp(4);
            card.addView(div, dlp);
            addItems(card, o, f, e);
        }
        card.setContentDescription(describe(d));
        return card;
    }

    /** Occasions (Persian, right-aligned; holidays red), other countries' holidays, then the phone's events. */
    private void addItems(LinearLayout into, List<Occasions.Occasion> o, List<CalendarData.Foreign> f, List<CalendarData.Event> e) {
        for (Occasions.Occasion x : o) {
            TextView t = ui.text(15, x.holiday && x.group == Occasions.Group.IRAN ? red : x.group == Occasions.Group.IRAN ? ui.text : ui.sub, Ui.REGULAR);
            t.setText(x.approximate ? x.title + " ≈" : x.title);
            t.setGravity(Gravity.RIGHT);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
            t.setLineSpacing(0, 1.15f);
            t.setPadding(0, ui.dp(4), 0, ui.dp(2));
            into.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        for (CalendarData.Foreign x : f) into.addView(itemRow(amber, x.country + ": " + x.name));
        for (CalendarData.Event x : e) {
            into.addView(itemRow(x.color != 0 ? (x.color | 0xFF000000) : ui.accent,
                    (x.allDay ? getString(R.string.all_day) : CalendarData.time(x.begin, h24)) + "   " + x.title));
        }
    }

    private View itemRow(int dot, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(5), 0, ui.dp(3));
        View d = new View(this);
        d.setBackground(ui.round(dot, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8));
        lp.rightMargin = ui.dp(10);
        row.addView(d, lp);
        TextView t = ui.text(14, ui.text, Ui.REGULAR);
        t.setText(text);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    /** What a screen reader says for a day of the month grid: dates, today, holiday, then what is on it. */
    private String spokenDay(LocalDate d, List<Occasions.Occasion> o, List<CalendarData.Foreign> f, List<CalendarData.Event> e) {
        StringBuilder sb = new StringBuilder(describe(d));
        if (d.equals(today())) sb.append(", ").append(getString(R.string.today));
        for (Occasions.Occasion x : o) sb.append(". ").append(x.title);
        for (CalendarData.Foreign x : f) sb.append(". ").append(x.country).append(": ").append(x.name);
        for (CalendarData.Event x : e) sb.append(". ").append(x.allDay ? getString(R.string.all_day) : CalendarData.time(x.begin, h24)).append(" ").append(x.title);
        return sb.toString();
    }

    private String describe(LocalDate d) {
        String[] lab = CalendarData.labels(d);
        StringBuilder sb = new StringBuilder(d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH))
                .append(", ").append(lab[0]).append(", ").append(lab[1]).append(", ").append(lab[2]);
        if (CalendarData.red(occ, d)) sb.append(", ").append(getString(R.string.holiday_or_friday));
        return sb.toString();
    }

    /** Iran's occasions always; international days and ancient festivals when chosen. */
    private List<Occasions.Occasion> shown(List<Occasions.Occasion> all) {
        if (all.isEmpty()) return all;
        boolean w = store.calWorld(), a = store.calAncient();
        if (w && a) return all;
        List<Occasions.Occasion> out = new ArrayList<>();
        for (Occasions.Occasion o : all) {
            if (o.group == Occasions.Group.WORLD && !w) continue;
            if (o.group == Occasions.Group.ANCIENT && !a) continue;
            out.add(o);
        }
        return out;
    }

    private void dropCache() {
        cacheFrom = null;
    }

    private void fill(LocalDate from, LocalDate to) {
        if (from.equals(cacheFrom) && to.equals(cacheTo)) return;
        cacheForeign = foreign(from, to);
        cacheEvents = events(from, to);
        cacheFrom = from;
        cacheTo = to;
    }

    private Map<LocalDate, List<CalendarData.Foreign>> foreign(LocalDate from, LocalDate to) {
        if (from.getYear() != today().getYear() || to.getYear() != today().getYear()) {
            for (int y = from.getYear(); y <= to.getYear(); y++) HolidayRepo.get(this).ensure(cities, y);
        }
        return CalendarData.foreign(this, cities, store.calHiddenCountries(), from, to);
    }

    private Map<LocalDate, List<CalendarData.Event>> events(LocalDate from, LocalDate to) {
        if (!store.calPhone()) return Collections.emptyMap();
        return CalendarData.events(this, from, to);
    }

    /** What the colours and dots mean (right under the month grid). */
    private void addLegend(boolean spaced) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(ui.dp(6), ui.dp(spaced ? 14 : 10), 0, 0);
        int[] colors = {red, ui.sub, amber, ui.accent};
        int[] names = {R.string.legend_holiday, R.string.legend_occasion, R.string.legend_foreign, R.string.legend_event};
        for (int i = 0; i < 4; i++) {
            if (i == 2 && CalendarData.countries(cities).isEmpty()) continue;
            if (i == 3 && !store.calPhone()) continue;
            View dot = new View(this);
            dot.setBackground(ui.round(colors[i], 4));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8));
            dlp.rightMargin = ui.dp(5);
            l.addView(dot, dlp);
            TextView t = ui.line(12, ui.sub, Ui.REGULAR);
            t.setText(names[i]);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.rightMargin = ui.dp(14);
            l.addView(t, tlp);
        }
        content.addView(l);
    }

    private void addSource() {
        TextView src = ui.text(11, ui.sub, Ui.REGULAR);
        src.setText(R.string.calendar_source);
        src.setPadding(ui.dp(6), ui.dp(10), ui.dp(6), 0);
        content.addView(src);
    }

    // ------------------------------------------------------------------ phone events

    private void addPhoneHint() {
        if (store.calPhone() || store.calPhoneHintClosed()) return;
        LinearLayout card = card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(16), ui.dp(6), ui.dp(4), ui.dp(6));
        TextView t = ui.text(14, ui.text, Ui.REGULAR);
        t.setText(R.string.phone_events_hint);
        card.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView show = ui.pill(getString(R.string.show), true);
        show.setOnClickListener(v -> setPhoneEvents(true));
        card.addView(show);
        ImageButton close = ui.iconButton(Icons.Kind.CLOSE, ui.sub, getString(R.string.close));
        close.setOnClickListener(v -> {
            store.setCalPhoneHintClosed(true);
            Toast.makeText(this, R.string.phone_events_hint_closed, Toast.LENGTH_LONG).show();
            render();
        });
        card.addView(close, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        content.addView(card, params(0));
        View gap = new View(this);
        content.addView(gap, new LinearLayout.LayoutParams(1, ui.dp(10)));
    }

    private void setPhoneEvents(boolean on) {
        if (on && !CalendarData.canReadEvents(this)) {
            requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, REQ_CALENDAR);
            return;
        }
        store.setCalPhone(on);
        dropCache();
        render();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_CALENDAR) return;
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        store.setCalPhone(ok);
        dropCache();
        if (!ok) Toast.makeText(this, R.string.calendar_permission_denied, Toast.LENGTH_LONG).show();
        render();
    }

    // ------------------------------------------------------------------ options

    private void options(View anchor) {
        PopupMenu m = new PopupMenu(new android.view.ContextThemeWrapper(this, ui.dark ? android.R.style.Theme_Material : android.R.style.Theme_Material_Light), anchor);
        Menu menu = m.getMenu();
        menu.add(0, 1, 0, R.string.gregorian_months).setCheckable(true).setChecked(greg);
        android.view.SubMenu week = menu.addSubMenu(0, 5, 1, R.string.week_starts_on);
        java.time.DayOfWeek[] starts = {java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY, java.time.DayOfWeek.MONDAY};
        for (int i = 0; i < starts.length; i++) {
            week.add(1, 50 + i, i, starts[i].getDisplayName(TextStyle.FULL, Locale.ENGLISH)).setChecked(starts[i] == store.calWeekStart());
        }
        week.setGroupCheckable(1, true, true);
        menu.add(0, 2, 1, R.string.international_days).setCheckable(true).setChecked(store.calWorld());
        menu.add(0, 3, 2, R.string.ancient_festivals).setCheckable(true).setChecked(store.calAncient());
        menu.add(0, 4, 3, R.string.phone_events).setCheckable(true).setChecked(store.calPhone() && CalendarData.canReadEvents(this));
        if (!store.calPhone()) {
            menu.add(0, 6, 4, R.string.phone_events_tip).setCheckable(true).setChecked(!store.calPhoneHintClosed());
        }
        final List<City> countries = CalendarData.countries(cities);
        Set<String> hidden = store.calHiddenCountries();
        for (int i = 0; i < countries.size(); i++) {
            City c = countries.get(i);
            menu.add(0, 100 + i, 10 + i, getString(R.string.holidays_in, c.countryName())).setCheckable(true)
                    .setChecked(!hidden.contains(c.countryCode));
        }
        m.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                greg = !greg;
                store.setCalGregorian(greg);
                CalendarWidget.updateAll(this);
            } else if (id == 2) {
                store.setCalWorld(!store.calWorld());
            } else if (id == 3) {
                store.setCalAncient(!store.calAncient());
            } else if (id == 5) {
                return false;                      // opens the list of days
            } else if (id == 6) {
                store.setCalPhoneHintClosed(!store.calPhoneHintClosed());
                render();
                if (!store.calPhoneHintClosed()) scroll.scrollTo(0, 0);
                return true;
            } else if (id >= 50 && id < 53) {
                store.setCalWeekStart(starts[id - 50]);
                Week.use(starts[id - 50]);
                CalendarWidget.updateAll(this);
            } else if (id == 4) {
                setPhoneEvents(!(store.calPhone() && CalendarData.canReadEvents(this)));
                return true;
            } else if (id >= 100) {
                City c = countries.get(id - 100);
                store.setCalCountryShown(c.countryCode, store.calHiddenCountries().contains(c.countryCode));
            }
            dropCache();
            render();
            return true;
        });
        m.show();
    }

    // ------------------------------------------------------------------ date converter

    /** Enter a Persian, Gregorian or Hijri date; see the other two and the weekday; open that day. */
    private void convertDialog() {
        convertDialog(null);
    }

    /** {@code was}: calendar and date shown before a rotation. */
    private void convertDialog(Bundle was) {
        final int[] cal = {was != null ? Math.max(0, Math.min(2, was.getInt("cal"))) : greg ? 1 : 0};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        final LinearLayout kinds = new LinearLayout(this);
        int[] names = {R.string.persian, R.string.gregorian, R.string.hijri};
        box.addView(kinds);
        LinearLayout pickers = new LinearLayout(this);
        pickers.setGravity(Gravity.CENTER);
        final NumberPicker day = new NumberPicker(this), month = new NumberPicker(this), year = new NumberPicker(this);
        for (NumberPicker p : new NumberPicker[]{day, month, year}) {
            p.setWrapSelectorWheel(false);
            p.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, p == month ? 1.6f : 1);
            lp.leftMargin = ui.dp(4);
            pickers.addView(p, lp);
        }
        box.addView(pickers);
        final TextView result = ui.text(15, ui.text, Ui.REGULAR);
        result.setLineSpacing(0, 1.25f);
        result.setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(4));
        box.addView(result);
        LocalDate start = selected;
        if (was != null) {
            try {
                start = LocalDate.parse(was.getString("date", ""));
            } catch (RuntimeException ignored) {
                // keep the selected day
            }
        }
        final LocalDate[] current = {start};

        final Runnable show = () -> {
            LocalDate d = pickedDate(cal[0], year.getValue(), month.getValue(), day.getValue());
            current[0] = d;
            String[] lab = CalendarData.labels(d);
            result.setText(d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "  ·  " + Week.faName(d.getDayOfWeek())
                    + "\n" + lab[0] + "\n" + lab[1] + "\n" + lab[2]);
        };
        final Runnable setup = () -> {
            LocalDate d = current[0];
            String[] months;
            int y, m, dd, len;
            if (cal[0] == 0) {
                int[] j = Calendars.toJalali(d);
                y = j[0];
                m = j[1];
                dd = j[2];
                months = Calendars.JALALI_MONTHS;
                len = Calendars.jalaliMonthLength(y, m);
                year.setDisplayedValues(null);           // before the range changes (the list must match it)
                year.setMinValue(1200);
                year.setMaxValue(1600);
            } else if (cal[0] == 1) {
                y = d.getYear();
                m = d.getMonthValue();
                dd = d.getDayOfMonth();
                months = new String[12];
                for (int i = 0; i < 12; i++) months[i] = java.time.Month.of(i + 1).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
                len = d.lengthOfMonth();
                year.setDisplayedValues(null);
                year.setMinValue(1821);
                year.setMaxValue(2221);
            } else {
                int[] h = Calendars.toHijri(d);
                y = h[0];
                m = h[1];
                dd = h[2];
                months = Calendars.HIJRI_MONTHS;
                len = Calendars.hijriMonthLength(y, m);
                year.setDisplayedValues(null);
                year.setMinValue(1240);
                year.setMaxValue(1650);
            }
            year.setDisplayedValues(cal[0] == 1 ? null : faNumbers(year.getMinValue(), year.getMaxValue()));
            year.setValue(Math.max(year.getMinValue(), Math.min(year.getMaxValue(), y)));
            month.setDisplayedValues(null);
            month.setMinValue(1);
            month.setMaxValue(12);
            month.setDisplayedValues(months);
            month.setValue(m);
            setDays(day, len, cal[0] != 1);
            day.setValue(Math.min(dd, len));
            // Before Android 10 changing the range turns wrapping back on (1600 would wrap to 1200).
            for (NumberPicker p : new NumberPicker[]{day, month, year}) p.setWrapSelectorWheel(false);
            for (int i = 0; i < kinds.getChildCount(); i++) {
                TextView b = (TextView) kinds.getChildAt(i);
                boolean on = i == cal[0];
                b.setTextColor(on ? ui.onAccent : ui.accent);
                b.setBackground(ui.ripple(ui.round(on ? ui.accent : ui.accentSoft, 20), 20));
            }
            show.run();
        };
        NumberPicker.OnValueChangeListener changed = (p, o, n) -> {
            int len = monthLen(cal[0], year.getValue(), month.getValue());
            if (day.getMaxValue() != len) {
                int v = Math.min(day.getValue(), len);
                setDays(day, len, cal[0] != 1);
                day.setValue(v);
                day.setWrapSelectorWheel(false);
            }
            show.run();
        };
        day.setOnValueChangedListener(changed);
        month.setOnValueChangedListener(changed);
        year.setOnValueChangedListener(changed);
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView b = ui.pill(getString(names[i]), false);
            b.setOnClickListener(v -> {
                cal[0] = k;
                setup.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(38), 1);
            if (i > 0) lp.leftMargin = ui.dp(6);
            kinds.addView(b, lp);
        }
        setup.run();
        AlertDialog dlgBox = new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.convert_date)
                .setView(box)
                .setPositiveButton(R.string.go_to_date, (dlg, w) -> {
                    selected = current[0];
                    if (view == VIEW_YEAR) view = VIEW_MONTH;
                    render();
                    scroll.scrollTo(0, 0);
                })
                .setNegativeButton(R.string.close, null)
                .show();
        dialogs.track(dlgBox, () -> {
            Bundle st = DialogKeeper.of("convert");
            st.putInt("cal", cal[0]);
            st.putString("date", current[0].toString());
            return st;
        });
    }

    /** Day picker 1…len, in Persian digits for the Persian and Hijri calendars. */
    private static void setDays(NumberPicker day, int len, boolean persian) {
        day.setDisplayedValues(null);
        day.setMinValue(1);
        day.setMaxValue(len);
        day.setDisplayedValues(persian ? faNumbers(1, len) : null);
    }

    private static String[] faNumbers(int from, int to) {
        String[] out = new String[to - from + 1];
        for (int i = 0; i < out.length; i++) out[i] = Calendars.fa(from + i);
        return out;
    }

    private static int monthLen(int cal, int y, int m) {
        if (cal == 0) return Calendars.jalaliMonthLength(y, m);
        if (cal == 1) return java.time.YearMonth.of(y, m).lengthOfMonth();
        return Calendars.hijriMonthLength(y, m);
    }

    private static LocalDate pickedDate(int cal, int y, int m, int d) {
        if (cal == 0) return Calendars.fromJalali(y, m, Math.min(d, Calendars.jalaliMonthLength(y, m)));
        if (cal == 1) return LocalDate.of(y, m, Math.min(d, java.time.YearMonth.of(y, m).lengthOfMonth()));
        LocalDate r = Calendars.fromHijri(y, m, Math.min(d, Calendars.hijriMonthLength(y, m)), new boolean[1]);
        return r != null ? r : LocalDate.now();
    }

    // ------------------------------------------------------------------ small helpers

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(ui.card(20));
        return c;
    }

    private TextView section(int res) {
        TextView t = ui.line(13, ui.accent, Ui.MEDIUM);
        t.setText(res);
        t.setPadding(ui.dp(6), ui.dp(18), 0, ui.dp(8));
        return t;
    }

    private LinearLayout.LayoutParams params(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(topDp);
        return lp;
    }

    /** Opens the calendar on a day (from the main screen or the widget). */
    static Intent open(android.content.Context c, LocalDate d) {
        Intent i = new Intent(c, CalendarActivity.class);
        if (d != null) i.putExtra(EXTRA_DATE, d.toString());
        return i;
    }
}
