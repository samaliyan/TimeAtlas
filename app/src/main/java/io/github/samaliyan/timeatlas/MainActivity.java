package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Main screen: the user's cities, each showing the time at the selected moment.
 * "Live" follows the clock; tapping a city, the time, the date or dragging the ruler picks another moment
 * and every city converts instantly (no mental arithmetic).
 */
public final class MainActivity extends Activity {
    private static final String S_CUSTOM = "custom", S_ANCHOR = "anchor", S_EDIT = "edit";
    private static final int REQ_PLANNER = 7;
    static final String EXTRA_ADD_REMINDER = "add_reminder", EXTRA_EDIT_REMINDER = "edit_reminder";
    private static final int[] LEADS = {0, 5, 15, 30, 60};
    private static final int[] LEAD_NAMES = {R.string.lead_0, R.string.lead_5, R.string.lead_15, R.string.lead_30, R.string.lead_60};

    private Store store;
    private Ui ui;
    private boolean uiDark, h24, weatherOn, imperial;
    private WeatherRepo wxRepo;
    private final WeatherRepo.Listener wxListener = this::refresh;
    private HolidayRepo holidays;
    private final Runnable holidaysChanged = this::holidaysChanged;

    private final List<City> cities = new ArrayList<>();
    private City home;
    private String anchorKey;          // city the user converts from (null = home)
    private long customMs = -1;        // selected moment, or -1 for live
    private boolean editMode;

    private LinearLayout list;
    private ScrollView scroll;
    private View emptyView, panel;
    private TextView title, caption, timeLabel, dateLabel;
    private TextView nowBtn, doneBtn;
    private ImageButton addBtn, menuBtn, shareBtn, bellBtn, calBtn;
    private LinearLayout undoBar;
    private View tipView, panelHost;
    private final DialogKeeper dialogs = new DialogKeeper();
    private Bundle reopen;                 // a dialog to show again after a rotation
    private TextView undoText, undoBtn;
    private long stoppedAt = -1;           // when the app went to the background (to come back to "Now")
    private TimeRulerView ruler;
    private final List<Row> rows = new ArrayList<>();

    private Updater updater;
    private boolean receiverOn;

