package io.github.samaliyan.timeatlas;

import java.util.ArrayList;
import java.util.List;

/** A reminder set in another city's time (stored as an exact moment). Pure Java. */
public final class Reminder {
    public final long id, atMillis;
    public final int leadMinutes;
    public final String title, cityKey, cityName;

    public Reminder(long id, String title, long atMillis, int leadMinutes, String cityKey, String cityName) {
        this.id = id;
        this.title = title == null ? "" : title.trim();
        this.atMillis = atMillis;
        this.leadMinutes = Math.max(0, leadMinutes);
        this.cityKey = cityKey == null ? "" : cityKey;
        this.cityName = cityName == null ? "" : cityName;
    }

    /** When the notification should appear. */
    public long notifyAt() {
        return atMillis - leadMinutes * 60_000L;
    }

    static String encode(List<Reminder> list) {
        StringBuilder sb = new StringBuilder();
        for (Reminder r : list) {
            sb.append(r.id).append('\t').append(clean(r.title)).append('\t').append(r.atMillis).append('\t')
                    .append(r.leadMinutes).append('\t').append(clean(r.cityKey)).append('\t').append(clean(r.cityName)).append('\n');
        }
        return sb.toString();
    }

    static List<Reminder> decode(String text) {
        List<Reminder> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length != 6) continue;
            try {
                out.add(new Reminder(Long.parseLong(p[0]), p[1], Long.parseLong(p[2]), Integer.parseInt(p[3]), p[4], p[5]));
            } catch (NumberFormatException ignored) {
                // damaged line
            }
        }
        out.sort((a, b) -> Long.compare(a.atMillis, b.atMillis));
        return out;
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }
}
