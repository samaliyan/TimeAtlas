package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import java.time.LocalDate;

/**
 * Twelve small months of a Persian or Gregorian year; under each name the other calendar's months it covers
 * ("Mar – Apr" under فروردین, "اسفند – فروردین" under March). Fridays and Iran's holidays red; tap a month to open it.
 */
final class YearView extends View {
    interface Listener {
        void onMonth(int index);

        void onMove(int direction);
    }

    private final Ui ui;
    private final float dp, fs;
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int red;
    private static final float OTHER = 13;     // height of the other calendar's months line (dp)
    private String[] names, others;
    private LocalDate[] firsts;
    private int[] lengths;
    private int currentMonth = -1, selectedMonth = -1;
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Occasions occ;
    private LocalDate today;
    private Listener listener;
    private float downX, downY;

    YearView(Context c, Ui ui) {
        super(c);
        this.ui = ui;
        dp = c.getResources().getDisplayMetrics().density;
        fs = Math.max(1f, Math.min(c.getResources().getConfiguration().fontScale, 1.2f));
        title.setTextSize(14 * dp * fs);
        title.setTypeface(Ui.MEDIUM);
        num.setTextAlign(Paint.Align.CENTER);
        num.setTextSize(10.5f * dp * fs);
        head.setTextAlign(Paint.Align.CENTER);
        head.setTextSize(9.5f * dp * fs);
        red = ui.dark ? 0xFFFF7A72 : 0xFFD93025;
        a11y = new VirtualNodes(this, new VirtualNodes.Items() {
            @Override public int count() {
                return names == null ? 0 : 12;
            }

            @Override public void bounds(int m, android.graphics.Rect out) {
                float bw = getWidth() / 3f, bh = blockH();
                out.set((int) ((m % 3) * bw), (int) ((m / 3) * bh), (int) ((m % 3 + 1) * bw), (int) ((m / 3 + 1) * bh));
            }

            @Override public CharSequence label(int m) {
                int holidays = 0;
                for (int d = 0; d < lengths[m]; d++) if (occ.isIranHoliday(firsts[m].plusDays(d))) holidays++;
                return names[m] + ", " + others[m] + (holidays > 0 ? ", " + c.getResources().getQuantityString(R.plurals.holidays_count, holidays, holidays) : "");
            }

            @Override public boolean selected(int m) {
                return m == selectedMonth;
            }

            @Override public boolean click(int m) {
                if (listener == null) return false;
                listener.onMonth(m);
                return true;
            }

            @Override public boolean scroll(int direction) {
                if (listener == null) return false;
                listener.onMove(direction);
                return true;
            }
        });
    }

    private final VirtualNodes a11y;

