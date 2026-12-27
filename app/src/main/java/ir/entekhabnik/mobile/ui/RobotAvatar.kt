package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.ui.theme.Navy
import ir.entekhabnik.mobile.ui.theme.Rose
import ir.entekhabnik.mobile.ui.theme.RoseSoft

/** تصویر ربات دستیار؛ با Canvas کشیده می‌شود (بدون فایل تصویر). head = رنگ بدنه، face = صفحهٔ صورت */
@Composable
fun RobotAvatar(size: Dp = 48.dp, head: Color = Color.White, face: Color = Navy, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 100f
        fun o(x: Float, y: Float) = Offset(x * u, y * u)
        fun s(w: Float, h: Float) = Size(w * u, h * u)
        // آنتن
        drawLine(Rose, o(50f, 20f), o(50f, 9f), strokeWidth = 4f * u, cap = StrokeCap.Round)
        drawCircle(Rose, 5.5f * u, o(50f, 7f))
        // گوش‌ها
        drawRoundRect(RoseSoft, o(9f, 44f), s(11f, 24f), CornerRadius(5f * u))
        drawRoundRect(RoseSoft, o(80f, 44f), s(11f, 24f), CornerRadius(5f * u))
        // سر و صفحهٔ صورت
        drawRoundRect(head, o(18f, 20f), s(64f, 58f), CornerRadius(20f * u))
        drawRoundRect(face, o(26f, 30f), s(48f, 38f), CornerRadius(14f * u))
        // چشم‌ها
        drawCircle(Color(0xFF7DE3F4), 6f * u, o(40f, 47f))
        drawCircle(Color(0xFF7DE3F4), 6f * u, o(60f, 47f))
        drawCircle(Color.White, 2f * u, o(38.5f, 45.5f))
        drawCircle(Color.White, 2f * u, o(58.5f, 45.5f))
        // لبخند
        drawArc(Rose, 20f, 140f, false, o(42f, 50f), s(16f, 12f), style = Stroke(width = 3f * u, cap = StrokeCap.Round))
        // تنه
        drawRoundRect(head, o(30f, 82f), s(40f, 15f), CornerRadius(8f * u))
        drawCircle(Rose, 2.4f * u, o(50f, 89.5f))
    }
}
