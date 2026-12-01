package org.lifedroid.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.lifedroid.graph

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) { App() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Starting the foreground service is always allowed while the app is visible, and
        // permissions may have changed in the settings app.
        graph.ensureRunning()
    }
}

/**
 * Destinations, encoded as strings so the back stack survives configuration changes and process
 * death without extra machinery: "home", "collector/location", "day/2026-12-01", ...
 */
class Navigator(private val stack: List<String>, private val update: (List<String>) -> Unit) {
    val current: String get() = stack.last()
    fun go(route: String) = update(stack + route)
    fun back() = update(stack.dropLast(1))
    val canGoBack: Boolean get() = stack.size > 1
}

@Composable
fun App() {
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    val nav = Navigator(stack) { stack = it }
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    val back: () -> Unit = nav::back
    val route = nav.current
    val arg = route.substringAfter('/', "")
    when (route.substringBefore('/')) {
        "home" -> HomeScreen(nav)
        "collector" -> CollectorScreen(arg.substringBefore('/'), back, date = arg.substringAfter('/', "").ifEmpty { null })
        "upload" -> UploadScreen(back)
        "permissions" -> PermissionsScreen(back)
        "config" -> ConfigScreen(nav, back)
        "config-json" -> ConfigJsonScreen(back)
        "prompts" -> PromptsScreen(nav, back)
        "prompt" -> PromptScreen(arg, back)
        "data" -> DataScreen(nav, back)
        "day" -> DayScreen(arg, nav, back)
        "about" -> AboutScreen(back)
        else -> HomeScreen(nav)
    }
}
