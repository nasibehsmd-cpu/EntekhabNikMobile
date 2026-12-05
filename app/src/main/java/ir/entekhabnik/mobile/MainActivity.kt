package ir.entekhabnik.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import ir.entekhabnik.mobile.ui.App
import ir.entekhabnik.mobile.ui.theme.EntekhabNikTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // کل برنامه راست‌چین است
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                EntekhabNikTheme { App() }
            }
        }
    }
}
