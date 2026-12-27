"""Compare the phone's GPX with the camera's GPX.

    py gps_check.py phone.gpx camera.gpx [more camera files]

Shows how much of the camera track the phone covers, how far apart the two are,
holes in the camera GPS, and how many seconds one clock is ahead. Needs only Python.
Both GPS units can be several metres out, so a difference doesn't say which one is wrong.
"""
import bisect, math, sys
import datetime as dt
import xml.etree.ElementTree as ET


def load(path):
    pts = []
    for e in ET.parse(path).getroot().iter():
        if e.tag.rsplit("}", 1)[-1] != "trkpt":
            continue
        t = next((c.text for c in e if c.tag.rsplit("}", 1)[-1] == "time"), None)
        if t:
            d = dt.datetime.fromisoformat(t.strip().replace("Z", "+00:00"))
            if d.tzinfo is None:
                d = d.replace(tzinfo=dt.timezone.utc)
            pts.append((d.timestamp(), float(e.get("lat")), float(e.get("lon"))))
    return sorted(pts)


def dist(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return 111320 * math.hypot(a[0] - b[0], (a[1] - b[1]) * k)


def at(track, times, t, gap=5):
    """Position at time t, or None inside a hole."""
    i = bisect.bisect_left(times, t)
    if i < len(times) and times[i] == t:
        return track[i][1:]
    if i == 0 or i == len(times) or times[i] - times[i - 1] > gap:
        return None
    a, b = track[i - 1], track[i]
    f = (t - a[0]) / (b[0] - a[0])
    return a[1] + f * (b[1] - a[1]), a[2] + f * (b[2] - a[2])


def compare(phone, times, cam, shift):
    d = []
    for t, la, lo in cam:
        p = at(phone, times, t + shift)
        if p:
            d.append((dist(p, (la, lo)), t))
    return d


def median(v):
    v = sorted(v)
    return v[len(v) // 2]


def best_shift(phone, times, cam):
    some = cam[::max(1, len(cam) // 400)]
    def score(s):
        d = compare(phone, times, some, s)
        return median(x for x, _ in d) if len(d) >= max(10, len(some) * 0.3) else None
    # whole hours first (camera set to local time), then closer and closer
    tries = [h * 3600 + s for h in range(-3, 4) for s in range(-120, 121, 2)]
    for step in (None, 0.5, 0.1):
        if step:
            tries = [best + k * step for k in range(-6, 7)]
        got = [(score(s), abs(s), s) for s in tries]
        got = [g for g in got if g[0] is not None]
        if not got:
            return None
        best = min(got)[2]
    return best


def main(a):
    if len(a) < 2:
        print(__doc__)
        return 1
    phone = load(a[0])
    times = [p[0] for p in phone]
    clock = lambda t: dt.datetime.fromtimestamp(t).strftime("%H:%M:%S")
    for path in a[1:]:
        print("\n" + path)
        # some cameras write many points a second; one a second is enough here
        cam, last = [], None
        for p in load(path):
            if last is None or p[0] - last >= 0.95:
                cam.append(p); last = p[0]
        if not phone or not cam:
            print("  No timed GPS points in one of the files"); continue
        moved = max(dist(cam[0][1:], c[1:]) for c in cam)
        s = best_shift(phone, times, cam) if moved > 200 else 0.0
        if s is None:
            print("  The two files don't overlap in time"); continue
        d = compare(phone, times, cam, s)
        if not d:
            print("  The two files don't overlap in time"); continue
        v = sorted(x for x, _ in d)
        print("  Phone covers %.0f%% of the camera track" % (100 * len(d) / len(cam)))
        print("  Apart: %.0f m typical, %.0f m at the worst 5%%, %.0f m most" % (median(v), v[int(len(v) * .95)], v[-1]))
        if moved <= 200:
            print("  Time: not checked, the bike hardly moved")
        elif abs(s) < 0.3:
            print("  Time: the same")
        else:
            print("  Time: camera GPS time is %.1f s %s the phone" % (abs(s), "behind" if s > 0 else "ahead of"))
        holes = [(x[0], y[0]) for x, y in zip(cam, cam[1:]) if y[0] - x[0] > 5]
        for x, y in holes[:20]:
            fill = sum(x < t - s < y for t in times)
            print("  Hole in camera GPS %s to %s (%d s), phone has %d points there" % (clock(x), clock(y), y - x, fill))
        far = [(x, t) for x, t in d if x > 50]
        if far:
            print("  More than 50 m apart for %d s, first at %s" % (len(far), clock(far[0][1])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
