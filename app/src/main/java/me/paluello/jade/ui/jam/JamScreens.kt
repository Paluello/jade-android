package me.paluello.jade.ui.jam

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.runtime.Composable
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Page

/** Ascolta insieme (in arrivo nel prossimo passo). */
@Composable
fun JamScreen() {
    Page("Ascolta insieme") { _ -> EmptyState("Ascolta insieme", Icons.Filled.Groups, "In arrivo.") }
}
