package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.OverScroller;

import java.time.LocalDate;

/**
 * Horizontal date ruler, the calendar's twin of {@link TimeRulerView}: one step per day, the day under the centre
 * is the chosen one. Drag or fling it and on release it settles on a whole day. Day numbers and month names are in
 * the Persian or the Gregorian calendar; Fridays and Iran's holidays are red, today has a dot.
 * In month mode (the year view) one step is a month, with the other calendar's months under its name.
 * Positions are "units": a day number (epoch day) or a month number ({@link Calendars#monthIndex}).
 */
final class DateRulerView extends View {

    interface Listener {
        /** Called on every new day while the ruler moves ({@code settled} = false) and once more when it stops. */
        void onDateChanged(LocalDate day, boolean settled);
    }

    /** Which days are red (Fridays and holidays). */
    interface Red {
        boolean red(LocalDate d);
    }

    private static final int RANGE_DAYS = 200 * 366;
    static final int HEIGHT_DP = 58;
    private static final int DAY_DP = 46, MONTH_DP = 92;

    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint month = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint week = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fadeL = new Paint(), fadeR = new Paint();
    private final RectF cell = new RectF();
    private final float dp;
    private float pxPerDay;          // width of one unit (day or month)
    private boolean months;

    private Listener listener;
    private Red red = d -> false;
    private boolean greg;
    private int colText, colSub, colLine, colAccent, colSoft, colRed, colBg;

    private long baseDay = LocalDate.now().toEpochDay();   // day at scroll position 0
    private float scrollPx = 0;
    private boolean touching = false, flinging = false, snapping = false, changed = false;
    private long lastDay = Long.MIN_VALUE;

