package com.kuva.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import java.io.File

// KUVAVpn Desktop entry point: boots the desktop Context + DI graph FIRST
// (KuvaApplication.appContext is lateinit — any read before init crashes),
// wraps the nav host in the REAL brand theme (MainActivity did this on
// Android), and sets the taskbar/title icon to the app logo.
fun main() = application {
    // build banner: proves which patches are actually applied in THIS run
    println("[KUVA-DESKTOP] build 052 — free-config search rides the tunnel: SOCKS 10808 client when core is live (direct sources were firewalled), direct fallback kept")
    // 1) desktop data root: user-home/.kuva-vpn (files/cache/engines live here)
    val root = File(System.getProperty("user.home"), ".kuva-vpn")
    android.content.DesktopCtx.init(
        rootDir = root,
        cacheDir = File(root, "cache"),
        libDir = File(root, "engines"),
    )

    // 2) init the Application surface BEFORE any composable reads appContext
    com.kuva.vpn.KuvaApplication.init(android.content.Context())

    val state = rememberWindowState(width = 440.dp, height = 760.dp)

    // taskbar + title-bar icon: SAME logo, but Windows downsamples the 528px
    // PNG to 16px itself and the dark-green artwork turns into a black blob.
    // Pre-scale at draw time (filterQuality High) so the 16px icon stays clean.
    val windowIcon: Painter? = remember {
        runCatching {
            // DESKTOP taskbar fix: the raw logo PNG has transparent corners
            // and the window-icon renderer draws transparency onto black —
            // the taskbar showed a black blob. Use the dedicated OPAQUE
            // brand tile (ic_taskbar_256) instead; fall back to the logo.
            val bytes = com.kuva.vpn.KuvaDrawables.stream("ic_taskbar_256")?.readBytes()
                ?: com.kuva.vpn.KuvaDrawables.stream("logo_main")?.readBytes()
                ?: return@runCatching null
            val bmp = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
            object : Painter() {
                override val intrinsicSize = androidx.compose.ui.geometry.Size(256f, 256f)
                override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {
                    // DESKTOP fix: draw at the ACTUAL canvas size Windows asks
                    // for (16/24/32). The old fixed dstSize(256,256) overflowed
                    // the small icon canvas — only one corner of the tile was
                    // visible in the taskbar.
                    val w = size.width.toInt().coerceAtLeast(1)
                    val h = size.height.toInt().coerceAtLeast(1)
                    drawImage(
                        bmp,
                        dstSize = androidx.compose.ui.unit.IntSize(w, h),
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    )
                }
            }
        }.getOrNull()
    }

    Window(
        onCloseRequest = ::exitApplication,
        title = "KUVAVpn Desktop",
        state = state,
        icon = windowIcon,
    ) {
        // DESKTOP: the Android code casts LocalContext.current.applicationContext
        // -> KuvaApplication (update banner). The shim's LocalContext has a plain
        // Context default — provide the REAL instance or that cast crashes.
        CompositionLocalProvider(
            androidx.compose.ui.platform.LocalContext provides com.kuva.vpn.KuvaApplication.instance,
        ) {
            com.kuva.vpn.ui.theme.KUVAVpnTheme {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0A261A),
                ) {
                    LaunchedEngineLink(root)
                    com.kuva.vpn.ui.navigation.KuvaNavHost()
                }
            }
        }
    }
}

/** Links engines/xray next to the project into the data dir once per run. */
@androidx.compose.runtime.Composable
private fun LaunchedEngineLink(root: File) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val cwd = File("").absoluteFile
        val eng = File(cwd, "engines/xray")
        if (eng.exists() && !File(root, "engines/xray").exists()) {
            runCatching {
                File(root, "engines").mkdirs()
                java.nio.file.Files.createSymbolicLink(
                    File(root, "engines/xray").toPath(), eng.toPath())
            }
        }
    }
}
