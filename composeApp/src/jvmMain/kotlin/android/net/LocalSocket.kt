package android.net
import java.io.FileDescriptor
import java.io.IOException
import java.io.Closeable
class LocalSocketAddress(val name: String, val namespace: Namespace = Namespace.ABSTRACT) {
    enum class Namespace { ABSTRACT, FILESYSTEM }
}
/** Desktop stub: unix-socket fd passing is Android-only. handTun fails gracefully. */
class LocalSocket : Closeable {
    fun connect(addr: LocalSocketAddress) { throw IOException("LocalSocket not available on desktop") }
    fun setFileDescriptorsForSend(fds: Array<FileDescriptor>) {}
    fun getOutputStream(): java.io.OutputStream = throw IOException("not available")
    fun getInputStream(): java.io.InputStream = throw IOException("not available")
    override fun close() {}
}
class ParcelFileDescriptor(val fileDescriptor: FileDescriptor) {
    fun close() {}
    companion object {
        fun dup(fd: FileDescriptor) = ParcelFileDescriptor(fd)
    }
}
class VpnService {
    companion object {
        /** Desktop: no consent dialog needed — null means "already granted". */
        fun prepare(context: android.content.Context): android.content.Intent? = null
    }
}
