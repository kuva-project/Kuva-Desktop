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
// (KuvaApplication.appContext is lateinit â€” any read before init crashes),
// wraps the nav host in the REAL brand theme (MainActivity did this on
// Android), and sets the taskbar/title icon to the app logo.
// PATCH 056: auto-elevate - TUN needs admin; if started unelevated
// (plain double-click), relaunch the exe via UAC and exit this instance.
private fun isAdminNow(): Boolean = runCatching {
    val p = ProcessBuilder("powershell", "-NoProfile", "-Command",
        "[Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)")
        .redirectErrorStream(true).start()
    p.waitFor() == 0 && p.inputStream.bufferedReader().readText().trim().contains("True")
}.getOrDefault(false)

fun main() = application {
    // PATCH 056: unelevated start -> self-relaunch elevated (one UAC prompt),
    // then exit. Admin starts pass straight through; dev runs (java) skip.
    val admin = runCatching { isAdminNow() }.getOrDefault(false)
    if (!admin) {
        val exe = ProcessHandle.current().info().command().orElse("")
        val nm = File(exe).name
        if (exe.endsWith(".exe", true) && !nm.contains("java", true) && File(exe).exists()) {
            runCatching {
                ProcessBuilder("powershell", "-NoProfile", "-Command",
                    "Start-Process -FilePath '$exe' -Verb RunAs").start().waitFor()
            }
            kotlin.system.exitProcess(0)
        }
    }
    // build banner: proves which patches are actually applied in THIS run
    println("[KUVA-DESKTOP] build 073 â€” free-config search rides the tunnel: SOCKS 10808 client when core is live (direct sources were firewalled), direct fallback kept")
    // 1) desktop data root: user-home/.kuva-vpn (files/cache/engines live here)
    val root = File(System.getProperty("user.home"), ".kuva-vpn")
    runCatching {
        // PATCH 053-y: self-extract bundled engines from the app JAR so the
        // MSI install (no engines next to the exe) still finds xray/tun2socks.
        val engRoot = File(root, "engines")
        val names = listOf(
            "xray/xray.exe", "xray/geoip.dat", "xray/geosite.dat",
            "tun/tun2socks.exe", "tun/wintun.dll",
            "urnet/kuva-urnet-win.exe",
        )
        for (n in names) {
            val dst = File(engRoot, n)
            val src = Thread.currentThread().contextClassLoader
                .getResourceAsStream("engines/$n") ?: continue
            // PATCH 073f: a stale extracted binary used to shadow the bundled
            // one forever (the pre-egress urnet core choked on the new -egress
            // flag and the engine reported "urnet failed" while the fresh exe
            // worked fine by hand). Overwrite when sizes differ.
            val bytes = src.use { it.readBytes() }
            if (!dst.exists() || dst.length() != bytes.size.toLong()) {
                dst.parentFile.mkdirs()
                dst.writeBytes(bytes)
                if (n.endsWith(".exe")) dst.setExecutable(true)
            }
        }
        // PATCH 055: xray's tun inbound loads wintun.dll from ITS OWN dir
        val w = File(engRoot, "tun/wintun.dll")
        val wDst = File(engRoot, "xray/wintun.dll")
        if (w.exists() && !wDst.exists()) runCatching { w.copyTo(wDst, overwrite = true) }    }
    android.content.DesktopCtx.init(
        rootDir = root,
        cacheDir = File(root, "cache"),
        libDir = File(root, "engines"),
    )

    // 2) init the Application surface BEFORE any composable reads appContext
    com.kuva.vpn.KuvaApplication.init(android.content.Context())

    // PATCH 074l: default width 600dp; a 440dp FLOOR is enforced below
    // via AWT minimumSize so the user can never shrink the window smaller
    val state = rememberWindowState(width = 600.dp, height = 760.dp)

    // taskbar + title-bar icon: SAME logo, but Windows downsamples the 528px
    // PNG to 16px itself and the dark-green artwork turns into a black blob.
    // Pre-scale at draw time (filterQuality High) so the 16px icon stays clean.
    val windowIcon: Painter? = remember {
        runCatching {
            // DESKTOP taskbar fix: the raw logo PNG has transparent corners
            // and the window-icon renderer draws transparency onto black â€”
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
                    // the small icon canvas â€” only one corner of the tile was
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

    // PATCH 057-b: the X button now HIDES the window to the system tray
    // (Android-like minimize) instead of killing the app. The tray icon
    // (same taskbar artwork) offers: Open -> restore, Exit -> full quit
    // (VPN disconnect + cleanup + tray icon removal + exit).
    val windowHidden = remember { androidx.compose.runtime.mutableStateOf(false) }
    val trayOk = remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching {
            if (!java.awt.SystemTray.isSupported()) return@LaunchedEffect
            val bytes = com.kuva.vpn.KuvaDrawables.stream("ic_taskbar_256")?.readBytes()
                ?: com.kuva.vpn.KuvaDrawables.stream("logo_main")?.readBytes()
                ?: return@LaunchedEffect
            val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))
                ?: return@LaunchedEffect
            val iconRef = arrayOfNulls<java.awt.TrayIcon>(1)
            val popup = java.awt.PopupMenu()
            val open = java.awt.MenuItem("Open")
            open.addActionListener { windowHidden.value = false }
            val quit = java.awt.MenuItem("Exit")
            quit.addActionListener {
                runCatching { com.kuva.vpn.core.service.KuvaVpnService.stop(android.content.Context()) }
                iconRef[0]?.let { java.awt.SystemTray.getSystemTray().remove(it) }
                exitApplication()
            }
            popup.add(open)
            popup.addSeparator()
            popup.add(quit)
            val ti = java.awt.TrayIcon(img, "KUVAVpn")
            ti.isImageAutoSize = true
            ti.popupMenu = popup
            ti.addActionListener { windowHidden.value = false }
            java.awt.SystemTray.getSystemTray().add(ti)
            iconRef[0] = ti
            trayOk.value = true
        }
    }

    Window(        onCloseRequest = { if (trayOk.value) windowHidden.value = true else exitApplication() },
        visible = !windowHidden.value,
        title = "KUVAVpn Desktop",
        state = state,
        icon = windowIcon,
    ) {
        // PATCH 074l2: floor the window at 440x600dp - the AWT peer clamps
        // any user resize below this. Compose has no minSize API, so we
        // grab OUR awt window by title once it exists (plain coroutine,
        // composable reads hoisted OUT of the effect).
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.LaunchedEffect(Unit) {
            runCatching {
                val minW = (440 * density.density).toInt()
                val minH = (600 * density.density).toInt()
                var deadline = 50   // 50 x 200ms = 10s max wait
                while (deadline > 0) {
                    deadline--
                    // Window has no title accessor - Frame does
                    val mine = java.awt.Window.getWindows()
                        .filterIsInstance<java.awt.Frame>()
                        .firstOrNull { it.isVisible && it.title == "KUVAVpn Desktop" }
                    if (mine == null) {
                        Thread.sleep(200)
                    } else {
                        mine.minimumSize = java.awt.Dimension(minW, minH)
                        deadline = 0
                    }
                }
            }
        }
        // DESKTOP: the Android code casts LocalContext.current.applicationContext
        // -> KuvaApplication (update banner). The shim's LocalContext has a plain
        // Context default â€” provide the REAL instance or that cast crashes.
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
