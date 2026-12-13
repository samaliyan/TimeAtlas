package io.github.samaliyan.timeatlas;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The weather sources: where to ask and how to read the answers. Pure Java, tested with real responses.
 *
 * <ul>
 *   <li>Open-Meteo, one request for all cities, returning four independent global models:
 *       ECMWF IFS 9 km (European Centre), GFS (NOAA, USA), ICON (DWD, Germany), UK Met Office.</li>
 *   <li>MET Norway Locationforecast, one request per city: the Norwegian Meteorological Institute.</li>
 * </ul>
 * Both are free, need no key and are licensed CC BY 4.0 (credited in the app).
 */
public final class WeatherSources {
    private WeatherSources() { }

    /** Open-Meteo model IDs and their display names, in display order. */
    static final String[][] MODELS = {
            {"ecmwf_ifs", "ECMWF"},
            {"gfs_seamless", "NOAA GFS"},
            {"icon_seamless", "DWD ICON"},
            {"ukmo_seamless", "UK Met Office"},
    };
    static final String MET = "MET Norway";
    static final String OM_HOST = "api.open-meteo.com", MET_HOST = "api.met.no", GEO_HOST = "geocoding-api.open-meteo.com";
    private static final String HOURLY = "temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m";

    /** Every source name, in display order. */
    static List<String> allSourceNames() {
        List<String> l = new ArrayList<>();
        for (String[] m : MODELS) l.add(m[1]);
        l.add(MET);
        return l;
    }

    // ------------------------------------------------------------------ Open-Meteo

    /** One request for several places (yesterday + 10 days, hourly, UTC epoch seconds). */
    static String openMeteoUrl(double[] lats, double[] lons) {
        StringBuilder la = new StringBuilder(), lo = new StringBuilder(), models = new StringBuilder();
        for (int i = 0; i < lats.length; i++) {
            if (i > 0) {
                la.append(',');
                lo.append(',');
            }
            la.append(coord(lats[i]));
            lo.append(coord(lons[i]));
        }
        for (String[] m : MODELS) models.append(models.length() > 0 ? "," : "").append(m[0]);
        return "https://" + OM_HOST + "/v1/forecast?latitude=" + la + "&longitude=" + lo + "&hourly=" + HOURLY
                + "&models=" + models + "&past_days=1&forecast_days=10&timeformat=unixtime&timezone=GMT&wind_speed_unit=kmh";
    }

    /** Splits the answer for several places into one JSON object per place (same order as the request). */
    static List<Map<String, Object>> openMeteoLocations(String body) {
        Object root = Json.parse(body);
        List<Map<String, Object>> out = new ArrayList<>();
        if (root instanceof Map) {
            Map<String, Object> m = Json.obj(root);
            if (Boolean.TRUE.equals(m.get("error"))) throw new IllegalArgumentException("Open-Meteo: " + Json.str(m, "reason"));
            out.add(m);
        } else {
            for (Object o : Json.arr(root)) out.add(Json.obj(o));
        }
        return out;
    }

    /** One Series per model with data. Keys look like temperature_2m_ecmwf_ifs025. */
    static List<Weather.Series> parseOpenMeteo(Map<String, Object> place) {
        List<Weather.Series> out = new ArrayList<>();
        Map<String, Object> hourly = Json.obj(place, "hourly");
        List<Object> time = Json.arr(hourly, "time");
        if (time == null) return out;
        for (String[] m : MODELS) {
            String sfx = "_" + m[0];
            List<Object> t = Json.arr(hourly, "temperature_2m" + sfx);
            if (t == null && MODELS.length == 1) t = Json.arr(hourly, "temperature_2m");
            if (t == null) continue;
            List<Object> p = Json.arr(hourly, "precipitation" + sfx), rh = Json.arr(hourly, "relative_humidity_2m" + sfx),
                    w = Json.arr(hourly, "wind_speed_10m" + sfx), code = Json.arr(hourly, "weather_code" + sfx);
            Weather.Series s = new Weather.Series(m[1]);
            for (int i = 0; i < time.size(); i++) {
                double temp = Json.num(t, i);
                if (Double.isNaN(temp)) continue;          // model has no data for this hour (beyond its range)
                long hour = (long) Json.num(time, i) * 1000L;
                double c = Json.num(code, i);
                s.hours.put(hour, new Weather.Point(temp, Json.num(p, i), Json.num(rh, i), Json.num(w, i),
                        Double.isNaN(c) ? null : wmo((int) c)));
            }
            if (!s.hours.isEmpty()) out.add(s);
        }
        return out;
    }

