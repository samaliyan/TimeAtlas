package io.github.samaliyan.timeatlas;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Weather model and the cross-check between sources. Pure Java, unit-tested.
 *
 * <p>Every source gives its own forecast for each hour. For each hour the app shows the consensus:
 * the median temperature, the condition most sources agree on, and a rain chance equal to the share
 * of sources that expect rain. How closely the sources agree is reported as well, so the user can
 * see when a forecast is uncertain.
 */
public final class Weather {
    private Weather() { }

    public static final long HOUR = 3_600_000L;

    /** Simplified condition, ordered from mild to severe. */
    public enum Sky {
        CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, THUNDER;

        public boolean wet() {
            return this == RAIN || this == SNOW || this == THUNDER;
        }

        /** Human label; {@code mmPerHour} grades rain and snow as light / heavy. */
        public String label(boolean day, double mmPerHour) {
            switch (this) {
                case CLEAR: return day ? "Sunny" : "Clear";
                case PARTLY: return "Partly cloudy";
                case CLOUDY: return "Cloudy";
                case FOG: return "Fog";
                case RAIN: return mmPerHour < 0.5 ? "Light rain" : mmPerHour >= 4 ? "Heavy rain" : "Rain";
                case SNOW: return mmPerHour < 0.5 ? "Light snow" : mmPerHour >= 3 ? "Heavy snow" : "Snow";
                default: return "Thunderstorm";
            }
        }
    }

    public enum Agreement { HIGH, MEDIUM, LOW, SINGLE }

    /** One source's value for one hour. Missing numbers are NaN; sky may be null when unknown. */
    public static final class Point {
        public final double temp, precip, humidity, wind;
        public final Sky sky;

        public Point(double temp, double precip, double humidity, double wind, Sky sky) {
            this.temp = temp;
            this.precip = precip;
            this.humidity = humidity;
            this.wind = wind;
            this.sky = sky;
        }

        boolean isWet() {
            return (sky != null && sky.wet()) || (!Double.isNaN(precip) && precip >= 0.1);
        }
    }

    /** A source's forecast: start of the hour (epoch ms) → value. */
    public static final class Series {
        public final String source;
        public final TreeMap<Long, Point> hours = new TreeMap<>();

        public Series(String source) {
            this.source = source;
        }

        public Point at(long hourMs) {
            return hours.get(hourMs);
        }
    }

    /** Consensus for one hour. */
    public static final class Hour {
        public final long start;
        public final double temp, spread, precip, humidity, wind;
        public final Sky sky;
        public final int sources, wetSources;
        public final Agreement agreement;
        public final boolean day;

        Hour(long start, double temp, double spread, double precip, double humidity, double wind, Sky sky,
             int sources, int wetSources, Agreement agreement, boolean day) {
            this.start = start;
            this.temp = temp;
            this.spread = spread;
            this.precip = precip;
            this.humidity = humidity;
            this.wind = wind;
            this.sky = sky;
            this.sources = sources;
            this.wetSources = wetSources;
            this.agreement = agreement;
            this.day = day;
        }

        /** Share of sources expecting rain or snow, 0–100. */
        public int rainChance() {
            return sources == 0 ? 0 : Math.round(100f * wetSources / sources);
        }

        public String label() {
            return sky.label(day, precip);
        }
    }

    /** Consensus for one local calendar day. */
    public static final class Day {
        public final LocalDate date;
        public final double min, max, precip;
        public final Sky sky;
        public final int rainChance, sources;
        public final Agreement agreement;

        Day(LocalDate date, double min, double max, double precip, Sky sky, int rainChance, int sources, Agreement agreement) {
            this.date = date;
            this.min = min;
            this.max = max;
            this.precip = precip;
            this.sky = sky;
            this.rainChance = rainChance;
            this.sources = sources;
            this.agreement = agreement;
        }
    }

    /** All sources for one place plus the consensus built from them. */
    public static final class Forecast {
        public final double lat, lon;
        public final List<Series> sources;
        public final TreeMap<Long, Hour> hours = new TreeMap<>();

        public Forecast(double lat, double lon, List<Series> sources) {
            this.lat = lat;
            this.lon = lon;
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            TreeMap<Long, List<Point>> all = new TreeMap<>();
            for (Series s : sources) {
                for (Map.Entry<Long, Point> e : s.hours.entrySet()) {
                    if (Double.isNaN(e.getValue().temp)) continue;
                    all.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
                }
            }
            for (Map.Entry<Long, List<Point>> e : all.entrySet()) {
                long h = e.getKey();
                boolean day = sunElevation(lat, lon, h + HOUR / 2) > -0.833;
                hours.put(h, combine(h, e.getValue(), day));
            }
        }

        /** Consensus for the hour containing {@code epochMillis}, or null outside the forecast. */
        public Hour at(long epochMillis) {
            return hours.get(Math.floorDiv(epochMillis, HOUR) * HOUR);
        }

        public boolean isEmpty() {
            return hours.isEmpty();
        }

