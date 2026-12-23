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
// (KuvaApplication.appContext is lateinit - any read before init crashes),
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

val KUVA_T0 = System.currentTimeMillis()
fun kuvaTick(label: String) = println("[KUVA-BOOT] +" + (System.currentTimeMillis() - KUVA_T0) + "ms " + label)

fun main() = application {
    // PATCH 081b: renderer selector - diag ruled out fonts (warm-up 12ms)
    // AND dashboard (bare no-text frame still blocked ~10s), leaving GPU
    // init in skiko's first frame as the prime suspect. KUVA_RENDER env
    // switches the backend: software | opengl | direct3d (default auto)
    val renderMode = System.getenv("KUVA_RENDER")
    if (!renderMode.isNullOrBlank()) {
        System.setProperty("skiko.renderMode", renderMode)
        println("[KUVA-BOOT] skiko.renderMode = $renderMode (forced)")
    }
    kuvaTick("main entered")
    // PATCH 081-warm: pre-warm the Skia font pipeline OFF the UI thread.
    // Diag proved the ~11s boot block happens even with a bare frame - it
    // is the first TEXT draw forcing a full system-font fallback scan
    // (1134 installed fonts). Warming here moves that scan off the
    // critical path so the window appears immediately.
    Thread {
        val t0 = System.currentTimeMillis()
        runCatching {
            val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(64, 64)
            val typeface = org.jetbrains.skia.FontMgr.default
                .matchFamilyStyle(null, org.jetbrains.skia.FontStyle.NORMAL)
            val font = org.jetbrains.skia.Font(typeface, 14f)
            val paint = org.jetbrains.skia.Paint()
            // Persian + Latin + digits: forces the Arabic-script fallback
            // scan too, not just the default family
            surface.canvas.drawString("KUVA VPN سلام 123", 4f, 24f, font, paint)
            surface.flush()
        }
        println("[KUVA-BOOT] font warm-up done in " + (System.currentTimeMillis() - t0) + "ms")
    }.apply { isDaemon = true; start() }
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
    kuvaTick("admin check done")
    println("[KUVA-DESKTOP] v1.4.2 (build 098) - free-config search rides the tunnel: SOCKS 10808 client when core is live (direct sources were firewalled), direct fallback kept")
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
            // PATCH 078: startup took ~10s because the old extractor read
            // ~105MB of bytes out of the jar on EVERY launch just to compare
            // sizes. Ask the entry's size from the jar metadata instead
            // (no decompression) and only read the stream when the file is
            // missing or actually differs.
            val resUrl = Thread.currentThread().contextClassLoader
                .getResource("engines/$n") ?: continue
            val bundledSize = runCatching {
                resUrl.openConnection().getContentLengthLong()
            }.getOrDefault(-1L)
            if (bundledSize >= 0 && dst.exists() && dst.length() == bundledSize) continue
            val src = resUrl.openStream() ?: continue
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
    kuvaTick("engines extracted")
    android.content.DesktopCtx.init(
        rootDir = root,
        cacheDir = File(root, "cache"),
        libDir = File(root, "engines"),
    )

    // 2) init the Application surface BEFORE any composable reads appContext
    com.kuva.vpn.KuvaApplication.init(android.content.Context())

    // PATCH 074l: default width 600dp; a 440dp FLOOR is enforced below
    // via AWT minimumSize so the user can never shrink the window smaller
    kuvaTick("app ctx init done")
    val state = rememberWindowState(width = 600.dp, height = 760.dp)

    // taskbar + title-bar icon: SAME logo, but Windows downsamples the 528px
    // PNG to 16px itself and the dark-green artwork turns into a black blob.
    // Pre-scale at draw time (filterQuality High) so the 16px icon stays clean.
    val windowIcon: Painter? = remember {
        runCatching {
            // DESKTOP taskbar fix: the raw logo PNG has transparent corners
            // and the window-icon renderer draws transparency onto black -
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
                    // the small icon canvas - only one corner of the tile was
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

    // PATCH 057-b + 429j: X hides to tray. CUSTOM Swing JPopupMenu replaces
    // the native AWT popup: JLabel header rows NEVER highlight on hover and
    // their text CAN turn BLACK+bold when connected / GRAY when dim - both
    // impossible in the native menu (that is why 429i3 still highlighted).
    // Right-click shows the menu at the cursor, left-click opens the window.
    val windowHidden = remember { androidx.compose.runtime.mutableStateOf(false) }
    val trayOk = remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kuvaTick("tray: effect STARTED")
        runCatching {
            kuvaTick("tray: before isSupported")
            if (!java.awt.SystemTray.isSupported()) return@LaunchedEffect
            kuvaTick("tray: isSupported ok")
            val bytes = com.kuva.vpn.KuvaDrawables.stream("ic_taskbar_256")?.readBytes()
                ?: com.kuva.vpn.KuvaDrawables.stream("logo_main")?.readBytes()
                ?: return@LaunchedEffect
            kuvaTick("tray: bytes read (" + bytes.size + "b)")
            val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))
                ?: return@LaunchedEffect
            kuvaTick("tray: ImageIO decoded")
            kuvaTick("tray: icon decoded")
            val appCtx = com.kuva.vpn.KuvaApplication.instance!!
            fun toggleNow() {
                runCatching { com.kuva.vpn.core.control.TrayBridge.control?.toggle(appCtx) }
            }
            val iconRef = arrayOfNulls<java.awt.TrayIcon>(1)
            val liveTimer = arrayOfNulls<javax.swing.Timer>(1)

            // ---- custom Swing menu ----
            val popup = javax.swing.JPopupMenu()
            // heavyweight window: works from the tray, auto-closes on outside click
            popup.setLightWeightPopupEnabled(false)
            // 429z4: the popup itself has a ~3px inner border (DIAG showed
            // comp.x=3 for EVERY row) - zero it so rows reach the real edge
            popup.border = javax.swing.BorderFactory.createEmptyBorder()
            // 429k: JPopupMenu NEEDS a real invoker component - shown without
            // one (bare setLocation) the menu lands wherever the WM pleases
            // and its SUBMENUS never render. A 0x0 undecorated UTILITY frame
            // is the standard tray anchor: visible to Swing, invisible to
            // the user, no taskbar button.
            // PATCH 083: the anchor MUST be created + realized ON THE EDT.
            // With the 082 fast boot the tray effect now runs BEFORE the
            // first frame - creating the JFrame off-EDT raced the AWT peer
            // and popup.show() crashed with IllegalComponentStateException
            // ("must be showing on the screen") -> dead tray menu.
            // PATCH 083c: we are ALREADY on the AWT EDT here (Compose
            // Desktop's main dispatcher == EDT), so create the frame
            // directly - invokeAndWait from the EDT itself throws and the
            // surrounding runCatching swallowed the WHOLE tray (no icon,
            // X killed the app because trayOk stayed false).
            val anchor = javax.swing.JFrame()
            anchor.isUndecorated = true
            anchor.type = java.awt.Window.Type.UTILITY
            // 429o: 1x1, NOT 0x0 - zero-size windows are never mapped by
            // the OS, so getLocationOnScreen() stays at the creation
            // point FOREVER and popup.show() landed the menu in a corner
            anchor.setSize(1, 1)
            anchor.isVisible = true
            kuvaTick("tray: anchor window up")
            // 429v: the REAL alignment lever - WindowsMenuItemUI ignores
            // per-item borders and uses the UIManager margin defaults, so
            // every row's text/arrow inset comes from here; setting it once
            // before the menu is built aligns ALL rows + submenus, and the
            // header labels use the same 12px left inset
            javax.swing.UIManager.put("MenuItem.margin",
                java.awt.Insets(5, 0, 5, 10))
            javax.swing.UIManager.put("CheckBoxMenuItem.margin",
                java.awt.Insets(5, 0, 5, 10))
            javax.swing.UIManager.put("RadioButtonMenuItem.margin",
                java.awt.Insets(5, 0, 5, 10))
            javax.swing.UIManager.put("Menu.margin",
                java.awt.Insets(5, 0, 5, 10))
            // 429z10: hover highlight must be WINDOWS-gray, not Basic's blue -
            // override the Basic L&F selection colors for all four menu types
            javax.swing.UIManager.put("MenuItem.selectionBackground",
                java.awt.Color(0xD9, 0xD9, 0xD9))
            javax.swing.UIManager.put("MenuItem.selectionForeground",
                java.awt.Color.BLACK)
            javax.swing.UIManager.put("CheckBoxMenuItem.selectionBackground",
                java.awt.Color(0xD9, 0xD9, 0xD9))
            javax.swing.UIManager.put("CheckBoxMenuItem.selectionForeground",
                java.awt.Color.BLACK)
            javax.swing.UIManager.put("RadioButtonMenuItem.selectionBackground",
                java.awt.Color(0xD9, 0xD9, 0xD9))
            javax.swing.UIManager.put("RadioButtonMenuItem.selectionForeground",
                java.awt.Color.BLACK)
            javax.swing.UIManager.put("Menu.selectionBackground",
                java.awt.Color(0xD9, 0xD9, 0xD9))
            javax.swing.UIManager.put("Menu.selectionForeground",
                java.awt.Color.BLACK)
            val hdrFontB = java.awt.Font("Segoe UI", java.awt.Font.BOLD, 15)
            val hdrFont = java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 14)
            val hdrGray = java.awt.Color(0x6B, 0x6B, 0x6B)
            // 429w: headers are real JMenuItems now - a JLabel can NEVER be
            // guaranteed pixel-aligned with the rows because it renders with
            // a different UI/inset path than WindowsMenuItemUI. As a
            // JMenuItem it uses the EXACT same insets the rows use, so its
            // text starts exactly where "Disconnected" starts. Hover/click
            // are stripped by removing the UI's MouseInputListeners, so the
            // header still looks and behaves like a static label.
            fun hdrLabel(text: String, f: java.awt.Font): javax.swing.JMenuItem {
                val mi = javax.swing.JMenuItem(text)
                mi.font = f
                mi.isFocusable = false
                mi.mouseListeners.forEach {
                    if (it is javax.swing.event.MouseInputListener)
                        mi.removeMouseListener(it)
                }
                mi.mouseMotionListeners.forEach {
                    if (it is javax.swing.event.MouseInputListener)
                        mi.removeMouseMotionListener(it)
                }
                return mi
            }
            // JLabels are NOT menu items: no hover highlight, no selection
            val hdrName = hdrLabel("  KUVA VPN", hdrFontB)
            hdrName.foreground = java.awt.Color(0x10, 0x10, 0x10)
            // 429t: app logo before the name - the tray image is 256px,
            // scale it down to header size with smooth interpolation
            // 429z6: logo back to 24x24 (user: "only push the TEXT forward,
            // do not shrink the logo") - overlap fixed by a bigger gap only
            hdrName.icon = javax.swing.ImageIcon(
                img.getScaledInstance(24, 24, java.awt.Image.SCALE_SMOOTH))
            hdrName.iconTextGap = 8
            // 429z8: BasicMenuItemUI centers the icon+text block by default,
            // so a bigger gap pushed the LOGO forward too; explicit LEFT
            // alignment pins the logo to the wall and only the text shifts
            hdrName.horizontalAlignment = javax.swing.SwingConstants.LEFT
            hdrName.verticalAlignment = javax.swing.SwingConstants.CENTER
            hdrName.verticalTextPosition = javax.swing.SwingConstants.CENTER
            hdrName.horizontalTextPosition = javax.swing.SwingConstants.RIGHT
            val hdrEngine = hdrLabel("Kuva Swift : MASQUE", hdrFont)
                        val hdrState = hdrLabel("\u25CB Disconnected", hdrFont)
            popup.add(hdrName)
            popup.add(hdrEngine)
            popup.add(hdrState)
            // 429u: ONE shared item border - header labels use 14px left
            // padding but JMenuItem defaults had a DIFFERENT (larger) inset,
            // so menu rows sat further right than the header and looked
            // misaligned; a common 6/12/6/14 border puts every row's text on
            // the same x as the header while the submenu arrow stays flush
            val itemBorder = javax.swing.BorderFactory.createEmptyBorder(5, 0, 5, 10)
            // 429x: the Windows separator UI indents its line by the SAME
            // margin we widened, so separators drifted right too. A custom
            // component paints the line across the FULL menu width and is
            // immune to any margin change.
            fun fullSep(): javax.swing.JComponent =
                object : javax.swing.JComponent() {
                    override fun getPreferredSize() =
                        java.awt.Dimension(0, 9)
                    override protected fun paintComponent(g: java.awt.Graphics) {
                        val g2 = g.create() as java.awt.Graphics2D
                        g2.color = java.awt.Color(0xD5, 0xD5, 0xD5)
                        g2.drawLine(0, height / 2, width, height / 2)
                        g2.dispose()
                    }
                }
            fun unify(p: javax.swing.JPopupMenu) {
                for (i in 0 until p.componentCount) {
                    val c = p.getComponent(i)
                    when (c) {
                        is javax.swing.JMenu -> {
                            // 429z4: BasicMenuUI honors margin at paint time;
                            // WindowsMenuUI uses a fixed gutter
                            runCatching { c.setUI(javax.swing.plaf.basic.BasicMenuUI()) }
                            unify(c.popupMenu)
                        }
                        is javax.swing.JMenuItem -> {
                            runCatching { c.setUI(javax.swing.plaf.basic.BasicMenuItemUI()) }
                        }
                    }
                }
            }
            // called AFTER the build below - see unifyAll() before ti.add
            // 429t: LEFT-ALIGN everything - on RTL-locale Windows Swing
            // mirrors menus to the right; explicit LTO propagates to the
            // submenus and every item added later (inheritance)
            popup.applyComponentOrientation(
                java.awt.ComponentOrientation.LEFT_TO_RIGHT)
            popup.add(fullSep())

            val toggle = javax.swing.JMenuItem("Connect")
            toggle.addActionListener { toggleNow() }
            popup.add(toggle)

            val engMenu = javax.swing.JMenu("Engine")
            val engLabels = linkedMapOf(
                "swift" to "Kuva Swift",
                "xray" to "Xray",
                "urnet" to "URnetwork",
            )
            val engChecks = linkedMapOf<String, javax.swing.JMenuItem>()
            engLabels.forEach { (value, label) ->
                val mi = javax.swing.JMenuItem(label)
                mi.addActionListener {
                    val act = com.kuva.vpn.core.control.TrayBridge.actions
                    println("[KUVA-TRAY] engine pick: " + value + " actions=" + (act != null))
                    act?.setEngine(value)
                }
                engChecks[value] = mi
                engMenu.add(mi)
            }
            popup.add(engMenu)

            val trMenu = javax.swing.JMenu("Swift Transport")
            val trLabels = linkedMapOf(
                "masque" to "MASQUE",
                "wireguard" to "WireGuard",
                "gool" to "Gool",
            )
            val trChecks = linkedMapOf<String, javax.swing.JMenuItem>()
            trLabels.forEach { (value, label) ->
                val mi = javax.swing.JMenuItem(label)
                mi.addActionListener {
                    val act = com.kuva.vpn.core.control.TrayBridge.actions
                    println("[KUVA-TRAY] transport pick: " + value + " actions=" + (act != null))
                    act?.setTransport(value)
                }
                trChecks[value] = mi
                trMenu.add(mi)
            }
            popup.add(trMenu)

            val cfgMenu = javax.swing.JMenu("Config")
            popup.add(cfgMenu)

            popup.add(fullSep())
            val open = javax.swing.JMenuItem("Open")
            open.addActionListener { windowHidden.value = false }
            popup.add(open)
            popup.add(fullSep())
            val quit = javax.swing.JMenuItem("Exit")
            quit.addActionListener {
                liveTimer[0]?.stop()
                runCatching { anchor.dispose() }
                runCatching { com.kuva.vpn.core.service.KuvaVpnService.stop(android.content.Context()) }
                iconRef[0]?.let { java.awt.SystemTray.getSystemTray().remove(it) }
                exitApplication()
            }
            popup.add(quit)
            kuvaTick("tray: menu built")

            unify(popup)
            // 429final3: setUI(BasicMenuItemUI) RE-INSTALLS hover listeners on
            // every item it touches - including the headers whose listeners
            // were stripped at creation. Strip AGAIN, after setUI, so header
            // rows never highlight on hover
            fun stripHover(mi: javax.swing.JMenuItem) {
                mi.mouseListeners.forEach {
                    if (it is javax.swing.event.MouseInputListener)
                        mi.removeMouseListener(it)
                }
                mi.mouseMotionListeners.forEach {
                    if (it is javax.swing.event.MouseInputListener)
                        mi.removeMouseMotionListener(it)
                }
            }
            stripHover(hdrName)
            stripHover(hdrEngine)
            stripHover(hdrState)
            kuvaTick("tray: ui unified")
            // 429v: 10% bigger, REVERTED to the original glyph - the tight
            // alpha-trim looked bad (ate soft edges), so instead crop a small
            // UNIFORM margin (4.5% per side) from the 256px source: same
            // shape, ~10% larger inside the fixed tray slot
            val trayImg = runCatching {
                val w = img.getWidth(null); val h = img.getHeight(null)
                val c = (w * 0.045).toInt().coerceAtLeast(1)
                val src = java.awt.image.BufferedImage(
                    w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                val g = src.createGraphics(); g.drawImage(img, 0, 0, null); g.dispose()
                src.getSubimage(c, c, w - 2 * c, h - 2 * c)
            }.getOrDefault(img)
            kuvaTick("tray: icon made")
            val ti = java.awt.TrayIcon(trayImg, "KUVA VPN")
            ti.isImageAutoSize = true
            // right-click shows the Swing menu at the cursor; left-click opens
            ti.addMouseListener(object : java.awt.event.MouseAdapter() {
                // 429m: handle ONLY mousePressed - handling release too ran
                // the show twice per click
                override fun mousePressed(e: java.awt.event.MouseEvent) { maybe(e) }
                // PATCH 083e: plain Kotlin retry counter (JFrame has NO
                // client properties - that is a JComponent API; the last
                // two attempts guessed Swing APIs and broke the build).
                // With fast boot the anchor peer may not be mapped when the
                // first right-click arrives: re-queue up to ~2s, then show.
                val retry = intArrayOf(0)
                fun maybe(e: java.awt.event.MouseEvent) {
                    if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                        if (!anchor.isShowing && retry[0] < 20) {
                            retry[0]++
                            javax.swing.SwingUtilities.invokeLater {
                                runCatching { maybe(e) }
                            }
                            return
                        }
                        retry[0] = 0
                        if (popup.isVisible) popup.setVisible(false)
                        javax.swing.SwingUtilities.invokeLater {
                            // 429z: the 6px left inset shrank the menu
                            // width (width derives from content + insets);
                            // enforce the PREVIOUS minimum width (234px,
                            // measured in the show log) so the menu keeps
                            // its old size while text stays near the edge
                            val sz0 = popup.preferredSize
                            popup.preferredSize = java.awt.Dimension(
                                maxOf(sz0.width, 234), sz0.height)
                            val sz = popup.preferredSize
                            // screen that CONTAINS the cursor (multi-monitor)
                            val scr = java.awt.GraphicsEnvironment
                                .getLocalGraphicsEnvironment().screenDevices
                                .firstOrNull { it.defaultConfiguration.bounds
                                    .contains(e.xOnScreen, e.yOnScreen) }
                                ?.defaultConfiguration?.bounds
                                ?: anchor.graphicsConfiguration?.bounds
                                ?: java.awt.Rectangle(0, 0,
                                    java.awt.Toolkit.getDefaultToolkit().screenSize.width,
                                    java.awt.Toolkit.getDefaultToolkit().screenSize.height)
                            // 429q: DPI fix - Windows with display scaling
                            // (125%/150%) reports event coords in PHYSICAL
                            // pixels while screen bounds are LOGICAL; divide
                            // the cursor point by the detected scale first
                            var uiScale = 1.0
                            for (sd in java.awt.GraphicsEnvironment
                                .getLocalGraphicsEnvironment().screenDevices) {
                                val t = runCatching {
                                    sd.defaultConfiguration.defaultTransform
                                }.getOrNull()
                                if (t != null && t.scaleX > 0.0) { uiScale = t.scaleX; break }
                            }
                            val cx = (e.xOnScreen / uiScale).toInt()
                            val cy = (e.yOnScreen / uiScale).toInt()
                            val px = (cx - sz.width)
                                .coerceIn(scr.x + 4, scr.x + scr.width - sz.width - 4)
                            val py = (cy - sz.height)
                                .coerceIn(scr.y + 4, scr.y + scr.height - sz.height - 4)
                            println("[KUVA-TRAY] show: cursor=(" + e.xOnScreen + "," +
                                e.yOnScreen + ") scale=" + uiScale + " logical=(" +
                                cx + "," + cy + ") menu=" + sz.width + "x" + sz.height +
                                " pos=(" + px + "," + py + ") screen=" + scr)
                            // 429n: do NOT use show() - it re-derives the point
                            // from the invoker's getLocationOnScreen(), which for
                            // a 0x0 UTILITY window is stale on Windows (zero-size
                            // windows are never mapped), so the menu kept landing
                            // in the corner. Position the popup DIRECTLY.
                            // 429o: standard tray pattern - move the MAPPED
                            // 1x1 anchor to the target point, then show the
                            // popup relative to it. show() derives the screen
                            // point from the invoker's getLocationOnScreen(),
                            // which is now correct because the anchor maps.
                            anchor.setLocation(px, py)
                            popup.setInvoker(anchor)
                            popup.show(anchor, 0, 0)
                            // 429p: self-correcting placement - once the
                            // heavyweight window exists, verify where the OS
                            // ACTUALLY put it and force the wanted point
                            javax.swing.SwingUtilities.invokeLater {
                                val win = javax.swing.SwingUtilities
                                    .getWindowAncestor(popup) ?: return@invokeLater
                                println("[KUVA-TRAY] shown at (" + win.x + "," +
                                    win.y + ") wanted (" + px + "," + py + ")")
                                if (win.x != px || win.y != py) {
                                    win.setLocation(px, py)
                                    println("[KUVA-TRAY] FORCED to (" + px + "," + py + ")")
                                }
                            }
                        }
                    } else if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                        windowHidden.value = false
                    }
                }
            })
            val lastCfgKeys = arrayOf<List<Long>>(emptyList())
            // 429s: live refs to the config items so the selected one can be
            // re-marked every refresh tick without rebuilding the submenu
            val cfgItems = java.util.ArrayList<Triple<Long, javax.swing.JMenuItem, String>>()
            val cfgFontB = (javax.swing.UIManager.getFont("MenuItem.font")
                ?: java.awt.Font("Segoe UI", 0, 12)).deriveFont(java.awt.Font.BOLD)
            fun refresh() {
                val bridge = com.kuva.vpn.core.control.TrayBridge
                val st = runCatching { bridge.repo?.state?.value }.getOrNull()
                val connected = st is com.kuva.vpn.domain.model.ConnectionState.Connected
                val busy = st is com.kuva.vpn.domain.model.ConnectionState.Connecting ||
                    st is com.kuva.vpn.domain.model.ConnectionState.SwiftConnecting
                val pair = when {
                    connected -> "\u25CF Connected" to "Disconnect"
                    busy -> "\u25D1 Connecting" to "Cancel"
                    else -> "\u25CB Disconnected" to "Connect"
                }
                toggle.text = pair.second
                ti.setToolTip("KUVA VPN - " + pair.first)
                val em = runCatching { bridge.actions?.engineMode() }.getOrDefault("swift")
                val emName = engLabels[em] ?: "Kuva Swift"
                val liveName = when (st) {
                    is com.kuva.vpn.domain.model.ConnectionState.Connected -> st.profileName
                    is com.kuva.vpn.domain.model.ConnectionState.Connecting -> st.profileName
                    is com.kuva.vpn.domain.model.ConnectionState.SwiftConnecting -> st.profileName
                    else -> null
                }
                val detail = if (em == "swift") {
                    trLabels[runCatching { bridge.actions?.swiftTransport() }
                        .getOrDefault("masque")] ?: "MASQUE"
                } else {
                    liveName?.let { s -> val cps = s.codePoints().filter { cp -> cp !in 0x1F1E6..0x1F1FF }.toArray(); java.lang.String(cps, 0, cps.size) } ?: (runCatching { bridge.actions?.selectedName() } // 085v2: codePoint strip (flags are surrogate pairs)
                        .getOrDefault("") ?: "").ifEmpty { "-" }
                }
                // headers: BLACK+bold when connected, GRAY when not
                                // 085v3: drawn flag icon (emoji flags never render on Windows);
                // iso of the SELECTED config straight from quickConfigs()
                val hdrIso = runCatching { bridge.actions?.let { a ->
                    a.quickConfigs().firstOrNull { q -> q.first == a.selectedId() }?.third
                } }.getOrNull()
                // 086: flag drawn to a temp PNG, embedded as HTML img so it sits INSIDE
                // the text right after "Xray : " (a JLabel icon always paints
                // before the text; HTML also keeps everything on ONE row)
                val flagHtml = if (em == "urnet" || em == "swift" || hdrIso == null) "" else runCatching {
                    val img = java.awt.image.BufferedImage(18, 12, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                    val g2 = img.createGraphics()
                    SwingFlagIcon(hdrIso, 18, 12).paintIcon(hdrEngine, g2, 0, 0)
                    g2.dispose()
                    val f = java.io.File(System.getProperty("java.io.tmpdir"), "kuva-flag-" + hdrIso + ".png")
                    javax.imageio.ImageIO.write(img, "png", f)
                    "<img src='" + f.toURI() + "' width='18' height='12' hspace='5'>"
                }.getOrDefault("")
                
                val det = detail.toString()
                val bodyHtml = when {
                    em == "swift" -> det
                    em == "urnet" -> "" // 086: configless - no config name in the tray
                    flagHtml.isEmpty() -> det
                    else -> flagHtml + " " + det
                }
                hdrEngine.text = "<html>" + emName + (if (bodyHtml.isEmpty()) "" else " : " + bodyHtml) + "</html>" // 086
                
                hdrState.text = pair.first
                val fg = if (connected) java.awt.Color(0x10, 0x10, 0x10) else hdrGray
                hdrEngine.foreground = fg
                
                hdrState.foreground = fg
                hdrEngine.font = if (connected) hdrFontB else hdrFont
                
                hdrState.font = if (connected) hdrFontB else hdrFont
                // radio dots on the active picks
                engChecks.forEach { (value, mi) ->
                    mi.text = (if (value == em) "\u25CF " else "") + (engLabels[value] ?: value)
                }
                trMenu.isEnabled = (em == "swift")
                val tr = runCatching { bridge.actions?.swiftTransport() }.getOrDefault("masque")
                trChecks.forEach { (value, mi) ->
                    mi.text = (if (value == tr) "\u25CF " else "") + (trLabels[value] ?: value)
                }
                // rebuild the config submenu only when the ids change
                val act = bridge.actions
                if (act != null) {
                    val ids = runCatching { act.quickConfigs() }.getOrDefault(emptyList())
                    val idList = ids.map { it.first }
                    val selId = runCatching { act.selectedId() }.getOrDefault(-1L)
                    if (idList != lastCfgKeys[0] || cfgMenu.itemCount <= 1) {
                        cfgMenu.removeAll()
                        cfgItems.clear()
                        ids.forEach { (id, name, iso) ->
                            val mi = javax.swing.JMenuItem(name,
                                SwingFlagIcon(iso, 18, 12))
                            mi.addActionListener { runCatching { act.selectAndConnect(id) } }
                            cfgItems.add(Triple(id, mi, name))
                            cfgMenu.add(mi)
                        }
                        if (ids.isEmpty()) {
                            val empty = javax.swing.JMenuItem("(no configs)")
                            empty.isEnabled = false
                            cfgMenu.add(empty)
                        }
                        lastCfgKeys[0] = idList
                    }
                    // 429s: selected config = check + bold + accent color
                    cfgItems.forEach { (id, mi, name) ->
                        val sel = (id == selId)
                        mi.text = (if (sel) "\u2713 " else "") + name
                        mi.font = if (sel) cfgFontB else mi.font.deriveFont(java.awt.Font.PLAIN)
                        mi.foreground = if (sel)
                            java.awt.Color(0x0A, 0x26, 0x1A)
                        else java.awt.Color(0x10, 0x10, 0x10)
                    }
                }
            }
            println("[KUVA-TRAY] tray up; actions registered=" +
                (com.kuva.vpn.core.control.TrayBridge.actions != null) +
                " (if false, open the dashboard once - the ViewModel feeds the bridge)")
            val t2 = javax.swing.Timer(2000) { refresh() }
            t2.isRepeats = true
            kuvaTick("tray: pre-refresh")
            refresh()
            kuvaTick("tray: first refresh done")
            java.awt.SystemTray.getSystemTray().add(ti)
            kuvaTick("tray: SystemTray.add done")
            iconRef[0] = ti
            t2.start()
            kuvaTick("tray setup done")
            trayOk.value = true
        }
    }

    Window(        onCloseRequest = { if (trayOk.value) windowHidden.value = true else exitApplication() },
        visible = !windowHidden.value,
        title = "KUVA VPN v1.4.2",
        state = state,
        icon = windowIcon,
    ) {
        // PATCH 074l2: floor the window at 440x600dp - the AWT peer clamps
        // any user resize below this. Compose has no minSize API, so we
        // grab OUR awt window by title once it exists (plain coroutine,
        // composable reads hoisted OUT of the effect).
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.LaunchedEffect(Unit) {
            // PATCH 082: THE 10-SECOND BOOT BLOCK, FOUND. This loop ran ON
            // the main dispatcher and Thread.sleep(200) blocked every other
            // main-coroutine (tray effect, heartbeats). Worse: the window
            // peer only becomes visible AFTER the first frame renders, and
            // the first frame could not render while this slept - so
            // `mine` never turned visible and the loop ALWAYS burned its
            // full 50 x 200ms = 10s deadline. (Diag: identical ~10.2s block
            // with bare no-text frame, software AND opengl renderers.)
            // Fix: poll on a daemon thread, apply minimumSize on the EDT.
            Thread {
                runCatching {
                    val minW = (440 * density.density).toInt()
                    val minH = (600 * density.density).toInt()
                    var deadline = 50   // 50 x 200ms = 10s max wait
                    while (deadline > 0) {
                        deadline--
                        // Window has no title accessor - Frame does
                        val mine = java.awt.Window.getWindows()
                            .filterIsInstance<java.awt.Frame>()
                            .firstOrNull { it.isVisible && it.title == "KUVA VPN v1.4.2" }
                        if (mine == null) {
                            Thread.sleep(200)
                        } else {
                            javax.swing.SwingUtilities.invokeLater {
                                runCatching { mine.minimumSize = java.awt.Dimension(minW, minH) }
                            }
                            kuvaTick("min-size clamped")
                            deadline = 0
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
        }
        // DESKTOP: the Android code casts LocalContext.current.applicationContext
        // -> KuvaApplication (update banner). The shim's LocalContext has a plain
        // Context default - provide the REAL instance or that cast crashes.
        CompositionLocalProvider(
            androidx.compose.ui.platform.LocalContext provides com.kuva.vpn.KuvaApplication.instance,
        ) {
            kuvaTick("window composing")
            com.kuva.vpn.ui.theme.KUVAVpnTheme {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0A261A),
                ) {
                    LaunchedEngineLink(root)
                    kuvaTick("nav host start")
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        // 080diag: frame heartbeat - when does the UI thread
                        // become idle enough to run this coroutine?
                        var n = 0
                        while (n < 40) {
                            kotlinx.coroutines.delay(500)
                            n++
                            if (System.getenv("KUVA_HEARTBEAT") == "1") kuvaTick("heartbeat t+" + (n * 500) + "ms")
                        }
                    }
                    if (System.getenv("KUVA_BOOT_TEST") == "2") {
                        // 080diag2: NO text at all - isolates font pipeline
                        // from GPU/renderer init
                        kuvaTick("BOOT-TEST no-text frame")
                        androidx.compose.material3.Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = Color(0xFF0A261A),
                        ) {}
                    } else if (System.getenv("KUVA_BOOT_TEST") == "1") {
                        // 080diag A/B: bare frame - no dashboard at all
                        kuvaTick("BOOT-TEST bare frame")
                        androidx.compose.material3.Text(
                            "BOOT TEST - bare frame",
                            color = androidx.compose.ui.graphics.Color.White)
                    } else {
                        com.kuva.vpn.ui.navigation.KuvaNavHost()
                    }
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

/** 429o: tray-side drawn flag - FULL Java2D mirror of the Compose
 *  FlagOrBadge draw: H/V stripes, nordic X/X2, plus P/P2, roundel C,
 *  triangle T, US stars&stripes, BR rhombus. Countries whose design is a
 *  non-stripe kind no longer fall back to the code badge. */
private class SwingFlagIcon(
    private val iso: String?, private val w: Int, private val h: Int,
) : javax.swing.Icon {
    private val parts: List<String>? = iso?.trim()?.uppercase()?.take(2)
        ?.let { com.kuva.vpn.ui.common.flagDesign[it] }?.split(';')
    private val kind: String? = parts?.firstOrNull()
    private val cols: List<java.awt.Color> = parts?.drop(1)?.mapNotNull { p ->
        runCatching { java.awt.Color.decode(p) }.getOrNull()
    } ?: emptyList()

    override fun getIconWidth() = w
    override fun getIconHeight() = h
    override fun paintIcon(c: java.awt.Component, g: java.awt.Graphics, x: Int, y: Int) {
        val g2 = g.create() as java.awt.Graphics2D
        g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
            java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        val fw = w.toFloat(); val fh = h.toFloat()
        fun rect(col: java.awt.Color, rx: Float, ry: Float, rw: Float, rh: Float) {
            g2.color = col; g2.fillRect(x + rx.toInt(), y + ry.toInt(),
                Math.max(1, rw.toInt()), Math.max(1, rh.toInt()))
        }
        when (kind) {
            "H", "V" -> {
                val n = cols.size
                cols.forEachIndexed { i, c ->
                    if (kind == "H") rect(c, 0f, fh * i / n, fw, fh / n + 0.6f)
                    else rect(c, fw * i / n, 0f, fw / n + 0.6f, fh)
                }
            }
            "X", "X2" -> { // nordic cross; X2 = double (NO/IS)
                rect(cols[0], 0f, 0f, fw, fh)
                val bars = if (kind == "X") listOf(cols[1]) else listOf(cols[1], cols[2])
                val bws = if (kind == "X") listOf(fh * 0.22f) else listOf(fh * 0.36f, fh * 0.18f)
                bars.forEachIndexed { bi, c ->
                    val bw = bws[bi]
                    rect(c, fw * 0.375f - bw / 2, 0f, bw, fh)
                    rect(c, 0f, fh / 2 - bw / 2, fw, bw)
                }
            }
            "P", "P2" -> { // centered plus (CH) / layered plus (GB approximation)
                rect(cols[0], 0f, 0f, fw, fh)
                val layers = if (kind == "P") listOf(cols[1]) else listOf(cols[1], cols[2])
                val ths = if (kind == "P") listOf(fh * 0.22f) else listOf(fh * 0.36f, fh * 0.18f)
                layers.forEachIndexed { li, c ->
                    val t = ths[li]
                    val armW = fw * (if (kind == "P") 0.62f else 1f)
                    rect(c, fw / 2 - armW / 2, fh / 2 - t / 2, armW, t)
                    rect(c, fw / 2 - t / 2, 0f, t, fh)
                }
            }
            "C" -> { // roundel (JP/TR/KR/VN/...)
                rect(cols[0], 0f, 0f, fw, fh)
                g2.color = cols[1]
                g2.fillOval(x + (w / 2 - (fh * 0.32f).toInt()),
                    y + (h / 2 - (fh * 0.32f).toInt()),
                    (fh * 0.64f).toInt().coerceAtLeast(2),
                    (fh * 0.64f).toInt().coerceAtLeast(2))
            }
            "T" -> { // hoist triangle over stripes (CZ)
                cols.take(2).forEachIndexed { i, c -> rect(c, 0f, fh * i / 2, fw, fh / 2 + 0.6f) }
                g2.color = cols[2]
                val tri = java.awt.Polygon()
                tri.addPoint(x, y)
                tri.addPoint(x + (fw * 0.5f).toInt(), y + h / 2)
                tri.addPoint(x, y + h)
                g2.fillPolygon(tri)
            }
            "US" -> { // simplified stars&stripes
                for (i in 0 until 13) {
                    rect(if (i % 2 == 0) java.awt.Color(0xB2, 0x22, 0x34)
                         else java.awt.Color.WHITE,
                        0f, fh * i / 13f, fw, fh / 13f + 0.6f)
                }
                rect(java.awt.Color(0x3C, 0x3B, 0x6E), 0f, 0f, fw * 0.42f, fh * 7f / 13f)
            }
            "BR" -> { // green field, yellow rhombus, blue globe
                rect(cols[0], 0f, 0f, fw, fh)
                g2.color = cols[1]
                val rh = java.awt.Polygon()
                rh.addPoint(x + (fw / 2).toInt(), y + (fh * 0.08f).toInt())
                rh.addPoint(x + (fw * 0.92f).toInt(), y + (fh / 2).toInt())
                rh.addPoint(x + (fw / 2).toInt(), y + (fh * 0.92f).toInt())
                rh.addPoint(x + (fw * 0.08f).toInt(), y + (fh / 2).toInt())
                g2.fillPolygon(rh)
                g2.color = cols[2]
                val d = (fh * 0.44f).toInt().coerceAtLeast(2)
                g2.fillOval(x + w / 2 - d / 2, y + h / 2 - d / 2, d, d)
            }
            "ANZ" -> { // AU/NZ: blue field, union-jack canton, stars
                rect(cols[0], 0f, 0f, fw, fh)
                val cw = fw * 0.5f; val ch = fh * 0.5f
                rect(java.awt.Color.WHITE, 0f, ch * 0.28f, cw, ch * 0.44f)
                rect(java.awt.Color.WHITE, cw * 0.28f, 0f, cw * 0.44f, ch)
                rect(java.awt.Color(0xC8, 0x10, 0x2E), 0f, ch * 0.41f, cw, ch * 0.18f)
                rect(java.awt.Color(0xC8, 0x10, 0x2E), cw * 0.41f, 0f, cw * 0.18f, ch)
                val star = if (cols.size > 1) cols[1] else java.awt.Color.WHITE
                g2.color = star
                listOf(Pair(0.72f, 0.25f), Pair(0.85f, 0.5f),
                       Pair(0.72f, 0.75f), Pair(0.55f, 0.62f)).forEach { (fx, fy) ->
                    val d = (fh * 0.18f).toInt().coerceAtLeast(2)
                    g2.fillOval(x + (fw * fx).toInt() - d / 2,
                        y + (fh * fy).toInt() - d / 2, d, d)
                }
            }
            "TW" -> { // red field, blue canton, white sun
                rect(cols[0], 0f, 0f, fw, fh)
                rect(cols[1], 0f, 0f, fw * 0.46f, fh * 0.5f)
                g2.color = cols[2]
                val d = (fh * 0.26f).toInt().coerceAtLeast(2)
                g2.fillOval(x + (fw * 0.23f).toInt() - d / 2,
                    y + (fh * 0.25f).toInt() - d / 2, d, d)
            }
            else -> badge(g2, x, y)
        }
        g2.dispose()
    }
    private fun badge(g2: java.awt.Graphics2D, x: Int, y: Int) {
        g2.color = java.awt.Color(0x2E, 0x2E, 0x33)
        g2.fillRoundRect(x, y, w, h, 4, 4)
        g2.color = java.awt.Color.WHITE
        g2.font = java.awt.Font("Segoe UI", java.awt.Font.BOLD, 8)
        val fm = g2.fontMetrics
        val s = iso ?: ""
        g2.drawString(s, x + (w - fm.stringWidth(s)) / 2,
            y + (h + fm.ascent - fm.descent) / 2 - 1)
    }
}
