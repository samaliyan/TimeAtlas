package io.github.samaliyan.timeatlas;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Tests for the weather core: JSON reader, source parsers (on real recorded responses in
 * tests/fixtures), the cross-source consensus, day summaries, sun position and formatting.
 */
public final class WeatherTest {
    private static int passed = 0, failed = 0;
    private static final Path FIX = Paths.get("tests/fixtures");

    public static void main(String[] args) throws Exception {
        jsonDepth();
        json();
        mapping();
        consensus();
        sun();
        format();
        fixtures();
        System.out.println("\nWeather passed: " + passed + "   Failed: " + failed);
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ JSON

    static void json() {
        Map<String, Object> m = Json.obj(Json.parse(" {\"a\": [1, -2.5e2, true, null, \"x\\u00e9\\n\\\"\"], \"b\": {}, \"c\": []} "));
        List<Object> a = Json.arr(m, "a");
        check(a.size() == 5 && Json.num(a, 0) == 1 && Json.num(a, 1) == -250, "numbers");
        check(Boolean.TRUE.equals(a.get(2)) && a.get(3) == null, "true and null");
        check("xé\n\"".equals(a.get(4)), "string escapes");
        check(Json.obj(m, "b").isEmpty() && Json.arr(m, "c").isEmpty(), "empty object and array");
        check(Double.isNaN(Json.num(a, 3)) && Double.isNaN(Json.num(a, 99)) && Double.isNaN(Json.num(m, "zz")), "missing → NaN");
        for (String bad : new String[]{"", "{", "[1,]", "{\"a\":}", "01", "1.", "\"abc", "{\"a\":1}x", "tru", "[1 2]", "\"a\u0001\""}) {
            boolean threw = false;
            try {
                Json.parse(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "rejects invalid JSON: " + bad.replace("\u0001", "\\u0001"));
        }
    }

    // ------------------------------------------------------------------ mapping

    static void mapping() {
        check(WeatherSources.wmo(0) == Weather.Sky.CLEAR && WeatherSources.wmo(2) == Weather.Sky.PARTLY
                && WeatherSources.wmo(3) == Weather.Sky.CLOUDY && WeatherSources.wmo(45) == Weather.Sky.FOG
                && WeatherSources.wmo(53) == Weather.Sky.RAIN && WeatherSources.wmo(65) == Weather.Sky.RAIN
                && WeatherSources.wmo(81) == Weather.Sky.RAIN && WeatherSources.wmo(73) == Weather.Sky.SNOW
                && WeatherSources.wmo(86) == Weather.Sky.SNOW && WeatherSources.wmo(95) == Weather.Sky.THUNDER
                && WeatherSources.wmo(42) == null, "WMO codes");
        check(WeatherSources.metSymbol("clearsky_day") == Weather.Sky.CLEAR, "MET clearsky");
        check(WeatherSources.metSymbol("fair_night") == Weather.Sky.PARTLY, "MET fair");
        check(WeatherSources.metSymbol("partlycloudy_polartwilight") == Weather.Sky.PARTLY, "MET partlycloudy");
        check(WeatherSources.metSymbol("cloudy") == Weather.Sky.CLOUDY && WeatherSources.metSymbol("fog") == Weather.Sky.FOG, "MET cloudy/fog");
        check(WeatherSources.metSymbol("lightrainshowers_day") == Weather.Sky.RAIN, "MET rain showers");
        check(WeatherSources.metSymbol("heavysleet") == Weather.Sky.SNOW && WeatherSources.metSymbol("snow") == Weather.Sky.SNOW, "MET snow/sleet");
        check(WeatherSources.metSymbol("rainandthunder") == Weather.Sky.THUNDER
                && WeatherSources.metSymbol("lightssnowshowersandthunder_day") == Weather.Sky.THUNDER, "MET thunder");
        check(WeatherSources.metSymbol(null) == null && WeatherSources.metSymbol("whatever") == null, "MET unknown");
        check(WeatherSources.metUrl(35.689198, 51.38897).endsWith("lat=35.6892&lon=51.3890"), "MET: 4 decimals, dot separator");
        check(WeatherSources.openMeteoUrl(new double[]{1, 2}, new double[]{3, -4}).contains("latitude=1.0000,2.0000&longitude=3.0000,-4.0000"),
                "Open-Meteo: several places in one request");
        check(WeatherSources.sameZone("Europe/Kiev", "Europe/Kyiv") || !zoneExists("Europe/Kyiv"), "renamed zones are equal");
        check(!WeatherSources.sameZone("Europe/Kiev", "Europe/Moscow"), "different zones differ");
        check(WeatherSources.sameZone("Asia/Kolkata", "Asia/Calcutta"), "Kolkata = Calcutta");
        String geo = "{\"results\":[{\"name\":\"Victoria\",\"latitude\":-4.62,\"longitude\":55.45,\"country_code\":\"SC\",\"timezone\":\"Indian/Mahe\",\"population\":22000},"
                + "{\"name\":\"Victoria\",\"latitude\":48.43,\"longitude\":-123.37,\"country_code\":\"CA\",\"timezone\":\"America/Vancouver\",\"population\":289625},"
                + "{\"name\":\"Victoria\",\"latitude\":28.8,\"longitude\":-97.0,\"country_code\":\"US\",\"timezone\":\"America/Chicago\",\"population\":67000}]}";
        double[] g = WeatherSources.pickGeocode(geo, "CA", "America/Vancouver");
        check(g != null && g[0] == 48.43, "geocode picks matching country and zone");
        check(WeatherSources.pickGeocode(geo, "AU", "Australia/Melbourne") == null, "geocode refuses a wrong place");
        check(WeatherSources.pickGeocode("{}", "CA", "America/Vancouver") == null, "geocode: no results");
        Weather.Series cs = new Weather.Series("ECMWF");
        cs.hours.put(3_600_000L, new Weather.Point(12.345, Double.NaN, 55, 7.5, Weather.Sky.RAIN));
        cs.hours.put(7_200_000L, new Weather.Point(-3, 0, Double.NaN, 0, null));
        java.util.Map<String, String> meta = new java.util.LinkedHashMap<>();
        meta.put("fetched", "123");
        java.util.Map<String, String> back = new java.util.HashMap<>();
        List<Weather.Series> dec = WeatherSources.decode(WeatherSources.encode(meta, Arrays.asList(cs)), back);
        check(dec.size() == 1 && dec.get(0).source.equals("ECMWF") && "123".equals(back.get("fetched")), "cache round trip");
        Weather.Point q = dec.get(0).at(3_600_000L), q2 = dec.get(0).at(7_200_000L);
        check(Math.abs(q.temp - 12.35) < 0.001 && Double.isNaN(q.precip) && q.sky == Weather.Sky.RAIN
                && q2.sky == null && Double.isNaN(q2.humidity), "cache keeps values, missing values and conditions");
        check(WeatherSources.decode("garbage", back).isEmpty() && WeatherSources.decode(null, back).isEmpty()
                && WeatherSources.decode("TA1\nS\tX\n1\tx\t\t\t\t\n", back).isEmpty(), "damaged cache is ignored");
    }

    // ------------------------------------------------------------------ consensus

    static Weather.Point p(double t, double mm, Weather.Sky sky) {
        return new Weather.Point(t, mm, 50, 10, sky);
    }

    static void consensus() {
        Weather.Hour h = Weather.combine(0, Arrays.asList(p(20, 0, Weather.Sky.CLEAR), p(21, 0, Weather.Sky.CLEAR),
                p(22, 0, Weather.Sky.PARTLY), p(19, 0, Weather.Sky.CLEAR), p(20.5, 0, Weather.Sky.CLEAR)), true);
        check(h.temp == 20.5 && h.spread == 3 && h.sky == Weather.Sky.CLEAR, "median temperature, spread, clear");
        check(h.rainChance() == 0 && h.sources == 5, "no rain from 5 sources");
        check(h.agreement == Weather.Agreement.MEDIUM, "3° spread → medium agreement (" + h.agreement + ")");

        h = Weather.combine(0, Arrays.asList(p(10, 1.2, Weather.Sky.RAIN), p(11, 0.8, Weather.Sky.RAIN),
                p(10, 0, Weather.Sky.CLOUDY), p(10.5, 2.0, Weather.Sky.THUNDER), p(10, 0.3, Weather.Sky.RAIN)), true);
        check(h.sky == Weather.Sky.RAIN && h.rainChance() == 80, "4 of 5 wet → rain, 80% (" + h.sky + " " + h.rainChance() + ")");
        check(h.precip == 0.8, "median precipitation");
        check(h.agreement == Weather.Agreement.MEDIUM, "one source disagrees about rain → medium");

        h = Weather.combine(0, Arrays.asList(p(10, 0, Weather.Sky.CLEAR), p(10, 0, Weather.Sky.CLOUDY),
                p(10, 3, Weather.Sky.RAIN), p(10, 2, Weather.Sky.RAIN)), true);
        check(!h.sky.wet() && h.rainChance() == 50, "2 of 4 wet is not a majority → dry sky, 50%");
        check(h.agreement == Weather.Agreement.LOW, "even split on rain → low agreement");

        h = Weather.combine(0, Arrays.asList(p(-2, 1, Weather.Sky.SNOW), p(-1, 1, Weather.Sky.SNOW), p(0, 1, Weather.Sky.RAIN)), false);
        check(h.sky == Weather.Sky.SNOW && h.label().equals("Snow"), "snow wins the vote");
        h = Weather.combine(0, Arrays.asList(p(5, 0.5, null), p(5, 0.4, Weather.Sky.CLOUDY), p(5, 0, Weather.Sky.CLOUDY)), true);
        check(h.sky == Weather.Sky.RAIN, "precipitation without a code still counts as rain (" + h.sky + ")");
        h = Weather.combine(0, Arrays.asList(p(15, 0, Weather.Sky.CLEAR), p(25, 0, Weather.Sky.CLEAR)), true);
        check(h.agreement == Weather.Agreement.LOW && h.temp == 20, "10° apart → low agreement");
        h = Weather.combine(0, Arrays.asList(p(15, 0, Weather.Sky.CLEAR)), true);
        check(h.agreement == Weather.Agreement.SINGLE, "one source → not verified");
        h = Weather.combine(0, Arrays.asList(p(15, 0, Weather.Sky.CLEAR), p(15.4, 0, Weather.Sky.PARTLY), p(14.8, 0, Weather.Sky.CLEAR)), false);
        check(h.agreement == Weather.Agreement.HIGH && h.label().equals("Clear"), "close and all dry → high; night label");
        h = Weather.combine(0, Arrays.asList(p(15, 0, Weather.Sky.CLEAR), p(15, 0, Weather.Sky.CLOUDY), p(15, 0, Weather.Sky.FOG)), true);
        check(h.sky == Weather.Sky.CLOUDY, "dry sky is the middle opinion");
        check(Weather.median(new double[]{3, 1, 2}) == 2 && Weather.median(new double[]{4, 1, 2, 3}) == 2.5
                && Double.isNaN(Weather.median(new double[0])), "median");

        // Forecast + days: two synthetic sources over 3 days in Dubai (a whole-hour zone, so days start on a UTC hour).
        ZoneId teh = ZoneId.of("Asia/Dubai");
        long start = ZonedDateTime.of(2026, 12, 14, 0, 0, 0, 0, teh).toInstant().toEpochMilli();
        start = Math.floorDiv(start, Weather.HOUR) * Weather.HOUR;
        Weather.Series a = new Weather.Series("A"), b = new Weather.Series("B");
        for (int i = 0; i < 72; i++) {
            long t = start + i * Weather.HOUR;
            int localHour = Instant.ofEpochMilli(t).atZone(teh).getHour();
            double temp = 5 + 10 * Math.sin((localHour - 9) / 24.0 * 2 * Math.PI);
            boolean rainy = i >= 48 && localHour >= 10 && localHour <= 16;
            a.hours.put(t, p(temp, rainy ? 1 : 0, rainy ? Weather.Sky.RAIN : Weather.Sky.CLEAR));
            b.hours.put(t, p(temp + 1, rainy ? 2 : 0, rainy ? Weather.Sky.RAIN : Weather.Sky.PARTLY));
        }
        Weather.Forecast f = new Weather.Forecast(25.2, 55.3, Arrays.asList(a, b));
        check(f.hours.size() == 72, "72 consensus hours");
        check(f.at(start + 90 * 60_000L) == f.hours.get(start + Weather.HOUR), "at() finds the hour of an instant");
        check(f.at(start - Weather.HOUR) == null && f.at(start + 72 * Weather.HOUR) == null, "outside the forecast → null");
        List<Weather.Day> days = f.days(teh, start);
        check(days.size() == 3, "three days (" + days.size() + ")");
        check(days.get(0).sky == Weather.Sky.CLEAR || days.get(0).sky == Weather.Sky.PARTLY, "dry day");
        check(days.get(2).sky == Weather.Sky.RAIN && days.get(2).rainChance == 100, "rainy third day");
        check(Math.abs(days.get(0).max - 15.5) < 0.6 && Math.abs(days.get(0).min - (-4.5)) < 0.6,
                "day high/low (" + days.get(0).min + ", " + days.get(0).max + ")");
        check(days.get(0).agreement == Weather.Agreement.HIGH && days.get(0).sources == 2, "two close sources agree");
        check(f.hoursFrom(start + 30 * 60_000L, 24).size() == 24 && f.hoursFrom(start, 24).get(0).start == start, "hours from now");
        check(f.hours.get(start + 12 * Weather.HOUR).day && !f.hours.get(start).day, "noon is day, midnight is night");
    }

    // ------------------------------------------------------------------ sun

    static void sun() {
        long noonTehran = ZonedDateTime.of(2026, 6, 21, 12, 0, 0, 0, ZoneId.of("Asia/Tehran")).toInstant().toEpochMilli();
        double el = Weather.sunElevation(35.69, 51.42, noonTehran);
        check(el > 70 && el < 80, "Tehran midsummer noon: sun ~77° (" + el + ")");
        long midnight = ZonedDateTime.of(2026, 6, 21, 0, 30, 0, 0, ZoneId.of("Asia/Tehran")).toInstant().toEpochMilli();
        check(Weather.sunElevation(35.69, 51.42, midnight) < -20, "Tehran midnight: sun below");
        long melb = ZonedDateTime.of(2026, 12, 21, 13, 0, 0, 0, ZoneId.of("Australia/Melbourne")).toInstant().toEpochMilli();
        double em = Weather.sunElevation(-37.81, 144.96, melb);
        check(em > 70 && em < 77, "Melbourne midsummer ~13:00 (DST): ~75° (" + em + ")");
        long equinox = Instant.parse("2026-03-20T12:00:00Z").toEpochMilli();
        double eq = Weather.sunElevation(0, 0, equinox);
        check(eq > 85, "equator equinox noon: nearly overhead (" + eq + ")");
    }

    static void format() {
        check(Weather.temp(23.6, false).equals("24°") && Weather.temp(-0.4, false).equals("0°")
                && Weather.temp(-3.6, false).equals("-4°"), "°C formatting, no -0");
        check(Weather.temp(20, true).equals("68°") && Weather.temp(-40, true).equals("-40°"), "°F");
        check(Weather.temp(Double.NaN, false).equals("–"), "missing temperature");
        check(Weather.wind(16.09, true).equals("10 mph") && Weather.wind(12.4, false).equals("12 km/h"), "wind");
        check(Weather.precip(2.54, true).equals("0.10 in") && Weather.precip(2.44, false).equals("2.4 mm"), "precipitation");
        java.util.Locale old = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("fa-IR"));
        try {
            check(Weather.precip(2.44, false).equals("2.4 mm"), "Latin digits under a Persian locale");
            check(WeatherSources.coord(35.5).equals("35.5000"), "coordinates use a dot under a Persian locale");
        } finally {
            java.util.Locale.setDefault(old);
        }
        ZoneId z = ZoneId.of("Asia/Tehran");
        long now = ZonedDateTime.of(2026, 12, 13, 22, 0, 0, 0, z).toInstant().toEpochMilli();
        check(Weather.dayName(LocalDate.of(2026, 12, 13), z, now).equals("Today")
                && Weather.dayName(LocalDate.of(2026, 12, 14), z, now).equals("Tomorrow")
                && Weather.dayName(LocalDate.of(2026, 12, 16), z, now).equals("Wed"), "day names");
        check(Weather.Sky.RAIN.label(true, 0.2).equals("Light rain") && Weather.Sky.RAIN.label(true, 5).equals("Heavy rain")
                && Weather.Sky.CLEAR.label(true, 0).equals("Sunny"), "labels");
    }

    // ------------------------------------------------------------------ real responses

    static void fixtures() throws Exception {
        Path om = FIX.resolve("openmeteo_3cities.json");
        if (!Files.exists(om)) {
            System.out.println("(no fixtures yet)");
            return;
        }
        List<Map<String, Object>> places = WeatherSources.openMeteoLocations(read(om));
        check(places.size() == 3, "Open-Meteo: 3 places in one answer");
        String[] names = {"tehran", "melbourne", "new_york"};
        double[][] ll = {{35.6944, 51.4215}, {-37.814, 144.9633}, {40.7143, -74.006}};
        for (int i = 0; i < 3; i++) {
            // Independent check of the sun calculation against Open-Meteo's own day/night flag.
            Map<String, Object> hourly = Json.obj(places.get(i), "hourly");
            List<Object> times = Json.arr(hourly, "time"), isDay = Json.arr(hourly, "is_day_gfs_seamless");
            int same = 0, total = 0;
            for (int k = 0; k < times.size(); k++) {
                double flag = Json.num(isDay, k);
                if (Double.isNaN(flag)) continue;
                // Open-Meteo's flag is for the exact time stamp.
                long t = (long) Json.num(times, k) * 1000L;
                boolean ours = Weather.sunElevation(ll[i][0], ll[i][1], t) > -0.833;
                total++;
                if (ours == (flag == 1)) same++;
            }
            check(total > 200 && same == total, names[i] + ": sun position matches Open-Meteo day/night (" + same + "/" + total + ")");
            List<Weather.Series> om3 = WeatherSources.parseOpenMeteo(places.get(i));
            check(om3.size() == WeatherSources.MODELS.length, names[i] + ": every model answered (" + om3.size() + ")");
            for (Weather.Series s : om3) {
                check(s.hours.size() >= 150, names[i] + " " + s.source + ": at least 6 days of hours (" + s.hours.size() + ")");
                boolean codes = false;
                for (Weather.Point pt : s.hours.values()) if (pt.sky != null) codes = true;
                check(codes, names[i] + " " + s.source + ": has weather codes");
            }
            Weather.Series met = WeatherSources.parseMet(read(FIX.resolve("met_" + names[i] + ".json")));
            check(met.hours.size() >= 200, names[i] + " MET: hourly points incl. interpolated 6-hour part (" + met.hours.size() + ")");
            Long first = met.hours.firstKey();
            check(first % Weather.HOUR == 0, names[i] + " MET: hours are aligned");
            long gaps = 0;
            Long prev = null;
            for (Long k : met.hours.keySet()) {
                if (prev != null && k - prev != Weather.HOUR) gaps++;
                prev = k;
            }
            check(gaps == 0, names[i] + " MET: no holes after interpolation (" + gaps + ")");
            List<Weather.Series> all = new ArrayList<>(om3);
            all.add(met);
            Weather.Forecast f = new Weather.Forecast(ll[i][0], ll[i][1], all);
            // Cross-check: during the first 2 days the sources must be broadly consistent (real data sanity).
            int checked = 0, wild = 0;
            for (Weather.Hour h : f.hoursFrom(met.hours.firstKey(), 48)) {
                checked++;
                if (h.spread > 12) wild++;
                if (h.sources < 4) check(false, names[i] + ": hour with only " + h.sources + " sources in the first 2 days");
            }
            check(checked == 48 && wild == 0, names[i] + ": sources within 12° of each other for 48 h (" + wild + " wild hours)");
            List<Weather.Day> days = f.days(ZoneId.of(i == 0 ? "Asia/Tehran" : i == 1 ? "Australia/Melbourne" : "America/New_York"),
                    met.hours.firstKey());
            check(days.size() >= 8, names[i] + ": at least 8 daily summaries (" + days.size() + ")");
            for (Weather.Day d : days) check(d.max >= d.min && d.sources >= 1, names[i] + " " + d.date + ": sane day");
            Weather.Hour now = f.at(met.hours.firstKey());
            System.out.printf(java.util.Locale.ROOT, "  %s now: %s %.1f°C (spread %.1f), rain %d%%, %d sources, %s%n",
                    names[i], now.label(), now.temp, now.spread, now.rainChance(), now.sources, now.agreement);
            for (Weather.Day d : days.subList(0, Math.min(3, days.size())))
                System.out.printf(java.util.Locale.ROOT, "     %s  %s  %.0f..%.0f  rain %d%%  %s%n", d.date, d.sky, d.min, d.max, d.rainChance, d.agreement);
        }
    }

    static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    static boolean zoneExists(String z) {
        try {
            ZoneId.of(z);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** A hostile answer nested very deep is refused with an error the callers catch, not a crashed thread. */
    static void jsonDepth() {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 100000; i++) deep.append('[');
        boolean refused = false;
        try {
            Json.parse(deep.toString());
        } catch (RuntimeException e) {
            refused = true;
        }
        check(refused, "JSON nested 100000 deep is refused as an error");
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < 30; i++) ok.append("{\"a\":[");
        ok.append("1");
        for (int i = 0; i < 30; i++) ok.append("]}");
        boolean parsed;
        try {
            parsed = Json.parse(ok.toString()) != null;
        } catch (RuntimeException e) {
            parsed = false;
        }
        check(parsed, "JSON nested 60 levels (objects and arrays) still reads");
    }

    static void check(boolean ok, String what) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }
}
