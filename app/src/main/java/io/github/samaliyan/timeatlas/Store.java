package io.github.samaliyan.timeatlas;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Everything the app remembers, in one SharedPreferences file.
 * All writes use apply() (asynchronous, safe on the main thread).
 */
final class Store {
    static final int FMT_SYSTEM = 0, FMT_12 = 1, FMT_24 = 2;
    static final int THEME_SYSTEM = 0, THEME_LIGHT = 1, THEME_DARK = 2;
    static final int WSTYLE_AUTO = 0, WSTYLE_LIGHT = 1, WSTYLE_DARK = 2, WSTYLE_TRANSLUCENT = 3;
    static final int WIDGET_MAX = 4;

    private static final String FILE = "timeatlas";
    private static final String K_CITIES = "cities", K_HOME = "home", K_INIT = "initialized";
    private static final String K_FMT = "timeFormat", K_THEME = "theme";
    private static final String K_W_CITIES = "widgetCities", K_W_STYLE = "widgetStyle";
    private static final String K_AUTO_UPD = "autoUpdate", K_LAST_UPD = "lastUpdateCheck";

    private final Context app;
    private final SharedPreferences p;

    Store(Context c) {
        app = c.getApplicationContext();
        p = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ cities

    /** The user's list. On first launch it is filled with the phone's city and a few common ones. */
    List<City> cities() {
        if (!p.getBoolean(K_INIT, false)) {
            List<City> first = defaultCities();
            p.edit().putString(K_CITIES, CityCodec.encode(first))
                    .putString(K_HOME, first.isEmpty() ? "" : first.get(0).key())
                    .putBoolean(K_INIT, true).apply();
            return first;
        }
        List<City> list = CityCodec.decode(p.getString(K_CITIES, ""));
        List<City> ok = new ArrayList<>(list.size());
        CityDb db = Zones.db(app);
        for (City c : list) {
            if (!Zones.exists(c.zoneId)) continue;      // a zone removed by a system update is skipped, not crashed on
            City known = db.byKey(c.key());
            ok.add(known != null ? known : c);         // the catalogue entry carries the coordinates for the weather
        }
        return ok;
    }

    /** Saves the list; a city can be in it only once. */
    void setCities(List<City> list) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<City> unique = new ArrayList<>();
        for (City c : list) if (seen.add(c.key())) unique.add(c);
        p.edit().putString(K_CITIES, CityCodec.encode(unique)).apply();
    }

    private List<City> defaultCities() {
        CityDb db = Zones.db(app);
        List<City> out = new ArrayList<>();
        City local = db.firstInZone(ZoneId.systemDefault().getId());
        if (local == null) {
            String id = ZoneId.systemDefault().getId();
            if (Zones.exists(id)) local = new City(City.placeFromZone(id), "", id);
        }
        if (local != null) out.add(local);
        for (String key : new String[]{"Europe/London|London", "America/New_York|New York", "Australia/Melbourne|Melbourne"}) {
            City c = db.byKey(key);
            if (c != null && !out.contains(c)) out.add(c);
        }
        return out;
    }

    /** Home city: differences are measured from it. Falls back to the first city, or null when the list is empty. */
    City home(List<City> list) {
        String k = p.getString(K_HOME, "");
        for (City c : list) if (c.key().equals(k)) return c;
        return list.isEmpty() ? null : list.get(0);
    }

    void setHome(City c) {
        p.edit().putString(K_HOME, c == null ? "" : c.key()).apply();
    }

    // ------------------------------------------------------------------ display

    int timeFormat() {
        return clamp(p.getInt(K_FMT, FMT_SYSTEM), 0, 2, FMT_SYSTEM);
    }

    void setTimeFormat(int v) {
        p.edit().putInt(K_FMT, v).apply();
    }

    /** Resolves "phone setting" to a concrete 12/24-hour choice. */
    boolean use24h() {
        int f = timeFormat();
        if (f == FMT_24) return true;
        if (f == FMT_12) return false;
        return android.text.format.DateFormat.is24HourFormat(app);
    }

    int theme() {
        return clamp(p.getInt(K_THEME, THEME_SYSTEM), 0, 2, THEME_SYSTEM);
    }

    void setTheme(int v) {
        p.edit().putInt(K_THEME, v).apply();
    }

    // ------------------------------------------------------------------ widget

    /**
     * Cities shown by the widget. When the user never chose, the first cities of the list are used,
     * so the widget is useful the moment it is placed.
     */
    List<City> widgetCities(List<City> list) {
        String saved = p.getString(K_W_CITIES, null);
        if (saved == null) return list.subList(0, Math.min(WIDGET_MAX, list.size()));
        List<String> keys = CityCodec.decodeKeys(saved);
        List<City> out = new ArrayList<>();
        for (City c : list) if (keys.contains(c.key()) && out.size() < WIDGET_MAX) out.add(c);      // list order
        if (out.isEmpty()) return list.subList(0, Math.min(WIDGET_MAX, list.size()));      // all chosen cities were removed
        return out;
    }