        /** Hours from {@code fromMillis} (its hour included), at most {@code count}. */
        public List<Hour> hoursFrom(long fromMillis, int count) {
            List<Hour> out = new ArrayList<>();
            for (Hour h : hours.tailMap(Math.floorDiv(fromMillis, HOUR) * HOUR, true).values()) {
                if (out.size() >= count) break;
                out.add(h);
            }
            return out;
        }

        /** Daily summaries in the city's time zone, starting with the day of {@code fromMillis}. */
        public List<Day> days(ZoneId zone, long fromMillis) {
            LocalDate first = Instant.ofEpochMilli(fromMillis).atZone(zone).toLocalDate();
            Map<LocalDate, List<Hour>> byDate = new LinkedHashMap<>();
            for (Hour h : hours.values()) {
                LocalDate d = Instant.ofEpochMilli(h.start).atZone(zone).toLocalDate();
                if (d.isBefore(first)) continue;
                byDate.computeIfAbsent(d, k -> new ArrayList<>()).add(h);
            }
            List<Day> out = new ArrayList<>();
            for (Map.Entry<LocalDate, List<Hour>> e : byDate.entrySet()) {
                LocalDate d = e.getKey();
                List<Hour> hs = e.getValue();
                // A day needs most of its hours; the first day may be partly in the past.
                if (hs.size() < 18 && !d.equals(first)) continue;
                out.add(day(d, hs, zone));
            }
            return out;
        }

        private Day day(LocalDate date, List<Hour> hs, ZoneId zone) {
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, precip = 0;
            int chance = 0;
            EnumMap<Sky, Integer> wet = new EnumMap<>(Sky.class), dry = new EnumMap<>(Sky.class);
            for (Hour h : hs) {
                min = Math.min(min, h.temp);
                max = Math.max(max, h.temp);
                if (!Double.isNaN(h.precip)) precip += h.precip;
                int hour = Instant.ofEpochMilli(h.start).atZone(zone).getHour();
                if (hour >= 7 && hour < 21) {
                    chance = Math.max(chance, h.rainChance());
                    (h.sky.wet() ? wet : dry).merge(h.sky, 1, Integer::sum);
                } else if (h.sky.wet()) {
                    chance = Math.max(chance, h.rainChance());
                    wet.merge(h.sky, 1, Integer::sum);
                }
            }
            int wetHours = 0;
            for (int v : wet.values()) wetHours += v;
            Sky sky = wetHours >= 2 ? mostCommon(wet, true) : (dry.isEmpty() ? mostCommon(wet, true) : mostCommon(dry, false));
            if (sky == null) sky = Sky.CLOUDY;

            // Agreement: compare each source's own daily high and whether it expects rain that day.
            List<Double> highs = new ArrayList<>(), lows = new ArrayList<>();
            int rainy = 0, n = 0;
            long from = hs.get(0).start, to = hs.get(hs.size() - 1).start;
            for (Series s : sources) {
                double hi = Double.NEGATIVE_INFINITY, lo = Double.POSITIVE_INFINITY, mm = 0;
                int count = 0, wetCount = 0;
                for (Point p : s.hours.subMap(from, true, to, true).values()) {
                    if (Double.isNaN(p.temp)) continue;
                    hi = Math.max(hi, p.temp);
                    lo = Math.min(lo, p.temp);
                    if (!Double.isNaN(p.precip)) mm += p.precip;
                    if (p.isWet()) wetCount++;
                    count++;
                }
                if (count < Math.max(1, hs.size() * 2 / 3)) continue;     // source does not cover this day
                n++;
                highs.add(hi);
                lows.add(lo);
                if (mm >= 1.0 || wetCount >= 2) rainy++;
            }
            Agreement a;
            if (n < 2) a = Agreement.SINGLE;
            else {
                double spread = Math.max(range(highs), range(lows));
                a = level(spread, rainy, n, 3.0, 6.0);
            }
            return new Day(date, min, max, precip, sky, chance, n, a);
        }
    }

    // ------------------------------------------------------------------ consensus

    /** Combines the sources' values for one hour. {@code pts} must not be empty. */
    static Hour combine(long start, List<Point> pts, boolean day) {
        int n = pts.size();
        double[] temps = new double[n];
        int wet = 0;
        for (int i = 0; i < n; i++) {
            temps[i] = pts.get(i).temp;
            if (pts.get(i).isWet()) wet++;
        }
        double temp = median(temps);
        Arrays.sort(temps);
        double spread = temps[n - 1] - temps[0];

        Sky sky;
        if (wet * 2 > n) {
            // Most sources expect precipitation: which kind do most of them say?
            EnumMap<Sky, Integer> votes = new EnumMap<>(Sky.class);
            for (Point p : pts) if (p.isWet()) votes.merge(p.sky != null && p.sky.wet() ? p.sky : Sky.RAIN, 1, Integer::sum);
            sky = mostCommon(votes, true);
        } else {
            // Dry: the middle of what the sources say about clouds (wet ones count as cloudy).
            List<Sky> dry = new ArrayList<>();
            for (Point p : pts) {
                if (p.sky == null && !p.isWet()) continue;
                dry.add(p.isWet() ? Sky.CLOUDY : p.sky);
            }
            if (dry.isEmpty()) sky = Sky.CLOUDY;
            else {
                Collections.sort(dry);
                sky = dry.get((dry.size() - 1) / 2);
            }
        }
        double precip = median(values(pts, 1)), humidity = median(values(pts, 2)), wind = median(values(pts, 3));
        Agreement a = n < 2 ? Agreement.SINGLE : level(spread, wet, n, 2.5, 5.0);
        return new Hour(start, temp, spread, precip, humidity, wind, sky, n, wet, a, day);
    }

