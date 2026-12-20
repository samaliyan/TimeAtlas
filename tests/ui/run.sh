#!/usr/bin/env bash
# Drives the app on a running emulator with adb, saves screenshots + UI dumps to tests/ui/out
# and fails if a step cannot be done, if texts overlap, or if the app crashed.
set -uo pipefail
API="${1:-0}"
cd "$(dirname "$0")"
OUT="$PWD/out"; rm -rf "$OUT"; mkdir -p "$OUT"
PKG=io.github.samaliyan.timeatlas
APK=../../app/build/outputs/apk/release/app-release.apk
FAILS=0
log() { echo "[ui] $*" | tee -a "$OUT/report.txt"; }
fail() { log "FAIL: $*"; FAILS=$((FAILS+1)); }

dump() { timeout 30 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; timeout 15 adb exec-out cat /sdcard/ui.xml > "$OUT/.ui.xml"; }
shot() {      # shot NAME  → screenshot, UI dump and overlap check
  sleep "${2:-1.2}"
  adb exec-out screencap -p > "$OUT/$1.png"
  dump; cp "$OUT/.ui.xml" "$OUT/$1.xml"
  python3 check_layout.py "$OUT/$1.xml" "$PKG" >> "$OUT/report.txt" || fail "layout problem on $1"
  log "shot $1"
}
# find "text or content-desc" [regex]  → prints "x y" of the node centre, or nothing
nfind() { dump; python3 find_node.py "$OUT/.ui.xml" "$1" "${2:-}"; }
tap() {       # tap LABEL [regex]
  local p; p=$(nfind "$1" "${2:-}")
  if [ -z "$p" ]; then fail "cannot find '$1'"; return 1; fi
  adb shell input tap $p; sleep 0.8; return 0
}
tap_any() { for l in "$@"; do p=$(nfind "$l"); if [ -n "$p" ]; then adb shell input tap $p; sleep 1; return 0; fi; done; fail "none of: $*"; return 1; }
longpress() { local p; p=$(nfind "$1"); [ -n "$p" ] || { fail "cannot find '$1'"; return 1; }; set -- $p; adb shell input swipe $1 $2 $1 $2 900; sleep 0.8; }
expect() { [ -n "$(nfind "$1" "${2:-}")" ] && log "ok: sees '$1'" || fail "expected '$1' on screen"; }
expect_not() { [ -z "$(nfind "$1" "${2:-}")" ] && log "ok: no '$1'" || fail "did not expect '$1'"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 0.8; }
maybe_tap() { for l in "$@"; do p=$(nfind "$l"); if [ -n "$p" ]; then adb shell input tap $p; sleep 1; log "tapped optional '$l'"; return 0; fi; done; return 0; }
# scroll_to LABEL [regex] → swipes up until the node is on screen (max 6 swipes)
SCROLL_FROM=1700   # where scroll_to starts its swipes (higher on screens with a bottom panel)
scroll_to() { for i in 1 2 3 4 5 6; do [ -n "$(nfind "$1" "${2:-}")" ] && return 0; adb shell input swipe 540 $SCROLL_FROM 540 $((SCROLL_FROM - 800)) 400; sleep 0.7; done; fail "cannot scroll to '$1'"; return 1; }
clear_field() { adb shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 30); do adb shell input keyevent KEYCODE_DEL; done; }
JALALI='[۰-۹]+ (فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند)'          # Persian date in Persian letters and digits

rotate() { adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation "$1"; sleep 2.5; }
launch() { adb shell am start --activity-clear-top -n "$PKG/.MainActivity" > /dev/null; sleep 3; }   # back to the main screen (no -W: it can wait forever when the activity is only brought to front)

log "API $API"
adb install -r "$APK" || { echo "install failed"; exit 1; }
adb logcat -c
adb shell settings put system time_12_24 24

