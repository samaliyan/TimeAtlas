package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Downloads, caches and serves the forecasts. One background thread does all network and file work;
 * screens read the in-memory result and get a callback on the main thread when it changes.
 *
 * <p>Etiquette towards the free services: Open-Meteo is asked at most once an hour, with all cities in
 * a single request; MET Norway is asked per city only after its {@code Expires} time and with
 * {@code If-Modified-Since}, using an identifying User-Agent as its terms require. Failed attempts
 * back off for 10 minutes.
 */
final class WeatherRepo {

    interface Listener {
        void onWeatherChanged();
    }

    /** What is known about one place. Fields are written on the worker thread and read on the main thread. */
    static final class Place {
        final String id;
        final double lat, lon;
        volatile List<Weather.Series> om = Collections.emptyList();
        volatile Weather.Series met;
        volatile long omAt, metAt, metExpires, metLastModified;
        volatile String omError, metError;
        volatile Weather.Forecast forecast;
        volatile boolean loaded;

        Place(double lat, double lon) {
            this.lat = lat;
            this.lon = lon;
            id = WeatherSources.coord(lat) + "_" + WeatherSources.coord(lon);
        }
    }

    private static final long OM_MAX_AGE = 60 * 60_000L, RETRY_AFTER = 10 * 60_000L, KEEP = 3 * 24 * Weather.HOUR;
    private static final int MAX_BODY = 4 * 1024 * 1024;
    @SuppressLint("StaticFieldLeak")   // holds only the application context, which lives as long as the process
    private static WeatherRepo instance;

