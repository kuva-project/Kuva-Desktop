package android.content.pm
class PackageInstaller {
    class SessionParams(val mode: Int)
    class Session {
        fun openWrite(name: String, offset: Long, length: Long): java.io.OutputStream = java.io.ByteArrayOutputStream()
        fun write(streamName: String, offset: Long, length: Long, input: java.io.InputStream) {}
        fun commit(statusReceiver: android.content.IntentSender) {}
        fun close() {}
    }
    companion object {
        const val MODE_FULL_INSTALL = 1
        const val EXTRA_STATUS = "status"
        const val STATUS_PENDING_USER_ACTION = -1
        const val STATUS_SUCCESS = 0
        const val STATUS_FAILURE = 1
        fun createSession(params: SessionParams): Int = 0
        fun openSession(id: Int): Session = Session()
    }
}