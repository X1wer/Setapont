package hu.ulpifex.setapont

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.ulpifex.setapont.steps.StepService
import hu.ulpifex.setapont.ui.AppScreens
import hu.ulpifex.setapont.ui.AppViewModel
import hu.ulpifex.setapont.ui.SetapontTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val s = state
            val dark = s?.settings?.darkTheme ?: false
            // Status bar icons: light on the dark theme, dark on the light one.
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            SetapontTheme(dark = s?.settings?.darkTheme ?: false, textSize = s?.settings?.textSize ?: 1) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (s != null) AppScreens(s, vm, onPermissionsAnswered = ::afterPermissions)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
        val graph = Graph.of(this)
        graph.stepCounter.startLive()
        StepService.start(this)
    }

    override fun onPause() {
        Graph.of(this).stepCounter.stopLive()
        super.onPause()
    }

    private fun afterPermissions() {
        vm.finishOnboarding()
        Graph.of(this).stepCounter.startLive()
    }
}
