#!/usr/bin/env python3
"""Generate a synthetic Google Fit Takeout zip for testing FitWrapped's importer.

Mirrors the real layout: Daily activity metrics summary CSV, per-day 15-minute CSVs,
walking TCX files with GPS tracks, and an "All Data" folder the importer must skip.
Usage: make_test_takeout.py OUT.zip [START=2022-03-10] [END=2026-12-10]
"""
import datetime as dt, math, random, sys, zipfile

out = sys.argv[1]
start = dt.date.fromisoformat(sys.argv[2]) if len(sys.argv) > 2 else dt.date(2022, 3, 10)
end = dt.date.fromisoformat(sys.argv[3]) if len(sys.argv) > 3 else dt.date(2026, 12, 10)
random.seed(7)
SUMMARY = ("Date,Move Minutes count,Calories (kcal),Distance (m),Heart Points,Heart Minutes,Average heart rate (bpm),"
           "Max heart rate (bpm),Min heart rate (bpm),Low latitude (deg),Low longitude (deg),High latitude (deg),"
           "High longitude (deg),Average speed (m/s),Max speed (m/s),Min speed (m/s),Step count,Average weight (kg),"
           "Max weight (kg),Min weight (kg),Walking duration (ms),Running duration (ms)")
DAY = ("Start time,End time,Move Minutes count,Calories (kcal),Distance (m),Heart Points,Heart Minutes,"
       "Average heart rate (bpm),Max heart rate (bpm),Min heart rate (bpm),Low latitude (deg),Low longitude (deg),"
       "High latitude (deg),High longitude (deg),Average speed (m/s),Max speed (m/s),Min speed (m/s),Step count,"
       "Average weight (kg),Max weight (kg),Min weight (kg),Walking duration (ms)")
SHAPE = [0, 0, 0, 0, 0, .2, 1, 3, 4, 3, 2, 2, 3, 2, 2, 2, 3, 4, 6, 5, 3, 1.5, .5, .1]

rows, walks = [SUMMARY], 0
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    d = start
    while d < end:
        if random.random() < 0.07:
            d += dt.timedelta(1); continue
        season = 1 + 0.25 * math.sin(d.timetuple().tm_yday / 365 * 2 * math.pi - 1.2)
        steps = int(max(400, 6800 * season * (0.5 + random.random()) * (1 + 0.08 * (d.year - 2022))))
        lines = [DAY]
        for h in range(24):
            qs = int(steps * SHAPE[h] / sum(SHAPE)) // 4
            for q in range(4 if qs else 0):
                lines.append(f"{h:02d}:{q*15:02d}:00.000+05:30,{h:02d}:{q*15+14:02d}:59.999+05:30,1,20,"
                             f"{qs*.75:.1f},,,,,,,,,,,,,{qs},,,,{int(qs/100*60000)}")
        z.writestr(f"Takeout/Fit/Daily activity metrics/{d.isoformat()}.csv", "\n".join(lines) + "\n")
        rows.append(f"{d.isoformat()},{steps//110},{1800+steps*.04:.1f},{steps*.75:.1f},,,,,,,,,,,,,{steps},,,,"
                    f"{int(steps/105*60000)},")
        if random.random() < 0.3:
            walks += 1
            mins = random.randint(10, 80)
            t0 = dt.datetime(d.year, d.month, d.day, 1, 30) + dt.timedelta(hours=random.choice([0, 11]))
            lat0, lon0 = 18.5362 + random.uniform(-.02, .02), 73.8930 + random.uniform(-.02, .02)
            hd, dist = random.uniform(0, 6.28), mins * 85
            pts = "".join(
                f"<Trackpoint><Time>{(t0+dt.timedelta(minutes=i*mins/30)).isoformat()}.000Z</Time><Position>"
                f"<LatitudeDegrees>{lat0+math.sin(i/30*math.pi)*dist/2/111000*math.cos(hd+i/15):.6f}</LatitudeDegrees>"
                f"<LongitudeDegrees>{lon0+math.sin(i/30*math.pi)*dist/2/111000*math.sin(hd+i/15):.6f}</LongitudeDegrees>"
                f"</Position></Trackpoint>" for i in range(31))
            z.writestr(
                f"Takeout/Fit/Activities/{t0.strftime('%Y-%m-%dT%H_%M_%S')}.000+05_30_PT{mins}M_Walking.tcx",
                f'<?xml version="1.0"?><TrainingCenterDatabase><Activities><Activity Sport="Other"><Id>{t0.isoformat()}.000Z</Id>'
                f'<Lap StartTime="{t0.isoformat()}.000Z"><TotalTimeSeconds>{mins*60}.0</TotalTimeSeconds>'
                f'<DistanceMeters>{dist}.0</DistanceMeters><Track>{pts}</Track></Lap></Activity></Activities></TrainingCenterDatabase>')
        d += dt.timedelta(1)
    z.writestr("Takeout/Fit/Daily activity metrics/Daily activity metrics.csv", "\n".join(rows) + "\n")
    z.writestr("Takeout/Fit/All Data/raw_com.google.step_count.delta.json", "{}")
print(f"{len(rows)-1} days, {walks} walks -> {out}")
