package io.github.samaliyan.timeatlas;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Public holidays. Iran: calculated on the phone from the official calendar ({@link Calendars}).
 * Other countries: Nager.Date (free, no key). Version 3 is asked first because it lists the days
 * actually taken off (e.g. Monday 27 Dec when Christmas falls on a Saturday); version 4 only has the
 * calendar date, so it is the fallback (v3 is announced to stop in 2027).
 * Only "Public" holidays count, national ones plus those of the city's state/province where known.
 * Pure Java, tested with real recorded answers.
 */
public final class Holidays {
    private Holidays() { }

    static final String V4_HOST = "nagerholidays.com", V3_HOST = "date.nager.at";

    static String v4Url(String cc, int year) {
        return "https://" + V4_HOST + "/api/v4/Holidays/" + cc + "/" + year;
    }

    static String v3Url(String cc, int year) {
        return "https://" + V3_HOST + "/api/v3/PublicHolidays/" + year + "/" + cc;
    }

    /** True when an answer is a real holiday list (a JSON array with at least one dated entry). */
    static boolean isHolidayList(String body) {
        if (body == null || body.trim().isEmpty()) return false;
        try {
            List<Object> list = Json.arr(Json.parse(body));
            if (list == null) return false;
            for (Object o : list) {
                Map<String, Object> h = Json.obj(o);
                if (h != null && Json.str(h, "date") != null) return true;
            }
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    /** Reads a v4 or v3 answer; {@code region} (e.g. "AU-VIC") adds that region's own holidays. */
    static List<Calendars.Holiday> parse(String body, String region) {
        List<Calendars.Holiday> out = new ArrayList<>();
        if (body == null || body.trim().isEmpty()) return out;
        List<Object> list = Json.arr(Json.parse(body));
        if (list == null) return out;
        for (Object o : list) {
            Map<String, Object> h = Json.obj(o);
            String date = Json.str(h, "date"), name = Json.str(h, "name");
            if (date == null || name == null) continue;
            List<Object> types = h.containsKey("holidayTypes") ? Json.arr(h, "holidayTypes") : Json.arr(h, "types");
            if (types != null && !types.contains("Public")) continue;
            Object national = h.containsKey("nationalHoliday") ? h.get("nationalHoliday") : h.get("global");
            List<Object> regions = h.containsKey("subdivisionCodes") ? Json.arr(h, "subdivisionCodes") : Json.arr(h, "counties");
            boolean applies = Boolean.TRUE.equals(national) || (region != null && regions != null && regions.contains(region));
            if (!applies) continue;
            try {
                out.add(new Calendars.Holiday(LocalDate.parse(date.length() > 10 ? date.substring(0, 10) : date), name, false));
            } catch (RuntimeException ignored) {
                // skip a malformed date
            }
        }
        return out;
    }

    /** State or province for cities where holidays differ by region (by time zone, or by name). */
    static String region(City c) {
        String r = REGION_BY_NAME.get(c.name + "|" + c.countryCode);
        if (r != null) return r;
        return REGION_BY_ZONE.get(c.zoneId);
    }

    private static final Map<String, String> REGION_BY_ZONE = new HashMap<>(), REGION_BY_NAME = new HashMap<>();
    static {
        String[][] zones = {
                {"Australia/Sydney", "AU-NSW"}, {"Australia/Melbourne", "AU-VIC"}, {"Australia/Brisbane", "AU-QLD"},
                {"Australia/Adelaide", "AU-SA"}, {"Australia/Perth", "AU-WA"}, {"Australia/Hobart", "AU-TAS"},
                {"Australia/Darwin", "AU-NT"}, {"Australia/Broken_Hill", "AU-NSW"},
                {"America/Toronto", "CA-ON"}, {"America/Vancouver", "CA-BC"}, {"America/Edmonton", "CA-AB"},
                {"America/Winnipeg", "CA-MB"}, {"America/Regina", "CA-SK"}, {"America/Halifax", "CA-NS"},
                {"America/St_Johns", "CA-NL"}, {"America/Whitehorse", "CA-YT"}, {"America/Yellowknife", "CA-NT"},
                {"America/Iqaluit", "CA-NU"},
        };
        for (String[] z : zones) REGION_BY_ZONE.put(z[0], z[1]);
        String[][] names = {
                {"Canberra|AU", "AU-ACT"}, {"Montreal|CA", "CA-QC"}, {"Quebec City|CA", "CA-QC"},
                {"Edinburgh|GB", "GB-SCT"}, {"Glasgow|GB", "GB-SCT"}, {"Belfast|GB", "GB-NIR"}, {"Cardiff|GB", "GB-WLS"},
                {"London|GB", "GB-ENG"}, {"Manchester|GB", "GB-ENG"}, {"Birmingham|GB", "GB-ENG"},
        };
        for (String[] n : names) REGION_BY_NAME.put(n[0], n[1]);
    }
}
