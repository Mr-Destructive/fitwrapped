package dev.fitwrapped

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val HC_PACKAGE = "com.google.android.apps.healthdata"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Violet)) { App() }
        }
    }
}

private sealed interface Screen {
    data object Start : Screen
    data class Loading(val message: String) : Screen
    data class Wrapped(val stats: WrappedStats) : Screen
    data class Report(val text: String?) : Screen
    data class Error(val message: String) : Screen
}

private fun rangeOptions(today: LocalDate = LocalDate.now()): List<DateRange> = listOf(
    DateRange("${today.year}", LocalDate.of(today.year, 1, 1), today.plusDays(1)),
    DateRange("${today.year - 1}", LocalDate.of(today.year - 1, 1, 1), LocalDate.of(today.year, 1, 1)),
    DateRange("Last 12 months", today.minusDays(364), today.plusDays(1)),
)

@Composable
private fun App() {
    val context = LocalContext.current
    val sdkStatus = remember { HealthConnectClient.getSdkStatus(context, HC_PACKAGE) }
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A1037), Color(0xFF07060F))))
    ) {
        if (sdkStatus != HealthConnectClient.SDK_AVAILABLE) {
            NoHealthConnect(sdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
        } else {
            MainFlow(HealthConnectClient.getOrCreate(context))
        }
    }
}

@Composable
private fun NoHealthConnect(needsInstall: Boolean) {
    val context = LocalContext.current
    Column(Modifier.safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Hero("FitWrapped", Violet, 44.sp)
        Body(
            if (needsInstall) "FitWrapped reads your activity from Health Connect. Install or update it from the Play Store, then come back."
            else "Health Connect isn't available on this device, so FitWrapped can't read your activity.",
            Ink,
        )
        if (needsInstall) Button(onClick = {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$HC_PACKAGE&url=healthconnect%3A%2F%2Fonboarding"))
                    .setPackage("com.android.vending")
            )
        }) { Text("Get Health Connect") }
    }
}