    private final Context app;
    private final String userAgent;    // MET Norway requires an identifying User-Agent with contact details
    private final File dir;
    private final SharedPreferences geo;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "weather");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Place> places = new ConcurrentHashMap<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final AtomicBoolean queued = new AtomicBoolean();
    private final java.util.LinkedHashMap<String, City> pending = new java.util.LinkedHashMap<>();
    private boolean pendingForce;          // guarded by pending: a waiting request was a manual refresh
    private volatile boolean busy;
    private volatile long lastOmAttempt;

    static synchronized WeatherRepo get(Context c) {
        if (instance == null) instance = new WeatherRepo(c.getApplicationContext());
        return instance;
    }

    private WeatherRepo(Context app) {
        this.app = app;
        dir = new File(app.getFilesDir(), "weather");
        geo = app.getSharedPreferences("geo", Context.MODE_PRIVATE);
        String v = "1";
        try {
            v = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            // keep "1"
        }
        userAgent = "TimeAtlas/" + v + " (+https://github.com/samaliyan/TimeAtlas)";
    }

    // ------------------------------------------------------------------ main-thread API

    void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    boolean isBusy() {
        return busy || queued.get();
    }

    /** In-memory forecast for a city, or null (not loaded yet, no coordinates or no data). */
    Weather.Forecast forecast(City c) {
        Place p = place(c);
        return p == null ? null : p.forecast;
    }

    /** Place details for the weather screen (source status), or null without coordinates. */
    Place place(City c) {
        double[] ll = coords(c);
        if (ll == null) return null;
        Place p = new Place(ll[0], ll[1]);
        Place old = places.putIfAbsent(p.id, p);
        return old != null ? old : p;
    }

    /** Deletes cached forecasts not updated for 10 days (cities removed from the list). */
    static void prune(Context c) {
        File[] files = new File(c.getFilesDir(), "weather").listFiles();
        if (files == null) return;
        long old = System.currentTimeMillis() - 10L * 24 * Weather.HOUR;
        for (File f : files) if (f.lastModified() < old && !f.delete()) f.deleteOnExit();
    }

    /** Same as {@link #forecast} but reads the cache file now if needed (for the widget, off the UI). */
    Weather.Forecast forecastNow(City c) {
        Place p = place(c);
        if (p == null) return null;
        if (!p.loaded) load(p);
        return p.forecast;
    }

    /**
     * Brings the cities' forecasts up to date in the background (does nothing for fresh data).
     * {@code force}: ignore the hourly limit and the back-off (the user pressed refresh).
     */
    void refresh(List<City> cities, boolean force) {
        synchronized (pending) {
            for (City c : cities) pending.put(c.key(), c);     // joins a request that is already waiting
            pendingForce |= force;                             // and a manual refresh stays manual
        }
        if (!force && !queued.compareAndSet(false, true)) return;
        worker.execute(() -> {
            queued.set(false);
            List<City> list;
            boolean f;
            synchronized (pending) {
                list = new ArrayList<>(pending.values());
                f = pendingForce;
                pending.clear();
                pendingForce = false;
            }
            if (!list.isEmpty()) work(list, f);
        });
        if (force) notifyChanged();     // lets screens show "Updating…"
    }

    /** Synchronous version for the background job. */
    void refreshNow(List<City> cities) {
        try {
            worker.submit(() -> work(cities, false)).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();       // the job was stopped: let its thread see it
        } catch (Exception ignored) {
            // the job simply tries again next time
        }
    }

    // ------------------------------------------------------------------ coordinates

    /** Curated cities carry coordinates; other zones are looked up once (verified by country and zone). */
    double[] coords(City c) {
        if (c.hasCoords()) return new double[]{c.lat, c.lon};
        City known = Zones.db(app).byKey(c.key());
        if (known != null && known.hasCoords()) return new double[]{known.lat, known.lon};
        String g = geo.getString(c.key(), null);
        if (g != null && !g.startsWith("x") && !g.startsWith("r")) {
            String[] p = g.split(",");
            try {
                return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private void geocodeIfNeeded(City c, boolean force) {
        if (c.hasCoords() || "UTC".equals(c.zoneId) || c.zoneId.startsWith("Etc/")) return;
        City known = Zones.db(app).byKey(c.key());
        if (known != null && known.hasCoords()) return;
        String g = geo.getString(c.key(), null);
        long now = System.currentTimeMillis();
        if (g != null && !g.startsWith("x") && !g.startsWith("r")) return;                                   // known
        if (g != null && g.startsWith("x") && now - parseLong(g.substring(1)) < 7 * 24 * Weather.HOUR) return;   // not found
        if (g != null && g.startsWith("r") && !force && now - parseLong(g.substring(1)) < 6 * Weather.HOUR) return;   // offline
        try {
            double[] ll = WeatherSources.pickGeocode(httpGet(WeatherSources.geocodeUrl(c.name), 0, null), c.countryCode, c.zoneId);
            geo.edit().putString(c.key(), ll != null
                    ? WeatherSources.coord(ll[0]) + "," + WeatherSources.coord(ll[1])
                    : "x" + System.currentTimeMillis()).apply();
        } catch (Exception e) {
            // Unreachable: try again in a few hours, not on every hourly run.
            geo.edit().putString(c.key(), "r" + now).apply();
        }
    }

    // ------------------------------------------------------------------ worker

    private void work(List<City> cities, boolean force) {
        busy = true;
        try {
            boolean changed = false;
            List<Place> list = new ArrayList<>();
            for (City c : cities) {
                geocodeIfNeeded(c, force);
                Place p = place(c);
                if (p == null || list.contains(p)) continue;
                if (!p.loaded) {
                    load(p);
                    changed = true;
                }
                list.add(p);
            }
            if (changed) notifyChanged();
            if (list.isEmpty()) return;
            long now = System.currentTimeMillis();

            // Open-Meteo: all places in one request.
            boolean omStale = false;
            for (Place p : list) if (now - p.omAt > OM_MAX_AGE) omStale = true;
            if (omStale && (force || now - lastOmAttempt > RETRY_AFTER)) {
                lastOmAttempt = now;
                fetchOpenMeteo(list);
                notifyChanged();
            }
            // MET Norway: one request per place, only after it expired.
            for (Place p : list) {
                long t = System.currentTimeMillis();
                boolean due;
                if (p.met == null) due = force || p.metAt == 0 || t - p.metAt > RETRY_AFTER;   // never succeeded yet
                else due = t >= p.metExpires || (force && t - p.metAt > 5 * 60_000L);
                if (!due) continue;
                fetchMet(p);
                notifyChanged();
            }
        } finally {
            busy = false;
            notifyChanged();
        }
    }

    private void fetchOpenMeteo(List<Place> list) {
        double[] la = new double[list.size()], lo = new double[list.size()];
        for (int i = 0; i < list.size(); i++) {
            la[i] = list.get(i).lat;
            lo[i] = list.get(i).lon;
        }
        try {
            List<Map<String, Object>> answers = WeatherSources.openMeteoLocations(httpGet(WeatherSources.openMeteoUrl(la, lo), 0, null));
            if (answers.size() != list.size()) throw new IOException("answer count");
            long now = System.currentTimeMillis();
            for (int i = 0; i < list.size(); i++) {
                Place p = list.get(i);
                p.om = WeatherSources.parseOpenMeteo(answers.get(i));
                p.omAt = now;
                p.omError = p.om.isEmpty() ? "No data" : null;
                save(p);
                rebuild(p);
            }
        } catch (Exception e) {
            for (Place p : list) {
                p.omError = "Not reachable";
                rebuild(p);                // forecasts older than KEEP go, also while offline
            }
        }
    }

    private void fetchMet(Place p) {
        long[] headers = new long[2];
        try {
            String body = httpGet(WeatherSources.metUrl(p.lat, p.lon), p.met != null ? p.metLastModified : 0, headers);
            long now = System.currentTimeMillis();
            if (body != null) {
                Weather.Series s = WeatherSources.parseMet(body);
                if (s.hours.isEmpty()) throw new IOException("empty");
                p.met = s;
                p.metLastModified = headers[1];
            }
            p.metAt = now;
            p.metExpires = headers[0] > now ? Math.min(headers[0], now + 6 * Weather.HOUR) : now + 30 * 60_000L;
            p.metError = null;
            save(p);
            rebuild(p);
        } catch (Exception e) {
            p.metError = "Not reachable";
            if (p.met == null) p.metAt = System.currentTimeMillis();
            p.metExpires = System.currentTimeMillis() + RETRY_AFTER;
            rebuild(p);
        }
        try {
            Thread.sleep(250);      // spread requests out, as MET asks
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** Builds the consensus from sources that are not too old. */
    private void rebuild(Place p) {
        long now = System.currentTimeMillis();
        List<Weather.Series> use = new ArrayList<>();
        if (now - p.omAt < KEEP) use.addAll(p.om);
        if (p.met != null && now - p.metAt < KEEP) use.add(p.met);
        p.forecast = use.isEmpty() ? null : new Weather.Forecast(p.lat, p.lon, use);
    }

    // ------------------------------------------------------------------ cache files

    private synchronized void load(Place p) {
        if (p.loaded) return;
        try {
            Map<String, String> meta = new LinkedHashMap<>();
            List<Weather.Series> om = WeatherSources.decode(readFile(new File(dir, p.id + ".om")), meta);
            p.om = om;
            p.omAt = parseLong(meta.get("at"));
            meta.clear();
            List<Weather.Series> met = WeatherSources.decode(readFile(new File(dir, p.id + ".met")), meta);
            p.met = met.isEmpty() ? null : met.get(0);
            p.metAt = parseLong(meta.get("at"));
            p.metExpires = parseLong(meta.get("expires"));
            p.metLastModified = parseLong(meta.get("modified"));
            rebuild(p);
        } catch (Exception ignored) {
            // no cache yet
        }
        p.loaded = true;
    }

    private void save(Place p) {
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("at", String.valueOf(p.omAt));
        writeFile(new File(dir, p.id + ".om"), WeatherSources.encode(meta, p.om));
        if (p.met != null) {
            meta.clear();
            meta.put("at", String.valueOf(p.metAt));
            meta.put("expires", String.valueOf(p.metExpires));
            meta.put("modified", String.valueOf(p.metLastModified));
            writeFile(new File(dir, p.id + ".met"), WeatherSources.encode(meta, Collections.singletonList(p.met)));
        }
    }

    private static String readFile(File f) throws IOException {
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            return new String(readAll(in, MAX_BODY), StandardCharsets.UTF_8);
        }
    }

    /** Write to a temporary file, then rename, so a crash never leaves half a file. */
    private static void writeFile(File f, String text) {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    // ------------------------------------------------------------------ network

    /**
     * GET over HTTPS to the three weather hosts only. Returns null for 304 Not Modified.
     * {@code headersOut} (optional) receives {Expires, Last-Modified} in epoch ms.
     */
    private String httpGet(String url, long ifModifiedSince, long[] headersOut) throws IOException {
        URL u = new URL(url);
        String h = u.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(u.getProtocol()) || !(h.equals(WeatherSources.OM_HOST) || h.equals(WeatherSources.MET_HOST)
                || h.equals(WeatherSources.GEO_HOST))) throw new IOException("host");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Accept", "application/json");
            if (ifModifiedSince > 0) c.setIfModifiedSince(ifModifiedSince);
            int st = c.getResponseCode();
            if (headersOut != null) {
                headersOut[0] = c.getExpiration();
                headersOut[1] = c.getLastModified();
            }
            if (st == HttpURLConnection.HTTP_NOT_MODIFIED) return null;
            if (st != 200 && st != 203) throw new IOException("http " + st);
            try (InputStream in = c.getInputStream()) {
                return new String(readAll(in, MAX_BODY), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > max) throw new IOException("too big");
        }
        return bo.toByteArray();
    }

    private void notifyChanged() {
        main.post(() -> {
            for (Listener l : new ArrayList<>(listeners)) l.onWeatherChanged();
        });
    }

    private static long parseLong(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
