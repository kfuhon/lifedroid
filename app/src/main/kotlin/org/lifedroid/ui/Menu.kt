package org.lifedroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Accent colors of the menu. Flat hues that read on both light and dark backgrounds. */
object Hue {
    val red = Color(0xFFE5484D)
    val orange = Color(0xFFF76B15)
    val amber = Color(0xFFE2A336)
    val green = Color(0xFF30A46C)
    val teal = Color(0xFF12A594)
    val blue = Color(0xFF0090FF)
    val indigo = Color(0xFF3E63DD)
    val violet = Color(0xFF8E4EC6)
    val pink = Color(0xFFD6409F)
    val gray = Color(0xFF8B8D98)
    val dropbox = Color(0xFF0061FE)
}

/** Icon and color of each stream. */
object StreamLook {
    fun icon(id: String): ImageVector = when (id) {
        "location" -> Icons.Rounded.Place
        "battery" -> Icons.Rounded.BatteryFull
        "app_usage" -> Icons.Rounded.Apps
        "screen" -> Icons.Rounded.Smartphone
        "network" -> Icons.Rounded.Wifi
        "steps" -> Icons.AutoMirrored.Rounded.DirectionsWalk
        "device" -> Icons.Rounded.Tune
        "system" -> Icons.Rounded.Memory
        "notifications" -> Icons.Rounded.Notifications
        else -> Icons.Rounded.Circle
    }

    fun color(id: String): Color = when (id) {
        "location" -> Hue.red
        "battery" -> Hue.green
        "app_usage" -> Hue.violet
        "screen" -> Hue.indigo
        "network" -> Hue.blue
        "steps" -> Hue.orange
        "device" -> Hue.teal
        "system" -> Hue.gray
        "notifications" -> Hue.amber
        else -> Hue.gray
    }
}

/** A square of the accent color, lightly tinted, holding an icon in the full color. */
@Composable
fun IconTile(icon: ImageVector, color: Color, size: Int = 40) {
    Box(
        Modifier.size(size.dp).background(color.copy(alpha = 0.16f), RoundedCornerShape((size / 4).dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size((size * 0.6).dp))
    }
}

enum class BadgeKind { COUNT, OK, OFF, PROBLEM }

/** A small rounded label at the end of a row: a count, a state, or a problem. */
@Composable
fun Badge(text: String, kind: BadgeKind = BadgeKind.COUNT) {
    val scheme = MaterialTheme.colorScheme
    val (background, foreground) = when (kind) {
        BadgeKind.COUNT -> scheme.secondaryContainer to scheme.onSecondaryContainer
        BadgeKind.OK -> Hue.green.copy(alpha = 0.18f) to Hue.green
        BadgeKind.OFF -> scheme.surfaceVariant to scheme.onSurfaceVariant
        BadgeKind.PROBLEM -> scheme.error to scheme.onError
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = foreground,
        modifier = Modifier.background(background, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A menu row: colored icon tile, title, secondary text and an optional badge. */
@Composable
fun MenuItem(
    icon: ImageVector,
    color: Color,
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    badgeKind: BadgeKind = BadgeKind.COUNT,
    subtitleIsError: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(icon, color)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (subtitleIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (badge != null) Badge(badge, badgeKind)
        trailing?.invoke()
    }
}
