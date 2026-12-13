package dev.fitwrapped.probe

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.launch

private const val HC_PACKAGE = "com.google.android.apps.healthdata"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { ProbeScreen() }
            }
        }
    }
}

@Composable
private fun ProbeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sdkStatus = remember { HealthConnectClient.getSdkStatus(context, HC_PACKAGE) }

    if (sdkStatus != HealthConnectClient.SDK_AVAILABLE) {
        val needsUpdate = sdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED
        Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("FitWrapped Probe", style = MaterialTheme.typography.headlineSmall)
            Text(
                if (needsUpdate) "Health Connect needs to be installed or updated from the Play Store."
                else "Health Connect is not available on this device."
            )
            if (needsUpdate) {
                Button(onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$HC_PACKAGE&url=healthconnect%3A%2F%2Fonboarding"))
                            .setPackage("com.android.vending")
                    )
                }) { Text("Open Play Store") }
            }
        }
        return
    }

    val client = remember { HealthConnectClient.getOrCreate(context) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { result -> granted = result }

    LaunchedEffect(Unit) { granted = client.permissionController.getGrantedPermissions() }

    Column(
        Modifier.safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("FitWrapped Probe", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Checks how much fitness history Health Connect has on this phone. " +
                "Nothing leaves your phone unless you tap Share.",
            style = MaterialTheme.typography.bodyMedium,
        )
        val readCount = READ_PERMISSIONS.count { it in granted }
        Text(
            "Access: $readCount/${READ_PERMISSIONS.size} data types, " +
                "history ${if (HISTORY_PERMISSION in granted) "yes" else "no"}",
            style = MaterialTheme.typography.bodySmall,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { permissionLauncher.launch(READ_PERMISSIONS + HISTORY_PERMISSION) }) {
                Text("Grant access")
            }
            Button(
                enabled = !running && READ_PERMISSIONS.any { it in granted },
                onClick = {
                    running = true
                    report = null
                    scope.launch {
                        report = try {
                            runProbe(client) { status = it }
                        } catch (e: Exception) {
                            "Scan failed: ${e.javaClass.simpleName}: ${e.message}"
                        }
                        status = ""
                        running = false
                    }
                },
            ) { Text(if (running) "Scanning…" else "Run scan") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)

        report?.let { text ->
            Button(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "FitWrapped probe report")
                    .putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, "Share report"))
            }) { Text("Share report") }
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
            )
        }
    }
}
