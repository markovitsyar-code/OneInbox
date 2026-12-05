package com.oneinbox.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.home.HomeScreen
import com.oneinbox.app.ui.reply.ReplyScreen
import com.oneinbox.app.ui.screens.ContactScreen
import com.oneinbox.app.ui.screens.LearnedScreen
import com.oneinbox.app.ui.screens.RulesScreen
import com.oneinbox.app.ui.screens.SearchScreen
import com.oneinbox.app.ui.settings.SettingsScreen
import com.oneinbox.app.ui.sheets.SheetHost
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.OneInboxTheme
import kotlinx.coroutines.delay

/** FragmentActivity so BiometricPrompt can show the app-lock prompt. */
class MainActivity : FragmentActivity() {
    internal val vm: MainViewModel by viewModels()
    private var startedOnce = false
    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askForNotifications()
        handleIntent(intent)

        setContent {
            val st by vm.state.collectAsStateWithLifecycle()
            val s = st.settings
            val saveable = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val savedKeys = androidx.compose.runtime.remember { mutableSetOf<String>() }
            LaunchedEffect(s.fullScreen) { applyFullScreen(s.fullScreen) }
            LaunchedEffect(s.appLock, st.loaded) { if (st.loaded && s.appLock && !startedOnce) { vm.locked = true }; if (st.loaded) startedOnce = true }
            OneInboxTheme(s.theme, s.mode, s.textScale) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (s.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    com.oneinbox.app.ui.LocalFullScreen provides s.fullScreen,
                    com.oneinbox.app.ui.LocalSheetExtra provides { com.oneinbox.app.ui.HideNavigationInSheet() },
                ) {
                    val p = LocalPalette.current
                    Box(Modifier.fillMaxSize().background(p.bg)) {
                        BackHandler(enabled = vm.sheet != null || vm.selection != null || vm.stack.size > 1) {
                            when {
                                vm.sheet != null -> vm.sheet = null
                                vm.selection != null -> vm.selection = null
                                else -> vm.back()
                            }
                        }
                        val sc = vm.screen
                        // Each screen keeps its own scroll position while it is in the back stack.
                        val stackKeys = vm.stack.map { it.toString() }
                        LaunchedEffect(stackKeys) { savedKeys.filter { it !in stackKeys }.forEach { saveable.removeState(it) }; savedKeys.clear(); savedKeys.addAll(stackKeys) }
                        saveable.SaveableStateProvider(sc.toString()) { when (sc) {
                            Screen.Home -> HomeScreen(vm)
                            is Screen.Reply -> ReplyScreen(vm, sc.id)
                            Screen.Search -> SearchScreen(vm)
                            Screen.Settings -> SettingsScreen(vm)
                            is Screen.SettingsPage -> com.oneinbox.app.ui.settings.SettingsPageScreen(vm, sc.id)
                            Screen.NotificationApps -> com.oneinbox.app.ui.settings.NotificationAppsScreen(vm)
                            is Screen.Contact -> ContactScreen(vm, sc.name)
                            Screen.Rules -> RulesScreen(vm)
                            Screen.Learned -> LearnedScreen(vm)
                            Screen.AddApp -> com.oneinbox.app.ui.connect.AddAppScreen(vm)
                            is Screen.EmailAccount -> com.oneinbox.app.ui.connect.EmailAccountScreen(vm, sc.appId, sc.fixAccount)
                            is Screen.ConnectService -> com.oneinbox.app.ui.connect.ConnectServiceScreen(vm, sc.service, sc.fixAccount)
                        } }
                        SheetHost(vm, st)
                        ToastHost(vm, Modifier.align(Alignment.BottomCenter))
                        if (vm.locked) LockScreen { unlock() }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.c.jobs.syncNow()
        com.oneinbox.app.data.PhoneCloud.foreground = true
        vm.c.cloudNow()
    }

    override fun onPause() {
        super.onPause()
        com.oneinbox.app.data.PhoneCloud.foreground = false
    }

    override fun onStart() {
        super.onStart()
        // Lock only after the app has been away for the chosen time (default 30 seconds).
        val settings = vm.state.value.settings
        if (leftAt > 0 && settings.appLock && SystemClock.elapsedRealtime() - leftAt >= settings.lockAfterSeconds * 1000L) vm.locked = true
        leftAt = 0
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) leftAt = SystemClock.elapsedRealtime()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullScreen(vm.state.value.settings.fullScreen)
    }

    /** Hides Android's Back / Home / Recents bar; a swipe from the edge shows it for a moment. */
    private fun applyFullScreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.navigationBars())
        } else c.show(WindowInsetsCompat.Type.navigationBars())
    }

    private fun handleIntent(i: Intent?) {
        i?.getStringExtra(EXTRA_MESSAGE)?.let { vm.go(Screen.Reply(it)) }
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun unlock() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            vm.locked = false // no lock screen set up on the phone: nothing to check against
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { vm.locked = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock One Inbox")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    companion object { const val EXTRA_MESSAGE = "message_id" }
}

@androidx.compose.runtime.Composable
private fun ToastHost(vm: MainViewModel, modifier: Modifier) {
    val t = vm.toast
    val p = LocalPalette.current
    LaunchedEffect(t?.id) { if (t != null) { delay(if (t.undo != null) 5000 else 2800); if (vm.toast?.id == t.id) vm.toast = null } }
    AnimatedVisibility(visible = t != null, modifier = modifier.navigationBarsPadding().padding(bottom = 24.dp)) {
        Row(
            Modifier.widthIn(max = 420.dp).padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(p.text).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t?.text.orEmpty(), color = p.bg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false).padding(vertical = 6.dp))
            if (t?.undo != null) TextButton(onClick = { vm.undo() }) { Text("Undo", color = p.bg, fontWeight = FontWeight.ExtraBold) }
        }
    }
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val p = LocalPalette.current
    LaunchedEffect(Unit) { onUnlock() }
    Column(Modifier.fillMaxSize().background(p.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(48.dp), tint = p.accent)
        Text("One Inbox is locked", color = p.text, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text("Use your fingerprint, face or screen lock to open", color = p.muted, fontSize = 14.sp)
        Button(onClick = onUnlock) { Icon(Icons.Outlined.Fingerprint, null); Text("  Unlock") }
    }
}
