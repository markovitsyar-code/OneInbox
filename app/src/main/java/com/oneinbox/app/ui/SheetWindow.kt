package com.oneinbox.app.ui

import androidx.compose.runtime.Composable

/** Sheets open in their own window: hide the Android buttons there too when full screen is on. */
@Composable
fun HideNavigationInSheet() {
    val view = androidx.compose.ui.platform.LocalView.current
    val full = LocalFullScreen.current
    androidx.compose.runtime.SideEffect {
        if (!full) return@SideEffect
        var v: android.view.View? = view
        var window: android.view.Window? = null
        while (v != null && window == null) {
            window = (v as? androidx.compose.ui.window.DialogWindowProvider)?.window
            v = v.parent as? android.view.View
        }
        window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            }
        }
    }
}