# 1. First start: default cities, live mode (Android 13+ asks once to allow notifications for alerts)
launch
[ "$API" -ge 33 ] && { shot 00_notification_permission 1; expect "Allow" "^(Allow|ALLOW)$"; }
maybe_tap "Allow" "ALLOW"
shot 01_main_first_start
expect "Tehran"; expect "London"; expect "New York"; expect "Melbourne"
expect "Now in Tehran" "^Now in Tehran"
expect "Persian date on Tehran" "$JALALI"
expect "first-use tip" "^Tap a city to set a time"

# 1b. Weather: loads from the 5 sources, shows on every row, opens the forecast
for i in $(seq 1 40); do [ -n "$(nfind "temperature" '^-?[0-9]+°$')" ] && break; sleep 2; done   # emulator network can be slow at first
shot 01b_main_weather 1
expect "temperature" '^-?[0-9]+°$'
tap "weather" "^Weather in Melbourne"
sleep 3
shot 01c_weather_melbourne 1
expect "Next 48 hours"
expect "Sunrise"; expect "Sunset"; expect "Daylight"
expect "sunrise time" '^Sunrise [0-9]{1,2}:[0-9]{2}$'
adb shell input swipe 540 1900 540 500 500
sleep 1
adb shell input swipe 540 1900 540 500 500
shot 01d_weather_sources 1
expect "Sources at this hour"
for src in "ECMWF" "NOAA GFS" "DWD ICON" "UK Met Office" "MET Norway"; do expect "$src"; done
expect_not "Not reachable"
expect_not "No data for this time"
back

# 2. Drag the ruler: switches to a chosen time
R=$(nfind "Time ruler" "^Time ruler")
if [ -n "$R" ]; then set -- $R; adb shell input swipe $(( $1 + 300 )) $2 $(( $1 - 300 )) $2 700; else fail "ruler not found"; fi
shot 02_ruler_dragged 2
expect "Converting from Tehran"; expect "Now"

# 3. Back to now
tap "Now"
shot 03_back_to_live
expect "Now in Tehran" "^Now in Tehran"

# 4. The user's example: pick a time in Melbourne
tap "Melbourne"
shot 04_time_picker
tap_any "OK" "Ok" "ok"
shot 05_from_melbourne
expect "Converting from Melbourne"
tap "weather" "^Weather in New York"
shot 05b_weather_at_chosen_time 2
expect "date and time" '^(Mon|Tue|Wed|Thu|Fri|Sat|Sun) [0-9]+ [A-Z][a-z]{2}, '
back

# 5. Date picker
tap "date" "^Change date"
shot 06_date_picker
back

# 6. Add a city by search
tap "Add city"; sleep 1.5      # let the search field and keyboard settle before typing
adb shell input text tokyo; sleep 1
shot 07_search_tokyo
tap "Tokyo"
shot 08_tokyo_added 2
expect "Tokyo"

# 7. Search with no result, then a country and an abbreviation
tap "Add city"; sleep 1.5
adb shell input text zzqx; sleep 1
shot 09_no_results
expect "No matching city or time zone"
for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DEL; done
adb shell input text usa; sleep 1
shot 10_search_usa
expect "New York"; expect "Washington, D.C."
back; back
launch

# 8. The ⋮ button and a long press open the same city menu → set London as home
tap "Options for London"
expect "Set as home city"
back
longpress "London"
shot 11_row_menu
tap "Set as home city"
shot 12_london_home

# 9. Edit list: reorder by dragging, then remove Tokyo
tap "More options"
tap "Edit list"
shot 13_edit_list
H=$(dump; python3 find_node.py "$OUT/.ui.xml" "Drag to reorder" "" first)
if [ -n "$H" ]; then set -- $H; adb shell input swipe $1 $2 $1 $(( $2 + 450 )) 1800; else fail "drag handle not found"; fi
shot 14_reordered 1.5
tap "Remove Tokyo"
tap "Undo"                                     # right away: the bar stays 8 seconds
shot 15_tokyo_undo 1
expect "Tokyo is back after Undo" "^Tokyo$"
tap "Remove Tokyo"
expect_not "Tokyo"
tap "Done"