    DateRulerView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        pxPerDay = DAY_DP * dp;
        scroller = new OverScroller(c);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                changed = flinging || snapping;     // stopping a slide must still settle on a day
                flinging = snapping = false;
                return true;
            }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                changed = true;
                scrollPx += dx;
                moved();
                return true;
            }

            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                int range = (int) ((months ? 200 * 12 : RANGE_DAYS) * pxPerDay);
                changed = true;
                flinging = true;
                scroller.fling((int) scrollPx, 0, (int) -vx, 0, -range, range, 0, 0);
                postInvalidateOnAnimation();
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent e) {
                // A tap on a day brings it to the centre.
                changed = true;
                float dx = Math.round((e.getX() - getWidth() / 2f) / pxPerDay) * pxPerDay;
                scrollPx += dx;
                moved();
                return true;
            }
        });
        float sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1, c.getResources().getDisplayMetrics());
        num.setTextAlign(Paint.Align.CENTER);
        num.setTextSize(15 * sp);
        num.setTypeface(Ui.MEDIUM);
        num.setFontFeatureSettings("tnum");
        week.setTextAlign(Paint.Align.CENTER);
        week.setTextSize(9.5f * sp);
        week.setTypeface(Ui.REGULAR);
        month.setTextSize(11 * sp);
        month.setTypeface(Ui.MEDIUM);
        tick.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(true);
        setHapticFeedbackEnabled(true);
        setMinimumHeight(Math.round(HEIGHT_DP * dp));
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setRed(Red r) {
        red = r;
        invalidate();
    }

    void setColors(int text, int sub, int line, int accent, int soft, int redColor, int bg) {
        colText = text;
        colSub = sub;
        colLine = line;
        colAccent = accent;
        colSoft = soft;
        colRed = redColor;
        colBg = bg;
        month.setColor(text);
        week.setColor(sub);
        mark.setColor(accent);
        updateFades();
        invalidate();
    }

    /** Persian (false) or Gregorian (true) day numbers and month names. */
    void setGregorian(boolean g) {
        if (g == greg) return;
        LocalDate d = date();
        greg = g;
        place(d);
    }

    /** One step = a month (true) or a day (false). */
    void setMonths(boolean m) {
        if (m == months) return;
        LocalDate d = date();
        months = m;
        pxPerDay = (m ? MONTH_DP : DAY_DP) * dp;
        scroller.forceFinished(true);
        flinging = snapping = false;
        place(d);
    }

    boolean isMonths() {
        return months;
    }

    private void place(LocalDate d) {
        baseDay = unitOf(d);
        scrollPx = 0;
        lastDay = baseDay;
        updateDescription();
        invalidate();
    }

    private long unitOf(LocalDate d) {
        return months ? Calendars.monthIndex(d, greg) : d.toEpochDay();
    }

    /** A day, or the first day of a month. */
    private LocalDate dateOf(long unit) {
        return months ? Calendars.monthFirst((int) unit, greg) : LocalDate.ofEpochDay(unit);
    }

    /** Shows this day without notifying the listener; ignored while the user is touching or it is moving. */
    void setDate(LocalDate d) {
        if (isBusy() || d == null) return;
        place(d);
    }

    /** Stops any sliding at once and shows this day (the "Today" button). */
    void jumpTo(LocalDate d) {
        scroller.forceFinished(true);
        flinging = snapping = false;
        setDate(d);
    }

    /** The chosen day (in month mode the first day of the chosen month). */
    LocalDate date() {
        return dateOf(centerDay());
    }

    boolean isBusy() {
        return touching || flinging || snapping;
    }

    boolean isFlinging() {
        return flinging;
    }

    private double centerPos() {
        return baseDay + scrollPx / pxPerDay;
    }

    private long centerDay() {
        long d = Math.round(centerPos());
        long min = unitOf(LocalDate.of(1800, 1, 1)), max = unitOf(LocalDate.of(2300, 12, 31));
        return Math.max(min, Math.min(max, d));
    }

    // ------------------------------------------------------------------ touch

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            touching = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        boolean handled = gestures.onTouchEvent(e);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            touching = false;
            getParent().requestDisallowInterceptTouchEvent(false);
            if (!flinging && changed) snap();
        }
        return handled || super.onTouchEvent(e);
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollPx = scroller.getCurrX();
            moved();
            postInvalidateOnAnimation();
            return;
        }
        if (flinging) {
            flinging = false;
            snap();
        } else if (snapping) {
            snapping = false;
            settle();
        }
    }

    private void snap() {
        int dx = Math.round((centerDay() - baseDay) * pxPerDay - scrollPx);
        if (Math.abs(dx) < 1) {
            settle();
            return;
        }
        snapping = true;
        scroller.startScroll((int) scrollPx, 0, dx, 0, 200);
        postInvalidateOnAnimation();
    }

    /** Fixes the position exactly on the day and reports it. */
    private void settle() {
        baseDay = centerDay();
        scrollPx = 0;
        lastDay = baseDay;
        changed = false;
        invalidate();
        updateDescription();
        if (listener != null) listener.onDateChanged(dateOf(baseDay), true);
    }

    private void moved() {
        long d = centerDay();
        invalidate();
        if (d == lastDay) return;
        if (lastDay != Long.MIN_VALUE) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        lastDay = d;
        if (listener != null) listener.onDateChanged(dateOf(d), false);
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        updateFades();
    }

    private void updateFades() {
        float f = 40 * dp;
        int clear = colBg & 0x00FFFFFF;
        fadeL.setShader(new LinearGradient(0, 0, f, 0, colBg, clear, Shader.TileMode.CLAMP));
        fadeR.setShader(new LinearGradient(getWidth() - f, 0, getWidth(), 0, clear, colBg, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        float cx = w / 2f;
        double pos = centerPos();
        float monthY = 12 * dp, numY = 34 * dp, weekY = 47 * dp, bottom = h - 2 * dp;
        if (months) {
            drawMonths(c, w, h, cx, pos);
            return;
        }
        long today = LocalDate.now().toEpochDay();

        // The chosen day: a soft pill under the centre.
        cell.set(cx - pxPerDay / 2f + 3 * dp, 16 * dp, cx + pxPerDay / 2f - 3 * dp, 55 * dp);
        mark.setColor(colSoft);
        c.drawRoundRect(cell, 12 * dp, 12 * dp, mark);

        long first = (long) Math.floor(pos - cx / pxPerDay) - 1, last = (long) Math.ceil(pos + cx / pxPerDay) + 1;
        long center = centerDay();
        for (long e = first; e <= last; e++) {
            float x = cx + (float) ((e - pos) * pxPerDay);
            LocalDate d = LocalDate.ofEpochDay(e);
            int dayOfMonth, monthIndex;
            if (greg) {
                dayOfMonth = d.getDayOfMonth();
                monthIndex = d.getMonthValue();
            } else {
                int[] j = Calendars.toJalali(d);
                dayOfMonth = j[2];
                monthIndex = j[1];
            }
            boolean isRed = red.red(d);
            num.setColor(e == center ? (isRed ? colRed : colAccent) : isRed ? colRed : colText);
            c.drawText(greg ? String.valueOf(dayOfMonth) : Calendars.fa(dayOfMonth), x, numY, num);
            c.drawText(greg ? Week.enShort(d.getDayOfWeek()) : Week.faName(d.getDayOfWeek()).substring(0, 1),
                    x, weekY, week);
            if (e == today) {
                mark.setColor(colAccent);
                c.drawCircle(x, weekY + 4 * dp, 2f * dp, mark);
            }
            float left = x - pxPerDay / 2f;
            if (dayOfMonth == 1) {
                // A new month: a tall line and its name.
                tick.setColor(colSub);
                tick.setStrokeWidth(1.5f * dp);
                c.drawLine(left, 2 * dp, left, bottom, tick);
                String name = greg ? java.time.Month.of(monthIndex).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
                        + (monthIndex == 1 ? " " + d.getYear() : "")
                        : Calendars.JALALI_MONTHS[monthIndex - 1] + (monthIndex == 1 ? " " + Calendars.fa(Calendars.toJalali(d)[0]) : "");
                c.drawText(name, left + 5 * dp, monthY, month);
            } else {
                tick.setColor(colLine);
                tick.setStrokeWidth(1 * dp);
                c.drawLine(left, bottom - 5 * dp, left, bottom, tick);
            }
        }
        float f = 40 * dp;
        c.drawRect(0, 0, f, h, fadeL);
        c.drawRect(w - f, 0, w, h, fadeR);
    }

    /** Month mode: each cell a month with the other calendar's months under it; a tall line at a new year. */
    private void drawMonths(Canvas c, int w, int h, float cx, double pos) {
        float yearY = 12 * dp, nameY = 33 * dp, otherY = 47 * dp, bottom = h - 2 * dp;
        long now = unitOf(LocalDate.now());
        cell.set(cx - pxPerDay / 2f + 3 * dp, 16 * dp, cx + pxPerDay / 2f - 3 * dp, 55 * dp);
        mark.setColor(colSoft);
        c.drawRoundRect(cell, 12 * dp, 12 * dp, mark);
        long first = (long) Math.floor(pos - cx / pxPerDay) - 1, last = (long) Math.ceil(pos + cx / pxPerDay) + 1;
        long center = centerDay();
        float numSize = num.getTextSize(), weekSize = week.getTextSize();
        num.setTextSize(numSize * 0.9f);
        week.setTextSize(weekSize * 1.05f);
        for (long u = first; u <= last; u++) {
            float x = cx + (float) ((u - pos) * pxPerDay);
            int mi = (int) Math.floorMod(u, 12L), year = (int) Math.floorDiv(u, 12L);
            String name = greg ? java.time.Month.of(mi + 1).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
                    : Calendars.JALALI_MONTHS[mi];
            num.setColor(u == center ? colAccent : colText);
            c.drawText(name, x, nameY, num);
            c.drawText(Calendars.monthOtherShort((int) u, greg).replace("\u2067", "").replace("\u2069", ""), x, otherY, week);
            if (u == now) {
                mark.setColor(colAccent);
                c.drawCircle(x, otherY + 4 * dp, 2f * dp, mark);
            }
            float left = x - pxPerDay / 2f;
            if (mi == 0) {
                tick.setColor(colSub);
                tick.setStrokeWidth(1.5f * dp);
                c.drawLine(left, 2 * dp, left, bottom, tick);
                c.drawText(greg ? String.valueOf(year) : Calendars.fa(year), left + 5 * dp, yearY, month);
            } else {
                tick.setColor(colLine);
                tick.setStrokeWidth(1 * dp);
                c.drawLine(left, bottom - 5 * dp, left, bottom, tick);
            }
        }
        num.setTextSize(numSize);
        week.setTextSize(weekSize);
        float f = 40 * dp;
        c.drawRect(0, 0, f, h, fadeL);
        c.drawRect(w - f, 0, w, h, fadeR);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int h = resolveSize(Math.round(HEIGHT_DP * dp), hSpec);
        super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    // ------------------------------------------------------------------ accessibility

    private void updateDescription() {
        LocalDate d = date();
        if (months) {
            String m = greg ? d.getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + d.getYear()
                    : Calendars.jalaliMonth(Calendars.toJalali(d)[0], Calendars.toJalali(d)[1]);
            setContentDescription(getContext().getString(R.string.month_ruler_description, m));
            return;
        }
        String[] lab = CalendarData.labels(d);
        setContentDescription(getContext().getString(R.string.date_ruler_description, greg ? lab[1] : lab[0]));
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        info.setScrollable(true);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            baseDay = centerDay() + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : -1);
            scrollPx = 0;
            settle();
            return true;
        }
        return super.performAccessibilityAction(action, args);
    }
}
