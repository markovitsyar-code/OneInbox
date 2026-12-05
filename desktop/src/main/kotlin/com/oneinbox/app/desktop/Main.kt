package com.oneinbox.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.OneInboxTheme
import java.awt.image.BufferedImage

fun main() {
    val graph = AppGraph()
    // "Compatible" drawing (Settings › Advanced) for PCs where the window doesn't redraw properly.
    when (graph.repo.kv("ui.render")) {
        "opengl" -> System.setProperty("skiko.renderApi", "OPENGL")
        "software" -> System.setProperty("skiko.renderApi", "SOFTWARE")
    }
    graph.start()
    Runtime.getRuntime().addShutdownHook(Thread { graph.stop() })
    application {
        val vm = remember { DesktopVm(graph) }
        var visible by remember { mutableStateOf(true) }
        val tray = rememberTrayState()
        val icon = remember { BitmapPainter(appIcon().toComposeImageBitmap()) }
        LaunchedEffect(Unit) { graph.notifier.show = { t, x -> tray.sendNotification(Notification(t, x, Notification.Type.None)) } }
        Tray(icon = icon, state = tray, tooltip = "One Inbox", onAction = { visible = true }) {
            Item("Open One Inbox") { visible = true }
            Item("Refresh") { vm.refresh() }
            Separator()
            Item("Quit") { graph.stop(); exitApplication() }
        }
        // Never larger than the screen (title bar and corners must stay reachable). First start: maximized.
        val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val saved = graph.repo.kv("ui.window")?.split(',')?.mapNotNull { it.toFloatOrNull() }
        val w = (if (saved?.size == 2) saved[0] else 1320f).coerceIn(900f, screen.width * 0.95f)
        val h = (if (saved?.size == 2) saved[1] else 860f).coerceIn(600f, screen.height * 0.95f)
        val state = rememberWindowState(
            size = DpSize(w.dp, h.dp),
            position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center),
            placement = if (graph.repo.kv("ui.max") != "0") WindowPlacement.Maximized else WindowPlacement.Floating,
        )
        // Closing the window keeps One Inbox running in the notification area (new messages, reminders, sync).
        Window(
            onCloseRequest = {
                graph.repo.putKv("ui.window", "${state.size.width.value},${state.size.height.value}")
                graph.repo.putKv("ui.max", if (state.placement == WindowPlacement.Maximized) "1" else "0")
                visible = false
                if (graph.repo.kv("ui.trayTip") == null) {
                    graph.repo.putKv("ui.trayTip", "1")
                    tray.sendNotification(Notification("One Inbox is still running", "It keeps checking for new messages. Right-click its icon to quit."))
                }
            },
            visible = visible, state = state, title = "One Inbox", icon = icon,
            onPreviewKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                when {
                    e.isCtrlPressed && e.key == Key.R -> { vm.refresh(); true }
                    e.isCtrlPressed && e.key == Key.F -> { vm.focusSearch = true; true }
                    e.key == Key.Escape && vm.dialog != null -> { vm.dialog = null; true }
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = java.awt.Dimension(minOf(900, screen.width), minOf(600, screen.height))
                // Redraw fully when the window comes back to the front or from the taskbar.
                val redraw = { window.contentPane.revalidate(); window.contentPane.repaint() }
                window.addWindowListener(object : java.awt.event.WindowAdapter() {
                    override fun windowActivated(e: java.awt.event.WindowEvent?) = redraw()
                    override fun windowDeiconified(e: java.awt.event.WindowEvent?) = redraw()
                })
                window.addWindowStateListener { redraw() }
            }
            App(vm)
        }
    }
}

@Composable
fun App(vm: DesktopVm) {
    val st by vm.repo.state.collectAsState()
    val s = st.settings
    OneInboxTheme(s.theme, s.mode, s.textScale) {
        val p = LocalPalette.current
        Box(Modifier.fillMaxSize().background(p.bg)) {
            if (!st.loaded) return@Box
            when (vm.page) {
                Page.HOME -> HomeScreen(vm, st)
                Page.SETTINGS -> SettingsScreen(vm, st)
                Page.RULES -> RulesScreen(vm, st)
                Page.LEARNED -> LearnedScreen(vm, st)
            }
            Dialogs(vm, st)
            ToastHost(vm)
            FirstRun(vm, st)
        }
    }
}

/** The One Inbox mark: a rounded teal square with a white tray. Drawn so no image file is needed. */
fun appIcon(size: Int = 64): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = java.awt.Color(0x0B, 0x0E, 0x13)
    g.fillRoundRect(0, 0, size, size, size / 3, size / 3)
    g.color = java.awt.Color(0x2D, 0xD4, 0xBF)
    val u = size / 16f
    g.stroke = java.awt.BasicStroke(u * 1.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
    val path = java.awt.geom.Path2D.Float().apply {
        moveTo(3 * u, 9 * u); lineTo(5.5f * u, 4 * u); lineTo(10.5f * u, 4 * u); lineTo(13 * u, 9 * u)
        lineTo(13 * u, 12.5f * u); lineTo(3 * u, 12.5f * u); closePath()
        moveTo(3 * u, 9 * u); lineTo(6 * u, 9 * u); lineTo(7 * u, 10.5f * u); lineTo(9 * u, 10.5f * u); lineTo(10 * u, 9 * u); lineTo(13 * u, 9 * u)
    }
    g.draw(path)
    g.dispose()
    return img
}