# 9b. Rename a city: the new name everywhere, the real name under it
longpress "Melbourne"
tap "Rename"
clear_field
adb shell input text Office
shot 15b_rename_dialog 0.8
rotate 1                                       # the dialog and the typed name survive turning the phone
shot 15b2_rename_rotated 0.5
expect "rename text after rotation" "^Office$"
rotate 0
expect "rename text after rotating back" "^Office$"
tap_any "Save" "SAVE"
shot 15c_renamed 1
expect "Office"
expect "real name under the label" "· +Melbourne$"

# 9c. Working hours of a city
longpress "Tehran"
tap "Working hours"
shot 15d_working_hours 1
expect "Days off"; expect "Starts"; expect "Ends"
rotate 1
expect "working hours after rotation" "^Days off$"
rotate 0
tap_any "Save" "SAVE"

# 9d. Meeting planner: shared hours, next day, use the time on the main screen
tap "More options"
tap "Meeting planner"
shot 15e_planner 1.5
expect "planner result" "^(Everyone is at work|No shared working hours)$"
tap "Next day"
shot 15f_planner_next_day 1
expect "planner bars describe every city" "^Office [0-9]"
expect "planner city is a TalkBack item" "change its working hours"
tap "Use this time"
shot 15g_planner_used 1.5
expect "Converting from London"

# 9e. Reminder at the chosen time (tomorrow), listed, then deleted
tap "Add reminder"
shot 15h_reminder_dialog 1
expect "Notify me"; expect "Also add to my calendar"
adb shell input text Call
rotate 1
shot 15h2_reminder_rotated 0.5
expect "reminder title after rotation" "^Call$"
rotate 0
tap_any "Save" "SAVE"
maybe_tap "Allow" "ALLOW"
sleep 1
tap "More options"
tap "Reminders"
shot 15i_reminders 1
expect "reminder row" "^Change reminder Call, "
expect "reminder time" ' here'
tap "Change reminder Call" "^Change reminder Call"   # tap a reminder to change it
shot 15i2_reminder_change 1.5
expect "change dialog" "^Change reminder$"
expect "change keeps the title" "^Call$"
tap "Call"
clear_field
adb shell input text Meet
tap_any "Save" "SAVE"
sleep 1
tap "More options"
tap "Reminders"
expect "changed reminder" "^Change reminder Meet, "
expect_not "old reminder gone" "^Change reminder Call, "
tap "Delete reminder Meet"
shot 15j_reminder_deleted 1
expect "No reminders"
back

# 9f. Calendar: month with three calendars and occasions, week, year, swipe, converter, options, phone events
MONTHS='^\u2067?(فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند) [۰-۹]{4}\u2069?$'
title_text() { dump; python3 -c "import re,sys; t=open(sys.argv[1]).read(); m=re.search(r'text=\"[\u2066-\u2069]?((فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند|January|February|March|April|May|June|July|August|September|October|November|December) [0-9۰-۹]{4})[\u2066-\u2069]?\"', t); print(m.group(1) if m else '')" "$OUT/.ui.xml"; }
tap "Calendar"
SCROLL_FROM=1350                                  # the date ruler panel is at the bottom
shot 15k_calendar_month 1.5
expect "date ruler" "^Date ruler, "
P=$(nfind "date ruler" "^Date ruler, ")
if [ -n "$P" ]; then
  set -- $P
  adb shell input swipe 800 $2 300 $2 600          # drag the days to the left = later days
  sleep 1
  expect "ruler moved to a later day" "^In [0-9]+ days|^Tomorrow$"
  shot 15k2_date_ruler 1
  tap "Today"
  expect_not "Today brings the ruler back" "^In [0-9]+ days"