    private final BroadcastReceiver clockReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            refresh();
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        ui = Ui.of(this);
        uiDark = ui.dark;
        h24 = store.use24h();
        ui.applyWindow(this);
        if (getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            getWindow().setNavigationBarColor(ui.panel);       // continues the time panel at the bottom
        }
        if (saved != null) {
            customMs = saved.getLong(S_CUSTOM, -1);
            anchorKey = saved.getString(S_ANCHOR);
            editMode = saved.getBoolean(S_EDIT, false);
        }
        setContentView(buildLayout());
        if (customMs >= 0) ruler.setTime(customMs);     // after rotation or a theme change: keep the chosen moment
        updater = new Updater(this, ui);
        if (saved == null) Updater.cleanup(this);
        reopen = DialogKeeper.restored(saved);
        if (saved != null && getIntent() != null) {      // already handled before the rotation
            getIntent().removeExtra(EXTRA_ADD_REMINDER);
            getIntent().removeExtra(EXTRA_EDIT_REMINDER);
        }
        if (Updater.isDownloading()) Toast.makeText(this, R.string.update_downloading, Toast.LENGTH_SHORT).show();
        wxRepo = WeatherRepo.get(this);
        holidays = HolidayRepo.get(this);
        if (saved == null && (store.dstAlerts() || store.weatherAlerts())) Notifier.askOnce(this, store);
        if (saved == null && store.autoUpdate() && System.currentTimeMillis() - store.lastUpdateCheck() > 60 * 60_000L) {
            updater.check(true);
        }
    }

    @SuppressLint("InlinedApi")   // the flag is ignored before Android 13, which is fine for system broadcasts
    @Override protected void onResume() {
        super.onResume();
        if (Ui.isDark(this, store.theme()) != uiDark) {
            recreate();
            return;
        }
        h24 = store.use24h();
        weatherOn = store.weatherOn();
        imperial = store.imperial();
        wxRepo.addListener(wxListener);
        holidays.addListener(holidaysChanged);
        reload();
        handleIntent(getIntent());
        Updater.resumePending(this);
        if (reopen != null) {
            Bundle b = reopen;
            reopen = null;
            reopenDialog(b);
        }
        if (weatherOn) wxRepo.refresh(cities, false);
        holidays.refresh(cities);
        Reminders.rescheduleAll(this);     // alarms are lost on force-stop / some battery savers; cheap to set again
        WeatherJob.sync(this);
        if (!receiverOn) {
            IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            f.addAction(Intent.ACTION_DATE_CHANGED);
            registerReceiver(clockReceiver, f, RECEIVER_NOT_EXPORTED);   // system broadcasts still arrive
            receiverOn = true;
        }
    }

    @Override protected void onStop() {
        super.onStop();
        stoppedAt = System.currentTimeMillis();
    }

    @Override protected void onStart() {
        super.onStart();
        // A time chosen long ago is no longer what the user is looking for: show the current time again.
        if (stoppedAt > 0 && customMs >= 0 && System.currentTimeMillis() - stoppedAt > 10 * 60_000L && ruler != null) goLive();
        stoppedAt = -1;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    /** "Add reminder" / a tapped reminder on the Reminders screen continue here. */
    private void handleIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(EXTRA_ADD_REMINDER, false)) {
            intent.removeExtra(EXTRA_ADD_REMINDER);
            if (!cities.isEmpty()) addReminder();
        }
        long edit = intent.getLongExtra(EXTRA_EDIT_REMINDER, -1);
        if (edit >= 0) {
            intent.removeExtra(EXTRA_EDIT_REMINDER);
            if (!cities.isEmpty()) editReminder(edit);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (receiverOn) {
            unregisterReceiver(clockReceiver);
            receiverOn = false;
        }
        wxRepo.removeListener(wxListener);
        holidays.removeListener(holidaysChanged);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_PLANNER && result == RESULT_OK && data != null) {
            long t = data.getLongExtra(PlannerActivity.RESULT_TIME, -1);
            if (t < 0) return;
            customMs = t;
            anchorKey = null;            // the planner works in the home city's clock
            refresh();
            ruler.setTime(customMs);
        }
    }

    @Override protected void onDestroy() {
        updater.destroy();
        dialogs.close();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong(S_CUSTOM, customMs);
        out.putString(S_ANCHOR, anchorKey);
        out.putBoolean(S_EDIT, editMode);
        dialogs.save(out);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (editMode) setEditMode(false);
        else if (customMs >= 0) goLive();          // first back to the current time, then close
        else super.onBackPressed();
    }

    /** Reads the list from storage (it may have been changed by the add screen or settings). */
    private void reload() {
        cities.clear();
        cities.addAll(store.cities());
        home = store.home(cities);
        if (anchorKey != null && find(anchorKey) == null) anchorKey = null;
        rebuildRows();
    }

    // ------------------------------------------------------------------ layout

    private View buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);

        // Top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(20), ui.dp(8), ui.dp(4), ui.dp(4));
        title = ui.line(24, ui.text, Ui.MEDIUM);
        title.setText(R.string.app_name);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        addBtn = ui.iconButton(Icons.Kind.PLUS, ui.text, getString(R.string.add_city));
        addBtn.setOnClickListener(v -> startActivity(new Intent(this, CityPickerActivity.class)));
        menuBtn = ui.iconButton(Icons.Kind.MORE, ui.text, getString(R.string.more_options));
        menuBtn.setOnClickListener(this::showMainMenu);
        doneBtn = ui.pill(getString(R.string.done), true);
        doneBtn.setOnClickListener(v -> setEditMode(false));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.rightMargin = ui.dp(12);
        calBtn = ui.iconButton(Icons.Kind.CALENDAR, ui.text, getString(R.string.calendar));
        calBtn.setOnClickListener(v -> startActivity(CalendarActivity.open(this, null)));
        bar.addView(calBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        bar.addView(addBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        bar.addView(menuBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        bar.addView(doneBtn, dlp);
        root.addView(bar);

        // City list (or empty state)
        FrameLayout middle = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, ui.dp(4), 0, ui.dp(12));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        scroll.addView(list);
        middle.addView(scroll);
        emptyView = buildEmpty();
        middle.addView(emptyView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        middle.addView(buildUndoBar(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        panel = buildPanel();
        boolean landscape = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) {
            // Side by side: the list keeps its height instead of hiding behind the panel.
            LinearLayout row = new LinearLayout(this);
            row.addView(middle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            ScrollView ps = new ScrollView(this);
            ps.addView(panel);
            panelHost = ps;
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            plp.rightMargin = ui.dp(8);
            row.addView(ps, plp);
            root.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        } else {
            root.addView(middle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            root.addView(panel);
            panelHost = panel;
        }
        return root;
    }

    private View buildUndoBar() {
        undoBar = new LinearLayout(this);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setBackground(ui.round(ui.dark ? 0xFFE8EAED : 0xFF2B2F36, 16));
        undoBar.setElevation(ui.dp(6));
        undoBar.setPadding(ui.dp(18), ui.dp(4), ui.dp(6), ui.dp(4));
        undoText = ui.line(15, ui.dark ? 0xFF202124 : 0xFFF1F3F6, Ui.REGULAR);
        undoBar.addView(undoText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        undoBtn = ui.line(15, ui.dark ? 0xFF1A56C8 : 0xFF8AB4F8, Ui.MEDIUM);
        undoBtn.setText(R.string.undo);
        undoBtn.setGravity(Gravity.CENTER);
        undoBtn.setPadding(ui.dp(16), 0, ui.dp(16), 0);
        undoBtn.setBackground(ui.ripple(null, 12));
        undoBar.addView(undoBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48)));
        undoBar.setVisibility(View.GONE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(12));
        wrap.setClipToPadding(false);
        wrap.addView(undoBar);
        return wrap;
    }

    /** One-time tip above the list: what tapping and holding a city do (closed with ×). */
    private View buildTip() {
        LinearLayout tip = new LinearLayout(this);
        tip.setGravity(Gravity.CENTER_VERTICAL);
        tip.setBackground(ui.round(ui.accentSoft, 20));
        tip.setPadding(ui.dp(16), ui.dp(6), ui.dp(4), ui.dp(6));
        TextView t = ui.text(14, ui.text, Ui.REGULAR);
        t.setText(R.string.main_tip);
        t.setLineSpacing(0, 1.15f);
        tip.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageButton close = ui.iconButton(Icons.Kind.CLOSE, ui.sub, getString(R.string.close));
        close.setOnClickListener(v -> {
            store.closeMainTip();
            rebuildRows();
        });
        tip.addView(close, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return tip;
    }

    private View buildEmpty() {
        LinearLayout e = new LinearLayout(this);
        e.setOrientation(LinearLayout.VERTICAL);
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        e.setPadding(ui.dp(32), 0, ui.dp(32), 0);
        TextView t = ui.text(20, ui.text, Ui.MEDIUM);
        t.setText(R.string.empty_title);
        t.setGravity(Gravity.CENTER);
        TextView b = ui.text(15, ui.sub, Ui.REGULAR);
        b.setText(R.string.empty_body);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.2f);
        TextView add = ui.pill(getString(R.string.add_city), true);
        add.setOnClickListener(v -> startActivity(new Intent(this, CityPickerActivity.class)));
        e.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(8);
        e.addView(b, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = ui.dp(20);
        e.addView(add, lp2);
        return e;
    }

    /** Bottom panel: the moment being converted, its date, "Now", share and the ruler. */
    private View buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setColor(ui.panel);
        float r = ui.dp(28);
        bgd.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        p.setBackground(bgd);
        p.setElevation(ui.dp(8));
        p.setPadding(0, ui.dp(14), 0, ui.dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(ui.dp(20), 0, ui.dp(8), 0);
        caption = ui.line(13, ui.sub, Ui.REGULAR);
        top.addView(caption, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bellBtn = ui.iconButton(Icons.Kind.BELL, ui.sub, getString(R.string.add_reminder));
        bellBtn.setOnClickListener(v -> addReminder());
        top.addView(bellBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        shareBtn = ui.iconButton(Icons.Kind.SHARE, ui.sub, getString(R.string.share));
        shareBtn.setOnClickListener(v -> share());
        top.addView(shareBtn, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        p.addView(top);

        LinearLayout mid = new LinearLayout(this);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(ui.dp(12), 0, ui.dp(16), ui.dp(6));
        timeLabel = ui.line(34, ui.text, Ui.LIGHT);
        Ui.tabular(timeLabel);
        timeLabel.setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4));
        timeLabel.setBackground(ui.ripple(null, 0));
        timeLabel.setOnClickListener(v -> pickTime(anchor()));
        timeLabel.setContentDescription(getString(R.string.pick_time));
        mid.addView(timeLabel);
        dateLabel = ui.line(15, ui.text, Ui.MEDIUM);
        dateLabel.setCompoundDrawablePadding(ui.dp(4));
        dateLabel.setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10));
        dateLabel.setBackground(ui.ripple(null, 0));
        dateLabel.setOnClickListener(v -> pickDate());
        android.graphics.drawable.Drawable chev = Icons.of(Icons.Kind.CHEVRON_DOWN, ui.sub);
        chev.setBounds(0, 0, ui.dp(18), ui.dp(18));
        dateLabel.setCompoundDrawablesRelative(null, null, chev, null);
        mid.addView(dateLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        nowBtn = ui.pill(getString(R.string.now), true);
        nowBtn.setOnClickListener(v -> goLive());
        mid.addView(nowBtn);
        p.addView(mid);

        ruler = new TimeRulerView(this);
        ruler.setColors(ui.text, ui.sub, ui.dark ? ui.edge : 0xFFD5DCE6, ui.accent, ui.panel);
        ruler.setListener((ms, settled) -> {
            customMs = ms;
            refresh();
        });
        p.addView(ruler, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(64)));
        return p;
    }

    // ------------------------------------------------------------------ rows

    /** Views of one city row. */
    private final class Row {
        final City city;
        final ZoneId zone;
        final LinearLayout root;
        final TextView name, sub, time, day, note;
        final ImageView dayIcon, handle;
        final ImageButton remove, more;
        final LinearLayout right, wx;
        final ImageView wxIcon;
        final TextView wxTemp;
        Boolean shownHighlight, shownDay;      // avoids rebuilding drawables on every frame of a ruler drag
        int shownWx;
        LocalDate noteDate;                    // date the note line was computed for
        WeatherRepo.Place place;               // resolved once; null until the city has coordinates

        @SuppressLint("ClickableViewAccessibility")   // reordering is also in the row menu (Move up / Move down)
        Row(City c) {
            city = c;
            zone = ZoneId.of(c.zoneId);
            root = new LinearLayout(MainActivity.this);
            root.setGravity(Gravity.CENTER_VERTICAL);
            root.setMinimumHeight(ui.dp(76));
            root.setPadding(ui.dp(18), ui.dp(12), ui.dp(16), ui.dp(12));

            remove = ui.iconButton(Icons.Kind.REMOVE, ui.danger, getString(R.string.remove_city, store.label(c)));
            remove.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
            remove.setOnClickListener(v -> removeCity(city));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
            rlp.leftMargin = -ui.dp(10);
            rlp.rightMargin = ui.dp(6);
            root.addView(remove, rlp);

            LinearLayout left = new LinearLayout(MainActivity.this);
            left.setOrientation(LinearLayout.VERTICAL);
            name = ui.line(18, ui.text, Ui.MEDIUM);
            name.setText(store.label(c));
            sub = ui.line(13, ui.sub, Ui.REGULAR);
            left.addView(name);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ui.dp(6);
            left.addView(sub, slp);
            note = ui.line(12, ui.sub, Ui.MEDIUM);
            note.setVisibility(View.GONE);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = ui.dp(4);
            left.addView(note, nlp);
            root.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            // Weather at the shown moment: icon above temperature; opens the forecast.
            wx = new LinearLayout(MainActivity.this);
            wx.setOrientation(LinearLayout.VERTICAL);
            wx.setGravity(Gravity.CENTER_HORIZONTAL);
            wx.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
            wx.setBackground(ui.ripple(null, 0));
            wx.setOnClickListener(v -> openWeather(city));
            wxIcon = new ImageView(MainActivity.this);
            wx.addView(wxIcon, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
            wxTemp = ui.line(14, ui.text, Ui.REGULAR);
            Ui.tabular(wxTemp);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = ui.dp(2);
            wx.addView(wxTemp, tlp);
            wx.setVisibility(View.GONE);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.leftMargin = ui.dp(6);
            root.addView(wx, wlp);

            right = new LinearLayout(MainActivity.this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            LinearLayout timeRow = new LinearLayout(MainActivity.this);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            dayIcon = new ImageView(MainActivity.this);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ui.dp(16), ui.dp(16));
            ilp.rightMargin = ui.dp(6);
            timeRow.addView(dayIcon, ilp);
            time = ui.text(30, ui.text, Ui.LIGHT);
            time.setSingleLine(true);
            Ui.tabular(time);
            timeRow.addView(time);
            // WRAP_CONTENT matters: the default for a vertical LinearLayout is MATCH_PARENT,
            // which would squeeze the time to the width of the date line below it.
            right.addView(timeRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            day = ui.line(13, ui.sub, Ui.REGULAR);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = ui.dp(4);
            right.addView(day, dlp);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.leftMargin = ui.dp(12);
            root.addView(right, rp);

            // Same menu as a long press, for people who don't know about long presses.
            more = ui.iconButton(Icons.Kind.MORE, ui.sub, getString(R.string.city_options, store.label(c)));
            more.setPadding(ui.dp(6), ui.dp(12), ui.dp(6), ui.dp(12));
            more.setOnClickListener(v -> {
                if (!editMode) showRowMenu(this, more);
            });
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ui.dp(32), ui.dp(48));
            mlp.leftMargin = ui.dp(4);
            mlp.rightMargin = -ui.dp(12);
            root.addView(more, mlp);

            handle = new ImageView(MainActivity.this);
            handle.setImageDrawable(Icons.of(Icons.Kind.DRAG, ui.sub));
            handle.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
            handle.setContentDescription(getString(R.string.drag_to_reorder));
            handle.setOnTouchListener(new DragHelper(this));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
            hlp.rightMargin = -ui.dp(8);
            root.addView(handle, hlp);

            root.setOnClickListener(v -> {
                if (!editMode) pickTime(city);
            });
            root.setOnLongClickListener(v -> {
                if (!editMode) showRowMenu(this);
                return true;
            });
        }

        void setEditing(boolean e) {
            remove.setVisibility(e ? View.VISIBLE : View.GONE);
            handle.setVisibility(e ? View.VISIBLE : View.GONE);
            right.setVisibility(e ? View.GONE : View.VISIBLE);
            more.setVisibility(e ? View.GONE : View.VISIBLE);
            if (e) {
                wx.setVisibility(View.GONE);
                note.setVisibility(View.GONE);
                noteDate = null;
            }
            root.setClickable(!e);
            root.setLongClickable(!e);
        }
    }

    private void rebuildRows() {
        list.removeAllViews();
        rows.clear();
        tipView = null;
        if (!cities.isEmpty() && !store.mainTipClosed()) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.setMargins(ui.dp(14), ui.dp(5), ui.dp(14), ui.dp(5));
            tipView = buildTip();
            list.addView(tipView, tlp);
        }
        for (City c : cities) {
            Row r = new Row(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(ui.dp(14), ui.dp(5), ui.dp(14), ui.dp(5));
            list.addView(r.root, lp);
            rows.add(r);
        }
        boolean empty = cities.isEmpty();
        if (empty && editMode) editMode = false;
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        scroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        panel.setVisibility(empty ? View.GONE : View.VISIBLE);
        panelHost.setVisibility(panel.getVisibility());        // in landscape the list then takes the full width
        applyEditMode();
        refresh();
    }

    /** Updates every visible time. Cheap; called every minute and while the ruler moves. */
    private void refresh() {
        if (cities.isEmpty()) return;
        boolean live = customMs < 0;
        long nowMs = System.currentTimeMillis();
        Instant at = Instant.ofEpochMilli(live ? nowMs : customMs);
        City anchor = anchor();
        ZoneId homeZone = ZoneId.of(home != null ? home.zoneId : ZoneId.systemDefault().getId());
        LocalDate homeDate = at.atZone(homeZone).toLocalDate();

        for (Row r : rows) {
            ZoneId z = r.zone;
            ZonedDateTime t = at.atZone(z);
            r.time.setText(TimeMath.time(t, h24));
            int shift = TimeMath.dayShift(homeDate, t.toLocalDate());
            String dayText = TimeMath.day(t)
                    + (store.showJalali(r.city) ? "  ·  " + Calendars.jalaliLabel(t.toLocalDate(), false) : "")
                    + (shift != 0 ? "  " + TimeMath.dayShiftLabel(shift) : "");
            r.day.setText(dayText);
            r.day.setTextColor(shift != 0 ? ui.accent : ui.sub);
            boolean isHome = r.city.equals(home);
            String label = store.label(r.city);
            // The difference first: it is what the row is for; the place comes after and may be cut.
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (isHome) {
                sb.append(getString(R.string.home));
                sb.setSpan(new ForegroundColorSpan(ui.accent), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                sb.append(TimeMath.diffLabel(TimeMath.diffSeconds(homeZone, z, at)));
            }
            sb.append("  ·  ").append(label.equals(r.city.name) ? r.city.countryName() : r.city.name);
            r.sub.setText(sb);
            if (!editMode && !t.toLocalDate().equals(r.noteDate)) updateNote(r, t);
            Weather.Hour wh = null;
            if (weatherOn && !editMode) {
                if (r.place == null) r.place = wxRepo.place(r.city);
                Weather.Forecast f = r.place != null ? r.place.forecast : null;
                if (f != null) wh = f.at(at.toEpochMilli());
            }
            String wxText = "";
            if (wh != null) {
                int res = WeatherIcons.of(wh.sky, wh.day);
                if (res != r.shownWx) {
                    r.shownWx = res;
                    r.wxIcon.setImageResource(res);
                }
                r.wxTemp.setText(Weather.temp(wh.temp, imperial));
                wxText = wh.label() + " " + Weather.temp(wh.temp, imperial);
                r.wx.setContentDescription(getString(R.string.weather_in, label) + ": " + wxText);
                r.wx.setVisibility(View.VISIBLE);
                r.dayIcon.setVisibility(View.GONE);          // the weather icon already shows day or night
            } else {
                r.wx.setVisibility(View.GONE);
                r.dayIcon.setVisibility(View.VISIBLE);
            }
            int hour = t.getHour();
            boolean day = hour >= 6 && hour < 18;
            if (r.shownDay == null || r.shownDay != day) {
                r.shownDay = day;
                r.dayIcon.setImageDrawable(Icons.of(day ? Icons.Kind.SUN : Icons.Kind.MOON, day ? ui.sun : ui.moon));
                r.dayIcon.setContentDescription(getString(day ? R.string.daytime : R.string.night));
            }
            boolean highlighted = !live && !editMode && r.city.equals(anchor);
            if (r.shownHighlight == null || r.shownHighlight != highlighted) {
                r.shownHighlight = highlighted;
                r.root.setBackground(ui.ripple(highlighted ? ui.outline(ui.accentSoft, ui.accent, 20) : ui.round(ui.surface, 20), 20));
            }
            r.root.setContentDescription(label + ", " + TimeMath.time(t, h24) + ", " + dayText + ", " + sb
                    + (r.note.getVisibility() == View.VISIBLE ? ", " + r.note.getText() : "")
                    + (wxText.isEmpty() ? "" : ", " + wxText));
        }

        ZoneId az = ZoneId.of(anchor != null ? anchor.zoneId : homeZone.getId());
        ZonedDateTime a = at.atZone(az);
        timeLabel.setText(TimeMath.time(a, h24));
        dateLabel.setText(TimeMath.day(a));
        dateLabel.setContentDescription(getString(R.string.change_date, TimeMath.day(a)));
        String an = anchor != null ? store.label(anchor) : "";
        caption.setText(live ? getString(R.string.caption_live, an) : getString(R.string.caption_custom, an));
        nowBtn.setVisibility(live ? View.INVISIBLE : View.VISIBLE);
        ruler.setZone(az, h24);
        if (live) ruler.setTime(nowMs);
    }

    private void holidaysChanged() {
        for (Row r : rows) r.noteDate = null;
        refresh();
    }

    /**
     * The note under a city: public holiday on the shown date, a clock change within a week, or "Weekend".
     * Recomputed only when the shown date of that city changes.
     */
    private void updateNote(Row r, ZonedDateTime t) {
        LocalDate d = t.toLocalDate();
        r.noteDate = d;
        List<String> parts = new ArrayList<>();
        int color = ui.sub;
        for (Calendars.Holiday h : holidays.on(r.city, d)) {
            if (parts.isEmpty()) color = ui.danger;
            parts.add(h.name + (h.approximate ? " (" + getString(R.string.approximate) + ")" : ""));
        }
        String holidayText = parts.isEmpty() ? "" : getString(R.string.holiday_today, String.join(", ", parts));
        // From the start of that day, so a change earlier on the same day is still mentioned.
        long dayStart = d.atStartOfDay(r.zone).toInstant().toEpochMilli();
        java.time.zone.ZoneOffsetTransition change = Planner.nextClockChange(r.zone, dayStart - 1, 7);
        String text = holidayText;
        if (change != null) {
            text += (text.isEmpty() ? "" : "  ·  ") + Planner.clockChangeLabel(change, r.zone);
            if (holidayText.isEmpty()) color = ui.accent;
        }
        boolean weekend = text.isEmpty() && store.workWeek(r.city).weekend.contains(d.getDayOfWeek());
        if (weekend) text = getString(R.string.weekend_today);
        r.note.setTypeface(weekend ? Ui.REGULAR : Ui.MEDIUM);     // a weekend is ordinary; holidays stand out
        r.note.setText(text);
        r.note.setTextColor(color);
        r.note.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------ choosing a moment

    /** The city whose clock the panel and ruler show: the chosen one, else home. */
    private City anchor() {
        City a = anchorKey != null ? find(anchorKey) : null;
        return a != null ? a : home;
    }

    private Instant shownInstant() {
        return Instant.ofEpochMilli(customMs < 0 ? System.currentTimeMillis() : customMs);
    }

    private void pickTime(City city) {
        pickTime(city, null, -1, -1);
    }

    /**
     * Time picker for a city. {@code reminder}: the reminder dialog to show next with this content (null = none).
     * {@code hour}/{@code minute}: values to show again after a rotation (-1 = the shown time).
     */
    private void pickTime(City city, Bundle reminder, int hour, int minute) {
        if (city == null) return;
        final ZonedDateTime cur = shownInstant().atZone(ZoneId.of(city.zoneId));
        TimePickerDialog d = new TimePickerDialog(this, ui.pickerTheme(), (v, h, m) -> {
            anchorKey = city.key();
            setLocal(city, cur.toLocalDate(), LocalTime.of(h, m));
            if (reminder != null) {
                // A time earlier than now means tomorrow.
                if (customMs >= 0 && customMs <= System.currentTimeMillis()) {
                    ZonedDateTime t = Instant.ofEpochMilli(customMs).atZone(ZoneId.of(city.zoneId));
                    setLocal(city, t.toLocalDate().plusDays(1), t.toLocalTime());
                }
                showReminderDialog(reminder);
            }
        }, hour >= 0 ? hour : cur.getHour(), minute >= 0 ? minute : cur.getMinute(), h24);
        d.setTitle(getString(R.string.time_in, store.label(city)));
        d.show();
        dialogs.track(d, () -> {
            Bundle st = DialogKeeper.of("time");
            Bundle in = d.onSaveInstanceState();
            st.putString("city", city.key());
            if (reminder != null) st.putBundle("reminder", reminder);
            st.putInt("hour", in.getInt("hour", cur.getHour()));
            st.putInt("minute", in.getInt("minute", cur.getMinute()));
            return st;
        });
    }

    private void pickDate() {
        pickDate(null);
    }

    private void pickDate(Bundle initial) {
        final City city = anchor();
        if (city == null) return;
        final ZonedDateTime cur = shownInstant().atZone(ZoneId.of(city.zoneId));
        DatePickerDialog d = new DatePickerDialog(this, ui.pickerTheme(), (v, y, mo, dd) ->
                setLocal(city, LocalDate.of(y, mo + 1, dd), cur.toLocalTime().withSecond(0).withNano(0)),
                cur.getYear(), cur.getMonthValue() - 1, cur.getDayOfMonth());
        if (initial != null) d.updateDate(initial.getInt("y"), initial.getInt("m"), initial.getInt("d"));
        d.show();
        dialogs.track(d, () -> {
            Bundle st = DialogKeeper.of("date");
            android.widget.DatePicker p = d.getDatePicker();
            st.putInt("y", p.getYear());
            st.putInt("m", p.getMonth());
            st.putInt("d", p.getDayOfMonth());
            return st;
        });
    }

    /** Sets "this local date and time in this city" as the selected moment and explains DST adjustments. */
    private void setLocal(City city, LocalDate date, LocalTime time) {
        ZoneId z = ZoneId.of(city.zoneId);
        TimeMath.Resolved r = TimeMath.resolveLocal(date, time, z);
        customMs = r.time.toInstant().toEpochMilli();
        String asked = TimeMath.time(ZonedDateTime.of(date, time, ZoneId.of("UTC")), h24);
        if (r.kind == TimeMath.Resolved.Kind.SHIFTED_BY_GAP) {
            Toast.makeText(this, getString(R.string.dst_gap, asked, store.label(city), TimeMath.time(r.time, h24)), Toast.LENGTH_LONG).show();
        } else if (r.kind == TimeMath.Resolved.Kind.AMBIGUOUS_FIRST) {
            Toast.makeText(this, getString(R.string.dst_twice, asked, store.label(city)), Toast.LENGTH_LONG).show();
        }
        refresh();
        ruler.setTime(customMs);
    }

    /** Forecast screen for a city, at the moment currently shown (live or chosen). */
    private void openWeather(City c) {
        Intent i = new Intent(this, WeatherActivity.class)
                .putExtra(WeatherActivity.EXTRA_CITY, c.key())
                .putExtra(WeatherActivity.EXTRA_TIME, customMs);
        startActivity(i);
    }

    private void goLive() {
        customMs = -1;
        anchorKey = null;
        refresh();
        ruler.jumpTo(System.currentTimeMillis());
    }

    private void share() {
        if (cities.isEmpty()) return;
        String text = TimeMath.shareText(cities, anchor(), shownInstant(), h24, store::label);
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.share)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.share_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ reminders

    /** Reminder at the moment shown (asks for a time first when the screen follows the clock). */
    private void addReminder() {
        City city = anchor();
        if (city == null) return;
        if (customMs < 0) {
            pickTime(city, new Bundle(), -1, -1);
            return;
        }
        showReminderDialog(null);
    }

    /** Opens a saved reminder to change it: its time and city on the main screen, then the dialog. */
    private void editReminder(long id) {
        Reminder r = null;
        for (Reminder x : store.reminders()) if (x.id == id) r = x;
        if (r == null) return;
        if (find(r.cityKey) != null) anchorKey = r.cityKey;
        customMs = r.atMillis;
        refresh();
        ruler.setTime(customMs);
        Bundle was = new Bundle();
        was.putString("title", r.title);
        int lead = 0;
        for (int i = 0; i < LEADS.length; i++) if (LEADS[i] == r.leadMinutes) lead = i;
        was.putInt("lead", lead);
        was.putLong("edit", r.id);
        showReminderDialog(was);
    }

    /** {@code was}: the dialog's content before a rotation, or a reminder being changed ("edit" = its id). */
    private void showReminderDialog(Bundle was) {
        final City city = anchor();
        if (city == null) return;
        final long at = shownInstant().toEpochMilli();
        if (at <= System.currentTimeMillis()) {
            Toast.makeText(this, R.string.reminder_past, Toast.LENGTH_LONG).show();
            return;
        }
        final String place = store.label(city);
        ZonedDateTime there = Instant.ofEpochMilli(at).atZone(ZoneId.of(city.zoneId));
        ZonedDateTime here = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(24), ui.dp(4), ui.dp(24), 0);
        TextView when = ui.text(15, ui.text, Ui.REGULAR);
        String line2 = getString(R.string.reminder_here, TimeMath.time(here, h24))
                + (here.toLocalDate().equals(there.toLocalDate()) ? "" : ", " + TimeMath.day(here));
        when.setText(getString(R.string.reminder_when, TimeMath.time(there, h24), place) + ", " + TimeMath.day(there) + "\n" + line2);
        when.setLineSpacing(0, 1.2f);
        box.addView(when);
        final EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        title.setHint(R.string.reminder_title_hint);
        title.setTextColor(ui.text);
        title.setHintTextColor(ui.sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = ui.dp(8);
        box.addView(title, tlp);

        LinearLayout leadRow = new LinearLayout(this);
        leadRow.setGravity(Gravity.CENTER_VERTICAL);
        leadRow.setPadding(0, ui.dp(8), 0, ui.dp(4));
        TextView leadLabel = ui.line(15, ui.text, Ui.REGULAR);
        leadLabel.setText(R.string.notify_me);
        leadRow.addView(leadLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final int[] lead = {was != null ? Math.max(0, Math.min(LEADS.length - 1, was.getInt("lead"))) : 0};
        final long editing = was != null ? was.getLong("edit", -1) : -1;
        if (was != null) title.setText(was.getString("title", ""));
        title.setSaveEnabled(false);
        final TextView leadBtn = ui.pill(getString(LEAD_NAMES[lead[0]]), false);
        leadBtn.setOnClickListener(v -> {
            PopupMenu m = new PopupMenu(popupContext(), leadBtn);
            for (int i = 0; i < LEADS.length; i++) m.getMenu().add(0, i, i, LEAD_NAMES[i]);
            m.setOnMenuItemClickListener(item -> {
                lead[0] = item.getItemId();
                leadBtn.setText(LEAD_NAMES[lead[0]]);
                return true;
            });
            m.show();
        });
        leadRow.addView(leadBtn);
        box.addView(leadRow);
        final CheckBox calendar = new CheckBox(this);
        calendar.setText(R.string.add_to_calendar);
        calendar.setTextColor(ui.text);
        calendar.setButtonTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        calendar.setChecked(was != null && was.getBoolean("cal"));
        calendar.setSaveEnabled(false);
        box.addView(calendar);

        final java.util.function.Supplier<Bundle> state = () -> {
            Bundle st = DialogKeeper.of("reminder");
            st.putString("title", title.getText().toString());
            st.putInt("lead", lead[0]);
            st.putBoolean("cal", calendar.isChecked());
            st.putLong("edit", editing);
            return st;
        };
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(editing >= 0 ? R.string.change_reminder : R.string.add_reminder)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    if (at <= System.currentTimeMillis()) {
                        Toast.makeText(this, R.string.reminder_past, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String t = title.getText().toString().trim();
                    Reminder r = new Reminder(System.currentTimeMillis(), t, at, LEADS[lead[0]], city.key(),
                            store.hasLabel(city) ? place : "");
                    if (editing >= 0) Reminders.remove(this, editing);
                    Reminders.add(this, r);
                    if (calendar.isChecked()) addToCalendar(t.isEmpty() ? getString(R.string.reminder) : t, at, city);
                    if (Build.VERSION.SDK_INT >= 33 && !store.askedNotificationPermission()) Notifier.askOnce(this, store);
                    else if (!Notifier.allowed(this)) Dialogs.notificationsOff(this, ui);
                    Toast.makeText(this, R.string.reminder_set, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.change_time, (d, w) -> pickTime(city, state.get(), -1, -1))
                .show();
        dialogs.track(dlg, state);
    }

    /** Shows again the dialog that was open before a rotation or theme change. */
    private void reopenDialog(Bundle b) {
        String type = b.getString("type", "");
        City city = find(b.getString("city"));
        switch (type) {
            case "rename":
                if (city != null) Dialogs.rename(this, ui, store, city, b.getString("text"), dialogs, this::afterRename);
                break;
            case "hours":
                if (city != null) Dialogs.workHours(this, ui, store, city, h24, b, dialogs, () -> afterHours(city));
                break;
            case "time":
                if (city != null) pickTime(city, b.getBundle("reminder"), b.getInt("hour"), b.getInt("minute"));
                break;
            case "date":
                pickDate(b);
                break;
            case "reminder":
                showReminderDialog(b);
                break;
            default:
                break;
        }
    }

    private void afterRename() {
        rebuildRows();
        WidgetProvider.updateAll(this);
        CityClockProvider.updateAll(this);
    }

    private void afterHours(City city) {
        for (Row r : rows) if (r.city.equals(city)) r.noteDate = null;
        refresh();
    }

    private void addToCalendar(String title, long at, City city) {
        Intent i = new Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, at)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, at + 30 * 60_000L)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.Events.EVENT_TIMEZONE, city.zoneId)
                .putExtra(CalendarContract.Events.DESCRIPTION, Reminders.describe(this,
                        new Reminder(0, title, at, 0, city.key(), store.hasLabel(city) ? store.label(city) : ""), false));
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.no_calendar, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ menus & editing

    private Context popupContext() {
        return new ContextThemeWrapper(this, ui.dark ? android.R.style.Theme_Material : android.R.style.Theme_Material_Light);
    }

    private void showMainMenu(View anchorView) {
        PopupMenu m = new PopupMenu(popupContext(), anchorView);
        if (cities.size() > 1) m.getMenu().add(0, 3, 0, R.string.planner);
        m.getMenu().add(0, 4, 1, R.string.reminders);
        if (!cities.isEmpty()) m.getMenu().add(0, 1, 2, R.string.edit_list);
        m.getMenu().add(0, 2, 3, R.string.settings);
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    setEditMode(true);
                    break;
                case 3:
                    startActivityForResult(new Intent(this, PlannerActivity.class)
                            .putExtra(PlannerActivity.EXTRA_TIME, customMs), REQ_PLANNER);
                    break;
                case 4:
                    startActivity(new Intent(this, RemindersActivity.class));
                    break;
                case 5:
                    startActivity(CalendarActivity.open(this, null));
                    break;
                default:
                    startActivity(new Intent(this, SettingsActivity.class));
            }
            return true;
        });
        m.show();
    }

    private void showRowMenu(Row row) {
        showRowMenu(row, row.name);
    }

    private void showRowMenu(Row row, View at) {
        PopupMenu m = new PopupMenu(popupContext(), at, Gravity.END);
        int idx = cities.indexOf(row.city);
        if (!row.city.equals(home)) m.getMenu().add(0, 1, 0, R.string.set_home);
        if (idx > 0) m.getMenu().add(0, 4, 1, R.string.move_up);
        if (idx >= 0 && idx < cities.size() - 1) m.getMenu().add(0, 5, 2, R.string.move_down);
        if (weatherOn && row.place != null) m.getMenu().add(0, 6, 3, R.string.weather_forecast);
        m.getMenu().add(0, 7, 4, R.string.rename);
        m.getMenu().add(0, 8, 5, R.string.working_hours);
        m.getMenu().add(0, 2, 6, R.string.edit_list);
        m.getMenu().add(0, 3, 7, R.string.remove);
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    home = row.city;
                    store.setHome(home);
                    refresh();
                    CityClockProvider.updateAll(this);     // a city widget without its own city shows home
                    break;
                case 2:
                    setEditMode(true);
                    break;
                case 4:
                case 5:
                    move(row.city, item.getItemId() == 4 ? -1 : 1);
                    break;
                case 6:
                    openWeather(row.city);
                    break;
                case 7:
                    Dialogs.rename(this, ui, store, row.city, null, dialogs, this::afterRename);
                    break;
                case 8:
                    Dialogs.workHours(this, ui, store, row.city, h24, null, dialogs, () -> afterHours(row.city));
                    break;
                default:
                    removeCity(row.city);
            }
            return true;
        });
        m.show();
    }

    private void setEditMode(boolean on) {
        editMode = on && !cities.isEmpty();
        applyEditMode();
    }

    private void applyEditMode() {
        for (Row r : rows) r.setEditing(editMode);
        if (tipView != null) tipView.setVisibility(editMode ? View.GONE : View.VISIBLE);
        refresh();
        addBtn.setVisibility(editMode ? View.GONE : View.VISIBLE);
        calBtn.setVisibility(editMode ? View.GONE : View.VISIBLE);
        menuBtn.setVisibility(editMode ? View.GONE : View.VISIBLE);
        doneBtn.setVisibility(editMode ? View.VISIBLE : View.GONE);
        title.setText(editMode ? R.string.edit_list : R.string.app_name);
        if (panel != null && !cities.isEmpty()) {
            panel.setVisibility(editMode ? View.GONE : View.VISIBLE);
            panelHost.setVisibility(panel.getVisibility());
        }
    }

    private void removeCity(City c) {
        final int index = cities.indexOf(c);
        final boolean wasHome = c.equals(home);
        cities.remove(c);
        store.setCities(cities);
        if (wasHome) {
            home = cities.isEmpty() ? null : cities.get(0);
            store.setHome(home);
        }
        if (c.key().equals(anchorKey)) anchorKey = null;
        rebuildRows();
        WidgetProvider.updateAll(this);
        CityClockProvider.updateAll(this);
        // Its name and working hours stay stored, so Undo brings the city back exactly as it was.
        showUndo(getString(R.string.city_removed, store.label(c)), () -> {
            if (cities.contains(c)) return;
            cities.add(Math.max(0, Math.min(index, cities.size())), c);
            store.setCities(cities);
            if (wasHome || home == null) {
                home = c;
                store.setHome(c);
            }
            rebuildRows();
            WidgetProvider.updateAll(this);
            CityClockProvider.updateAll(this);
        });
    }

    /** A bar at the bottom of the list for a few seconds: "Tokyo removed   Undo". */
    private void showUndo(String text, Runnable undo) {
        undoText.setText(text);
        undoBtn.setOnClickListener(v -> {
            undoBar.setVisibility(View.GONE);
            undo.run();
        });
        undoBar.setVisibility(View.VISIBLE);
        undoBar.removeCallbacks(hideUndo);
        undoBar.postDelayed(hideUndo, 8000);
    }

    private final Runnable hideUndo = () -> undoBar.setVisibility(View.GONE);

    private void move(City c, int delta) {
        int from = cities.indexOf(c), to = from + delta;
        if (from < 0 || to < 0 || to >= cities.size()) return;
        cities.remove(from);
        cities.add(to, c);
        store.setCities(cities);
        rebuildRows();
        WidgetProvider.updateAll(this);
    }

    private City find(String key) {
        for (City c : cities) if (c.key().equals(key)) return c;
        return null;
    }

    /**
     * Drag-to-reorder for edit mode. The dragged row follows the finger, the others slide out of the way,
     * and the new order is saved when the finger is lifted. The list scrolls when dragging near its edges.
     */
    @SuppressLint("ClickableViewAccessibility")   // the handle is also reachable via the row menu (Remove / Set as home)
    private final class DragHelper implements View.OnTouchListener {
        private final Row row;
        private float startRawY;
        private int startScroll, from, to;
        private boolean active;
        private float lastRawY;
        private final Runnable autoScroll = new Runnable() {
            @Override public void run() {
                if (!active) return;
                int[] loc = new int[2];
                scroll.getLocationOnScreen(loc);
                float edge = ui.dp(56);
                int step = 0;
                if (lastRawY < loc[1] + edge) step = -ui.dp(10);
                else if (lastRawY > loc[1] + scroll.getHeight() - edge) step = ui.dp(10);
                if (step != 0 && scroll.canScrollVertically(step)) {
                    scroll.scrollBy(0, step);
                    follow();
                }
                scroll.postOnAnimation(this);
            }
        };

        DragHelper(Row r) {
            row = r;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    from = to = rows.indexOf(row);
                    if (from < 0) return false;
                    active = true;
                    startRawY = lastRawY = e.getRawY();
                    startScroll = scroll.getScrollY();
                    scroll.requestDisallowInterceptTouchEvent(true);
                    row.root.setTranslationZ(ui.dp(8));
                    row.root.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).start();
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    scroll.postOnAnimation(autoScroll);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!active) return false;
                    lastRawY = e.getRawY();
                    follow();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!active) return false;
                    active = false;
                    scroll.requestDisallowInterceptTouchEvent(false);
                    finish();
                    return true;
                default:
                    return false;
            }
        }

        /** Moves the dragged row under the finger and shifts the rows it passes. */
        private void follow() {
            float dy = lastRawY - startRawY + (scroll.getScrollY() - startScroll);
            row.root.setTranslationY(dy);
            float center = row.root.getTop() + row.root.getHeight() / 2f + dy;
            int target = from;
            for (int i = 0; i < rows.size(); i++) {
                View o = rows.get(i).root;
                float oc = o.getTop() + o.getHeight() / 2f;
                if (i > from && center > oc) target = i;
                if (i < from && center < oc && target == from) target = i;
            }
            if (target == to) return;
            to = target;
            float shift = row.root.getHeight() + ui.dp(10);
            for (int i = 0; i < rows.size(); i++) {
                if (i == from) continue;
                float ty = 0;
                if (from < to && i > from && i <= to) ty = -shift;
                if (from > to && i >= to && i < from) ty = shift;
                rows.get(i).root.animate().translationY(ty).setDuration(150).start();
            }
        }

        private void finish() {
            row.root.animate().cancel();
            row.root.setScaleX(1f);
            row.root.setScaleY(1f);
            row.root.setTranslationZ(0);
            for (Row r : rows) {
                r.root.animate().cancel();
                r.root.setTranslationY(0);
            }
            if (to != from) {
                City c = cities.remove(from);
                cities.add(to, c);
                store.setCities(cities);
                WidgetProvider.updateAll(MainActivity.this);
                rebuildRows();
            }
        }
    }
}
