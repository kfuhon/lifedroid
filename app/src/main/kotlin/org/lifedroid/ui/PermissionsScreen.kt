package org.lifedroid.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.lifedroid.collect.Collectors
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.graph
import org.lifedroid.permissions.Requirement

/** Every requirement relevant to the current configuration, with whether it is needed or only recommended. */
fun relevantRequirements(config: LifeDroidConfig): List<Pair<Requirement, String>> {
    val result = linkedMapOf<Requirement, MutableList<String>>()
    fun add(r: Requirement, why: String) = result.getOrPut(r) { mutableListOf() }.add(why)
    add(Requirement.NOTIFICATIONS, "recording")
    add(Requirement.BATTERY_OPTIMIZATION, "reliability")
    if (config.collection.exactAlarms) add(Requirement.EXACT_ALARMS, "exact alarms")
    for (c in Collectors.all().filter { it.isEnabled(config) }) {
        c.requirements(config).forEach { add(it, c.stream.title) }
        c.optionalRequirements(config).forEach { add(it, "${c.stream.title} (optional)") }
    }
    return result.map { (r, why) -> r to why.joinToString(", ") }
}

/** Unsatisfied, actionable requirements. Re-evaluated whenever the app resumes. */
@Composable
fun permissionProblems(config: LifeDroidConfig): List<Requirement> {
    val context = LocalContext.current
    val resumes = rememberResumeCount()
    return remember(config, resumes) {
        relevantRequirements(config).map { it.first }.filter { it.actionable && !it.isSatisfied(context) }
    }
}

@Composable
fun rememberResumeCount(): Int {
    var count by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { count++ }
    return count
}

@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val config by graph.config.collectAsStateWithLifecycle()
    val resumes = rememberResumeCount()
    val activity = LocalActivity.current
    // Persist request history across screen visits and app restarts. Android's rationale
    // signal then distinguishes a retryable denial from a blocked prompt.
    val history = remember(context) { context.getSharedPreferences("permission-requests", Context.MODE_PRIVATE) }
    var refresh by remember { mutableIntStateOf(0) }
    var lastRequested by rememberSaveable { mutableStateOf<Requirement?>(null) }
    var backgroundAfterLocation by rememberSaveable { mutableStateOf(false) }
    var preparingBackground by rememberSaveable { mutableStateOf(false) }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }
    var disclosing by rememberSaveable { mutableStateOf<Requirement?>(null) }
    var settingsRequirement by rememberSaveable { mutableStateOf<Requirement?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh++
        graph.engine.refresh()
        lastRequested?.let { requirement ->
            val granted = requirement.isSatisfied(context)
            if (granted) history.edit { requirement.runtimePermissions().forEach { remove(it) } }
            feedback = if (granted) "${requirement.title} granted." else "${requirement.title} was not granted. You can try again below."
            if (backgroundAfterLocation && granted && requirement == Requirement.LOCATION) {
                disclosing = Requirement.BACKGROUND_LOCATION
            }
        }
        backgroundAfterLocation = false
        lastRequested = null
    }

    fun missingRuntime(requirement: Requirement) = requirement.runtimePermissions().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    fun needsSettings(requirement: Requirement): Boolean {
        val permissions = missingRuntime(requirement)
        if (permissions.isEmpty()) return true
        return permissions.all { history.getBoolean(it, false) } && permissions.none {
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
        }
    }

    fun requestRuntime(requirement: Requirement) {
        val permissions = missingRuntime(requirement)
        backgroundAfterLocation = preparingBackground && requirement == Requirement.LOCATION
        preparingBackground = false
        lastRequested = requirement
        history.edit { permissions.forEach { putBoolean(it, true) } }
        launcher.launch(permissions.toTypedArray())
    }

    fun beginGrant(requirement: Requirement) {
        feedback = null
        preparingBackground = requirement == Requirement.BACKGROUND_LOCATION && !Requirement.LOCATION.isSatisfied(context)
        backgroundAfterLocation = false
        val target = if (preparingBackground) {
            Requirement.LOCATION
        } else requirement
        when {
            needsSettings(target) -> settingsRequirement = target
            target.disclosure != null -> disclosing = target
            else -> requestRuntime(target)
        }
    }

    // If foreground location needed a settings handoff, offer the background request
    // after the user returns. It still has its own disclosure and explicit consent.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (backgroundAfterLocation && lastRequested == null) {
            if (Requirement.LOCATION.isSatisfied(context)) {
                if (needsSettings(Requirement.BACKGROUND_LOCATION)) settingsRequirement = Requirement.BACKGROUND_LOCATION
                else disclosing = Requirement.BACKGROUND_LOCATION
            }
            backgroundAfterLocation = false
        }
    }

    Screen("Permissions", onBack) {
        Note("LifeDroid only asks for what the enabled streams need. Everything recorded stays on this device and in your own Dropbox.")
        feedback?.let { Note(it) }
        val requirements = remember(config, resumes, refresh) {
            relevantRequirements(config).map { (r, why) -> Triple(r, why, r.isSatisfied(context)) }
        }
        for (grantedGroup in listOf(false, true)) {
            val group = requirements.filter { it.third == grantedGroup }
            if (group.isEmpty()) continue
            SectionHeader(if (grantedGroup) "Granted" else "Needs attention")
            for ((requirement, why, satisfied) in group) {
                val needsForeground = requirement == Requirement.BACKGROUND_LOCATION && !Requirement.LOCATION.isSatisfied(context)
                val subtitle = (if (satisfied) "Granted" else if (requirement.actionable) "Missing" else "Unavailable") +
                    " · for $why\n" + requirement.explanation +
                    (if (needsForeground) "\nGrant Location first; LifeDroid will then offer all-the-time access." else "")
                Item(requirement.title, subtitle, subtitleIsError = !satisfied && requirement.actionable) {
                    if (!satisfied && requirement.actionable) {
                        OutlinedButton(onClick = { beginGrant(requirement) }) {
                            Text(when {
                                needsForeground -> "Set up"
                                needsSettings(requirement) -> "Settings"
                                else -> "Grant"
                            })
                        }
                    }
                }
            }
        }
    }

    disclosing?.let { requirement ->
        PermissionDisclosureDialog(
            requirement,
            instructions = if (requirement == Requirement.BACKGROUND_LOCATION && Build.VERSION.SDK_INT >= 30) {
                "Choose Allow all the time on the Location permission page Android opens. " +
                    "If Location has not been granted yet, grant it while using the app first, then return here."
            } else null,
            onContinue = { requestRuntime(requirement) },
            onDismiss = { disclosing = null },
        )
    }
    settingsRequirement?.let { requirement ->
        PermissionDisclosureDialog(
            requirement,
            instructions = requirement.settingsInstructions,
            onContinue = {
                backgroundAfterLocation = preparingBackground && requirement == Requirement.LOCATION
                preparingBackground = false
                openSettings(context, requirement)?.let { feedback = it }
            },
            onDismiss = { settingsRequirement = null },
        )
    }
}

private fun openSettings(context: Context, requirement: Requirement): String? {
    val intent = requirement.settingsIntent(context) ?: return "This setting is not available on this phone."
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Requirement.LOCATION.settingsIntent(context))
        } catch (_: ActivityNotFoundException) {
            return "Open Android Settings → Apps → LifeDroid to change ${requirement.title.lowercase()}."
        } catch (_: SecurityException) {
            return "Android blocked this shortcut. Open Settings → Apps → LifeDroid instead."
        }
    } catch (_: SecurityException) {
        return "Android blocked this shortcut. Open Settings → Apps → LifeDroid instead."
    }
    return null
}
