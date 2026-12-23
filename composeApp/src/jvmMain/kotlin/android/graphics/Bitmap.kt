package android.graphics
import java.awt.image.BufferedImage
class Bitmap(val image: BufferedImage) {
    fun setPixel(x: Int, y: Int, color: Int) { image.setRGB(x, y, color) }
    fun getPixel(x: Int, y: Int): Int = image.getRGB(x, y)
    val width: Int get() = image.width
    val height: Int get() = image.height
    object Config { const val ARGB_8888 = 1 }
    companion object {
        fun createBitmap(w: Int, h: Int, config: Int): Bitmap =
            Bitmap(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB))
    }
}
object Color {
    fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    val WHITE = rgb(255, 255, 255)
    val BLACK = rgb(0, 0, 0)
}
