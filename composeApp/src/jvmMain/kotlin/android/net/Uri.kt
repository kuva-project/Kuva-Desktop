package android.net
import java.net.URLDecoder

/** Minimal android.net.Uri over string parsing — only the surface the app uses. */
class Uri private constructor(private val raw: String) {
    val scheme: String = raw.substringBefore("://", "").lowercase().ifEmpty { raw.substringBefore(':', "") }
    val host: String = run {
        val after = raw.substringAfter("://", "")
        if (after.isEmpty()) ""
        else {
            val auth = after.substringBefore('/').substringBefore('?').substringBefore('#')
            auth.substringAfterLast("@", auth).substringBefore(':')
        }
    }
    val port: Int = run {
        val after = raw.substringAfter("://", "")
        if (after.isEmpty()) -1
        else {
            val auth = after.substringBefore('/').substringBefore('?').substringBefore('#')
            val hostPart = auth.substringAfterLast("@", auth)
            val p = hostPart.substringAfter(':', "")
            p.toIntOrNull() ?: -1
        }
    }
    val userInfo: String = run {
        val after = raw.substringAfter("://", "")
        val auth = after.substringBefore('/').substringBefore('?').substringBefore('#')
        if (auth.contains('@')) auth.substringBefore('@') else ""
    }
    val fragment: String = raw.substringAfter('#', "")
    val path: String = raw.substringAfter("://", "").substringBefore('?').substringBefore('#')
    val query: String = raw.substringAfter('?', "").substringBefore('#')

    fun getQueryParameter(key: String): String? = queryParameters[key]
    fun getQueryParameters(key: String): List<String> = queryParametersAll[key] ?: emptyList()
    val queryParameters: Map<String, String> get() = parseQuery().first
    val queryParametersAll: Map<String, List<String>> get() = parseQuery().second
    val queryParameterNames: Set<String> get() = parseQuery().first.keys

    private fun parseQuery(): Pair<Map<String, String>, Map<String, List<String>>> {
        val single = mutableMapOf<String, String>()
        val multi = mutableMapOf<String, MutableList<String>>()
        if (query.isNotEmpty()) query.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val k = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val v = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
            single[k] = v
            multi.getOrPut(k) { mutableListOf() }.add(v)
        }
        return single to multi
    }

    override fun toString() = raw

    companion object {
        fun parse(s: String): Uri = Uri(s.trim())
        fun decode(s: String): String = URLDecoder.decode(s, "UTF-8")
        fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
    }
}