    boolean widgetCitiesChosen() {
        return p.contains(K_W_CITIES);
    }

    void setWidgetCities(List<String> keys) {
        p.edit().putString(K_W_CITIES, CityCodec.encodeKeys(keys)).apply();
    }

    int widgetStyle() {
        return clamp(p.getInt(K_W_STYLE, WSTYLE_AUTO), 0, 3, WSTYLE_AUTO);
    }

    void setWidgetStyle(int v) {
        p.edit().putInt(K_W_STYLE, v).apply();
    }

    // ------------------------------------------------------------------ weather

    private static final String K_WX = "weather", K_IMPERIAL = "imperialUnits", K_W_WX = "widgetWeather";

    boolean weatherOn() {
        return p.getBoolean(K_WX, true);
    }

    void setWeatherOn(boolean v) {
        p.edit().putBoolean(K_WX, v).apply();
    }

    /** °F, mph and inches. Default: only for phones set to the United States. */
    /**
     * °F, mph and inches when chosen; by default only when the home city is in a country that uses them
     * (not because the phone is set to "English (United States)", common where people use metric).
     */
    boolean imperial() {
        if (p.contains(K_IMPERIAL)) return p.getBoolean(K_IMPERIAL, false);
        City h = home(cities());
        String cc = h != null ? h.countryCode : java.util.Locale.getDefault().getCountry();
        return "US".equals(cc) || "LR".equals(cc) || "MM".equals(cc);
    }

    void setImperial(boolean v) {
        p.edit().putBoolean(K_IMPERIAL, v).apply();
    }

    boolean widgetWeather() {
        return p.getBoolean(K_W_WX, true);
    }

    void setWidgetWeather(boolean v) {
        p.edit().putBoolean(K_W_WX, v).apply();
    }

    // ------------------------------------------------------------------ names, work weeks, calendars

    static final int JALALI_OFF = 0, JALALI_IRAN = 1, JALALI_ALL = 2;

    /** The name shown for a city: the user's own label, or the city's name. */
    String label(City c) {
        String l = p.getString("label|" + c.key(), null);
        return l == null || l.trim().isEmpty() ? c.name : l.trim();
    }

    boolean hasLabel(City c) {
        return p.contains("label|" + c.key());
    }

    void setLabel(City c, String label) {
        if (label == null || label.trim().isEmpty() || label.trim().equals(c.name)) p.edit().remove("label|" + c.key()).apply();
        else p.edit().putString("label|" + c.key(), label.trim()).apply();
    }

    Planner.WorkWeek workWeek(City c) {
        Planner.WorkWeek def = Planner.defaultWorkWeek(c.countryCode);
        return Planner.WorkWeek.decode(p.getString("work|" + c.key(), null), def);
    }

    void setWorkWeek(City c, Planner.WorkWeek w) {
        if (w == null) p.edit().remove("work|" + c.key()).apply();
        else p.edit().putString("work|" + c.key(), w.encode()).apply();
    }

    int jalali() {
        return clamp(p.getInt("jalali", JALALI_IRAN), 0, 2, JALALI_IRAN);
    }

    void setJalali(int v) {
        p.edit().putInt("jalali", v).apply();
    }

    boolean showJalali(City c) {
        int j = jalali();
        return j == JALALI_ALL || (j == JALALI_IRAN && "IR".equals(c.countryCode));
    }

    // ------------------------------------------------------------------ alerts and reminders

    boolean dstAlerts() {
        return p.getBoolean("alertDst", true);
    }

    void setDstAlerts(boolean v) {
        p.edit().putBoolean("alertDst", v).apply();
    }

    boolean weatherAlerts() {
        return p.getBoolean("alertWeather", true);
    }

    void setWeatherAlerts(boolean v) {
        p.edit().putBoolean("alertWeather", v).apply();
    }

