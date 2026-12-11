package androidx.core.os

class LocaleListCompat private constructor(val tags: String) {
    fun toLanguageTags(): String = tags
    fun isEmpty(): Boolean = tags.isBlank()
    companion object {
        fun forLanguageTags(t: String) = LocaleListCompat(t)
        fun getEmptyLocaleList() = LocaleListCompat("")
    }
}
