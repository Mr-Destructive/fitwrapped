package dev.fitwrapped

import androidx.health.connect.client.records.ExerciseSessionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TakeoutTest {
    private val summaryHeader = "Date,Move Minutes count,Calories (kcal),Distance (m),Heart Points,Heart Minutes," +
        "Average heart rate (bpm),Max heart rate (bpm),Min heart rate (bpm),Low latitude (deg),Low longitude (deg)," +
        "High latitude (deg),High longitude (deg),Average speed (m/s),Max speed (m/s),Min speed (m/s),Step count," +
        "Average weight (kg),Max weight (kg),Min weight (kg),Walking duration (ms),Running duration (ms)"

    private val dayHeader = "Start time,End time,Move Minutes count,Calories (kcal),Distance (m),Heart Points,Heart Minutes," +
        "Average heart rate (bpm),Max heart rate (bpm),Min heart rate (bpm),Low latitude (deg),Low longitude (deg)," +
        "High latitude (deg),High longitude (deg),Average speed (m/s),Max speed (m/s),Min speed (m/s),Step count," +
        "Average weight (kg),Max weight (kg),Min weight (kg),Walking duration (ms)"

    private val tcx = """<?xml version="1.0" encoding="UTF-8"?>
<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
  <Activities>
    <Activity Sport="Other">
      <Id>2024-03-01T01:30:00.000Z</Id>
      <Lap StartTime="2024-03-01T01:30:00.000Z">
        <TotalTimeSeconds>1800.0</TotalTimeSeconds>
        <DistanceMeters>2400.5</DistanceMeters>
        <Track>
          <Trackpoint><Time>2024-03-01T01:30:00.000Z</Time><Position><LatitudeDegrees>18.5362</LatitudeDegrees><LongitudeDegrees>73.8930</LongitudeDegrees></Position></Trackpoint>
          <Trackpoint><Time>2024-03-01T01:45:00.000Z</Time><Position><LatitudeDegrees>18.5401</LatitudeDegrees><LongitudeDegrees>73.8990</LongitudeDegrees></Position></Trackpoint>
        </Track>
      </Lap>
    </Activity>
  </Activities>
</TrainingCenterDatabase>"""

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, body) in files) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun fullExport() = zip(
        "Takeout/Fit/Daily activity metrics/Daily activity metrics.csv" to
            "$summaryHeader\n" +
            "2022-06-15,40,2100.5,5400.2,10,5,,,,,,,,,,,7311,,,,2700000,600000\n" +
            "2024-03-01,55,2300,6000,12,6,,,,,,,,,,,9000,,,,3000000,\n",
        "Takeout/Fit/Daily activity metrics/2024-03-01.csv" to
            "$dayHeader\n" +
            "07:00:00.000+05:30,07:15:00.000+05:30,10,50,900,,,,,,,,,,,,,1200,,,,600000\n" +
            "07:15:00.000+05:30,07:30:00.000+05:30,10,50,900,,,,,,,,,,,,,1500,,,,600000\n" +
            "18:45:00.000+05:30,19:00:00.000+05:30,5,20,300,,,,,,,,,,,,,6300,,,,300000\n",
        "Takeout/Fit/Activities/2024-03-01T07_00_00.000+05_30_PT30M_Walking.tcx" to tcx,
        "Takeout/Fit/All Data/derived_com.google.step_count.delta.json" to "{ \"huge\": true }",
    )

    @Test fun `reads daily totals from the summary csv`() {
        val d = parseTakeoutZip(ByteArrayInputStream(fullExport()))
        val day = d.days.getValue(LocalDate.of(2022, 6, 15))
        assertEquals(7311, day.steps)
        assertEquals(5400.2, day.distanceM, 0.01)
        assertEquals(55.0, day.activeMinutes, 0.01) // (2,700,000 + 600,000) ms
        assertEquals(LocalDate.of(2022, 6, 15), d.firstDay)
        assertEquals(2, d.dayCount)
    }

    @Test fun `per-day files give quarter-hour detail`() {
        val d = parseTakeoutZip(ByteArrayInputStream(fullExport()))
        val q = d.days.getValue(LocalDate.of(2024, 3, 1)).quarters
        assertNotNull(q)
        assertEquals(1200, q!![28]) // 07:00
        assertEquals(1500, q[29])   // 07:15
        assertEquals(6300, q[75])   // 18:45
    }

    @Test fun `walks come from tcx with type, distance and route`() {
        val d = parseTakeoutZip(ByteArrayInputStream(fullExport()))
        val w = d.sessions.single()
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_WALKING, w.type)
        assertEquals(Instant.parse("2024-03-01T01:30:00Z"), w.start)
        assertEquals(30.0, w.minutes, 0.01)
        assertEquals(2400.5, w.distanceM, 0.01)
        assertEquals(2, w.route.size)
        assertTrue(w.isWalkLike)
    }

    @Test fun `per-day files alone are enough`() {
        val d = parseTakeoutZip(ByteArrayInputStream(zip(
            "Takeout/Fit/Daily activity metrics/2023-01-02.csv" to "$dayHeader\n08:00:00.000Z,08:15:00.000Z,1,1,100,,,,,,,,,,,,,800,,,,\n",
        )))
        assertEquals(800, d.days.getValue(LocalDate.of(2023, 1, 2)).steps)
    }

    @Test(expected = TakeoutFormatException::class)
    fun `rejects a zip without Fit data`() {
        parseTakeoutZip(ByteArrayInputStream(zip("Takeout/YouTube/history.json" to "{}")))
    }

    @Test fun `store round-trips`() {
        val d = parseTakeoutZip(ByteArrayInputStream(fullExport()))
        val back = TakeoutStore.decode(TakeoutStore.encode(d).toList())
        assertEquals(d.days.keys, back.days.keys)
        assertEquals(d.days.getValue(LocalDate.of(2024, 3, 1)).quarters!!.toList(), back.days.getValue(LocalDate.of(2024, 3, 1)).quarters!!.toList())
        assertEquals(d.sessions.single().route.size, back.sessions.single().route.size)
        assertEquals(d.sessions.single().distanceM, back.sessions.single().distanceM, 0.01)
    }
}
