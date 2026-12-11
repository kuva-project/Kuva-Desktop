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
        val dirs = listOf(
            File("engines/xray"), File(cwd, "engines/xray"),
            File(cwd.parentFile, "engines/xray"),
            home,
        )
        dirs.flatMap { d -> names.map { File(d, it) } }
    }

    fun xrayBinary(): File? = candidates.firstOrNull {
        it.exists() && (it.canExecute() || it.setExecutable(true))
    }
}
