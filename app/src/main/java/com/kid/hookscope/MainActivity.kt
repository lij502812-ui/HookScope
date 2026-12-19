package com.kid.hookscope

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import com.kid.hookscope.ui.HookScopeApp
import com.kid.hookscope.ui.HookScopeTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 软键盘弹出时压缩页面（adjustResize），与 Compose 的 imePadding / imeNestedScroll 配合，
        // 列表可以滚到键盘上方；默认的 adjustUnspecified 在 Android 11+ 可能不 resize。
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent {
            HookScopeTheme {
                HookScopeApp(vm)
            }
        }
    }
}
