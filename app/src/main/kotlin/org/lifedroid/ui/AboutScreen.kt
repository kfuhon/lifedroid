package org.lifedroid.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import org.lifedroid.BuildConfig

@Composable
fun AboutScreen(onBack: () -> Unit) {
    Screen("About", onBack) {
        Item("LifeDroid", "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        Item("License", "Apache License 2.0")
        Item("Map view", "Leaflet 1.9.4, BSD 2-Clause License. Street-map tiles © OpenStreetMap contributors.")
        SectionHeader("Privacy")
        if (BuildConfig.PRIVACY_POLICY_URL.isNotEmpty()) {
            val context = LocalContext.current
            Item("Privacy policy", BuildConfig.PRIVACY_POLICY_URL, onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, BuildConfig.PRIVACY_POLICY_URL.toUri()))
                } catch (_: ActivityNotFoundException) {
                    // No browser: the address is shown in the row.
                }
            })
        }
        Note("LifeDroid has no server, no analytics and no advertising. Data is written to this device and, if you choose, uploaded to your own Dropbox. Nobody else receives it.")
        Note("Account credentials are encrypted on this device and never included in exports. Local data is excluded from Android backups.")
        SectionHeader("Data format")
        Note("Logs are JSON Lines files, one per stream and day, documented in the README.md and schema.json that LifeDroid keeps in the destination folder.")
    }
}
