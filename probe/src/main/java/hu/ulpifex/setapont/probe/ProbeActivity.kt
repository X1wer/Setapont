package hu.ulpifex.setapont.probe

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import hu.ulpifex.setapont.client.SetapontClient
import hu.ulpifex.setapont.client.SetapontLevelGate
import kotlin.concurrent.thread

/**
 * A tiny stand-in for a game (debug only, never released): shows the balance and buys levels through the same
 * client class the games copy. Used for trying the interface by hand and by the instrumented test.
 */
class ProbeActivity : Activity() {
    private lateinit var out: TextView
    private val client by lazy { SetapontClient(this) }
    private val gate by lazy { SetapontLevelGate(this, client, prefsName = "probe_gate") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        out = TextView(this).apply { textSize = 22f; setPadding(32, 32, 32, 32) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun button(label: String, action: () -> String) = column.addView(Button(this).apply {
            text = label
            textSize = 20f
            setOnClickListener { thread { val t = action(); runOnUiThread { out.text = t } } }
        })
        button("Egyenleg") { "${client.isAvailable()} ${client.status()}\nNyitva: ${gate.unlockedUpTo}, ma ingyen: ${gate.freeLeftToday()}" }
        button("Ingyenes szint") { "${gate.openFreeLevel()} → nyitva: ${gate.unlockedUpTo}" }
        button("10 szint 1 pontért") { "${gate.buyLevels()} → nyitva: ${gate.unlockedUpTo}" }
        column.addView(out)
        setContentView(ScrollView(this).apply { addView(column) })
    }
}
