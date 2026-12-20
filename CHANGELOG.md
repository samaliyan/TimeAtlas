# Changelog

## 1.8 — 2026-12-20

- Calendar, year view: the month on the ruler is filled and framed in the year grid, so you see at once where it is; it moves with the ruler, not only when it stops, and the year scrolls by itself so that month is never hidden under the ruler panel.
- The calendar follows the date ruler while it moves, also across months and weeks and during a fling.

## 1.7 — 2026-12-20

- Calendar, months: in the Year view the ruler at the bottom moves by month. Drag it to March and see the same days in Persian (۱۰ اسفند ۱۴۰۵ – ۱۱ فروردین ۱۴۰۶) and the Hijri months; in Persian months the other way round (اسفند: 20 Feb – 20 Mar 2027). Every month of the year grid also shows the other calendar's months under its name.
- The parts of the screen are easier to tell apart: the calendar's header is a separate surface, cards have a fine edge, and the ruler panels (calendar and main screen) have a faint blue tint, in light and dark.

## 1.6 — 2026-12-20

- Calendar: a date ruler at the bottom, like the time ruler on the main screen. Drag or fling the days left or right and see the Persian, Gregorian and Hijri date, the weekday and how far it is from today (“In 400 days · 1 year, 1 month, 4 days”) at once, with no numbers to type. The calendar follows the ruler; tap a day on the ruler to jump to it, tap the dates to type an exact date, “Today” comes back. Fridays and holidays are red on the ruler, today has a dot.
- Calendar: the tip about showing your phone's events appears the first time only (or until you close it); ⋮ → "Tip about my calendar events" brings it back.

## 1.5 — 2026-12-14

- Calendar: Persian and Hijri dates are written in Persian letters and digits, right to left (۲۳ آذر ۱۴۰۵), everywhere in the app and on the widgets.
- Calendar: the week can start on Saturday, Sunday or Monday (⋮ menu, "Week starts on"); the widget follows.
- Turning the phone no longer closes an open window: a reminder you are typing, a new city name, working hours, the time and date pickers and the date converter stay open with what you entered.
- Tap a reminder to change it (title, alert, time). The change window has a "Change time" button.
- Each city has a ⋮ button with the same menu as a long press.
- TalkBack can now pick a day in the month, a month in the year view, and a city in the meeting planner, and move the planner time by scrolling.
- Calendar widget on Android 8–11 follows a switch to dark mode, and is redrawn after an app update.
- The time ruler ticks are correct for Lord Howe Island (30-minute daylight saving).

## 1.4 — 2026-12-14

Fixes and polish after an independent review.

- Removing a city can be undone; deleted reminders too. The Reminders screen has an "Add reminder" button.
- Each city now shows its time difference first, so it is never cut off; a one-time tip explains tap and hold.
- Back (or coming back to the app after 10 minutes) returns to the current time after you picked another one.
- Landscape: the city list and the time panel sit side by side.
- Meeting planner: the result says in which city's clock it is, and the time line no longer covers the city times.
- Calendar: bigger weekday names, the colour key right under the month, a "Convert" button; text follows the phone's text size; "today" moves at midnight while the calendar is open.
- Iran's lunar dates and holidays are now exact back to 1430 AH (2008), not only from 2025.
- Dialogs match the rest of the app (rounded, normal-case buttons).
- Units: °F only when your home city uses it, not because the phone is set to US English.
- Self-update: keeps downloading when the phone is turned; if the app is in the background, a notification offers the install; the downloaded file is deleted afterwards.
- Background work is lighter: no hourly weather download when notifications are off and no widget is placed; old cached forecasts and holiday files are cleaned up; widget redraws no longer read files on the main thread; the midnight widget redraw is on time.
- A quick double tap can no longer add the same city twice; a tap on the time ruler that does not move it no longer leaves "Now".
- Safer handling of broken or hostile data from the internet, and of other apps sending messages to the widgets.
- Build: third-party build steps are pinned to exact versions, and only the main branch is signed with the app key.

## 1.3 — 2026-12-13

Calendar.

- A full calendar: week, month and year, in Persian months (Saturday first) or Gregorian months. Every day shows its Persian, Gregorian and Hijri date and its weekday in English and Persian.
- All of Iran's official occasions and holidays from the University of Tehran calendar, including the lunar holidays; Fridays and holidays in red. International days and ancient Iranian festivals can be shown or hidden.
- Holidays of the other countries in your list, and, if you allow it, the events of your phone's calendar.
- Swipe or use the arrows to move; "Today" comes back; tap a month in the year view to open it.
- Date converter: enter a Persian, Gregorian or Hijri date and see the others and the weekday.
- New "Calendar" widget: this month with holidays and today's occasions.

## 1.2 — 2026-12-13

Planning across time zones.

- Meeting planner: every city's working hours as a bar for one day, the time everyone is at work (or the least bad time when there is none), and "Use this time" to see it on the main screen.
- Working hours and days off per city (long-press a city). Defaults follow the country, e.g. Friday off in Iran, Friday and Saturday in the Gulf.
- Public holidays: a note under a city on its holidays, on weekends and in the week before a clock change. Iran's holidays are calculated from the official calendar; other countries come from Nager.Date.
- Persian (Jalali) date next to the date, in the app and on widgets: off, Iran cities only, or all cities.
- Reminders at another city's time ("9:00 in Melbourne"), with a notification before it and an option to add it to your calendar.
- Alerts: 3 days before daylight saving starts or ends in one of your cities, and severe weather tomorrow when most weather sources agree. Each can be turned off.
- Your own name for a city (long-press → Rename), used in the app, widgets and shared text.
- Sunrise, sunset and day length in the weather screen.
- New "City clock" widget: one city with an analog clock (Android 12+; a large digital clock before that), date and weather.

## 1.1 — 2026-12-13

Weather forecast, checked across five sources.

- Each city shows the weather for the moment you are looking at: now, or any time you pick with the ruler, a city or the date (up to 10 days ahead).
- Tap the weather to see the next 48 hours, 10 days and what every source says.
- Five independent forecasts are compared: ECMWF, NOAA GFS, DWD ICON, UK Met Office and MET Norway. The app shows their middle value and how well they agree, and warns when they disagree.
- Rain chance is the share of sources that expect rain or snow.
- The widget can show the weather too (updated every hour).
- Settings: turn weather on or off, °C or °F.

## 1.0 — 2026-11-17

First release.

- World clock for the cities you choose, with time differences from your home city.
- Convert any time: tap a city to pick a time there, drag the ruler, or pick a date — every city updates at once.
- Daylight-saving time is always calculated for the chosen date; impossible or repeated times are explained.
- Search 400+ cities (and every other time zone of the phone) by city, country, state or abbreviation (PST, CET, IRST…). Works offline.
- Home-screen widget: up to 4 cities, light / dark / auto / clear styles, rows or columns depending on its size.
- Share the converted times as text.
- 12/24-hour and light/dark theme follow the phone, or can be set in the app.
- Checks GitHub for new versions when the app opens and installs them from inside the app.