    @Override public android.view.accessibility.AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return a11y;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent e) {
        return a11y.onHover(e) || super.dispatchHoverEvent(e);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** names[12], first day of each month, its length; {@code current} = this month's index or -1. */
    private boolean persian;

    /** {@code persian}: Persian months (names right-aligned, Persian digits). */
    void setData(String[] names, LocalDate[] firsts, int[] lengths, int current, int selected, Occasions occ, LocalDate today, boolean persian) {
        this.persian = persian;
        this.names = names;
        this.firsts = firsts;
        others = new String[12];
        for (int m = 0; m < 12; m++) {
            others[m] = Calendars.monthOtherShort(Calendars.monthIndex(firsts[m], !persian), !persian)
                    .replace("\u2067", "").replace("\u2069", "");
        }
        this.lengths = lengths;
        this.currentMonth = current;
        this.selectedMonth = selected;
        this.occ = occ;
        this.today = today;
        requestLayout();
        invalidate();
        a11y.invalidate();
    }

    /** The chosen month (0–11), or -1: its block is filled and framed, so the ruler's month is easy to find. */
    void setSelected(int m) {
        if (m == selectedMonth) return;
        selectedMonth = m;
        invalidate();
        a11y.invalidate();
    }

    /** Top and bottom of a month's block, in this view's pixels. */
    int blockTop(int m) {
        return (int) ((m / 3) * blockH());
    }

    int blockBottom(int m) {
        return (int) ((m / 3 + 1) * blockH());
    }

    private float blockH() {
        float cell = (getWidth() / 3f - 8 * dp) / 7f;
        return 26 * dp * fs + OTHER * dp * fs + 14 * dp * fs + 6 * cell * 0.95f + 12 * dp;
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        float cell = (width / 3f - 8 * dp) / 7f;
        setMeasuredDimension(width, (int) (4 * (26 * dp * fs + OTHER * dp * fs + 14 * dp * fs + 6 * cell * 0.95f + 12 * dp)));
    }

    @Override protected void onDraw(Canvas c) {
        if (names == null) return;
        float bw = getWidth() / 3f, bh = blockH(), cell = (bw - 8 * dp) / 7f, rowH = cell * 0.95f;
        for (int m = 0; m < 12; m++) {
            float x0 = (m % 3) * bw + 4 * dp, y0 = (m / 3) * bh;
            if (m == selectedMonth) {
                fill.setColor(ui.accentSoft);
                c.drawRoundRect(x0 - 2 * dp, y0 + 2 * dp, x0 + bw - 6 * dp, y0 + bh - 4 * dp, 12 * dp, 12 * dp, fill);
                frame.setStyle(Paint.Style.STROKE);
                frame.setStrokeWidth(2 * dp);
                frame.setColor(ui.accent);
                c.drawRoundRect(x0 - 1 * dp, y0 + 3 * dp, x0 + bw - 7 * dp, y0 + bh - 5 * dp, 11 * dp, 11 * dp, frame);
            }
            title.setColor(m == selectedMonth || m == currentMonth ? ui.accent : ui.text);
            head.setColor(ui.sub);
            if (persian) {
                title.setTextAlign(Paint.Align.RIGHT);
                c.drawText(names[m], x0 + cell * 7 - 4 * dp, y0 + 20 * dp * fs, title);
                head.setTextAlign(Paint.Align.RIGHT);
                c.drawText(others[m], x0 + cell * 7 - 4 * dp, y0 + 33 * dp * fs, head);
            } else {
                title.setTextAlign(Paint.Align.LEFT);
                c.drawText(names[m], x0 + 4 * dp, y0 + 20 * dp * fs, title);
                head.setTextAlign(Paint.Align.LEFT);
                c.drawText(others[m], x0 + 4 * dp, y0 + 33 * dp * fs, head);
            }
            head.setTextAlign(Paint.Align.CENTER);
            y0 += OTHER * dp * fs;
            for (int i = 0; i < 7; i++) {
                java.time.DayOfWeek wd = Week.dayAt(i);
                head.setColor(wd == java.time.DayOfWeek.FRIDAY ? red : ui.sub);
                c.drawText(Week.enShort(wd).substring(0, 1), x0 + cell * i + cell / 2, y0 + 36 * dp * fs, head);
            }
            int start = Week.column(firsts[m]);
            for (int d = 0; d < lengths[m]; d++) {
                LocalDate date = firsts[m].plusDays(d);
                int pos = start + d;
                float cx = x0 + cell * (pos % 7) + cell / 2, cy = y0 + 40 * dp * fs + (pos / 7) * rowH + rowH * 0.7f;
                boolean now = date.equals(today);
                if (now) {
                    fill.setColor(ui.accent);
                    c.drawCircle(cx, cy - 3.3f * dp, cell * 0.42f, fill);
                }
                num.setColor(now ? ui.onAccent : CalendarData.red(occ, date) ? red : ui.text);
                c.drawText(persian ? Calendars.fa(d + 1) : String.valueOf(d + 1), cx, cy, num);
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")   // months can also be reached with the arrows in month view
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(e.getX() - downX) < 20 * dp && Math.abs(e.getY() - downY) < 20 * dp) {
            int col = (int) (e.getX() / (getWidth() / 3f)), row = (int) (e.getY() / blockH());
            int m = row * 3 + Math.max(0, Math.min(2, col));
            if (m >= 0 && m < 12 && listener != null) listener.onMonth(m);
            performClick();
        }
        return e.getActionMasked() != MotionEvent.ACTION_MOVE || Math.abs(e.getX() - downX) < 20 * dp;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
