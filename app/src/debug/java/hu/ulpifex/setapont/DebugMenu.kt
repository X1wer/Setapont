package hu.ulpifex.setapont

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import hu.ulpifex.setapont.ui.OutlineButton
import kotlin.concurrent.thread

/**
 * Debug builds only (src/debug): simulated steps for testing, through the same path as real steps (points, goal,
 * bonus, notification). Also from adb, see debug/DebugStepsReceiver.
 */
object DebugMenu {
    @Composable
    fun Section(debuggable: Boolean) {
        if (!debuggable) return
        val context = LocalContext.current
        fun add(steps: Int, daysAgo: Int = 0) = thread { Graph.of(context).recorder.simulate(steps, daysAgo) }
        hu.ulpifex.setapont.ui.Section("Teszt (csak debug build)") {
            Text("Szimulált lépések. adb: am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS --ei steps 1000 [--ei daysAgo 1]", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("+100", Modifier.weight(1f)) { add(100) }
                OutlineButton("+1000", Modifier.weight(1f)) { add(1000) }
                OutlineButton("+3000", Modifier.weight(1f)) { add(3000) }
            }
            OutlineButton("Elmúlt 6 nap: 3500 lépés naponta", Modifier.fillMaxWidth()) {
                thread { for (d in 6 downTo 1) Graph.of(context).recorder.simulate(3500, d) }
            }
        }
    }
}
