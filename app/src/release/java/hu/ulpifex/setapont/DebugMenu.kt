package hu.ulpifex.setapont

import androidx.compose.runtime.Composable

/** The release build has no step simulation: this is empty on purpose (the debug one is in src/debug). */
object DebugMenu {
    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun Section(debuggable: Boolean) = Unit
}