    /** HIGH when temperatures are close and all sources agree on rain or no rain. */
    static Agreement level(double spread, int wet, int n, double closeTemp, double farTemp) {
        int dissent = Math.min(wet, n - wet);
        int temp = spread <= closeTemp ? 2 : spread <= farTemp ? 1 : 0;
        int rain = dissent == 0 ? 2 : (dissent == 1 && n >= 3) ? 1 : 0;
        int l = Math.min(temp, rain);
        return l == 2 ? Agreement.HIGH : l == 1 ? Agreement.MEDIUM : Agreement.LOW;
    }

    private static Sky mostCommon(Map<Sky, Integer> votes, boolean severeWinsTie) {
        Sky best = null;
        int bestN = -1;
        for (Map.Entry<Sky, Integer> e : votes.entrySet()) {      // EnumMap iterates mild → severe
            int c = e.getValue();
            if (c > bestN || (c == bestN && severeWinsTie)) {
                best = e.getKey();
                bestN = c;
            }
        }
        return best;
    }

    private static double[] values(List<Point> pts, int which) {
        double[] v = new double[pts.size()];
        int k = 0;
        for (Point p : pts) {
            double x = which == 1 ? p.precip : which == 2 ? p.humidity : p.wind;
            if (!Double.isNaN(x)) v[k++] = x;
        }
        return Arrays.copyOf(v, k);
    }

    /** Median; NaN for an empty array. Does not modify the input. */
    static double median(double[] v) {
        if (v.length == 0) return Double.NaN;
        double[] c = v.clone();
        Arrays.sort(c);
        int m = c.length / 2;
        return c.length % 2 == 1 ? c[m] : (c[m - 1] + c[m]) / 2;
    }

    private static double range(List<Double> v) {
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (double x : v) {
            lo = Math.min(lo, x);
            hi = Math.max(hi, x);
        }
        return v.isEmpty() ? 0 : hi - lo;
    }

    // ------------------------------------------------------------------ sun & formatting

    /**
     * Height of the sun above the horizon in degrees (NOAA-style approximation, about 0.1° accurate),
     * used to draw day or night icons without trusting any one source.
     */
    public static double sunElevation(double lat, double lon, long epochMillis) {
        double d = epochMillis / 86_400_000.0 + 2440587.5 - 2451545.0;
        double g = Math.toRadians(norm(357.529 + 0.98560028 * d));
        double q = norm(280.459 + 0.98564736 * d);
        double l = Math.toRadians(norm(q + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)));
        double e = Math.toRadians(23.439 - 0.00000036 * d);
        double ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l));
        double dec = Math.asin(Math.sin(e) * Math.sin(l));
        double gmst = norm((18.697374558 + 24.06570982441908 * d) * 15);
        double ha = Math.toRadians(gmst + lon) - ra;
        double phi = Math.toRadians(lat);
        return Math.toDegrees(Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(ha)));
    }

    private static double norm(double deg) {
        double r = deg % 360;
        return r < 0 ? r + 360 : r;
    }

    /** "24°" in Celsius or Fahrenheit; never "-0°". */
    public static String temp(double celsius, boolean fahrenheit) {
        if (Double.isNaN(celsius)) return "–";
        long v = Math.round(fahrenheit ? celsius * 9 / 5 + 32 : celsius);
        return (v == 0 ? "0" : String.valueOf(v)) + "°";
    }

    /** "12 km/h" or "7 mph". */
    public static String wind(double kmh, boolean imperial) {
        if (Double.isNaN(kmh)) return "–";
        return imperial ? Math.round(kmh / 1.609344) + " mph" : Math.round(kmh) + " km/h";
    }

    /** "2.4 mm" / "0.1 in". */
    public static String precip(double mm, boolean imperial) {
        if (Double.isNaN(mm)) return "–";
        return imperial ? String.format(Locale.ENGLISH, "%.2f in", mm / 25.4) : String.format(Locale.ENGLISH, "%.1f mm", mm);
    }

    /** City-local day label: "Today", "Tomorrow" or "Wed". */
    public static String dayName(LocalDate d, ZoneId zone, long nowMillis) {
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate();
        if (d.equals(today)) return "Today";
        if (d.equals(today.plusDays(1))) return "Tomorrow";
        return TimeMath.weekday(ZonedDateTime.of(d.atStartOfDay(), zone));
    }
}
