# TimeAtlas

A light, offline world clock for Android that answers the question most clock apps don't:
**"When it's 5:00 PM in Melbourne, what time is it in Tehran and New York?"**

- **Your cities, live** — each city shows its time, date, a day/night icon and how far ahead or behind your home city it is.
- **Convert any time** — tap a city and pick a time there, drag the time ruler, or choose a date. All cities convert instantly; tap **Now** to go back.
- **Correct on every date** — daylight-saving changes are taken from the phone's time-zone database for the exact date. If a chosen time does not exist (clocks jump forward) or happens twice (clocks go back), the app says so.
- **Fast search, no internet needed** — 400+ cities plus every other time zone of the phone. Search by city, country (`usa`, `uk`), state (`california`) or abbreviation (`pst`, `cet`, `irst`).
- **Widget** — up to 4 cities; rows when tall, columns when short and wide; Auto / Light / Dark / Clear styles. The times tick by themselves (no battery use).
- **Weather, cross-checked** — every city shows the forecast for the moment you are looking at (now or any time up to 10 days ahead). Five independent forecasts (ECMWF, NOAA GFS, DWD ICON, UK Met Office, MET Norway) are compared: you see their middle value, a rain chance equal to the share of sources expecting rain, and a clear warning when they disagree. Tap it for 48 hours, 10 days and each source's own numbers.
- **Calendar** — week, month and year in Persian or Gregorian months (Persian dates in Persian script), weeks starting on Saturday, Sunday or Monday, with the Persian, Gregorian and Hijri date of every day; all of Iran's official occasions and holidays (lunar ones included), international days, ancient Iranian festivals, other countries' holidays and your phone's events; a **date ruler** (drag the days left or right to see any day in all three calendars and how far it is from today; in the year view it moves by month, e.g. March = ۱۰ اسفند – ۱۱ فروردین), a date converter and a month widget. Occasion data: [persian-calendar/events](https://github.com/persian-calendar/events) (CC0), from the University of Tehran's official calendar.
- **Meeting planner** — every city's working day as a bar; see when everyone is at work (or the least bad time), pick a time and send it to the main screen. Working hours and days off are editable per city.
- **Holidays and calendars** — public holidays, weekends and upcoming clock changes under each city; the Persian (Jalali) date in the app and on widgets. Iran's holidays are calculated from the official calendar (lunar dates follow the official month starts from 1430 to 1449 AH, about 2008–2028; outside that range they are calculated and marked approximate); other countries come from [Nager.Date](https://date.nager.at/).
- **Reminders** at another city's time (tap one to change it), optionally added to your calendar; **alerts** before clock changes and for severe weather that most sources agree on.
- **City clock widget** — one city with an analog clock (Android 12+), date and weather; your own **names** for cities; **sunrise and sunset** in the weather screen.
- **Share** the converted times as text, **12/24-hour** and **light/dark** theme, drag to reorder, the ⋮ button (or a long press) on a city for its menu. Works with TalkBack, including the calendar grid and the planner.
- **Updates itself** from this repository's Releases (asks first; Android shows its own install confirmation).

| Live | 5 PM in Melbourne, everywhere | Widget | Dark, 12-hour |
| --- | --- | --- | --- |
| ![Live](docs/main.png) | ![Convert](docs/convert.png) | ![Widget](docs/widget.png) | ![Dark](docs/dark.png) |

## Install

Download `TimeAtlas.apk` from the [latest release](https://github.com/samaliyan/TimeAtlas/releases/latest) and open it.
Android 8.0 or newer.

## Build

Requires JDK 17 and the Android SDK (API 34). Open the project in Android Studio, or run:

```
gradle assembleRelease
```

There are no third-party libraries. Local builds are signed with the debug key; see `signing/README.md`.

## Tests

| What | How |
| --- | --- |
| Core logic (time math, DST, search, storage, share text, weather consensus, Jalali/Hijri calendars, Iran and Nager.Date holidays, meeting planner, sunrise, alerts, reminders) — about 850 checks | `bash tests/run_core.sh` (runs on every build) |
| Full app on Android 8.0 and Android 14 emulators: every screen, widget on the home screen, in-app update from GitHub; screenshots go to the `ui-results-26` / `ui-results-34` branches | *Actions → UI test (emulator) → Run workflow* |

## Weather data

Forecasts: [Open-Meteo.com](https://open-meteo.com/) (ECMWF IFS, NOAA GFS, DWD ICON, UK Met Office models) and
[MET Norway](https://api.met.no/) Locationforecast, both under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
Only city coordinates are sent. Holidays: only a country code and a year are sent to Nager.Date (date.nager.at, or its newer API at nagerholidays.com when the old one has no answer), at most once a month for each country and year (last, this and next year). The newer API lists the holiday itself, not a substitute day off. Open-Meteo is asked at most once an hour (all cities in one request); MET Norway
only after its `Expires` time, with `If-Modified-Since` and an identifying User-Agent, as its terms require.
City coordinates were found with Open-Meteo's geocoding and accepted only when the country and the time zone
matched (`tools/weather_data.py`).

## Releases

Every push builds, lints and tests the app; a push to `main` also signs the APK and publishes it as the GitHub release for the
`versionName` in `app/build.gradle`, with notes from `CHANGELOG.md`. The repository secret `SIGNING_PASSWORD`
is required.
