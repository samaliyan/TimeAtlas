package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.TextView;

/**
 * Colours, sizes and small view factories shared by all screens. The whole UI is built in code
 * from these helpers so every screen looks the same and follows the light/dark choice.
 */
final class Ui {
    final Context ctx;
    final boolean dark;
    final int bg, surface, text, sub, line, accent, accentSoft, onAccent, sun, moon, danger;
    /** Small steps apart so the parts of a screen read as parts: a card's edge, the bottom panel and its chosen-item mark. */
    final int edge, panel, panelMark;

    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);

    private Ui(Context ctx, boolean dark) {
        this.ctx = ctx;
        this.dark = dark;
        if (dark) {
            bg = 0xFF0E1116; surface = 0xFF171B22; text = 0xFFECEFF4; sub = 0xFF9AA3AF; line = 0xFF262C36;
            accent = 0xFF7AB0FF; accentSoft = 0xFF1B2A42; onAccent = 0xFF0B1220;
            sun = 0xFFF5B83D; moon = 0xFF9AA5E8; danger = 0xFFF0605A;
            edge = 0xFF232A35; panel = 0xFF1A2130; panelMark = 0xFF26375A;
        } else {
            bg = 0xFFF4F6F9; surface = 0xFFFFFFFF; text = 0xFF12161C; sub = 0xFF66707D; line = 0xFFE3E7ED;
            accent = 0xFF2563EB; accentSoft = 0xFFE7EEFD; onAccent = 0xFFFFFFFF;
            sun = 0xFFF0A020; moon = 0xFF5B66C9; danger = 0xFFDC3B33;
            edge = 0xFFE1E6ED; panel = 0xFFEAEFF7; panelMark = 0xFFFFFFFF;
        }
    }

    static Ui of(Context c) {
        return new Ui(c, isDark(c, new Store(c).theme()));
    }

    static boolean isDark(Context c, int themeSetting) {
        if (themeSetting == Store.THEME_DARK) return true;
        if (themeSetting == Store.THEME_LIGHT) return false;
        int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Window, status bar and navigation bar colours matching the theme. */
    @SuppressWarnings("deprecation")
    void applyWindow(Activity a) {
        Window w = a.getWindow();
        w.getDecorView().setBackgroundColor(bg);
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        int flags = w.getDecorView().getSystemUiVisibility();
        if (dark) flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    /** Theme for AlertDialogs. */
    int dialogTheme() {
        return dark ? R.style.Dialog_Dark : R.style.Dialog_Light;
    }

    /** Theme for the date and time pickers. */
    int pickerTheme() {
        return dark ? R.style.Picker_Dark : R.style.Picker_Light;
    }

    int dp(float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    TextView text(float sp, int color, Typeface face) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Single-line text that ends with "…" instead of overflowing. */
    TextView line(float sp, int color, Typeface face) {
        TextView t = text(sp, color, face);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** A card: surface colour with a hairline edge, so it stands apart from the background and its neighbours. */
    GradientDrawable card(float radiusDp) {
        GradientDrawable g = round(surface, radiusDp);
        g.setStroke(Math.max(1, dp(1)), edge);
        return g;
    }

    GradientDrawable outline(int fillColor, int strokeColor, float radiusDp) {
        GradientDrawable g = round(fillColor, radiusDp);
        g.setStroke(dp(1.5f), strokeColor);
        return g;
    }

    /** Touch ripple over {@code content} (content may be null for a borderless ripple). */
    Drawable ripple(Drawable content, float radiusDp) {
        int rc = dark ? 0x33FFFFFF : 0x1F000000;
        Drawable mask = content != null ? round(0xFFFFFFFF, radiusDp) : null;
        return new RippleDrawable(ColorStateList.valueOf(rc), content, mask);
    }

    ImageButton iconButton(Icons.Kind kind, int color, CharSequence description) {
        ImageButton b = new ImageButton(ctx);
        b.setImageDrawable(Icons.of(kind, color));
        b.setBackground(ripple(null, 0));
        b.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        int p = dp(12);
        b.setPadding(p, p, p, p);
        b.setContentDescription(description);
        b.setTooltipText(description);
        return b;
    }

    /** Filled or quiet pill button. */
    TextView pill(CharSequence label, boolean filled) {
        TextView b = text(14, filled ? onAccent : accent, MEDIUM);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(40));
        b.setMinWidth(dp(64));
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setBackground(ripple(round(filled ? accent : accentSoft, 20), 20));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Tabular (fixed-width) digits so times do not jiggle while they change. */
    static void tabular(TextView t) {
        t.setFontFeatureSettings("tnum");
    }
}
