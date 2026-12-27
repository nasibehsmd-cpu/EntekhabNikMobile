package ir.entekhabnik.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** سرمه‌ای، صورتی خیلی ملایم و سفید */
val Navy = Color(0xFF1B2A5E)
val NavyDeep = Color(0xFF111B45)
val Rose = Color(0xFFE7739F)
val RoseSoft = Color(0xFFF8C9DB)
val Teal = Color(0xFF14808C)
val Sand = Color(0xFFFFF5F9)       // زمینهٔ صورتی خیلی ملایم
val Blush = Color(0xFFFFE6F0)

private val Colors = lightColorScheme(
    primary = Navy,
    onPrimary = Color.White,
    primaryContainer = Blush,
    onPrimaryContainer = Navy,
    secondary = Rose,
    onSecondary = Color.White,
    secondaryContainer = Blush,
    onSecondaryContainer = Navy,
    tertiary = Teal,
    background = Sand,
    onBackground = Color(0xFF1B1F3B),
    surface = Color.White,
    onSurface = Color(0xFF1B1F3B),
    surfaceVariant = Color.White,          // کارت‌ها سفید روی زمینهٔ صورتی
    onSurfaceVariant = Color(0xFF55597A),
    outline = Color(0xFFD9B8C8),
    outlineVariant = Color(0xFFF0D9E4),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

@Composable
fun EntekhabNikTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, shapes = AppShapes, content = content)
}
