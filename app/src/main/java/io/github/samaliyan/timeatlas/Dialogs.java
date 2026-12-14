package io.github.samaliyan.timeatlas;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** Small dialogs shared by several screens: rename a city, working hours, notifications are off. */
final class Dialogs {
    private Dialogs() { }

    /** Rename a city (the label is used everywhere: list, widgets, share text, reminders). */
    static void rename(Activity a, Ui ui, Store store, City city, Runnable done) {
        rename(a, ui, store, city, null, null, done);
    }

    /** {@code text}: what was typed before a rotation (null = the current name). */
    static void rename(Activity a, Ui ui, Store store, City city, String text, DialogKeeper keep, Runnable done) {
        EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setHint(R.string.rename_hint);
        input.setText(text != null ? text : store.label(city));
        input.setSelection(input.getText().length());
        input.setTextColor(ui.text);
        input.setHintTextColor(ui.sub);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(a, ui.dialogTheme())
                .setTitle(a.getString(R.string.rename_title, city.name))
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    store.setLabel(city, input.getText().toString());
                    done.run();
                })
                .setNegativeButton(R.string.cancel, null);
        if (store.hasLabel(city)) b.setNeutralButton(R.string.rename_reset, (d, w) -> {
            store.setLabel(city, null);
            done.run();
        });
        AlertDialog d = b.create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        input.requestFocus();
        if (keep != null) keep.track(d, () -> {
            Bundle st = DialogKeeper.of("rename");
            st.putString("city", city.key());
            st.putString("text", input.getText().toString());
            return st;
        });
    }

    /** Working hours and days off of a city (used by the meeting planner and the holiday notes). */
    static void workHours(Activity a, Ui ui, Store store, City city, boolean h24, Runnable done) {
        workHours(a, ui, store, city, h24, null, null, done);
    }

    /** {@code was}: the dialog's values before a rotation (null = the stored hours). */
    static void workHours(Activity a, Ui ui, Store store, City city, boolean h24, Bundle was, DialogKeeper keep, Runnable done) {
        final Planner.WorkWeek cur = store.workWeek(city);
        final int[] start = {was != null ? was.getInt("start") : cur.startMin}, end = {was != null ? was.getInt("end") : cur.endMin};
        final Set<DayOfWeek> off = EnumSet.noneOf(DayOfWeek.class);
        if (was != null) {
            for (DayOfWeek d : DayOfWeek.values()) if ((was.getInt("off") & (1 << d.ordinal())) != 0) off.add(d);
        } else {
            off.addAll(cur.weekend);
        }

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0);

        final TextView startBtn = ui.pill(Planner.hm(start[0], h24), false);
        final TextView endBtn = ui.pill(Planner.hm(end[0], h24), false);
        box.addView(timeRow(a, ui, R.string.starts, startBtn));
        box.addView(timeRow(a, ui, R.string.ends, endBtn));
        startBtn.setOnClickListener(v -> new TimePickerDialog(a, ui.pickerTheme(), (p, h, m) -> {
            start[0] = h * 60 + m;
            startBtn.setText(Planner.hm(start[0], h24));
        }, start[0] / 60, start[0] % 60, h24).show());
        endBtn.setOnClickListener(v -> new TimePickerDialog(a, ui.pickerTheme(), (p, h, m) -> {
            end[0] = h * 60 + m;
            endBtn.setText(Planner.hm(end[0], h24));
        }, (end[0] / 60) % 24, end[0] % 60, h24).show());

        TextView offLabel = ui.line(14, ui.sub, Ui.MEDIUM);
        offLabel.setText(R.string.days_off);
        offLabel.setPadding(0, ui.dp(16), 0, ui.dp(4));
        box.addView(offLabel);
        LinearLayout days = new LinearLayout(a);
        days.setOrientation(LinearLayout.VERTICAL);
        LinearLayout rowA = new LinearLayout(a), rowB = new LinearLayout(a);
        days.addView(rowA);
        days.addView(rowB);
        DayOfWeek[] order = {DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY};
        final CheckBox[] boxes = new CheckBox[7];
        for (int i = 0; i < order.length; i++) {
            final DayOfWeek d = order[i];
            CheckBox cb = new CheckBox(a);
            cb.setText(d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
            cb.setTextColor(ui.text);
            cb.setButtonTintList(android.content.res.ColorStateList.valueOf(ui.accent));
            cb.setChecked(off.contains(d));
            cb.setSaveEnabled(false);              // the dialog restores the days itself after a rotation
            cb.setOnCheckedChangeListener((v, on) -> {
                if (on) off.add(d);
                else off.remove(d);
            });
            boxes[i] = cb;
            (i < 4 ? rowA : rowB).addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        rowB.addView(new android.view.View(a), new LinearLayout.LayoutParams(0, 1, 1));   // keeps columns aligned
        box.addView(days);

        AlertDialog d = new AlertDialog.Builder(a, ui.dialogTheme())
                .setTitle(a.getString(R.string.working_hours_title, store.label(city)))
                .setView(box)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.reset, null)
                .create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (start[0] == end[0]) {         // zero working hours would silently break the planner
                    android.widget.Toast.makeText(a, R.string.hours_same, android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                store.setWorkWeek(city, new Planner.WorkWeek(start[0], end[0], off));
                d.dismiss();
                done.run();
            });
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            // Back to the country's usual hours; stays open so the user sees what "usual" is.
            Planner.WorkWeek def = Planner.defaultWorkWeek(city.countryCode);
            start[0] = def.startMin;
            end[0] = def.endMin;
            startBtn.setText(Planner.hm(start[0], h24));
            endBtn.setText(Planner.hm(end[0], h24));
            for (int i = 0; i < order.length; i++) boxes[i].setChecked(def.weekend.contains(order[i]));
            });
        });
        d.show();
        if (keep != null) keep.track(d, () -> {
            Bundle st = DialogKeeper.of("hours");
            st.putString("city", city.key());
            st.putInt("start", start[0]);
            st.putInt("end", end[0]);
            int bits = 0;
            for (DayOfWeek x : off) bits |= 1 << x.ordinal();
            st.putInt("off", bits);
            return st;
        });
    }

    private static LinearLayout timeRow(Activity a, Ui ui, int label, TextView btn) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(6), 0, ui.dp(6));
        TextView t = ui.line(16, ui.text, Ui.REGULAR);
        t.setText(label);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        btn.setMinWidth(ui.dp(96));
        row.addView(btn);
        return row;
    }

    /** Tells the user notifications are blocked and offers the app's notification settings. */
    static void notificationsOff(Activity a, Ui ui) {
        new AlertDialog.Builder(a, ui.dialogTheme())
                .setMessage(R.string.notifications_off)
                .setPositiveButton(R.string.open_settings, (d, w) -> {
                    try {
                        a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
                    } catch (RuntimeException e) {
                        a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", a.getPackageName(), null)));
                    }
                })
                .setNegativeButton(R.string.later, null)
                .show();
    }
}