    /** WMO weather interpretation code → condition. */
    static Weather.Sky wmo(int code) {
        if (code == 0) return Weather.Sky.CLEAR;
        if (code == 1 || code == 2) return Weather.Sky.PARTLY;
        if (code == 3) return Weather.Sky.CLOUDY;
        if (code == 45 || code == 48) return Weather.Sky.FOG;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return Weather.Sky.RAIN;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Weather.Sky.SNOW;
        if (code >= 95 && code <= 99) return Weather.Sky.THUNDER;
        return null;
    }

    // ------------------------------------------------------------------ MET Norway

    /** MET wants at most 4 decimals in coordinates. */
    static String metUrl(double lat, double lon) {
        return "https://" + MET_HOST + "/weatherapi/locationforecast/2.0/compact?lat=" + coord(lat) + "&lon=" + coord(lon);
    }

    /**
     * MET gives instants (temperature, humidity, wind) hourly for ~2.5 days, then every 6 hours,
     * each with a symbol and precipitation for the next 1 or 6 hours. Hours between instants get
     * linearly interpolated temperature/humidity/wind; symbol and rain come from the period covering the hour.
     */
    static Weather.Series parseMet(String body) {
        Map<String, Object> root = Json.obj(Json.parse(body));
        List<Object> ts = Json.arr(Json.obj(root, "properties"), "timeseries");
        Weather.Series s = new Weather.Series(MET);
        if (ts == null) return s;
        List<long[]> times = new ArrayList<>();
        List<double[]> inst = new ArrayList<>();
        List<Object[]> periods = new ArrayList<>();     // {startMs, hours, sky, mmPerHour}
        for (Object o : ts) {
            Map<String, Object> e = Json.obj(o);
            String iso = Json.str(e, "time");
            if (iso == null) continue;
            long t;
            try {
                t = Instant.parse(iso).toEpochMilli();
            } catch (RuntimeException ex) {
                continue;
            }
            Map<String, Object> data = Json.obj(e, "data");
            Map<String, Object> d = Json.obj(Json.obj(data, "instant"), "details");
            double temp = Json.num(d, "air_temperature");
            if (!Double.isNaN(temp)) {
                times.add(new long[]{t});
                inst.add(new double[]{temp, Json.num(d, "relative_humidity"), Json.num(d, "wind_speed") * 3.6});
            }
            for (int hrs : new int[]{1, 6}) {
                Map<String, Object> next = Json.obj(data, "next_" + hrs + "_hours");
                if (next == null) continue;
                Weather.Sky sky = metSymbol(Json.str(Json.obj(next, "summary"), "symbol_code"));
                double mm = Json.num(Json.obj(next, "details"), "precipitation_amount");
                periods.add(new Object[]{t, hrs, sky, Double.isNaN(mm) ? Double.NaN : mm / hrs});
                break;      // the shortest period is the most precise
            }
        }
        for (int k = 0; k < times.size(); k++) {
            long t0 = times.get(k)[0];
            long t1 = k + 1 < times.size() ? times.get(k + 1)[0] : t0 + Weather.HOUR;
            if (t1 - t0 > 6 * Weather.HOUR || t1 <= t0) t1 = t0 + Weather.HOUR;
            double[] a = inst.get(k), b = k + 1 < inst.size() ? inst.get(k + 1) : a;
            for (long h = t0; h < t1; h += Weather.HOUR) {
                double f = (h - t0) / (double) (t1 - t0);
                Object[] per = period(periods, h);
                if (per == null) continue;
                s.hours.put(h, new Weather.Point(lerp(a[0], b[0], f), (Double) per[3], lerp(a[1], b[1], f),
                        lerp(a[2], b[2], f), (Weather.Sky) per[2]));
            }
        }
        return s;
    }

    private static Object[] period(List<Object[]> periods, long hour) {
        Object[] best = null;
        for (Object[] p : periods) {
            long start = (Long) p[0];
            int hrs = (Integer) p[1];
            if (hour >= start && hour < start + hrs * Weather.HOUR && (best == null || hrs < (Integer) best[1])) best = p;
        }
        return best;
    }

    /** "lightrainshowers_day" → RAIN, "partlycloudy_night" → PARTLY … */
    static Weather.Sky metSymbol(String code) {
        if (code == null) return null;
        String c = code.toLowerCase(Locale.ROOT);
        int u = c.indexOf('_');
        if (u > 0) c = c.substring(0, u);
        if (c.contains("thunder")) return Weather.Sky.THUNDER;
        if (c.contains("snow") || c.contains("sleet")) return Weather.Sky.SNOW;
        if (c.contains("rain")) return Weather.Sky.RAIN;
        switch (c) {
            case "clearsky": return Weather.Sky.CLEAR;
            case "fair":
            case "partlycloudy": return Weather.Sky.PARTLY;
            case "cloudy": return Weather.Sky.CLOUDY;
            case "fog": return Weather.Sky.FOG;
            default: return null;
        }
    }