fi
expect "Persian month title" "$MONTHS"
expect "month grid days are TalkBack items" "^(Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday), .*, Today(\.|$)"
scroll_to "Persian weekday" "^(شنبه|یکشنبه|دوشنبه|سه‌شنبه|چهارشنبه|پنجشنبه|جمعه)$"
expect "Hijri date in Persian" "(محرم|صفر|ربیع|جمادی|رجب|شعبان|رمضان|شوال|ذی‌)"
expect_not "no Latin Persian month names" "(Farvardin|Ordibehesht|Khordad|Mordad|Shahrivar|Aban|Azar|Bahman|Esfand|Muharram|Jumada|Sha'ban)"
scroll_to "This month"
expect "Persian occasion text" "[آ-ی]{4}"
shot 15l_calendar_month_list 1
adb shell input swipe 540 900 540 1900 300; adb shell input swipe 540 900 540 1900 300; sleep 0.5
maybe_tap "Show"                                  # phone events: Android asks for calendar access
maybe_tap "Allow" "ALLOW"
T1=$(title_text)
adb shell input swipe 900 1300 150 1300 150      # swipe left = next month
sleep 1
T2=$(title_text)
[ -n "$T1" ] && [ "$T1" != "$T2" ] && log "ok: swipe moved from $T1 to $T2" || fail "swipe did not change the month ($T1 / $T2)"
tap "Previous"
T3=$(title_text)
[ "$T3" = "$T1" ] && log "ok: back to $T1" || fail "previous went to $T3, expected $T1"
tap "Week"
shot 15m_calendar_week 1
expect "Saturday card" "^Saturday"
scroll_to "Friday card" "^Friday"
shot 15m2_calendar_week_end 1
tap "Year"
shot 15n_calendar_year 1
expect "year months are TalkBack items" "^(فروردین|اردیبهشت|خرداد), [A-Z][a-z]{2}( – [A-Z][a-z]{2})?(, [0-9]+ holidays?)?$"
expect "month ruler in year view" "^Month ruler, "
P=$(nfind "month ruler" "^Month ruler, ")
if [ -n "$P" ]; then
  set -- $P
  adb shell input swipe 700 $2 400 $2 600          # a few months later
  sleep 1
  expect "month ruler moved" "^(Next month|In [0-9]+ months)$"
  expect "chosen month is marked in the year grid" "^(فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند), .*"
  shot 15n3_month_ruler 1
  tap "Today"
fi
scroll_to "year hint" "^Tap a month"
# Week starts on Monday (a setting), then back to Saturday
first_day() { dump; python3 -c "import re,sys; t=open(sys.argv[1]).read(); m=re.search(r'text=\"(Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)', t); print(m.group(1) if m else '')" "$OUT/.ui.xml"; }
tap "More options"; tap "Week starts on"; tap "Monday"
tap "Week"
F=$(first_day); [ "$F" = Monday ] && log "ok: week starts on Monday" || fail "week starts on '$F', expected Monday"
tap "Month"
shot 15n2_month_monday 1
tap "More options"; tap "Week starts on"; tap "Saturday"
tap "Week"
F=$(first_day); [ "$F" = Saturday ] && log "ok: week starts on Saturday again" || fail "week starts on '$F', expected Saturday"
tap "Month"
tap "Convert a date"
shot 15o_convert_date 1
expect "converter" "^(Go to date|GO TO DATE)$"
tap_any "Hijri" "HIJRI"
shot 15p_convert_hijri 1
rotate 1
expect "converter after rotation" "^(Go to date|GO TO DATE)$"
rotate 0
tap_any "Go to date" "GO TO DATE"
tap "More options"
tap "Gregorian months"
shot 15q_calendar_gregorian 1
expect "Gregorian month title" "^(January|February|March|April|May|June|July|August|September|October|November|December) [0-9]{4}$"
tap "More options"
tap "Gregorian months"
tap "Today"
SCROLL_FROM=1700
back