@Composable
private fun MainFlow(client: HealthConnectClient) {
    val repo = remember { HealthRepository(client) }
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(Screen.Start) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    val ranges = remember { rangeOptions() }
    var range by remember { mutableStateOf(ranges.first()) }

    val context = LocalContext.current
    var launchedAt by remember { mutableStateOf(0L) }
    var showSettingsHint by remember { mutableStateOf(false) }
    // Older Health Connect versions can't grant data older than 30 days at all.
    val historySupported = remember {
        runCatching {
            client.features.getFeatureStatus(androidx.health.connect.client.HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                androidx.health.connect.client.HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
    }
    fun missingAccess() = STEPS_PERMISSION !in granted || (historySupported && HISTORY_PERMISSION !in granted)
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { result ->
        scope.launch {
            granted = repo.grantedPermissions()
            val stillMissing = missingAccess()
            // Health Connect silently skips the prompt after earlier denials; the result then comes back
            // almost instantly. In that case go straight to the app's Health Connect settings page.
            val promptSkipped = System.currentTimeMillis() - launchedAt < 800
            if (stillMissing && promptSkipped) openHealthConnectSettings(context)
            showSettingsHint = stillMissing
        }
    }
    // Re-check whenever we come back to the app (e.g. from Health Connect settings).
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        scope.launch {
            granted = repo.grantedPermissions()
            if (!missingAccess()) showSettingsHint = false
        }
        onPauseOrDispose { }
    }
    fun requestAccess() {
        launchedAt = System.currentTimeMillis()
        launcher.launch(ALL_PERMISSIONS)
    }
    BackHandler(enabled = screen !is Screen.Start) { screen = Screen.Start }

    fun generate() {
        screen = Screen.Loading("Starting…")
        scope.launch {
            screen = try {
                val data = repo.load(range) { msg -> screen = Screen.Loading(msg) }
                screen = Screen.Loading("Crunching the numbers…")
                val stats = withContext(Dispatchers.Default) { computeStats(data) }
                if (stats.trackedDays == 0) Screen.Error(
                    "No step data found for ${range.label}. If you use Google Fit, turn on syncing to Health Connect " +
                        "in Google Fit's settings, and make sure \"Access past data\" is allowed for FitWrapped."
                ) else Screen.Wrapped(stats)
            } catch (e: Exception) {
                Screen.Error("Couldn't read your data: ${e.message}")
            }
        }
    }

    when (val s = screen) {
        is Screen.Start -> StartScreen(
            granted = granted,
            ranges = ranges,
            selected = range,
            onSelect = { range = it },
            onGrant = ::requestAccess,
            onOpenSettings = { openHealthConnectSettings(context) },
            showSettingsHint = showSettingsHint,
            historySupported = historySupported,
            onGo = ::generate,
            onDemo = { screen = Screen.Wrapped(computeStats(demoYearData())) },
            onDataCheck = {
                screen = Screen.Report(null)
                scope.launch {
                    val text = runCatching { runProbe(client) {} }.getOrElse { "Data check failed: ${it.message}" }
                    screen = Screen.Report(text)
                }
            },
        )
        is Screen.Loading -> Column(
            Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(color = Violet)
            Spacer(Modifier.height(20.dp))
            Text(s.message, color = Ink, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text("Everything stays on your phone.", color = InkDim, fontSize = 13.sp)
        }
        is Screen.Wrapped -> WrappedScreen(s.stats, onBack = { screen = Screen.Start })
        is Screen.Report -> ReportScreen(s.text) { screen = Screen.Start }
        is Screen.Error -> Column(Modifier.safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Headline("Hmm.", 32.sp)
            Body(s.message, Ink)
            Button(onClick = { screen = Screen.Start }) { Text("Back") }
        }
    }
}

@Composable
private fun StartScreen(
    granted: Set<String>,
    ranges: List<DateRange>,
    selected: DateRange,
    onSelect: (DateRange) -> Unit,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    showSettingsHint: Boolean,
    historySupported: Boolean,
    onGo: () -> Unit,
    onDemo: () -> Unit,
    onDataCheck: () -> Unit,
) {
    val hasSteps = STEPS_PERMISSION in granted
    var picking by remember { mutableStateOf(false) }
    var showUnsupported by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 16.dp)) {
      Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(24.dp))
        LogoMark(56.dp)
        Spacer(Modifier.height(20.dp))
        Kicker("Your year in steps")
        Spacer(Modifier.height(6.dp))
        Hero("FitWrapped", Ink, 46.sp)
        Spacer(Modifier.height(16.dp))
        Body("A Wrapped for your walking: your biggest days, your rhythm, your favourite routes — made from Health Connect, entirely on your phone.", Ink)
        Spacer(Modifier.height(28.dp))

        Kicker("Period")
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ranges.forEach { r ->
                FilterChip(
                    selected = r == selected,
                    onClick = { onSelect(r) },
                    label = { Text(r.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Violet, selectedLabelColor = Color.Black),
                )
            }
            val custom = selected !in ranges
            FilterChip(
                selected = custom,
                onClick = { picking = true },
                label = { Text(if (custom) selected.label else "Custom…") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Violet, selectedLabelColor = Color.Black),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${selected.start.format(rangeFmt)} – ${selected.endExclusive.minusDays(1).format(rangeFmt)} · ${selected.days} days",
            color = InkDim, fontSize = 12.sp,
        )
        if (picking) RangePickerDialog(
            onDismiss = { picking = false },
            onPicked = { onSelect(it); picking = false },
        )
        Spacer(Modifier.height(24.dp))

        Kicker("Access")
        Spacer(Modifier.height(6.dp))
        AccessLine("Steps", STEPS_PERMISSION in granted, required = true)
        AccessLine("Distance", DISTANCE_PERMISSION in granted)
        AccessLine("Workouts & walks", EXERCISE_PERMISSION in granted)
        AccessLine("Calories", CALORIES_PERMISSION in granted)
        if (historySupported) {
            AccessLine("Past data (older than 30 days)", HISTORY_PERMISSION in granted, onFix = if (hasSteps) onOpenSettings else null)
        } else {
            AccessLine("Past data — not supported by this phone yet", false, onFix = { showUnsupported = !showUnsupported }, fixLabel = "Why?")
        }
        AccessLine("Walk routes (for your map)", READ_ROUTES_PERMISSION in granted)
        Spacer(Modifier.height(12.dp))
      }
        if (showUnsupported && !historySupported) {
            InfoBox(
                "Only the last 30 days are readable",
                "Your phone's Health Connect is too old to share data older than 30 days with any app, so there's " +
                    "no \"Access past data\" switch to turn on. Your older Google Fit data is still there.\n\n" +
                    "To fix it, update Health Connect, then restart the phone:\n" +
                    "• Android 14 or newer: Settings → Security & privacy → System & updates → Google Play system update\n" +
                    "• Android 13 or older: update the Health Connect app in the Play Store",
            )
        } else if (showSettingsHint) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    .background(Color(0x1FFFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text("Turn access on in Health Connect", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Health Connect stops asking once a permission has been declined. Open it, then go to " +
                        "App permissions → FitWrapped. Turn on the data types, and under Additional access, " +
                        "turn on \"Access past data\".",
                    color = InkDim, fontSize = 13.sp, lineHeight = 18.sp,
                )
                TextButton(onClick = onOpenSettings, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("Open Health Connect settings →", color = Violet, fontWeight = FontWeight.Bold)
                }
            }
        } else if (hasSteps && !ALL_PERMISSIONS.all { it in granted }) {
            TextButton(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                Text("Allow more data for more cards", color = InkDim)
            }
        }
        Button(
            onClick = if (hasSteps) onGo else onGrant,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.Black),
        ) {
            Text(if (hasSteps) "Unwrap ${selected.label}" else "Connect Health Connect", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = onDemo) { Text("Preview with demo data", color = InkDim, fontSize = 13.sp) }
            TextButton(onClick = onDataCheck, enabled = granted.isNotEmpty()) {
                Text("Data check", color = InkDim, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun AccessLine(label: String, ok: Boolean, required: Boolean = false, onFix: (() -> Unit)? = null, fixLabel: String = "Turn on") {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "○", color = if (ok) Green else InkDim, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.padding(start = 10.dp))
        Text(label + if (required && !ok) " (required)" else "", color = if (ok) Ink else InkDim, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (!ok && onFix != null) {
            Text(
                fixLabel, color = Violet, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onFix).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Opens Health Connect's settings. Apps can't deep-link to their own permission page
 * (that intent needs a system permission), so we guide the user from the home screen.
 */
fun openHealthConnectSettings(context: android.content.Context) {
    android.widget.Toast.makeText(
        context, "Tap App permissions → FitWrapped → Additional access", android.widget.Toast.LENGTH_LONG,
    ).show()
    val attempts = buildList {
        add(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
        add(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
    for (i in attempts) {
        if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

@Composable
private fun ReportScreen(text: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back", color = InkDim) }
            Spacer(Modifier.weight(1f))
            if (text != null) Button(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, "Share data check"))
            }) { Text("Share") }
        }
        if (text == null) {
            CircularProgressIndicator(color = Violet)
        } else {
            Text(
                text, color = Ink, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
            )
        }
    }
}

private val rangeFmt = DateTimeFormatter.ofPattern("d MMM yyyy")

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RangePickerDialog(onDismiss: () -> Unit, onPicked: (DateRange) -> Unit) {
    val today = LocalDate.now()
    val state = androidx.compose.material3.rememberDateRangePickerState(
        yearRange = 2014..today.year,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                utcTimeMillis <= today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        },
    )
    fun toDate(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null && state.selectedEndDateMillis != null,
                onClick = {
                    val a = toDate(state.selectedStartDateMillis!!)
                    val b = toDate(state.selectedEndDateMillis!!)
                    val fmt = DateTimeFormatter.ofPattern("d MMM yy")
                    onPicked(DateRange("${a.format(fmt)} – ${b.format(fmt)}", a, b.plusDays(1)))
                },
            ) { Text("Use these dates") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        androidx.compose.material3.DateRangePicker(state, Modifier.weight(1f))
    }
}

@Composable
private fun InfoBox(title: String, text: String) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .background(Color(0x1FFFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(text, color = InkDim, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
