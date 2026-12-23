package android.util
object Log {
    fun i(tag: String, msg: String) = println("[I/$tag] $msg")
    fun d(tag: String, msg: String) = println("[D/$tag] $msg")
    fun w(tag: String, msg: String) = println("[W/$tag] $msg")
    fun e(tag: String, msg: String) = println("[E/$tag] $msg")
    fun e(tag: String, msg: String, e: Throwable) = println("[E/$tag] $msg: ${e.message}")
    fun w(tag: String, msg: String, e: Throwable) = println("[W/$tag] $msg: ${e.message}")
    fun v(tag: String, msg: String) {}
    fun getStackTraceString(e: Throwable) = e.stackTraceToString()
}
