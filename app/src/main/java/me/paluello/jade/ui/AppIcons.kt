package me.paluello.jade.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.paluello.jade.R
import me.paluello.jade.core.i18n.tr

/**
 * The app icon: yellow (default) or black with the yellow dot, like the website title.
 * Each one is an activity-alias in the manifest; only one is enabled at a time.
 */
enum class AppIcon(val alias: String, val preview: Int) {
    Giallo(".LauncherGiallo", R.drawable.icona_giallo),
    Punto(".LauncherPunto", R.drawable.icona_punto);

    val label: String
        get() = when (this) {
            Giallo -> tr("Giallo")
            Punto -> tr("Nero col punto")
        }

    private fun component(context: Context) = ComponentName(context.packageName, "me.paluello.jade$alias")

    companion object {
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return entries.firstOrNull { icon ->
                when (pm.getComponentEnabledSetting(icon.component(context))) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == Giallo // manifest default
                    else -> false
                }
            } ?: Giallo
        }

        fun set(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            // Enable the new one first, so there is never a moment without a launcher entry.
            pm.setComponentEnabledSetting(icon.component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            for (other in entries) if (other != icon) {
                pm.setComponentEnabledSetting(other.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

@Composable
fun AppIconSection() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppIcon.current(context)) }
    FormSection(tr("Icona"), tr("Il launcher può metterci qualche secondo ad aggiornare l'icona.")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            for (icon in AppIcon.entries) {
                val chosen = icon == current
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.RadioButton) {
                            if (!chosen) {
                                AppIcon.set(context, icon)
                                current = icon
                            }
                        }
                        .semantics { selected = chosen; contentDescription = tr("Icona %s", icon.label) }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painterResource(icon.preview),
                        null,
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                if (chosen) BorderStroke(3.dp, Jade) else BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                RoundedCornerShape(16.dp),
                            ),
                    )
                    Text(
                        icon.label,
                        color = if (chosen) Color.White else Secondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}
