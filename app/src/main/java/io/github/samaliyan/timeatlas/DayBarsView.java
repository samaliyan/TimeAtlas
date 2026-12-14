package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Meeting planner bars: one bar per city across the same day, coloured by what the city is doing
 * (at work, free, asleep, day off). The shared working window is highlighted; a vertical line marks
 * the chosen time. Tap a city's name to edit its working hours; tap or drag on the bars to pick a time.
 */
final class DayBarsView extends View {

    interface Listener {
        void onTimePicked(long epochMillis);

        void onCityClicked(int index);
    }

    static final class Line {
        final String name;
        final ZoneId zone;
        final Planner.WorkWeek week;
        final Set<LocalDate> holidays;

        Line(String name, ZoneId zone, Planner.WorkWeek week, Set<LocalDate> holidays) {
            this.name = name;
            this.zone = zone;
            this.week = week;
            this.holidays = holidays;
        }
    }

    private static final long Q = 15 * 60_000L;

    private final Ui ui;
    private final float dp, fs;
    private final int touchSlop;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG), info = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int colWork, colFree, colNight, colOff;

    private final List<Line> lines = new ArrayList<>();
    private List<Planner.Window> overlap = new ArrayList<>();
    private Planner.Window best;
    private long from, to, selected = -1;
    private ZoneId axisZone = ZoneId.systemDefault();
    private boolean h24 = true;
    private Listener listener;

    private float downX, downY;
    private boolean dragging;
    private int downLabel = -1;

    DayBarsView(Context c, Ui ui) {
        super(c);
        this.ui = ui;
        dp = c.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        fs = Math.max(1f, Math.min(c.getResources().getConfiguration().fontScale, 1.3f));
        name.setTextSize(15 * dp * fs);
        name.setTypeface(Ui.MEDIUM);
        name.setColor(ui.text);
        info.setTextSize(13 * dp * fs);
        info.setTypeface(Ui.REGULAR);
        info.setColor(ui.sub);
        axis.setTextSize(11 * dp * fs);
        axis.setColor(ui.sub);
        axis.setTextAlign(Paint.Align.CENTER);
        colWork = ui.accent;
        colFree = ui.dark ? 0xFF2E4A73 : 0xFFB9CDF7;
        colNight = ui.dark ? 0xFF1F242C : 0xFFE4E8EE;
        colOff = ui.dark ? 0xFF5C4A22 : 0xFFF6D9A0;
        setFocusable(true);
        a11y = new VirtualNodes(this, new VirtualNodes.Items() {
            @Override public int count() {
                return lines.size();
            }

            @Override public void bounds(int i, android.graphics.Rect out) {
                float y0 = top() + i * rowH();
                out.set(0, (int) y0, getWidth(), (int) (y0 + rowH()));
            }

            @Override public CharSequence label(int i) {
                return lineText(lines.get(i)) + ". " + getContext().getString(R.string.planner_city_hint);
            }

            @Override public boolean selected(int i) {
                return false;
            }

            @Override public boolean click(int i) {
                if (listener == null) return false;
                listener.onCityClicked(i);
                return true;
            }

            @Override public boolean scroll(int direction) {
                if (to <= from) return false;
                long base = selected >= 0 ? selected : from;
                long next = Math.max(from, Math.min(to - Q, base + direction * Q));
                if (next == selected) return false;
                selected = next;
                invalidate();
                if (listener != null) listener.onTimePicked(next);
                announceForAccessibility(describeText());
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

    /** "London 07:15, Free" at the chosen time. */
    private String lineText(Line l) {
        if (selected < 0) return l.name;
        ZonedDateTime z = Instant.ofEpochMilli(selected).atZone(l.zone);
        return l.name + " " + TimeMath.time(z, h24) + ", " + stateName(Planner.state(l.zone, l.week, l.holidays, selected));
    }

    private String describeText() {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) sb.append(lineText(l)).append(". ");
        return sb.toString().trim();
    }

    void setListener(Listener l) {
        listener = l;
    }

    int colorFor(Planner.State s) {
        switch (s) {
            case WORK: return colWork;
            case AWAKE: return colFree;
            case OFF: return colOff;
            default: return colNight;
        }
    }

    /** Day to show [from, to) in the axis city's clock, its cities, and the planner results. */
    void setData(long from, long to, ZoneId axisZone, boolean h24, List<Line> list,
                 List<Planner.Window> overlap, Planner.Window best) {
        this.from = from;
        this.to = to;
        this.axisZone = axisZone;
        this.h24 = h24;
        lines.clear();
        lines.addAll(list);
        this.overlap = overlap;
        this.best = best;
        requestLayout();
        invalidate();
    }

    void setSelected(long ms) {
        selected = ms;
        describe();
        invalidate();
    }

    /** Screen readers: each city is its own item with its time and state at the chosen moment. */
    private void describe() {
        a11y.invalidate();
    }

    /** Height of a city's name line above its bar. */
    private float labelH() {
        return 26 * dp * fs;
    }

    private float rowH() {
        return labelH() + 36 * dp;
    }

    private float top() {
        return 22 * dp;           // hour labels above the bars
    }

    private float pad() {
        return 4 * dp;
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = (int) (top() + rowH() * lines.size() + 4 * dp);
        setMeasuredDimension(w, h);
    }

    private float xOf(long ms) {
        float w = getWidth() - 2 * pad();
        return pad() + w * (ms - from) / (float) (to - from);
    }

    private long msOf(float x) {
        float w = getWidth() - 2 * pad();
        long ms = from + (long) ((x - pad()) / w * (to - from)) + Q / 2;     // nearest quarter hour
        ms = Math.max(from, Math.min(to - Q, ms));
        return Planner.quarter(ms);
    }

    @Override protected void onDraw(Canvas c) {
        if (to <= from || lines.isEmpty()) return;
        float barH = 20 * dp, radius = 6 * dp;

        // Hour labels of the axis city (every 3 hours; 0 and 24 skipped to stay inside the view).
        for (long t = from; t < to; t += Q) {
            ZonedDateTime z = Instant.ofEpochMilli(t).atZone(axisZone);
            if (z.getMinute() != 0 || z.getHour() % 3 != 0 || t == from) continue;
            String label = h24 ? String.valueOf(z.getHour()) : TimeMath.hourLabel(z, false).replace(" ", "").toLowerCase(java.util.Locale.ROOT);
            c.drawText(label, xOf(t), 14 * dp, axis);
        }

        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            float y0 = top() + i * rowH();
            // name on the left, local time and state at the selection on the right
            float textY = y0 + 16 * dp * fs;
            String right = "";
            if (selected >= 0) {
                ZonedDateTime z = Instant.ofEpochMilli(selected).atZone(l.zone);
                Planner.State st = Planner.state(l.zone, l.week, l.holidays, selected);
                int shift = TimeMath.dayShift(Instant.ofEpochMilli(selected).atZone(axisZone).toLocalDate(), z.toLocalDate());
                right = TimeMath.time(z, h24) + (shift != 0 ? " " + TimeMath.dayShiftLabel(shift) : "") + "  ·  " + stateName(st);
            }
            float rightW = info.measureText(right);
            float nameMax = getWidth() - 2 * pad() - rightW - 12 * dp;
            CharSequence n = TextUtils.ellipsize(l.name, new android.text.TextPaint(name), Math.max(40 * dp, nameMax), TextUtils.TruncateAt.END);
            c.drawText(n, 0, n.length(), pad(), textY, name);
            c.drawText(right, getWidth() - pad() - rightW, textY, info);

            // the bar: one segment per run of equal state
            float by = y0 + labelH();
            r.set(pad(), by, getWidth() - pad(), by + barH);
            int save = c.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            long runStart = from;
            Planner.State runState = Planner.state(l.zone, l.week, l.holidays, from);
            for (long t = from + Q; t <= to; t += Q) {
                Planner.State s = t < to ? Planner.state(l.zone, l.week, l.holidays, t) : null;
                if (s != runState) {
                    fill.setColor(colorFor(runState));
                    c.drawRect(xOf(runStart), by, xOf(t), by + barH, fill);
                    runStart = t;
                    runState = s;
                }
            }
            c.restoreToCount(save);
        }

        // Shared working time (or the best compromise) across all bars.
        float bandTop = top() + labelH() - 4 * dp, bandBottom = top() + (lines.size() - 1) * rowH() + labelH() + barH + 4 * dp;
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(2 * dp);
        fill.setColor(ui.dark ? 0xFF7CE0A6 : 0xFF14945A);
        List<Planner.Window> band = overlap;
        if (band.isEmpty() && best != null) {
            band = new ArrayList<>();
            band.add(best);
        }
        for (Planner.Window w : band) {
            r.set(xOf(w.start), bandTop, xOf(w.end), bandBottom);
            c.drawRoundRect(r, radius, radius, fill);
        }
        fill.setStyle(Paint.Style.FILL);

        if (selected >= from && selected < to) {
            float x = xOf(selected);
            fill.setColor(ui.text);
            // Only across the bars, never through the names and times written above them.
            for (int i = 0; i < lines.size(); i++) {
                float by = top() + i * rowH() + labelH();
                c.drawRect(x - dp, by - 3 * dp, x + dp, by + barH + 3 * dp, fill);
            }
            c.drawCircle(x, top() + labelH() - 4 * dp, 3.5f * dp, fill);
        }
    }

    String stateName(Planner.State s) {
        switch (s) {
            case WORK: return getContext().getString(R.string.state_work);
            case AWAKE: return getContext().getString(R.string.state_awake);
            case OFF: return getContext().getString(R.string.state_off);
            default: return getContext().getString(R.string.state_night);
        }
    }

    @SuppressLint("ClickableViewAccessibility")   // cities and times can also be changed with the buttons above
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragging = false;
                downLabel = labelAt(e.getY());
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getX() - downX) > touchSlop) dragging = true;
                if (!dragging && Math.abs(e.getY() - downY) > touchSlop) {
                    getParent().requestDisallowInterceptTouchEvent(false);    // let the page scroll
                    return false;
                }
                if (dragging) pick(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    if (downLabel >= 0 && listener != null) listener.onCityClicked(downLabel);
                    else pick(e.getX());
                }
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    /** Index of the city whose name line is at y, or -1 (the bar itself picks a time). */
    private int labelAt(float y) {
        float rel = y - top();
        if (rel < 0) return -1;
        int i = (int) (rel / rowH());
        if (i >= lines.size()) return -1;
        return rel - i * rowH() < labelH() - 2 * dp ? i : -1;
    }

    private void pick(float x) {
        long ms = msOf(x);
        if (ms == selected) return;
        selected = ms;
        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        describe();
        invalidate();
        if (listener != null) listener.onTimePicked(ms);
    }
}
