"""Prints the centre of the biggest patch of a colour on a screenshot (":right" = the right-hand patch)."""
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
c, _, side = sys.argv[2].partition(":")
want = tuple(int(c[i:i + 2], 16) for i in (0, 2, 4))
w, h = im.size
px = im.load()
hit = [(x, y) for y in range(0, h, 2) for x in range(0, w, 2) if all(abs(a - b) <= 6 for a, b in zip(px[x, y], want))]
if len(hit) < 20:
    sys.exit(1)
if side:
    hit = [p for p in hit if p[0] > max(q[0] for q in hit) - 60]
else:  # keep to the rows with the most of it
    rows = {}
    for x, y in hit: rows[y] = rows.get(y, 0) + 1
    top = max(rows.values()); hit = [p for p in hit if rows[p[1]] > top * 0.6]
print(sum(p[0] for p in hit) // len(hit), sum(p[1] for p in hit) // len(hit))
