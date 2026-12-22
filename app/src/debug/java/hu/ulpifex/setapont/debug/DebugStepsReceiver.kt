package hu.ulpifex.setapont.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import hu.ulpifex.setapont.Graph

/**
 * Debug builds only (declared in src/debug/AndroidManifest.xml): simulated steps from adb, for tests.
 *
 *     adb shell am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps 1000 [--ei daysAgo 1]
 *     adb shell am broadcast -a hu.ulpifex.setapont.debug.GIFT -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei points 5
 */
class DebugStepsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = Graph.of(context)
        if (!graph.debuggable) return
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    "hu.ulpifex.setapont.debug.ADD_STEPS" -> {
                        val steps = intent.getIntExtra("steps", 0).coerceIn(0, 100_000)
                        val daysAgo = intent.getIntExtra("daysAgo", 0).coerceIn(0, 400)
                        graph.recorder.simulate(steps, daysAgo)
                    }
                    "hu.ulpifex.setapont.debug.GIFT" -> graph.repository.gift(intent.getIntExtra("points", 0).coerceIn(0, 1000), System.currentTimeMillis())
                }
                Log.i("SetapontDebug", "${intent.action} done, balance ${graph.repository.balance()}")
                pending.resultData = "balance=${graph.repository.balance()}"
            } finally {
                pending.finish()
            }
        }.start()
    }
}