    // ------------------------------------------------------------------ geocoding (zone-only entries)

    static String geocodeUrl(String name) {
        try {
            return "https://" + GEO_HOST + "/v1/search?count=20&language=en&format=json&name="
                    + java.net.URLEncoder.encode(name, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Picks the result in the same country and the same time zone (by offsets) as the entry,
     * preferring the largest population. Returns {lat, lon} or null when nothing matches safely.
     */
    static double[] pickGeocode(String body, String countryCode, String zoneId) {
        List<Object> results = Json.arr(Json.obj(Json.parse(body)), "results");
        if (results == null) return null;
        double[] best = null;
        double bestPop = -1;
        for (Object o : results) {
            Map<String, Object> r = Json.obj(o);
            String cc = Json.str(r, "country_code"), tz = Json.str(r, "timezone");
            if (tz == null || (!countryCode.isEmpty() && !countryCode.equalsIgnoreCase(cc))) continue;
            if (!sameZone(tz, zoneId)) continue;
            double pop = Json.num(r, "population");
            if (Double.isNaN(pop)) pop = 0;
            if (pop > bestPop) {
                bestPop = pop;
                best = new double[]{Json.num(r, "latitude"), Json.num(r, "longitude")};
            }
        }
        return best != null && !Double.isNaN(best[0]) && !Double.isNaN(best[1]) ? best : null;
    }

    /** Same zone or one that keeps identical clocks for the next two years (handles renamed zones). */
    static boolean sameZone(String a, String b) {
        if (a.equals(b)) return true;
        try {
            java.time.ZoneId za = java.time.ZoneId.of(a), zb = java.time.ZoneId.of(b);
            long t = System.currentTimeMillis();
            for (int i = 0; i < 105; i++, t += 7 * 24 * Weather.HOUR) {
                Instant at = Instant.ofEpochMilli(t);
                if (!za.getRules().getOffset(at).equals(zb.getRules().getOffset(at))) return false;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ cache file format

    /**
     * Compact text form of downloaded series for the on-phone cache:
     * {@code #key<TAB>value} metadata lines, {@code S<TAB>source} starts a series, then
     * {@code hourMs<TAB>temp<TAB>precip<TAB>humidity<TAB>wind<TAB>sky} (empty = missing).
     */
    static String encode(Map<String, String> meta, List<Weather.Series> series) {
        StringBuilder sb = new StringBuilder("TA1\n");
        for (Map.Entry<String, String> e : meta.entrySet()) {
            sb.append('#').append(e.getKey()).append('\t').append(e.getValue().replace('\n', ' ').replace('\t', ' ')).append('\n');
        }
        for (Weather.Series s : series) {
            sb.append("S\t").append(s.source).append('\n');
            for (Map.Entry<Long, Weather.Point> e : s.hours.entrySet()) {
                Weather.Point p = e.getValue();
                sb.append(e.getKey()).append('\t').append(n(p.temp)).append('\t').append(n(p.precip)).append('\t')
                        .append(n(p.humidity)).append('\t').append(n(p.wind)).append('\t')
                        .append(p.sky == null ? "" : p.sky.name()).append('\n');
            }
        }
        return sb.toString();
    }

    /** Reads {@link #encode} output into {@code meta} and returns the series; broken lines are skipped. */
    static List<Weather.Series> decode(String text, Map<String, String> meta) {
        List<Weather.Series> out = new ArrayList<>();
        if (text == null || !text.startsWith("TA1\n")) return out;
        Weather.Series cur = null;
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.equals("TA1")) continue;
            String[] f = line.split("\t", -1);
            if (line.charAt(0) == '#') {
                if (f.length == 2) meta.put(f[0].substring(1), f[1]);
            } else if (f[0].equals("S") && f.length == 2) {
                cur = new Weather.Series(f[1]);
                out.add(cur);
            } else if (cur != null && f.length == 6) {
                try {
                    Weather.Sky sky = f[5].isEmpty() ? null : Weather.Sky.valueOf(f[5]);
                    cur.hours.put(Long.parseLong(f[0]), new Weather.Point(d(f[1]), d(f[2]), d(f[3]), d(f[4]), sky));
                } catch (IllegalArgumentException ignored) {
                    // damaged line
                }
            }
        }
        out.removeIf(x -> x.hours.isEmpty());
        return out;
    }

    private static String n(double v) {
        return Double.isNaN(v) ? "" : String.format(Locale.ROOT, "%.2f", v);
    }

    private static double d(String s) {
        return s.isEmpty() ? Double.NaN : Double.parseDouble(s);
    }

    // ------------------------------------------------------------------ helpers

    static String coord(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    private static double lerp(double a, double b, double f) {
        if (Double.isNaN(a)) return b;
        if (Double.isNaN(b)) return a;
        return a + (b - a) * f;
    }
}
