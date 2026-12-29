"""Verify the latest saved debug run: python tools/verify_trace.py ADB SERIAL runs|stress"""
import json
import math
import subprocess
import sys
import xml.etree.ElementTree as ET
from statistics import mean

adb, serial, key = sys.argv[1:]
assert key in ("runs", "stress")
xml = subprocess.check_output([
    adb, "-s", serial, "shell", "run-as", "dev.pusula.bench", "cat", "shared_prefs/cpu_v1.xml"
])
rows = json.loads(ET.fromstring(xml).find(f"string[@name='{key}']").text)
row = rows[0]
trace_index = 7 if key == "runs" else 6
assert len(row) > trace_index and row[trace_index], "No trace in the latest completed record"
version, start, split, elapsed, points = row[trace_index]
if len(row) > trace_index + 1 and row[trace_index + 1] is not None:
    average, peak = row[trace_index + 1]
    assert math.isfinite(peak) and 0 < average <= peak
    print(f"Battery power: mean {average:.2f} W, peak {peak:.2f} W")
assert version == 1 and len(start) == 6 and points
assert all(0 <= ms <= elapsed for ms, _, _ in points)
assert all(a[0] < b[0] for a,b in zip(points, points[1:]))
assert all(status is None or 0 <= status <= 6 for _,_,status in points)
if key == "runs":
    assert 0 < split < elapsed and len(row[2]) == len(row[3]) and len(row[2]) in (5, 6)
    assert points[0][0] < split < points[-1][0]
else:
    assert split is None and len(row[2]) == row[1]
print(key, "history", len(rows), "start", start, "duration", elapsed, "split", split,
      "samples", len(points), "thermal", sorted({t for _,_,t in points if t is not None}))
for i, values in enumerate(zip(*(p[1] for p in points))):
    valid = [n for n in values if n is not None]
    if valid:
        assert min(valid) > 0
        print("CPU", i, "samples", len(valid), "MHz min/avg/max", min(valid), round(mean(valid)), max(valid))
    else:
        print("CPU", i, "unavailable")

