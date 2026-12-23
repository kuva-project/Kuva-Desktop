package com.kuva.vpn

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.loadImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** Resolves generated drawable ids to bundled PNGs (resources/drawable/). */
object KuvaDrawables {
    private val cache = ConcurrentHashMap<Int, ImageBitmap>()
    private val namesById: Map<Int, String> by lazy {
        com.kuva.vpn.R.drawable::class.java.declaredFields
            .filter { it.type == Int::class.javaPrimitiveType }
            // Kotlin compiles object vals to PRIVATE static final fields -
            // getInt throws IllegalAccessException without setAccessible,
            // which runCatching silently swallowed -> every icon came back
            // as the empty painter (logo/lang/nav icons never rendered).
            .mapNotNull { f -> runCatching { f.isAccessible = true; f.getInt(null) to f.name }.getOrNull() }
            .toMap()
    }

    fun id(name: String): Int = try {
        com.kuva.vpn.R.drawable::class.java.declaredFields
            .firstOrNull { it.name == name }
            ?.apply { isAccessible = true }?.getInt(null) ?: 0
    } catch (_: Exception) { 0 }

    /** Tries every plausible location: gradle classpath resources, then file
     *  layouts (gradle :run cwd = composeApp/, IDE cwd = project root). */
    fun stream(name: String): java.io.InputStream? {
        val rel = "drawable/$name.png"
        val cl = Thread.currentThread().contextClassLoader
        (cl.getResourceAsStream(rel)
            ?: KuvaDrawables::class.java.classLoader?.getResourceAsStream(rel))?.let { return it }
        val cwd = java.io.File("").absoluteFile
        val bases = listOf(
            java.io.File(cwd, "src/jvmMain/resources"),
            java.io.File(cwd, "composeApp/src/jvmMain/resources"),
            java.io.File(cwd.parentFile, "composeApp/src/jvmMain/resources"),
            java.io.File(cwd, "build/processedResources/jvm/main"),
            java.io.File(cwd, "composeApp/build/processedResources/jvm/main"),
            java.io.File(cwd.parentFile, "composeApp/build/processedResources/jvm/main"),
            java.io.File(cwd, "build/resources/jvm/main"),
            java.io.File(cwd, "composeApp/build/resources/jvm/main"),
            java.io.File(cwd.parentFile, "composeApp/build/resources/jvm/main"),
        )
        bases.firstOrNull { java.io.File(it, rel).exists() }?.let { return java.io.File(it, rel).inputStream() }
        return null
    }

    /** 090: high-quality painter by drawable NAME - same FilterQuality.High
 *  path as painter(), for small (26-38dp) action icons. */
    private val nameCache = ConcurrentHashMap<String, ImageBitmap>()

    /** 090: HQ painter by drawable NAME. 092v6: if the R field does not
     *  exist for this name (new asset never referenced via R.drawable),
     *  load the PNG by name directly instead of silently returning
     *  painter(0) -> "$stable" -> empty icon. */
    fun named(name: String): Painter {
        val sid = id(name)
        if (sid != 0) return painter(sid)
        val hit = nameCache[name]
        if (hit != null) return bmpPainter(hit)
        val s = stream(name)
        if (s == null) { println("[KuvaDrawables] PNG not found: $name"); return emptyPainter() }
        val bmp = s.use { loadImageBitmap(it) }
        nameCache[name] = bmp
        return bmpPainter(bmp)
    }

    fun painter(id: Int): Painter {
        val cached = cache[id]
        if (cached != null) return bmpPainter(cached)
        val name = namesById[id]
        if (name == null) { println("[KuvaDrawables] no drawable field for id=$id"); return emptyPainter() }
        val stream = stream(name)
        if (stream == null) { println("[KuvaDrawables] PNG not found: $name"); return emptyPainter() }
        val bmp = stream.use { loadImageBitmap(it) }
        cache[id] = bmp
        return bmpPainter(bmp)
    }

    private fun bmpPainter(bmp: ImageBitmap): Painter = object : Painter() {
        override val intrinsicSize = androidx.compose.ui.geometry.Size(bmp.width.toFloat(), bmp.height.toFloat())
        override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {
            // DESKTOP fix: default FilterQuality.Low makes big PNGs (512/96px)
            // downscaled to 28-44dp look mushy/pixelated - High keeps them crisp
            drawImage(
                bmp,
                dstSize = androidx.compose.ui.unit.IntSize(
                    (size.width.toInt().coerceAtLeast(1)),
                    (size.height.toInt().coerceAtLeast(1)),
                ),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        }
    }

    private fun emptyPainter(): Painter = object : Painter() {
        // Size.Unspecified (NOT Zero): Painter.draw insets by intrinsic size when
        // specified - Zero makes the scale infinite -> inset(-inf) -> crash
        // "Width and height must be greater than or equal to zero".
        override val intrinsicSize = androidx.compose.ui.geometry.Size.Unspecified
        override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {}
    }
}
