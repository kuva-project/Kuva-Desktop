package com.kuva.vpn.core.engine

import java.io.File

/** Locates the desktop engine binaries (xray.exe / swift / urnet cores).
 *  Gradle :composeApp:run runs with cwd = composeApp/, IDE runs use the
 *  project root — check BOTH, plus the user-home data dir. */
object EngineDirs {
        private val candidates: List<File> by lazy {
        val cwd = File("").absoluteFile
        val home = File(System.getProperty("user.home"), ".kuva-vpn/engines/xray")
        val names = listOf("xray.exe", "xray")
        val dirs = mutableListOf(
            File("engines/xray"), File(cwd, "engines/xray"),
            File(cwd.parentFile, "engines/xray"),
            home,
        )
        // PATCH 053-x: packaged build (MSI/folder) - bundled resources dir
        System.getProperty("compose.application.resources.dir")?.let { r ->
            File(r).takeIf { it.exists() }?.walk()?.maxDepth(4)
                ?.filter { it.isDirectory && it.name == "xray" }
                ?.forEach { dirs.add(it) }
        }
        dirs.flatMap { d -> names.map { File(d, it) } }
    }

    fun xrayBinary(): File? = candidates.firstOrNull {
        it.exists() && (it.canExecute() || it.setExecutable(true))
    }

    // PATCH 073: same search pattern for the URnetwork Go core.
    fun urnetBinary(): File? {
        val cwd = File("").absoluteFile
        val home = File(System.getProperty("user.home"), ".kuva-vpn/engines/urnet")
        val dirs = mutableListOf(
            File("engines/urnet"), File(cwd, "engines/urnet"),
            File(cwd.parentFile, "engines/urnet"), home,
        )
        System.getProperty("compose.application.resources.dir")?.let { r ->
            File(r).takeIf { it.exists() }?.walk()?.maxDepth(4)
                ?.filter { it.isDirectory && it.name == "urnet" }
                ?.forEach { dirs.add(it) }
        }
        val names = listOf("kuva-urnet-win.exe", "kuva-urnet")
        return dirs.flatMap { d -> names.map { File(d, it) } }.firstOrNull {
            it.exists() && (it.canExecute() || it.setExecutable(true))
        }
    }
}
