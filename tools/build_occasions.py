#!/usr/bin/env python3
"""Builds app/src/main/assets/occasions.tsv from persian-calendar/events (events.json, CC0).

Usage: python3 tools/build_occasions.py path/to/events.json
Keeps Iran's official occasions (University of Tehran calendar), international days and
ancient Iranian festivals. One rule per line, tab-separated:
group calendar rule month day nth weekday offset year holiday title
group: I = Iran, W = international (world), A = ancient Iranian
calendar: P = Persian (Jalali), H = Hijri, G = Gregorian
weekday: 0 = Saturday ... 6 = Friday (as in the source)
"""
import json, sys

GROUPS = {"Iran": "I", "International": "W", "AncientIran": "A"}
CAL = {"Persian": "P", "Hijri": "H", "Gregorian": "G"}
RULES = {"simple", "end of month", "last weekday of month", "nth weekday of month", "nth day from", "single event"}

def main(src, dst):
    data = json.load(open(src, encoding="utf-8"))["data"]
    out = ["# TimeAtlas occasions. Source: github.com/persian-calendar/events (CC0 1.0), from the official",
           "# calendar of the University of Tehran's Geophysics Institute. Built by tools/build_occasions.py.",
           "# group\tcalendar\trule\tmonth\tday\tnth\tweekday\toffset\tyear\tholiday\ttitle"]
    n = 0
    for e in data:
        g = GROUPS.get(e.get("type"))
        if not g:
            continue
        rule = e.get("rule", "simple")
        if rule not in RULES:
            raise SystemExit("unknown rule: %r" % rule)
        title = " ".join(e["title"].split())
        # Two rules in the source give a wrong day in some years; written here as their real definitions.
        if "چهارشنبه‌سوری" in title and rule == "last weekday of month":
            e = dict(e, weekday=4, offset=-1)        # the eve of the last Wednesday (not "the last Tuesday")
        if "بلک فرایدی" in title:
            e = dict(e, rule="nth weekday of month", nth=4, weekday=5, offset=1)   # the day after the 4th Thursday
            rule = e["rule"]
        f = [g, CAL[e["calendar"]], rule, e.get("month", 0), e.get("day", 0), e.get("nth", 0),
             e.get("weekday", -1), e.get("offset", 0), e.get("year", 0), 1 if e.get("holiday") else 0, title]
        out.append("\t".join(str(x) for x in f))
        n += 1
    open(dst, "w", encoding="utf-8").write("\n".join(out) + "\n")
    print("wrote", n, "occasions to", dst)

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "app/src/main/assets/occasions.tsv")
