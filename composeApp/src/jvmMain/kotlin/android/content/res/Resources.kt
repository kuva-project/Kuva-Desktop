package android.content.res
import android.content.DesktopCtx
import com.kuva.vpn.KuvaDrawables

class Resources {
    fun getIdentifier(name: String, defType: String, defPackage: String): Int = when (defType) {
        "drawable" -> KuvaDrawables.id(name)
        else -> 0
    }
}

class AssetManager {
    fun list(path: String): Array<String> = DesktopAssets.list(path)
    fun open(name: String): java.io.InputStream = DesktopAssets.open(name)
}

object DesktopAssets {
    fun list(path: String): Array<String> {
        val d = assetRoot(path)
        return d.listFiles()?.map { it.name }?.toTypedArray() ?: emptyArray()
    }
    fun open(name: String): java.io.InputStream {
        val cl = Thread.currentThread().contextClassLoader
        val s = cl.getResourceAsStream("assets/$name")
            ?: cl.getResourceAsStream(name)
            ?: java.io.File("src/jvmMain/resources/assets/$name").takeIf { it.exists() }?.inputStream()
            ?: java.io.File("assets/$name").takeIf { it.exists() }?.inputStream()
            ?: throw java.io.FileNotFoundException(name)
        return s
    }
    private fun assetRoot(path: String): java.io.File =
        java.io.File("src/jvmMain/resources/assets/$path").takeIf { it.exists() }
            ?: java.io.File("assets/$path").takeIf { it.exists() } ?: java.io.File("/nonexistent")
}
