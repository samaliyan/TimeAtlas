package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import java.time.LocalDate;
import java.util.List;

/**
 * One month as a Saturday-first grid. Each day shows its number in the chosen calendar and, smaller, in the
 * other one. Fridays and Iran's holidays are red; dots mark occasions (grey), other countries' holidays (amber)
 * and the phone's events (accent). Tapping a day selects it.
 */
final class MonthView extends View {
    interface Listener {
        void onDay(LocalDate d);

        /** Previous (-1) / next (+1) month, from the screen reader's scroll gesture. */
        void onMove(int direction);
    }

    static final int DOT_OCCASION = 1, DOT_FOREIGN = 2, DOT_EVENT = 4;

    private final Ui ui;
    private final float dp, fs;           // fs: the phone's text size (limited so the grid still fits)
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), headFa = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int red, amber;

    private List<LocalDate> days;
    private boolean[] inMonth, isRed;
    private String[] primary, secondary, spoken;
    private final VirtualNodes a11y;
    private int[] dots;
    private LocalDate today, selected;
    private int rows = 6;
    private Listener listener;
    private float downX, downY;

    MonthView(Context c, Ui ui) {
        super(c);
        this.ui = ui;
        dp = c.getResources().getDisplayMetrics().density;
        fs = Math.max(1f, Math.min(c.getResources().getConfiguration().fontScale, 1.3f));
        big.setTextAlign(Paint.Align.CENTER);
        big.setTextSize(18 * dp * fs);
        big.setTypeface(Ui.REGULAR);
        small.setTextAlign(Paint.Align.CENTER);
        small.setTextSize(11 * dp * fs);
        head.setTextAlign(Paint.Align.CENTER);
        head.setTextSize(12 * dp * fs);
        head.setTypeface(Ui.MEDIUM);
        headFa.setTextAlign(Paint.Align.CENTER);
        headFa.setTextSize(12 * dp * fs);
        red = ui.dark ? 0xFFFF7A72 : 0xFFD93025;
        amber = ui.dark ? 0xFFF5B83D : 0xFFE08A00;
        a11y = new VirtualNodes(this, new VirtualNodes.Items() {
            @Override public int count() {
                return days == null ? 0 : rows * 7;
            }

            @Override public void bounds(int i, android.graphics.Rect out) {
                float cw = getWidth() / 7f, top = headH() + (i / 7) * rowH();
                out.set((int) (cw * (i % 7)), (int) top, (int) (cw * (i % 7 + 1)), (int) (top + rowH()));
            }

            @Override public CharSequence label(int i) {
                return spoken != null ? spoken[i] : primary[i];
            }

            @Override public boolean selected(int i) {
                return days.get(i).equals(selected);
            }

            @Override public boolean click(int i) {
                if (listener == null) return false;
                listener.onDay(days.get(i));
                return true;
            }

            @Override public boolean scroll(int direction) {
                if (listener == null) return false;
                listener.onMove(direction);
                return true;
            }
        });
    }

    @Override public android.view.accessibility.AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return a11y;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent e) {
        return a11y.onHover(e) || super.dispatchHoverEvent(e);
    }

    void setListener(Listener l) {
        listener = l;
    }

    int red() {
        return red;
    }

    int amber() {
        return amber;
    }

    /** {@code spoken}: what a screen reader says for each day (dates, holiday, occasions). */
    void setData(List<LocalDate> days, boolean[] inMonth, String[] primary, String[] secondary, String[] spoken, boolean[] isRed,
                 int[] dots, LocalDate today, LocalDate selected) {
        this.spoken = spoken;
        this.days = days;
        this.inMonth = inMonth;
        this.primary = primary;
        this.secondary = secondary;
        this.isRed = isRed;
        this.dots = dots;
        this.today = today;
        this.selected = selected;
        rows = inMonth[35] ? 6 : 5;      // a sixth row only when the month needs it
        requestLayout();
        invalidate();
        a11y.invalidate();
    }

    void setSelected(LocalDate d) {
        selected = d;
        invalidate();
    }

    private float headH() {
        return 44 * dp * fs;
    }

    private float rowH() {
        return 56 * dp * fs;
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (headH() + rows * rowH() + 4 * dp));
    }

    @Override protected void onDraw(Canvas c) {
        float cw = getWidth() / 7f;
        for (int i = 0; i < 7; i++) {
            float x = cw * i + cw / 2;
            java.time.DayOfWeek wd = Week.dayAt(i);
            int col = wd == java.time.DayOfWeek.FRIDAY ? red : ui.sub;
            head.setColor(col);
            headFa.setColor(col);
            c.drawText(Week.enShort(wd), x, 16 * dp * fs, head);
            c.drawText(Week.faName(wd), x, 36 * dp * fs, headFa);
        }
        if (days == null) return;
        for (int i = 0; i < rows * 7; i++) {
            LocalDate d = days.get(i);
            float cx = cw * (i % 7) + cw / 2, top = headH() + (i / 7) * rowH(), cy = top + rowH() / 2;
            boolean sel = d.equals(selected), now = d.equals(today);
            if (sel) {
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(ui.accentSoft);
                c.drawRoundRect(cx - cw / 2 + 2 * dp, top + 2 * dp, cx + cw / 2 - 2 * dp, top + rowH() - 2 * dp, 12 * dp, 12 * dp, fill);
            }
            if (now) {
                fill.setStyle(Paint.Style.STROKE);
                fill.setStrokeWidth(2 * dp);
                fill.setColor(ui.accent);
                c.drawRoundRect(cx - cw / 2 + 3 * dp, top + 3 * dp, cx + cw / 2 - 3 * dp, top + rowH() - 3 * dp, 11 * dp, 11 * dp, fill);
                fill.setStyle(Paint.Style.FILL);
            }
            int alpha = inMonth[i] ? 255 : 90;
            big.setColor(isRed[i] ? red : ui.text);
            big.setAlpha(alpha);
            big.setTypeface(now ? Ui.MEDIUM : Ui.REGULAR);
            c.drawText(primary[i], cx, cy - 1 * dp * fs, big);
            small.setColor(isRed[i] ? red : ui.sub);
            small.setAlpha(alpha);
            c.drawText(secondary[i], cx, cy + 14 * dp * fs, small);
            // dots
            int m = dots[i], n = Integer.bitCount(m);
            if (n > 0 && inMonth[i]) {
                float x = cx - (n - 1) * 3.5f * dp, y = top + rowH() - 7 * dp;
                int[] colors = {ui.sub, amber, ui.accent};
                for (int k = 0; k < 3; k++) {
                    if ((m & (1 << k)) == 0) continue;
                    fill.setColor(colors[k]);
                    c.drawCircle(x, y, 2.3f * dp, fill);
                    x += 7 * dp;
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")   // the selected day is described in the card below the grid
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(e.getX() - downX) < 20 * dp && Math.abs(e.getY() - downY) < 20 * dp) {
            float y = e.getY() - headH();
            if (y >= 0 && days != null) {
                int row = (int) (y / rowH()), col = (int) (e.getX() / (getWidth() / 7f));
                int i = row * 7 + Math.max(0, Math.min(6, col));
                if (row < rows && listener != null) listener.onDay(days.get(i));
            }
            performClick();
        }
        return e.getActionMasked() != MotionEvent.ACTION_MOVE || Math.abs(e.getX() - downX) < 20 * dp;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
