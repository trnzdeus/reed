package com.trnzdeus.reed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.trnzdeus.reed.ui.theme.ReedTheme

/** The one screen Android opens when you tap the Reed icon. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        setContent {
            ReedTheme {
                HelloReed()
            }
        }
    }
}

/** "Reed" in the accent colour, with a tagline in the normal text colour. */
@Composable
fun HelloReed() {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Reed",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Read and listen, in sync",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Preview(name = "Light")
@Composable
private fun HelloReedLightPreview() {
    ReedTheme(darkTheme = false) { HelloReed() }
}

@Preview(name = "Dark")
@Composable
private fun HelloReedDarkPreview() {
    ReedTheme(darkTheme = true) { HelloReed() }
}
