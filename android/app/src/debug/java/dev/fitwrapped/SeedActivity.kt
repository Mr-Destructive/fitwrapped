package dev.fitwrapped

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Debug-only: writes one step record per day for the last N days (default 400) so the
 * release app (a different package) can be tested reading history older than 30 days.
 * Run: adb shell am start -n dev.fitwrapped.debug/dev.fitwrapped.SeedActivity --ei days 400
 */
class SeedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val days = intent.getIntExtra("days", 400)
        val client = HealthConnectClient.getOrCreate(this)
        val zone = ZoneId.systemDefault()
        lifecycleScope.launch {
            val today = LocalDate.now()
            val records = (1..days).map { back ->
                val d = today.minusDays(back.toLong())
                val start = d.atTime(9, 0).atZone(zone)
                StepsRecord(
                    startTime = start.toInstant(), startZoneOffset = start.offset,
                    endTime = start.plusHours(1).toInstant(), endZoneOffset = start.offset,
                    count = 5000L + (back * 37 % 4000),
                    metadata = Metadata.autoRecorded(Device(type = Device.TYPE_PHONE)),
                )
            }
            runCatching { records.chunked(500).forEach { client.insertRecords(it) } }
                .onSuccess { Log.i("FitWrappedSeed", "inserted ${records.size} step records, oldest ${today.minusDays(days.toLong())}") }
                .onFailure { Log.e("FitWrappedSeed", "insert failed", it) }
            finish()
        }
    }
}