# 10. Settings and widget settings
tap "More options"
tap "Settings"
shot 16_settings
expect "Persian date"
tap "Persian date"; tap "All cities"
scroll_to "Clock changes"
shot 16b_settings_alerts 1
expect "Severe weather"
scroll_to "Holiday data"
tap "Holiday data"
shot 16c_holiday_data 1
expect "website button" "^Open website$"
back
scroll_to "Widget cities and style"
tap "Widget cities and style"
shot 17_widget_settings 2
tap "Dark"
shot 18_widget_dark
tap "Auto"
adb shell input swipe 540 1900 540 400 500; sleep 1      # the button is at the bottom of the screen
if [ -n "$(nfind "Add widget to home screen")" ]; then
  tap "Add widget to home screen"
  shot 19_pin_widget_dialog 2
  tap_any "Add automatically" "ADD AUTOMATICALLY" "Add to home screen" "ADD TO HOME SCREEN" "Add" "ADD"
  sleep 2
  adb shell input keyevent KEYCODE_HOME
  shot 20_home_screen_widget 3
  if [ -z "$(nfind "London")" ]; then      # the launcher may put it on the next page
    adb shell input swipe 900 1200 150 1200 300
    shot 20b_home_screen_widget_page2 2
  fi
  [ -n "$(nfind "London")" ] && log "ok: widget is on the home screen" || fail "widget not visible on the home screen"
  expect "widget temperature" '^-?[0-9]+°$'
  launch
else
  log "pin widget not supported by this launcher"
fi

# 10b. City clock widget: placed on the home screen, then its settings (opened for that real widget)
launch
tap "More options"; tap "Settings"
scroll_to "Add a city clock"
tap "Add a city clock"
sleep 2
shot 20c_pin_city_clock 1
tap_any "Add automatically" "ADD AUTOMATICALLY" "Add to home screen" "ADD TO HOME SCREEN" "Add" "ADD"
sleep 2
adb shell input keyevent KEYCODE_HOME
shot 20d_home_city_clock 3
found=0
for i in 1 2 3; do
  dump
  if grep -q 'id/city_name' "$OUT/.ui.xml"; then found=1; break; fi
  adb shell input swipe 900 1200 150 1200 300; sleep 2
done
shot 20e_home_city_clock_found 1
[ "$found" = 1 ] && log "ok: city clock widget is on the home screen" || fail "city clock widget not visible"
[ "$API" -ge 31 ] && { grep -q 'id/city_analog' "$OUT/.ui.xml" && log "ok: analog clock" || fail "no analog clock on Android 12+"; }
WID=$(adb shell dumpsys appwidget | tr -d '\r' | grep -B3 "CityClockProvider" | sed -n 's/.*id=\([0-9][0-9]*\).*/\1/p' | head -n1)
log "city widget id: ${WID:-none}"
if [ -n "$WID" ]; then
  adb shell am start -n "$PKG/.CityClockConfigActivity" --ei appWidgetId "$WID" > /dev/null; sleep 2
  shot 20f_city_widget_settings 1
  expect "City clock"
  tap "Dark"
  tap "Tehran"
  shot 20g_city_widget_tehran_dark 1
  tap "Done"
  adb shell input keyevent KEYCODE_HOME
  sleep 2
  for i in 1 2 3; do dump; grep -q 'id/city_name' "$OUT/.ui.xml" && break; adb shell input swipe 900 1200 150 1200 300; sleep 2; done
  shot 20h_city_clock_tehran 1
  NAME=$(python3 -c "import re,sys; t=open(sys.argv[1]).read(); m=re.search(r'text=\"([^\"]*)\"[^>]*resource-id=\"[^\"]*id/city_name\"', t); print(m.group(1) if m else '')" "$OUT/.ui.xml")
  [ "$NAME" = "Tehran" ] && log "ok: city clock now shows Tehran" || fail "city clock shows '$NAME', expected Tehran"
else
  fail "city widget id not found"
