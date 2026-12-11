package android.graphics.drawable

/** Desktop stub drawable (app list is empty on desktop — surface only). */
open class Drawable {
    val intrinsicWidth: Int get() = 0
    val intrinsicHeight: Int get() = 0
    fun setBounds(l: Int, t: Int, r: Int, b: Int) {}
    fun draw(c: android.graphics.Canvas) {}
}
