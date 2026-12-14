package io.github.samaliyan.timeatlas;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Month calendar widget: the current Persian (or Gregorian, as chosen in the calendar) month, Saturday first,
 * each day with the other calendar's number below it; Fridays and Iran's holidays red; today ringed; today's
 * occasions underneath. Redrawn just after midnight and when the calendar settings change.
 */
public final class CalendarWidget extends AppWidgetProvider {
    // Listed in full (not looked up by name): the release build shrinks the R class.
    private static final int[] CELLS = {
            R.id.cal_c0, R.id.cal_c1, R.id.cal_c2, R.id.cal_c3, R.id.cal_c4, R.id.cal_c5, R.id.cal_c6, R.id.cal_c7,
            R.id.cal_c8, R.id.cal_c9, R.id.cal_c10, R.id.cal_c11, R.id.cal_c12, R.id.cal_c13, R.id.cal_c14, R.id.cal_c15,
            R.id.cal_c16, R.id.cal_c17, R.id.cal_c18, R.id.cal_c19, R.id.cal_c20, R.id.cal_c21, R.id.cal_c22,
            R.id.cal_c23, R.id.cal_c24, R.id.cal_c25, R.id.cal_c26, R.id.cal_c27, R.id.cal_c28, R.id.cal_c29,
            R.id.cal_c30, R.id.cal_c31, R.id.cal_c32, R.id.cal_c33, R.id.cal_c34, R.id.cal_c35, R.id.cal_c36,
            R.id.cal_c37, R.id.cal_c38, R.id.cal_c39, R.id.cal_c40, R.id.cal_c41
    };
    private static final int[] HEADS = {R.id.cal_h0, R.id.cal_h1, R.id.cal_h2, R.id.cal_h3, R.id.cal_h4, R.id.cal_h5, R.id.cal_h6};
    private static final int[] ROWS = {R.id.cal_r0, R.id.cal_r1, R.id.cal_r2, R.id.cal_r3, R.id.cal_r4, R.id.cal_r5};

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) update(c, m, id);
        Reminders.scheduleNewDay(c);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        update(c, m, id);
    }

    static boolean hasWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        return m != null && m.getAppWidgetIds(new ComponentName(c, CalendarWidget.class)).length > 0;
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        for (int id : m.getAppWidgetIds(new ComponentName(c, CalendarWidget.class))) update(c, m, id);
        Reminders.scheduleNewDay(c);
    }

    /** After an app update: build the widgets from scratch, so nothing from the old version stays. */
    static void rebuildAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        for (int id : m.getAppWidgetIds(new ComponentName(c, CalendarWidget.class))) {
            try {
                m.updateAppWidget(id, new RemoteViews(c.getPackageName(), R.layout.widget_loading));
            } catch (RuntimeException ignored) {
                // the real update below still runs
            }
            update(c, m, id);
        }
    }

    private static void update(Context c, AppWidgetManager m, int id) {
        try {
            m.updateAppWidget(id, build(c));
        } catch (RuntimeException e) {
            // a launcher that rejects an update must not crash the app
        }
    }

    static RemoteViews build(Context c) {
        Store s = new Store(c);
        boolean greg = s.calGregorian();
        Week.use(s.calWeekStart());
        Occasions occ = CalendarData.occasions(c);
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        LocalDate first;
        int len;
        String title;
        if (greg) {
            first = today.withDayOfMonth(1);
            len = today.lengthOfMonth();
            title = today.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + today.getYear();
        } else {
            int[] j = Calendars.toJalali(today);
            first = Calendars.fromJalali(j[0], j[1], 1);
            len = Calendars.jalaliMonthLength(j[0], j[1]);
            title = Calendars.jalaliMonth(j[0], j[1]);
        }
        LocalDate last = first.plusDays(len - 1);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_calendar);
        v.setTextViewText(R.id.cal_title, title);
        v.setTextViewText(R.id.cal_sub, Calendars.otherMonths(first, last, greg).split("  ·  ")[0]);
        for (int i = 0; i < 7; i++) {
            java.time.DayOfWeek wd = Week.dayAt(i);
            boolean fri = wd == java.time.DayOfWeek.FRIDAY;
            String name = Week.enShort(wd);
            if (Build.VERSION.SDK_INT >= 31) {
                v.setTextViewText(HEADS[i], name);
                v.setColorStateList(HEADS[i], "setTextColor", fri ? R.color.widget_red : R.color.widget_sub);
            } else {
                v.setTextViewText(HEADS[i], fri ? red(name) : name);
            }
        }
        int start = Week.column(first);
        int rowsNeeded = (start + len + 6) / 7;
        for (int r = 0; r < 6; r++) v.setViewVisibility(ROWS[r], r < rowsNeeded ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 42; i++) {
            int d = i - start;
            if (d < 0 || d >= len) {
                v.setTextViewText(CELLS[i], "");
                v.setInt(CELLS[i], "setBackgroundResource", 0);
                v.setContentDescription(CELLS[i], null);
                continue;
            }
            LocalDate date = first.plusDays(d);
            int jd = Calendars.toJalali(date)[2];
            String a = greg ? String.valueOf(date.getDayOfMonth()) : Calendars.fa(jd), b = greg ? Calendars.fa(jd) : String.valueOf(date.getDayOfMonth());
            SpannableStringBuilder sb = new SpannableStringBuilder(a).append('\n');
            int k = sb.length();
            sb.append(b);
            sb.setSpan(new RelativeSizeSpan(0.62f), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            boolean isRed = CalendarData.red(occ, date);
            if (Build.VERSION.SDK_INT >= 31) {
                v.setTextViewText(CELLS[i], sb);
                v.setColorStateList(CELLS[i], "setTextColor", isRed ? R.color.widget_red : R.color.widget_text);
            } else {
                v.setTextViewText(CELLS[i], isRed ? red(sb) : sb);
            }
            v.setInt(CELLS[i], "setBackgroundResource", date.equals(today) ? R.drawable.cal_today_bg : 0);
            v.setContentDescription(CELLS[i], CalendarData.labels(date)[0] + ", " + CalendarData.labels(date)[1]);
        }
        // Today's official occasions (Iran's), in Persian.
        List<String> titles = new ArrayList<>();
        // One per line, without the year notes in brackets, so a title is not broken in the middle.
        for (Occasions.Occasion o : occ.on(today)) {
            if (o.group == Occasions.Group.IRAN) titles.add(o.title.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim());
        }
        v.setViewVisibility(R.id.cal_today, titles.isEmpty() ? View.GONE : View.VISIBLE);
        v.setTextViewText(R.id.cal_today, String.join("\n", titles));
        PendingIntent pi = PendingIntent.getActivity(c, 3, CalendarActivity.open(c, null)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(android.R.id.background, pi);
        return v;
    }

    /**
     * Before Android 12 a widget cannot take a colour resource from code. So the text keeps the colour of
     * the layout (which follows dark mode by itself) and only red days get a fixed red that reads on both.
     */
    private static CharSequence red(CharSequence text) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFE5483D), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

}
