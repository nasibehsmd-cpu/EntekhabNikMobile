package ir.entekhabnik.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF0F3D5E)
val Teal = Color(0xFF14808C)
val Sand = Color(0xFFF4F7F9)

private val Colors = lightColorScheme(
    primary = Navy,
    secondary = Teal,
    background = Sand,
    surface = Color.White,
    onPrimary = Color.White,
)

@Composable
fun EntekhabNikTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
