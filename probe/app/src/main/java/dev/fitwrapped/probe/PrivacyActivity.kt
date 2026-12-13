package dev.fitwrapped.probe

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Shown by Health Connect when the user asks why this app wants access. */
class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState())
                    ) {
                        Text("Privacy", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "\nFitWrapped Probe reads your steps, distance, workouts, calories, heart rate " +
                                "and sleep from Health Connect only to count how many days of data exist " +
                                "and how far back they go.\n\n" +
                                "All processing happens on your phone. The app has no internet permission " +
                                "and sends nothing anywhere. The report is only shared if you tap " +
                                "\"Share report\" and pick where to send it.\n\n" +
                                "You can revoke access at any time in Health Connect settings.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