    /**
     * True the first time a given alert key is seen (so each alert is shown only once).
     * Entries are "key<TAB>time sent"; entries older than 2 weeks are dropped (their alerts are over).
     */
    boolean markNotified(String key) {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            java.util.Set<String> keep = new java.util.HashSet<>();
            boolean seen = false;
            for (String e : p.getStringSet("notified", java.util.Collections.emptySet())) {
                int tab = e.lastIndexOf('\t');
                long at = tab > 0 ? parseLong(e.substring(tab + 1)) : 0;
                if (now - at > 14L * 24 * 3_600_000L) continue;
                keep.add(e);
                if (e.substring(0, tab).equals(key)) seen = true;
            }
            if (seen) return false;
            keep.add(key + "\t" + now);
            p.edit().putStringSet("notified", keep).commit();
            return true;
        }
    }

    private static long parseLong(String v) {
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    boolean askedNotificationPermission() {
        return p.getBoolean("askedNotif", false);
    }

    void setAskedNotificationPermission() {
        p.edit().putBoolean("askedNotif", true).apply();
    }

    /** Every Store instance shares this lock: read-modify-write of lists must not interleave. */
    static final Object LOCK = new Object();

    List<Reminder> reminders() {
        synchronized (LOCK) {
            return Reminder.decode(p.getString("reminders", ""));
        }
    }

    void setReminders(List<Reminder> list) {
        synchronized (LOCK) {
            p.edit().putString("reminders", Reminder.encode(list)).apply();
        }
    }

    // ------------------------------------------------------------------ single-city widget

    String cityWidgetCity(int widgetId) {
        return p.getString("cw|" + widgetId, null);
    }

    int cityWidgetStyle(int widgetId) {
        return clamp(p.getInt("cws|" + widgetId, WSTYLE_AUTO), 0, 3, WSTYLE_AUTO);
    }

    /** {@code cityKey} null = the widget follows the home city. */
    void setCityWidget(int widgetId, String cityKey, int style) {
        SharedPreferences.Editor e = p.edit().putInt("cws|" + widgetId, style);
        if (cityKey == null) e.remove("cw|" + widgetId);
        else e.putString("cw|" + widgetId, cityKey);
        e.apply();
    }

    void removeCityWidget(int widgetId) {
        p.edit().remove("cw|" + widgetId).remove("cws|" + widgetId).apply();
    }

    boolean mainTipClosed() {
        return p.getBoolean("mainTip", false);
    }

    void closeMainTip() {
        p.edit().putBoolean("mainTip", true).apply();
    }

    // ------------------------------------------------------------------ calendar

    boolean calGregorian() {
        return p.getBoolean("calGreg", false);
    }

    void setCalGregorian(boolean v) {
        p.edit().putBoolean("calGreg", v).apply();
    }

    /** First day of the calendar week: Saturday (default), Sunday or Monday. */
    java.time.DayOfWeek calWeekStart() {
        int v = p.getInt("calWeekStart", 6);
        return v == 7 || v == 1 ? java.time.DayOfWeek.of(v) : java.time.DayOfWeek.SATURDAY;
    }

    void setCalWeekStart(java.time.DayOfWeek d) {
        p.edit().putInt("calWeekStart", d.getValue()).apply();
    }

    boolean calWorld() {
        return p.getBoolean("calWorld", true);
    }

    void setCalWorld(boolean v) {
        p.edit().putBoolean("calWorld", v).apply();
    }

    boolean calAncient() {
        return p.getBoolean("calAncient", true);
    }

    void setCalAncient(boolean v) {
        p.edit().putBoolean("calAncient", v).apply();
    }

    /** Events from the phone's own calendars (needs the calendar permission). */
    boolean calPhone() {
        return p.getBoolean("calPhone", false);
    }

    void setCalPhone(boolean v) {
        p.edit().putBoolean("calPhone", v).apply();
    }

    /**
     * The calendar's "show your phone's events" tip: shown the first time the calendar opens, then hidden by
     * itself (or with its close button); the ⋮ menu brings it back until it is closed again.
     */
    boolean calPhoneHintClosed() {
        return p.getBoolean("calPhoneHint", false);
    }

    void setCalPhoneHintClosed(boolean closed) {
        p.edit().putBoolean("calPhoneHint", closed).putBoolean("calPhoneHintPinned", !closed).apply();
    }

    /** Called when the calendar opens: the tip seen once without the user asking for it goes away. */
    void calPhoneHintOpened() {
        if (p.getBoolean("calPhoneHint", false) || p.getBoolean("calPhoneHintPinned", false)) return;
        if (p.getBoolean("calPhoneHintSeen", false)) p.edit().putBoolean("calPhoneHint", true).apply();
        else p.edit().putBoolean("calPhoneHintSeen", true).apply();
    }

    /** Countries whose holidays the calendar hides (all shown by default). */
    java.util.Set<String> calHiddenCountries() {
        return new java.util.HashSet<>(p.getStringSet("calHidden", java.util.Collections.emptySet()));
    }

    void setCalCountryShown(String cc, boolean shown) {
        java.util.Set<String> s = calHiddenCountries();
        if (shown) s.remove(cc);
        else s.add(cc);
        p.edit().putStringSet("calHidden", s).apply();
    }

    // ------------------------------------------------------------------ updates

    boolean autoUpdate() {
        return p.getBoolean(K_AUTO_UPD, true);
    }

    void setAutoUpdate(boolean v) {
        p.edit().putBoolean(K_AUTO_UPD, v).apply();
    }

    long lastUpdateCheck() {
        return p.getLong(K_LAST_UPD, 0);
    }

    void setLastUpdateCheck(long t) {
        p.edit().putLong(K_LAST_UPD, t).apply();
    }

    static List<City> copy(List<City> l) {
        return l == null ? Collections.emptyList() : new ArrayList<>(l);
    }

    /** Stored choices are list positions: one from another version (e.g. restored from a backup) may not exist. */
    private static int clamp(int v, int min, int max, int fallback) {
        return v < min || v > max ? fallback : v;
    }
}
