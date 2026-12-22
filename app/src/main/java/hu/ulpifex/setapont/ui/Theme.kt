package hu.ulpifex.setapont.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Extra colours next to Material's: the "goal reached" green and the "minus points" red, per theme. */
data class Extra(val good: Color, val bad: Color, val bar: Color, val barTrack: Color)

val LocalExtra = staticCompositionLocalOf { Extra(Color(0xFF006B26), Color(0xFFB00020), Color(0xFF003F8A), Color(0xFFDDDDDD)) }

private val Light: ColorScheme = lightColorScheme(
    primary = Color(0xFF003F8A),
    onPrimary = Color.White,
    secondary = Color(0xFF003F8A),
    onSecondary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color(0xFFF3F3F3),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFE6E6E6),
    onSurfaceVariant = Color.Black,
    outline = Color(0xFF444444),
    error = Color(0xFFB00020),
    onError = Color.White,
)

private val Dark: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFD400),
    onPrimary = Color.Black,
    secondary = Color(0xFFFFD400),
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF1A1A1A),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color.White,
    outline = Color(0xFFBBBBBB),
    error = Color(0xFFFF6B6B),
    onError = Color.Black,
)

private val LightExtra = Extra(good = Color(0xFF006B26), bad = Color(0xFFB00020), bar = Color(0xFF003F8A), barTrack = Color(0xFFD6D6D6))
private val DarkExtra = Extra(good = Color(0xFF5CFF7A), bad = Color(0xFFFF7070), bar = Color(0xFFFFD400), barTrack = Color(0xFF3A3A3A))

/** Text sizes for the three size settings (normal, larger, largest); the phone's own font size still applies. */
fun textScale(setting: Int) = when (setting) {
    0 -> 1.0f
    2 -> 1.45f
    else -> 1.2f
}

@Composable
fun SetapontTheme(dark: Boolean, textSize: Int, content: @Composable () -> Unit) {
    val s = textScale(textSize)
    fun style(size: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontSize = (size * s).sp, lineHeight = (size * s * 1.25f).sp, fontWeight = weight)
    val typography = Typography(
        displayLarge = style(64, FontWeight.Bold),
        displayMedium = style(48, FontWeight.Bold),
        headlineMedium = style(30, FontWeight.Bold),
        titleLarge = style(24, FontWeight.Bold),
        titleMedium = style(21, FontWeight.Bold),
        bodyLarge = style(20),
        bodyMedium = style(18),
        labelLarge = style(21, FontWeight.Bold),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = typography, content = content)
    }
}

/** A big, full-width button with a bold label (at least 64 dp high). */
@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** A secondary button with a thick outline. */
@Composable
fun OutlineButton(text: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp)) {
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 56.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(3.dp, MaterialTheme.colorScheme.primary),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

/** A framed section of a screen. */
@Composable
fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            }
            content()
        }
    }
}

/** The title row of an inner screen with a big "Back" button. */
@Composable
fun ScreenTitle(title: String, backLabel: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlineButton(backLabel, onClick = onBack)
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
    }
}