fi
# A configure screen opened for a widget that is not ours must close at once.
adb shell am start -n "$PKG/.CityClockConfigActivity" --ei appWidgetId 987654 > /dev/null; sleep 2
if adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | grep -q CityClockConfigActivity; then
  fail "settings screen opened for a widget that is not ours"
else
  log "ok: settings screen refused a foreign widget id"
fi
launch

# 10c. Calendar widget on the home screen
tap "More options"; tap "Settings"
scroll_to "Add a calendar widget"
tap "Add a calendar widget"
sleep 2
tap_any "Add automatically" "ADD AUTOMATICALLY" "Add to home screen" "ADD TO HOME SCREEN" "Add" "ADD"
sleep 2
adb shell input keyevent KEYCODE_HOME
found=0
for i in 1 2 3; do
  dump
  if grep -q 'id/cal_title' "$OUT/.ui.xml"; then found=1; break; fi
  adb shell input swipe 900 1200 150 1200 300; sleep 2
done
shot 20i_calendar_widget 1
[ "$found" = 1 ] && log "ok: calendar widget is on the home screen" || fail "calendar widget not visible"
expect "calendar widget month" "$MONTHS"
launch

# 11. 12-hour format and dark theme from the app settings
launch
tap "More options"; tap "Settings"
tap "Time format"; tap "12-hour"
tap "Theme"; tap "Dark"
tap "Units"; tap "°F, mph, inches"
shot 21_settings_dark
back
shot 22_main_dark_12h 2
expect "AM|PM" '(AM|PM)$'
expect "Persian date on all cities (London)" "$JALALI"
tap "weather" "^Weather in London"
shot 22b_weather_dark_fahrenheit 2
expect "wind in mph" 'mph'
back

# 12. Large text, landscape, phone dark mode with "phone setting"
adb shell settings put system font_scale 1.3
launch
shot 23_large_text 2
adb shell settings put system font_scale 1.0
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
shot 24_landscape 2
adb shell settings put system user_rotation 0
sleep 1

# 13. Update check button (the test build has a huge build number → "latest version" or "could not reach")
tap "More options"; tap "Settings"
scroll_to "Check for updates now"
tap "Check for updates now"
shot 25_update_check 0.6
back

# 14. Self-update from GitHub: an old build (same key) must find the latest release, download and install it
if [ -f old.apk ]; then
  adb uninstall "$PKG" > /dev/null
  adb install old.apk > /dev/null && log "old build installed"
  adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow
  launch; sleep 6
  maybe_tap "Allow" "ALLOW"           # a fresh install asks for notifications first (Android 13+)
  for i in $(seq 1 20); do [ -n "$(nfind "Update available")" ] && break; sleep 2; done   # the check runs in the background
  shot 26_update_offered 1
  expect "Update available"
  tap_any "Update" "UPDATE"
  for i in $(seq 1 30); do      # wait for the download and Android's install confirmation
    sleep 2
    p=$(nfind "Update" '^(Update|UPDATE|Install|INSTALL)$')
    if [ -n "$p" ] && [ -z "$(nfind "Update available")" ]; then break; fi
  done
  shot 27_install_confirm 0.5
  tap_any "Update" "UPDATE" "Install" "INSTALL"
  sleep 8
  CODE=$(adb shell dumpsys package "$PKG" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -n1)
  if [ -n "$CODE" ] && [ "$CODE" -gt 1 ]; then log "ok: updated in-app to build $CODE"; else fail "in-app update did not install (versionCode=$CODE)"; fi
  launch
  shot 28_after_update 2
else
  log "self-update test skipped (no signing secret)"
fi

# 15. Crash check
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
if grep -q "$PKG" "$OUT/crash.txt"; then fail "app crashed (see crash.txt)"; else log "ok: no crash"; fi
adb logcat -d | grep -iE "AndroidRuntime|$PKG|StrictMode" | tail -200 > "$OUT/logcat.txt"
rm -f "$OUT/.ui.xml"

log "failures: $FAILS"
[ "$FAILS" -eq 0 ]
