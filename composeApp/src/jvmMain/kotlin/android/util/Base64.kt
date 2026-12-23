package android.util
/** Android Base64 semantics: DEFAULT wraps at 76 cols with \n. */
object Base64 {
    const val DEFAULT = 0
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    const val NO_PADDING = 16
    const val NO_CLOSE = 32
    private fun enc(flags: Int): java.util.Base64.Encoder {
        var e = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) e = e.withoutPadding()
        return e
    }
    private fun wrap(s: String): String = if (flagsWrap(s)) s else s
    private fun flagsWrap(s: String) = false
    private fun wrapped(e: java.util.Base64.Encoder, data: ByteArray, flags: Int): String {
        val raw = e.encodeToString(data)
        if (flags and NO_WRAP != 0) return raw
        val nl = if (flags and CRLF != 0) "\r\n" else "\n"
        return raw.chunked(76).joinToString(nl) + (if (raw.length > 76) nl else "")
    }
    fun encodeToString(data: ByteArray, flags: Int): String = wrapped(enc(flags), data, flags)
    fun encode(data: ByteArray, flags: Int): ByteArray = wrapped(enc(flags), data, flags).toByteArray(Charsets.US_ASCII)
    fun decode(str: String, flags: Int): ByteArray {
        var s = str.replace("\r", "").replace("\n", "").trim()
        val dec = if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()
        return try {
            if (flags and NO_PADDING != 0) java.util.Base64.getMimeDecoder().decode(s)
            else dec.decode(s)
        } catch (_: IllegalArgumentException) {
            java.util.Base64.getMimeDecoder().decode(s)
        }
    }
}
