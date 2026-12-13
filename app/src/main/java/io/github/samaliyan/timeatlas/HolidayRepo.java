package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Public holidays per city. Iran's are calculated on the phone; other countries' are downloaded once
 * per year from Nager.Date and kept (refreshed after 30 days). Screens read from memory and get a
 * callback when new data arrives.
 */
final class HolidayRepo {
    private static final long MAX_AGE = 30L * 24 * 3_600_000L, RETRY = 6L * 3_600_000L;
    @SuppressLint("StaticFieldLeak")   // application context only
    private static HolidayRepo instance;

    private final Context app;
    private final File dir;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "holidays"));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> raw = new ConcurrentHashMap<>();            // "AU|2027" → JSON ("" = none)
    private final Map<String, List<Calendars.Holiday>> parsed = new ConcurrentHashMap<>();
    private final Map<String, Long> attempts = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();

    static synchronized HolidayRepo get(Context c) {
        if (instance == null) instance = new HolidayRepo(c.getApplicationContext());
        return instance;
    }

    private HolidayRepo(Context app) {
        this.app = app;
        dir = new File(app.getFilesDir(), "holidays");
    }

    void addListener(Runnable r) {
        if (!listeners.contains(r)) listeners.add(r);
    }

    void removeListener(Runnable r) {
        listeners.remove(r);
    }

    /** Holidays of a city in a year (national + its state where known); empty when unknown. */
    List<Calendars.Holiday> holidays(City c, int year) {
        if ("IR".equals(c.countryCode)) {
            String k = "IR||" + year;
            List<Calendars.Holiday> l = parsed.get(k);
            if (l == null) parsed.put(k, l = Calendars.iranHolidays(year));
            return l;
        }
        if (c.countryCode.isEmpty()) return Collections.emptyList();
        String region = Holidays.region(c);
        String k = c.countryCode + "|" + region + "|" + year;
        List<Calendars.Holiday> l = parsed.get(k);
        if (l != null) return l;
        String body = rawFor(c.countryCode, year);
        if (body == null) return Collections.emptyList();
        try {
            l = Holidays.parse(body, region);
        } catch (RuntimeException e) {
            l = Collections.emptyList();
        }
        parsed.put(k, l);
        return l;
    }

    /** Holidays on a day (usually none). */
    List<Calendars.Holiday> on(City c, LocalDate d) {
        List<Calendars.Holiday> out = new ArrayList<>();
        for (Calendars.Holiday h : holidays(c, d.getYear())) if (h.date.equals(d)) out.add(h);
        return out;
    }

    Set<LocalDate> dates(City c, int year) {
        Set<LocalDate> s = new HashSet<>();
        for (Calendars.Holiday h : holidays(c, year)) s.add(h.date);
        return s;
    }

    /** True when holidays are known for the city (calculated, or downloaded at least once). */
    boolean known(City c, int year) {
        if ("IR".equals(c.countryCode)) return true;
        String b = rawFor(c.countryCode, year);
        return b != null && !b.isEmpty();
    }

    /** Downloads missing or old years (this year and next) for the cities' countries, in the background. */
    void refresh(List<City> cities) {
        final Set<String> countries = new HashSet<>();
        for (City c : cities) if (!c.countryCode.isEmpty() && !"IR".equals(c.countryCode)) countries.add(c.countryCode);
        if (countries.isEmpty()) return;
        final int year = LocalDate.now(ZoneId.systemDefault()).getYear();
        worker.execute(() -> {
            boolean changed = false;
            for (String cc : countries) {
                for (int y = year; y <= year + 1; y++) changed |= fetchIfNeeded(cc, y);
            }
            if (changed) main.post(() -> {
                for (Runnable r : new ArrayList<>(listeners)) r.run();
            });
        });
    }

    // ------------------------------------------------------------------ storage and network

    private String rawFor(String cc, int year) {
        String k = cc + "|" + year;
        String b = raw.get(k);
        if (b != null) return b;
        File f = new File(dir, cc + "_" + year + ".json");
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            b = new String(readAll(in), StandardCharsets.UTF_8);
            raw.put(k, b);
            return b;
        } catch (IOException e) {
            return null;
        }
    }

    private boolean fetchIfNeeded(String cc, int year) {
        File f = new File(dir, cc + "_" + year + ".json");
        long now = System.currentTimeMillis();
        if (f.isFile() && now - f.lastModified() < MAX_AGE) return false;
        String key = cc + "|" + year;
        Long last = attempts.get(key);
        if (last != null && now - last < RETRY) return false;
        attempts.put(key, now);
        // v3 first (it includes substitute days off); v4 when v3 fails or has nothing (v3 is being retired).
        String body = null;
        for (String url : new String[]{Holidays.v3Url(cc, year), Holidays.v4Url(cc, year)}) {
            try {
                String b = get(url);
                if (!b.isEmpty()) {
                    body = b;
                    break;
                }
                body = "";                        // "not covered" unless the other version has it
            } catch (IOException ignored) {
                // try the other version
            }
        }
        if (body == null) return false;          // offline: keep what we have
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
        raw.put(key, body);
        parsed.keySet().removeIf(k -> k.startsWith(cc + "|") && k.endsWith("|" + year));
        return true;
    }

    /** JSON text; "" when the country is not covered (404 / no content); throws when unreachable. */
    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "TimeAtlas (+https://github.com/samaliyan/TimeAtlas)");
            c.setRequestProperty("Accept", "application/json");
            int st = c.getResponseCode();
            if (st == 404 || st == 204) return "";
            if (st != 200) throw new IOException("http " + st);
            try (InputStream in = c.getInputStream()) {
                return new String(readAll(in), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > 1024 * 1024) throw new IOException("too big");
        }
        return bo.toByteArray();
    }
}
