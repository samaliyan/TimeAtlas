package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/** Upcoming reminders, soonest first, each with a delete button. */
public final class RemindersActivity extends Activity {
    private Ui ui;
    private Store store;
    private LinearLayout list;
    private boolean warned;
    private Reminder undo;
    private TextView undoBtn;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = Ui.of(this);
        ui.applyWindow(this);
        store = new Store(this);
        warned = saved != null && saved.getBoolean("warned");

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
        title.setText(R.string.reminders);
        title.setPadding(ui.dp(4), 0, 0, 0);
        bar.addView(title);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        undoBtn = ui.pill(getString(R.string.undo), false);
        undoBtn.setVisibility(View.GONE);
        undoBtn.setOnClickListener(v -> {
            if (undo != null && undo.atMillis > System.currentTimeMillis()) Reminders.add(this, undo);
            undo = null;
            undoBtn.setVisibility(View.GONE);
            fill();
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48));
        ulp.rightMargin = ui.dp(8);
        bottom.addView(undoBtn, ulp);
        TextView add = ui.pill(getString(R.string.add_reminder), true);
        add.setOnClickListener(v -> {
            // The reminder is set on the main screen: pick a time in a city there.
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_ADD_REMINDER, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        bottom.addView(add, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        root.addView(bottom);
        setContentView(root);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("warned", warned);
    }

    @Override protected void onResume() {
        super.onResume();
        fill();
        if (!warned && !store.reminders().isEmpty() && !Notifier.allowed(this)) {
            warned = true;                  // once per visit, not after every return from Settings
            Dialogs.notificationsOff(this, ui);
        }
    }

    private void fill() {
        list.removeAllViews();
        List<Reminder> all = store.reminders();
        long now = System.currentTimeMillis();
        all.removeIf(r -> r.atMillis < now - 60_000L);
        if (all.isEmpty()) {
            TextView t = ui.text(18, ui.text, Ui.MEDIUM);
            t.setText(R.string.no_reminders);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, ui.dp(64), 0, ui.dp(6));
            list.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView h = ui.text(14, ui.sub, Ui.REGULAR);
            h.setText(R.string.no_reminders_hint);
            h.setGravity(Gravity.CENTER);
            list.addView(h, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        for (Reminder r : all) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(ui.round(ui.surface, 20));
            row.setPadding(ui.dp(18), ui.dp(12), ui.dp(6), ui.dp(12));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            TextView name = ui.line(16, ui.text, Ui.MEDIUM);
            name.setText(r.title.isEmpty() ? getString(R.string.reminder) : r.title);
            TextView when = ui.text(13, ui.sub, Ui.REGULAR);
            ZoneId zone = Reminders.zoneOf(r);
            ZonedDateTime there = Instant.ofEpochMilli(r.atMillis).atZone(zone != null ? zone : ZoneId.systemDefault());
            when.setText(TimeMath.day(there) + "\n" + Reminders.describe(this, r, true));
            when.setLineSpacing(0, 1.15f);
            text.addView(name);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = ui.dp(4);
            text.addView(when, wlp);
            row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ImageButton del = ui.iconButton(Icons.Kind.DELETE, ui.sub, getString(R.string.delete_reminder, name.getText()));
            del.setOnClickListener(v -> {
                Reminders.remove(this, r.id);
                fill();
                Toast.makeText(this, R.string.reminder_deleted, Toast.LENGTH_SHORT).show();
                undo = r;
                undoBtn.setVisibility(View.VISIBLE);
            });
            row.addView(del, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            // Tap a reminder to change it: its time is shown on the main screen with the dialog open.
            row.setBackground(ui.ripple(ui.round(ui.surface, 20), 20));
            row.setContentDescription(getString(R.string.edit_reminder, name.getText()) + ", " + when.getText());
            text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            row.setOnClickListener(v -> {
                startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_EDIT_REMINDER, r.id)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                finish();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(10);
            list.addView(row, lp);
        }
    }
}
