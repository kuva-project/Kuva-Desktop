package libv2ray
/** Desktop stand-ins for the AndroidLibXrayLite go bindings. */
interface CoreCallbackHandler {
    fun startup(): Long
    fun shutdown(): Long
    fun onEmitStatus(p0: Long, p1: String?): Long
}
interface CoreController {
    fun startLoop(config: String, assets: Long): Long
    fun stopLoop(): Long
    fun measureDelay(tag: String, url: String): Long
    fun isRunning(): Boolean
}
object Libv2ray {
    fun initCoreEnv(assetPath: String, key: String) {}
    fun checkVersionX(): String = "Xray-core desktop-subprocess"
    fun measureOutboundDelay(config: String, url: String): Long = -1L
    fun newCoreController(handler: CoreCallbackHandler): CoreController =
        error("Libv2ray go binding unavailable on desktop - use XrayCoreManager subprocess path")
}
