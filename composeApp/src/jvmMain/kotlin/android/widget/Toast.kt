package android.widget
import android.content.Context
class Toast private constructor(private val msg: String) {
    fun show() { println("[Toast] $msg") }
    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        fun makeText(context: Context, text: String, duration: Int): Toast = Toast(text)
        fun makeText(context: Context, resId: Int, duration: Int): Toast = Toast(context.getString(resId))
    }
}
