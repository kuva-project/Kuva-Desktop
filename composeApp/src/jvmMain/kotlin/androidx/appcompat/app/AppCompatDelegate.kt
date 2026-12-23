package androidx.appcompat.app
import androidx.core.os.LocaleListCompat
object AppCompatDelegate {
    const val MODE_NIGHT_YES = 2
    const val MODE_NIGHT_NO = 1
    const val MODE_NIGHT_FOLLOW_SYSTEM = -1
    private var nightMode = MODE_NIGHT_YES
    fun getDefaultNightMode(): Int = nightMode
    fun setDefaultNightMode(mode: Int) { nightMode = mode }
    fun getApplicationLocales(): LocaleListCompat =
        LocaleListCompat.forLanguageTags(if (com.kuva.vpn.KuvaStrings.langFa) "fa" else "en")
    fun setApplicationLocales(l: LocaleListCompat) {
        com.kuva.vpn.KuvaStrings.langFa = l.toLanguageTags().startsWith("fa")
    }
}
