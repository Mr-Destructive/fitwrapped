package dev.fitwrapped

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
                            "\nFitWrapped reads your steps, distance, workouts, walk routes and calories from " +
                                "Health Connect to build your year-in-review.\n\n" +
                                "All processing happens on your phone. The app has no internet permission " +
                                "and sends nothing anywhere. Images and reports are only shared if you tap " +
                                "Share and pick where to send them.\n\n" +
                                "You can revoke access at any time in Health Connect settings.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
