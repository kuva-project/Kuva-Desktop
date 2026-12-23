package com.kuva.vpn
// GENERATED string table: id -> (en, fa)
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
object KuvaStrings {
    private val m = mutableMapOf<Int, Pair<String, String>>()
    // compose state (NOT a plain var): every stringResource() read in a
    // composable must observe this - as a plain volatile the toggle changed
    // the value silently and the UI only caught up at the NEXT recomposition
    // (e.g. clicking another nav tab), which looked like "the Settings
    // button switches the language".
    var langFa: Boolean by mutableStateOf(false)
    fun get(id: Int, args: Array<out Any?> = emptyArray()): String {
        val p = m[id] ?: return "[missing \$id]"
        val s = if (langFa && p.second.isNotEmpty()) p.second else p.first
        return bidi(if (args.isEmpty()) s else String.format(Locale.US, s, *args))
    }

    // 098: runtime bidi decoration for FA strings that contain Latin runs.
    // RLM (U+200F) at the start forces the paragraph base to RTL so a
    // Latin-leading sentence (like the Gool / WireGuard descriptions) is
    // not laid out LTR; each Latin run is wrapped in RLI (U+2067) and PDI
    // (U+2069) so its inner order (words, dots, slashes) stays intact.
    // Pure-FA and pure-EN strings are returned untouched; idempotent.
    fun bidi(s: String): String {
        if (s.isEmpty() || s[0] == '\u200F') return s
        var hasFa = false
        var hasEn = false
        for (c in s) {
            if (c in '\u0600'..'\u06FF') hasFa = true
            else if ((c in 'A'..'Z') || (c in 'a'..'z')) hasEn = true
        }
        if (!hasFa || !hasEn) return s
        val sb = StringBuilder()
        sb.append('\u200F')
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if ((c in 'A'..'Z') || (c in 'a'..'z') || (c in '0'..'9')) {
                var j = i
                while (j < n) {
                    val d = s[j]
                    if ((d in 'A'..'Z') || (d in 'a'..'z') || (d in '0'..'9') ||
                        d == '.' || d == '-' || d == '_' || d == '/' ||
                        d == '%' || d == ':' || d == '$'
                    ) { j++ } else { break }
                }
                sb.append('\u2067')
                sb.append(s, i, j)
                sb.append('\u2069')
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
    init { m[857969214] = "About KUVA VPN" to "درباره KUVA VPN" }
    init { m[646690656] = "Kuva Swift - powered by the open-source Aether core (AGPL-3.0)." to "Kuva Swift - مبتنی بر هسته‌ی متن‌باز Aether (AGPL-3.0)." }
    init { m[1869401073] = "URnetwork - powered by the open-source URnetwork SDK (MPL-2.0)." to "URnetwork - مبتنی بر SDK متن‌باز URnetwork (MPL-2.0)." }
    init { m[901072484] = "Actions" to "عملیات" }
    init { m[563992499] = "Add Config" to "افزودن کانفیگ" }
    init { m[1621898495] = "Add Conf." to "افزودن" }
    init { m[103443921] = "Add sub" to "افزودن ساب" }
    init { m[745154899] = "Address" to "آدرس" }
    init { m[1071198299] = "Advanced" to "پیشرفته" }
    init { m[2022822029] = "Expert values - defaults are fine for most users" to "مقادیر تخصصی - پیش‌فرض‌ها برای اکثر کاربران مناسب است" }
    init { m[1990276647] = "All sources failed - existing configs kept intact" to "همه منابع در دسترس نبودند - کانفیگ‌های قبلی دست‌نخورده ماندند" }
    init { m[1842226292] = "KUVA VPN - premium VPN powered by Xray-core" to "KUVA VPN - VPN پریمیوم مبتنی بر Xray-core" }
    init { m[2057158626] = "KUVA" to "" }
    init { m[2094974341] = "KUVA VPN" to "" }
    init { m[1846657919] = "Appearance" to "ظاهر" }
    init { m[1483067557] = "%1\$d apps selected" to "%1\$d برنامه انتخاب شده" }
    init { m[2144359528] = "Connect on device startup" to "اتصال خودکار هنگام روشن شدن دستگاه" }
    init { m[1275037619] = "Connect on app launch" to "اتصال خودکار هنگام باز شدن برنامه" }
    init { m[860730591] = "Automatic ping after import" to "پینگ خودکار پس از وارد کردن" }
    init { m[1770699736] = "Reconnect automatically" to "اتصال مجدد خودکار" }
    init { m[1255321696] = "Full-system TUN mode" to "حالت TUN کل سیستم" }
    init { m[203722367] = "Server selection" to "انتخاب سرور" }
    init { m[1574552002] = "Battery optimization" to "بهینه‌سازی باتری" }
    init { m[2077338930] = "Android may kill the VPN in background - tap to allow unrestricted battery use" to "اندروید ممکن است VPN را در پس‌زمینه بکشد - برای اجازه‌دادن به مصرف آزاد باتری لمس کنید" }
    init { m[626015907] = "Unrestricted ✓" to "بدون محدودیت ✓" }
    init { m[1044191968] = "Restricted - tap to fix" to "محدود - برای رفع لمس کنید" }
    init { m[1946934836] = "Theme" to "تم" }
    init { m[1225041551] = "Blue / Silver" to "آبی / نقره‌ای" }
    init { m[132238081] = "Glossy sharp silver over deep steel blue" to "نقره‌ای براق و شارپ روی آبی فولادی تیره" }
    init { m[809407650] = "Default" to "پیش‌فرض" }
    init { m[976618578] = "Gold &amp; green brand palette (current)" to "پالت طلایی و سبز برند (فعلی)" }
    init { m[1560481740] = "Send Bug Report" to "ارسال گزارش مشکل" }
    init { m[522723624] = "Could not build the report" to "ساخت گزارش ناموفق بود" }
    init { m[1698823166] = "Bypass Iranian sites" to "دور زدن سایت‌های ایرانی" }
    init { m[1584637614] = "Iranian domains and IPs go direct - banks &amp; gov sites work while the VPN is on" to "دامنه‌ها و IPهای ایران مستقیم وصل می‌شوند - بانک و سامانه‌های دولتی با VPN روشن کار می‌کنند" }
    init { m[1885414793] = "Bypass LAN / local addresses" to "دور زدن LAN و آدرس‌های محلی" }
    init { m[107912219] = "Cancel" to "انصراف" }
    init { m[1400673698] = "Cancel" to "لغو" }
    init { m[1151000347] = "Clear application cache" to "پاک کردن حافظه نهان" }
    init { m[1731715052] = "Cache cleared" to "حافظه نهان پاک شد" }
    init { m[206577922] = "Delete confirmed-dead configurations after retries? Working configs are never touched." to "کانفیگ‌های تأییدشدهٔ خراب پس از تلاش مجدد حذف شوند؟ کانفیگ‌های سالم دست‌نخورده می‌مانند." }
    init { m[1130818679] = "Clear List" to "پاک کردن لیست" }
    init { m[2009648579] = "Clear selection" to "حذف انتخاب‌ها" }
    init { m[1940582405] = "Subscription added from clipboard" to "اشتراک از کلیپ‌بورد اضافه شد" }
    init { m[667630371] = "Close" to "بستن" }
    init { m[1592405314] = "Config" to "کانفیگ" }
    init { m[1793947819] = "Delete?" to "حذف شود؟" }
    init { m[1617759347] = "Connection timeout" to "زمان قطع اتصال" }
    init { m[719375609] = "Connect" to "اتصال" }
    init { m[1313724696] = "Connect to fastest" to "اتصال به سریع‌ترین" }
    init { m[951688921] = "Connection" to "اتصال" }
    init { m[1161048037] = "Copied to clipboard" to "در حافظه کپی شد" }
    init { m[987000642] = "Copied to clipboard" to "در حافظه کپی شد" }
    init { m[1740784714] = "Delete" to "حذف" }
    init { m[146470393] = "Delete dead" to "حذف خراب‌ها" }
    init { m[503604568] = "DNS leak check" to "بررسی نشت DNS" }
    init { m[1367180770] = "Active resolvers" to "حل‌کننده‌های فعال" }
    init { m[152861733] = "Exit IP" to "IP خروجی" }
    init { m[1357919622] = "IPv6 through tunnel" to "IPv6 از داخل تونل" }
    init { m[613349803] = "Potential leak: resolver outside tunnel!" to "نشت احتمالی: حل‌کننده خارج از تونل!" }
    init { m[624213278] = "No DNS leak detected" to "نشت DNS شناسایی نشد" }
    init { m[223856164] = "Run diagnostics" to "اجرای عیب‌یابی" }
    init { m[1770034167] = "Connection diagnostics" to "عیب‌یابی اتصال" }
    init { m[1172766443] = "Disconnect" to "قطع اتصال" }
    init { m[1516955836] = "DNS" to "DNS" }
    init { m[1048627922] = "Custom DNS" to "DNS سفارشی" }
    init { m[1380974678] = "e.g. 1.1.1.1, 8.8.8.8" to "مثلاً 1.1.1.1 یا 8.8.8.8" }
    init { m[1634689954] = "All DNS resolves through the tunnel" to "تمام DNS از داخل تونل حل می‌شود" }
    init { m[2041412712] = "DNS leak protection" to "محافظت از نشت DNS" }
    init { m[71345632] = "DNS provider" to "ارائه‌دهنده DNS" }
    init { m[822653945] = "Download" to "دانلود" }
    init { m[799079693] = "Time" to "زمان" }
    init { m[1246223608] = "Edit Sub" to "ویرایش ساب" }
    init { m[232815731] = "" to "" }
    init { m[1845876795] = "Engine: Xray-core %1\$s" to "موتور: Xray-core %1\$s" }
    init { m[102339087] = "Connection engine" to "موتور اتصال" }
    init { m[788177975] = "Kuva Swift" to "Kuva Swift" }
    init { m[2054774889] = "Serverless MASQUE engine - connects without any profile, finds its own route." to "موتور بدون کانفیگ MASQUE - بدون هیچ پروفایلی وصل می‌شود و مسیر را خودش پیدا می‌کند." }
    init { m[703305838] = "URnetwork" to "URnetwork" }
    init { m[1422070206] = "Serverless P2P engine - connects without any profile, no account needed; the app opens a free anonymous account once." to "موتور همتا‌به‌همتا بدون کانفیگ - بدون هیچ پروفایلی وصل می‌شود؛ اپ یک‌بار یک حساب بی‌نام رایگان می‌سازد." }
    init { m[1447859352] = "Xray Core" to "Xray Core" }
    init { m[685150112] = "Full Xray-core engine - uses the profiles from Free / My configs." to "موتور کامل Xray - از پروفایل‌های «رایگان» و «شخصی» استفاده می‌کند." }
    init { m[1128448127] = "Configuration invalid" to "کانفیگ نامعتبر است" }
    init { m[390522412] = "VPN interface could not be established" to "ساخت رابط VPN ناموفق بود" }
    init { m[333549124] = "Could not read file" to "خواندن فایل ممکن نشد" }
    init { m[1912339286] = "Connection failed" to "اتصال ناموفق بود" }
    init { m[648144123] = "No network connection" to "اتصال شبکه موجود نیست" }
    init { m[2058400791] = "No configuration selected" to "هیچ کانفیگی انتخاب نشده" }
    init { m[422980672] = "Could not parse link" to "لینک قابل خواندن نیست" }
    init { m[998079358] = "QR scan failed" to "اسکن QR ناموفق بود" }
    init { m[1633510041] = "Source unreachable: %1\$s" to "منبع در دسترس نیست: %1\$s" }
    init { m[1443359051] = "Subscription update failed: %1\$s" to "به‌روزرسانی اشتراک ناموفق: %1\$s" }
    init { m[2145907839] = "Swift tunnel did not come up - this network may be blocking it" to "تانل Kuva Swift برقرار نشد - احتمالاً این شبکه آن را مسدود می‌کند" }
    init { m[10229131] = "Swift core is unavailable on this device architecture" to "هسته‌ی Kuva Swift روی معماری این دستگاه در دسترس نیست" }
    init { m[950236285] = "Swift core failed to start" to "راه‌اندازی هسته‌ی Kuva Swift ناموفق بود" }
    init { m[1603633510] = "Swift tunnel did not come up" to "تانل Kuva Swift برقرار نشد" }
    init { m[660236654] = "Psiphon did not become ready in time" to "Psiphon به‌موقع آماده نشد" }
    init { m[636631323] = "Psiphon inside the tunnel did not become ready in time" to "Psiphon داخل تانل به‌موقع آماده نشد" }
    init { m[184523423] = "Tunnel handoff to the URnetwork core failed" to "تحویل تانل به هسته‌ی URnetwork ناموفق بود" }
    init { m[1762643718] = "Tunnel engine failed to start" to "راه‌اندازی موتور تانل ناموفق بود" }
    init { m[1374162005] = "URnetwork account is missing - re-select the engine" to "حساب URnetwork یافت نشد - موتور را دوباره انتخاب کن" }
    init { m[2040781157] = "URnetwork core is unavailable on this device architecture" to "هسته‌ی URnetwork روی معماری این دستگاه در دسترس نیست" }
    init { m[97051491] = "VPN permission required" to "مجوز VPN لازم است" }
    init { m[1686324384] = "Excluded apps" to "برنامه‌های مستثنی" }
    init { m[1287170054] = "Keep in background" to "ادامه در پس‌زمینه" }
    init { m[1211088886] = "Exit" to "خروج" }
    init { m[811017967] = "Exit IP" to "IP خروجی" }
    init { m[1744464274] = "Some sanctioned services are unavailable" to "بعضی از سرویس‌های تحریمی در دسترس نیست" }
    init { m[1610200302] = "Do you want to exit the app or keep it running in the background?" to "می‌خواهید از برنامه خارج شوید یا در پس‌زمینه به کارش ادامه دهد؟" }
    init { m[1696693162] = "Exit connection" to "اتصال خروج" }
    init { m[90357800] = "Exit KUVAVpn" to "خروج از KUVAVpn" }
    init { m[2064125107] = "Export" to "خروجی" }
    init { m[128228703] = "Export all" to "خروجی همه" }
    init { m[610635430] = "Export" to "خروجی گرفتن" }
    init { m[653986437] = "Fastest" to "سریع‌ترین" }
    init { m[748762573] = "Favorite" to "علاقه‌مندی" }
    init { m[1205954679] = "Filter" to "فیلتر" }
    init { m[819031986] = "Country" to "کشور" }
    init { m[266339500] = "Filter by protocol" to "فیلتر پروتکل" }
    init { m[2067693113] = "%d B" to "%d B" }
    init { m[1281853616] = "%.2f GB" to "%.2f GB" }
    init { m[1685208020] = "%.1f KB" to "%.1f KB" }
    init { m[880176498] = "%.1f MB" to "%.1f MB" }
    init { m[2034933001] = "%.1f KB/s" to "%.1f KB/s" }
    init { m[408512803] = "%.1f MB/s" to "%.1f MB/s" }
    init { m[222258938] = "%1\$d MB" to "%1\$d مگابایت" }
    init { m[25369286] = "%1\$d s" to "%1\$d ثانیه" }
    init { m[947393954] = "Found: %1\$d / %2\$d" to "پیدا شده: %1\$d از %2\$d" }
    init { m[928109150] = "%1\$d new configurations imported" to "%1\$d کانفیگ جدید وارد شد" }
    init { m[1428923302] = "Geo Databases" to "دیتابیس‌های Geo" }
    init { m[1390023222] = "Routing databases (geoip.dat / geosite.dat) from a GitHub source you pick below (default: Chocolate4U/Iran-v2ray-rules). Update pulls the latest release; Restore brings back the copies bundled in the app (Loyalsoldier). Changes apply on the next connect." to "دیتابیس‌های مسیریابی (geoip.dat / geosite.dat) از منبعی در گیت‌هاب که پایین انتخاب می‌کنی (پیش‌فرض: Chocolate4U/Iran-v2ray-rules). «به‌روزرسانی» آخرین نسخه را می‌گیرد؛ «بازگردانی» نسخه‌ی همراه اپ را برمی‌گرداند (Loyalsoldier). تغییرات در اتصال بعدی اعمال می‌شود." }
    init { m[778166532] = "Check" to "بررسی" }
    init { m[255824215] = "Checking..." to "در حال بررسی..." }
    init { m[1438036293] = "Downloading %1\$s..." to "در حال دانلود %1\$s..." }
    init { m[124719282] = "Failed: %1\$s" to "ناموفق: %1\$s" }
    init { m[1682788242] = "Installing..." to "در حال نصب..." }
    init { m[349674982] = "Restore bundled" to "بازگردانی نسخه‌ی باندل" }
    init { m[1479258257] = "Bundled databases restored - reconnect to apply" to "دیتابیس‌های همراه اپ بازگردانده شد - برای اعمال، اتصال را قطع و وصل کن" }
    init { m[255342450] = "Geo file source" to "منبع فایل‌های Geo" }
    init { m[1852815030] = "Update from GitHub" to "به‌روزرسانی از گیت‌هاب" }
    init { m[735890582] = "Updated to %1\$s - reconnect to apply" to "به %1\$s به‌روزرسانی شد - برای اعمال، اتصال را قطع و وصل کن" }
    init { m[241769807] = "GitHub Repository" to "مخزن گیت‌هاب" }
    init { m[1248952799] = "Connection history" to "تاریخچه اتصال" }
    init { m[777192881] = "No connections yet" to "هنوز اتصالی ثبت نشده" }
    init { m[285313745] = "Import" to "ورود" }
    init { m[1205833421] = "Clipboard" to "حافظه" }
    init { m[366819351] = "Import file" to "ورود فایل" }
    init { m[1892539045] = "Paste link" to "چسباندن لینک" }
    init { m[1022468310] = "Scan QR" to "اسکن QR" }
    init { m[1407263872] = "Imported %1\$d configurations" to "%1\$d کانفیگ وارد شد" }
    init { m[1891872134] = "VPN-routed apps" to "برنامه‌های داخل تونل" }
    init { m[1236593126] = "Value must be between %1\$d and %2\$d" to "مقدار باید بین %1\$d تا %2\$d باشد" }
    init { m[643612408] = "IPv6 support" to "پشتیبانی IPv6" }
    init { m[872528922] = "Kill switch (VPN-permanent lockdown)" to "کلید قطع اضطراری (Kill Switch)" }
    init { m[1696211082] = "Blocks all traffic if the tunnel drops (API 29+)" to "اگر تونل قطع شود همه ترافیک مسدود می‌شود (اندروید ۱۰ به بالا)" }
    init { m[254479229] = "English" to "English" }
    init { m[270815563] = "فارسی" to "فارسی" }
    init { m[1560068895] = "System" to "سیستم" }
    init { m[971978875] = "Language" to "زبان" }
    init { m[583832683] = "DNS leak protection active" to "محافظت از نشت DNS فعال است" }
    init { m[820682645] = "Open-source licenses" to "مجوزهای متن‌باز" }
    init { m[1758234807] = "Loading..." to "در حال بارگذاری..." }
    init { m[200649126] = "Location" to "موقعیت" }
    init { m[558525655] = "Copy" to "کپی" }
    init { m[421804887] = "Swift log" to "Swift log" }
    init { m[1205002296] = "Xray log" to "Xray log" }
    init { m[2022903064] = "Manual entry" to "ورود دستی" }
    init { m[53888751] = "Name" to "نام" }
    init { m[1829745503] = "Port" to "پورت" }
    init { m[946358048] = "Protocol" to "پروتکل" }
    init { m[432308631] = "Server address" to "آدرس سرور" }
    init { m[1841977919] = "MIUI autostart" to "شروع خودکار مِی‌یو (Autostart)" }
    init { m[2173219] = "MIUI battery (no restrictions)" to "باتری مِی‌یو (بدون محدودیت)" }
    init { m[1060441365] = "Best performance" to "بهترین عملکرد" }
    init { m[1213676914] = "Lowest ping" to "کم‌ترین پینگ" }
    init { m[1112498777] = "Manual" to "دستی" }
    init { m[1922490173] = "Options" to "گزینه‌ها" }
    init { m[1317175619] = "MTU" to "MTU" }
    init { m[1727255210] = "Personal configs are isolated from free-repo operations" to "کانفیگ‌های شخصی از عملیات مخزن رایگان ایزوله هستند" }
    init { m[1853740629] = "Free Configs" to "کانفیگ رایگان" }
    init { m[1955209308] = "Home" to "خانه" }
    init { m[1268603356] = "My Configs" to "کانفیگ‌های من" }
    init { m[2075260202] = "Settings" to "تنظیمات" }
    init { m[1377339077] = "Network" to "شبکه" }
    init { m[1960200573] = "No core log yet - connect first" to "هنوز لاگی نیست - اول وصل شوید" }
    init { m[9529629] = "No free configurations yet - tap Search free" to "هنوز کانفیگ رایگانی نیست - «جستجوی رایگان» را بزنید" }
    init { m[149133432] = "Location unverified" to "موقعیت تأییدنشده" }
    init { m[412573303] = "Network unverified" to "شبکه نامشخص" }
    init { m[1510867759] = "No personal configurations yet" to "هنوز کانفیگ شخصی ندارید" }
    init { m[41374324] = "No configuration selected" to "هیچ کانفیگی انتخاب نشده" }
    init { m[992102260] = "Pick a configuration or search free ones" to "یک کانفیگ انتخاب کنید یا کانفیگ‌های رایگان را ببینید" }
    init { m[1828468151] = "No Swift log yet - connect in Swift mode first" to "هنوز لاگی از Swift نیست - اول در حالت Swift وصل شو" }
    init { m[1103102420] = "VPN status" to "وضعیت VPN" }
    init { m[447050044] = "Shows current connection status and live speed" to "وضعیت اتصال و سرعت زنده را نشان می‌دهد" }
    init { m[2074496373] = "Connected - %1\$s" to "متصل - %1\$s" }
    init { m[1545089992] = "Connected - %1\$s" to "متصل - %1\$s" }
    init { m[1681221268] = "Connecting..." to "در حال اتصال..." }
    init { m[519755892] = "Kuva Swift - Connecting..." to "Kuva Swift - در حال اتصال..." }
    init { m[1945992509] = "URnetwork - Connecting..." to "URnetwork - در حال اتصال..." }
    init { m[9526585] = "Disconnected" to "قطع است" }
    init { m[1233030279] = "Speed in notification" to "نمایش سرعت در نوتیفیکیشن" }
    init { m[892763209] = "↑ %1\$s  ↓ %2\$s" to "↑ %1\$s  ↓ %2\$s" }
    init { m[1732976958] = "Stop" to "توقف" }
    init { m[91302121] = "Subscription expiring: %1\$s" to "اشتراک در حال انقضا: %1\$s" }
    init { m[1306627495] = "WARP" to "WARP" }
    init { m[674448153] = "WARP + Psiphon" to "WARP + Psiphon" }
    init { m[1705124580] = "%1\$d checking · %2\$d connected" to "%1\$d در حال بررسی · %2\$d وصل" }
    init { m[1714698159] = "OK" to "تأیید" }
    init { m[1824312043] = "Paste" to "الصاق" }
    init { m[1974525489] = "Pin" to "سنجاق" }
    init { m[375255177] = "Ping" to "پینگ" }
    init { m[868698762] = "Ping finished" to "پینگ تمام شد" }
    init { m[1245055891] = "timeout" to "قطع" }
    init { m[1771850832] = "-" to "-" }
    init { m[2124834887] = "Privacy Policy" to "سیاست حفظ حریم خصوصی" }
    init { m[1128819273] = "Pinging %1\$d configs..." to "در حال پینگ %1\$d کانفیگ..." }
    init { m[2097480238] = "Speed testing %1\$d configs..." to "در حال تست سرعت %1\$d کانفیگ..." }
    init { m[2066220469] = "Protocol" to "پروتکل" }
    init { m[1085900484] = "Auto" to "خودکار" }
    init { m[619335636] = "Off" to "خاموش" }
    init { m[407017634] = "On" to "روشن" }
    init { m[352527258] = "Locked" to "قفل" }
    init { m[1881683632] = "Reverse mode" to "حالت معکوس" }
    init { m[1548319055] = "Psiphon" to "Psiphon" }
    init { m[462070715] = "Share as QR code" to "اشتراک به صورت QR" }
    init { m[501828345] = "Refresh repository" to "تازه‌سازی مخزن" }
    init { m[642828836] = "Remove Sub" to "حذف ساب" }
    init { m[1877347015] = "Reset all settings to defaults? Configurations are kept." to "همه تنظیمات به حالت پیش‌فرض برگردد؟ کانفیگ‌ها حفظ می‌شوند." }
    init { m[1391666032] = "Reset application settings" to "بازنشانی تنظیمات" }
    init { m[1517923001] = "Retry" to "تلاش مجدد" }
    init { m[366442103] = "Retry interval" to "فاصله تلاش مجدد" }
    init { m[494322793] = "Routing" to "مسیریابی" }
    init { m[1350103486] = "VPN for all apps except selected" to "VPN برای همه برنامه‌ها به‌جز انتخاب‌شده‌ها" }
    init { m[257902446] = "Selected apps use direct connection; everything else goes through the VPN tunnel." to "برنامه‌های انتخابی مستقیم وصل می‌شوند؛ بقیه از تونل عبور می‌کنند." }
    init { m[1116902692] = "VPN only for selected apps" to "VPN فقط برای برنامه‌های انتخاب‌شده" }
    init { m[2091348012] = "Only selected apps go through the VPN tunnel; everything else connects directly." to "فقط برنامه‌های انتخابی از تونل عبور می‌کنند؛ بقیه مستقیم وصل می‌شوند." }
    init { m[1100103413] = "Routing rules" to "قواعد مسیریابی" }
    init { m[127605883] = "Domain/IP rules applied by the Xray routing module" to "قواعد دامنه/IP توسط ماژول مسیریابی Xray اعمال می‌شود" }
    init { m[1291812424] = "Save" to "ذخیره" }
    init { m[3352745] = "Search" to "جستجو" }
    init { m[859586350] = "Found: %1\$d" to "پیدا شده: %1\$d" }
    init { m[265048184] = "Search" to "جستجو" }
    init { m[2028383221] = "Search free" to "جستجوی رایگان" }
    init { m[1266976187] = "Added %1\$d new · %2\$d known-dead skipped" to "%1\$d جدید اضافه شد · %2\$d سرور مردهٔ قبلی رد شد" }
    init { m[1741554295] = "Searching" to "در حال جستجو" }
    init { m[1957336399] = "Manual configs" to "کانفیگ‌های دستی" }
    init { m[628917309] = "Subscription configs" to "کانفیگ‌های اشتراک" }
    init { m[1227671995] = "Security" to "امنیت" }
    init { m[494148181] = "Select all" to "انتخاب همه" }
    init { m[295817162] = "Select apps" to "انتخاب برنامه‌ها" }
    init { m[1085029842] = "Server" to "سرور" }
    init { m[1852007581] = "End" to "پایان" }
    init { m[1987115524] = "Start" to "شروع" }
    init { m[1760425969] = "Traffic" to "ترافیک" }
    init { m[609639193] = "Settings" to "تنظیمات" }
    init { m[115686695] = "Share config" to "اشتراک‌گذاری کانفیگ" }
    init { m[721979091] = "Share core log" to "ارسال لاگ هسته" }
    init { m[1017613514] = "QR" to "QR" }
    init { m[428814068] = "Subscription" to "اشتراک" }
    init { m[294060465] = "Share Swift log" to "اشتراک‌گذاری لاگ Swift" }
    init { m[1590033168] = "Local SOCKS port" to "پورت SOCKS محلی" }
    init { m[1274942012] = "Sort by ping" to "مرتب‌سازی بر اساس پینگ" }
    init { m[37179142] = "%1\$d sources • %2\$d found • %3\$d valid" to "%1\$d منبع • %2\$d یافته‌شده • %3\$d معتبر" }
    init { m[926664241] = "Select All" to "انتخاب همه" }
    init { m[1796145438] = "Sources" to "منبع" }
    init { m[773190769] = "Your own links (optional)" to "لینک‌های شخصی شما (اختیاری)" }
    init { m[1208267015] = "Subscription URL or raw list, separate with comma or new line" to "لینک اشتراک یا لیست خام؛ جداکننده: کاما یا خط جدید" }
    init { m[1088962896] = "Clear selection" to "پاک کردن انتخاب" }
    init { m[1154396086] = "Public sources only • duplicates auto-filtered • source attribution kept" to "فقط منابع عمومی • حذف خودکار تکراری‌ها • ذخیره منبع هر کانفیگ" }
    init { m[275001628] = "Config sources" to "منابع کانفیگ" }
    init { m[55276286] = "Done: %1\$s" to "انجام شد: %1\$s" }
    init { m[669322293] = "Speed test data limit" to "سقف داده تست سرعت" }
    init { m[1932779828] = "Failed through proxy" to "از طریق پروکسی ناموفق" }
    init { m[677329778] = "Split tunneling" to "تقسیم تونل" }
    init { m[654247425] = "Checking saved server..." to "بررسی سرور ذخیره‌شده..." }
    init { m[1322605394] = "Final checks..." to "آخرین بررسی‌ها..." }
    init { m[374081755] = "Finding a server..." to "در حال یافتن سرور..." }
    init { m[1639111380] = "Identifying device..." to "در حال شناسایی دستگاه..." }
    init { m[1409037045] = "Preparing..." to "در حال آماده‌سازی..." }
    init { m[1192764911] = "Saved server confirmed" to "سرور ذخیره‌شده تأیید شد" }
    init { m[1994346626] = "Selecting the best server..." to "انتخاب بهترین سرور..." }
    init { m[1532354898] = "Testing the tunnel..." to "تست عبور داده..." }
    init { m[213626992] = "Establishing tunnel..." to "برقراری تونل..." }
    init { m[1531210782] = "Connected" to "متصل" }
    init { m[1132192217] = "Connecting..." to "در حال اتصال..." }
    init { m[1070046568] = "Disconnected" to "قطع است" }
    init { m[939535247] = "Disconnecting..." to "در حال قطع..." }
    init { m[738592851] = "Connection error" to "خطای اتصال" }
    init { m[640869764] = "Searching for route..." to "در حال جستجوی مسیر..." }
    init { m[274087074] = "Traffic statistics" to "آمار ترافیک" }
    init { m[978024431] = "Status" to "وضعیت" }
    init { m[434284006] = "Stop ping" to "توقف پینگ" }
    init { m[1075036222] = "Stop search &amp; keep found" to "توقف جستجو و نگه‌داشتن نتایج" }
    init { m[1043708125] = "%1\$d configs" to "%1\$d کانفیگ" }
    init { m[66097577] = "Delete subscription" to "حذف اشتراک" }
    init { m[627478739] = "No configs in this subscription yet - tap Update" to "هنوز کانفیگی در این اشتراک نیست - به‌روزرسانی بزن" }
    init { m[1300304431] = "Expired" to "منقضی شده" }
    init { m[677194688] = "Expires in %1\$s" to "%1\$s روز مانده" }
    init { m[2002954708] = "Expiry: %1\$s" to "انقضا: %1\$s" }
    init { m[1685846283] = "Expiry:" to "انقضا:" }
    init { m[1609659942] = "Updated: %1\$s" to "به‌روزرسانی: %1\$s" }
    init { m[378263269] = "Refresh" to "تازه‌سازی" }
    init { m[283266788] = "Traffic: %1\$s (unlimited)" to "ترافیک: %1\$s (نامحدود)" }
    init { m[201689223] = "Update now" to "به‌روزرسانی" }
    init { m[535759663] = "Sub link" to "لینک اشتراک" }
    init { m[1449727153] = "Serverless connection - the core finds the best route on its own." to "اتصال بدون سرور - هسته خودش بهترین مسیر را پیدا می‌کند." }
    init { m[1356708765] = "Fragment ClientHello" to "تکه‌تکه‌کردن ClientHello" }
    init { m[307076327] = "Split the TLS hello into small pieces to dodge DPI - can also trigger detection; leave off unless needed" to "خردکردن پیام TLS برای عبور از DPI - همین کار می‌تواند باعث شناسایی هم بشود؛ مگر لازم نشده خاموش بماند" }
    init { m[210533292] = "HTTP/3 transport" to "حمل‌ونقل HTTP/3" }
    init { m[370798068] = "Use HTTP/3 (QUIC) for the Swift connection - in networks where UDP is throttled or blocked, the first connection can take up to 2 minutes" to "استفاده از HTTP/3 (QUIC) در اتصال Swift - در شبکه‌هایی که UDP محدود یا مسدود است، اتصال اول ممکن است تا ۲ دقیقه طول بکشد؛ برای اتصال سریع خاموش نگه دارید" }
    init { m[1034312905] = "WireGuard keepalive (seconds)" to "فاصله‌ی keepalive وایرگارد (ثانیه)" }
    init { m[486852927] = "Log is empty - connect in Swift mode first" to "لاگ خالی است - ابتدا در حالت Swift وصل شوید" }
    init { m[497884065] = "Refresh" to "تازه‌سازی" }
    init { m[1035698977] = "Share" to "اشتراک‌گذاری" }
    init { m[305338404] = "Noize obfuscation" to "مبهم‌سازی Noize" }
    init { m[490748204] = "Core-level traffic obfuscation (firewall profile) - leave off unless needed" to "مبهم‌سازی ترافیک در سطح هسته (پروفایل firewall) - مگر لازم نشده خاموش بماند" }
    init { m[1100002786] = "Psiphon routing" to "مسیریابی Psiphon" }
    init { m[571154407] = "Psiphon exit country" to "" }
    init { m[1120844479] = "Auto" to "" }
    init { m[832810642] = "Route the Swift connection through the Psiphon network - use when direct routes are blocked; connect takes longer" to "اتصال Swift از داخل شبکه‌ی Psiphon رد می‌شود - برای زمانی که مسیرهای مستقیم بلاک شده‌اند؛ اتصال طولانی‌تر است" }
    init { m[567927419] = "Automatic" to "خودکار" }
    init { m[1394592390] = "Engine" to "موتور" }
    init { m[1212424497] = "Route" to "مسیر" }
    init { m[1280300726] = "Status" to "وضعیت" }
    init { m[386932904] = "Route scanning" to "اسکن مسیر" }
    init { m[341776] = "Find the best route before connecting - slightly slower connect, more stable link" to "پیش از اتصال بهترین مسیر پیدا می‌شود - اتصال کمی طولانی‌تر ولی پایدارتر" }
    init { m[1718269896] = "Kuva Swift" to "Kuva Swift" }
    init { m[1508646103] = "MASQUE SNI" to "SNI" }
    init { m[1953046261] = "Default (www.cloudflare.com)" to "پیش‌فرض (www.cloudflare.com)" }
    init { m[2016892129] = "Server name in the MASQUE handshake. Leave empty for the default; blank + Save resets it." to "نام سرور در دست‌دادن MASQUE. برای پیش‌فرض خالی بگذارید؛ خالی + ذخیره یعنی بازگشت به پیش‌فرض." }
    init { m[1887500507] = "All" to "همه" }
    init { m[327327382] = "New" to "جدید" }
    init { m[891031675] = "Working" to "سالم" }
    init { m[1205822837] = "Search" to "جستجو" }
    init { m[762163083] = "Pool" to "مخزن" }
    init { m[646422587] = "Tap to connect" to "برای اتصال بزنید" }
    init { m[1004875074] = "Telegram Channel" to "کانال تلگرام" }
    init { m[889240294] = "Ping" to "پینگ" }
    init { m[1612543249] = "Test speed" to "تست سرعت" }
    init { m[686979058] = "Theme" to "تم" }
    init { m[800502735] = "Dark" to "تیره" }
    init { m[791528226] = "Dark theme only" to "فقط تم تاریک" }
    init { m[1575068337] = "Light" to "روشن" }
    init { m[1392528854] = "Follow system" to "هماهنگ با سیستم" }
    init { m[855340435] = "Clipboard is empty" to "کلیپ‌بورد خالی است" }
    init { m[1984448741] = "%1\$d config(s) added" to "%1\$d کانفیگ اضافه شد" }
    init { m[1713143234] = "No valid link was found in the clipboard" to "هیچ لینک معتبری در کلیپ‌بورد نبود" }
    init { m[1964790940] = "Sub added" to "ساب اضافه شد" }
    init { m[570618341] = "Update Failed" to "آپدیت ناموفق بود" }
    init { m[1481600337] = "Sub updated" to "ساب آپدیت شد" }
    init { m[336936494] = "Total down" to "کل دانلود" }
    init { m[1480395387] = "Total up" to "کل آپلود" }
    init { m[1228817691] = "10s traffic" to "ترافیک ۱۰ ثانیه" }
    init { m[117719004] = "Move to pool" to "انتقال به مخزن" }
    init { m[1170700894] = "Gool" to "Gool" }
    init { m[500487931] = "MASQUE" to "MASQUE" }
    init { m[630262997] = "Gool: WireGuard inside MASQUE - chain and reverse Psiphon are both available." to "Gool: WireGuard داخل MASQUE - زنجیره و معکوسِ Psiphon هر دو فعال هستند." }
    init { m[700430220] = "MASQUE: Psiphon chain and reverse are both available." to "MASQUE: زنجیره و معکوسِ Psiphon هر دو فعال هستند." }
    init { m[546852446] = "WireGuard: Psiphon chain is available; reverse is not (WG needs UDP)." to "WireGuard: زنجیره‌ی Psiphon فعال است؛ معکوس در دسترس نیست (WireGuard به UDP نیاز دارد)." }
    init { m[1408626643] = "WireGuard" to "WireGuard" }
    init { m[248635145] = "Unavailable" to "در دسترس نیست" }
    init { m[1909522095] = "Undo" to "بازگردانی" }
    init { m[1008704224] = "Config deleted" to "کانفیگ حذف شد" }
    init { m[951940132] = "Subscription deleted" to "اشتراک حذف شد" }
    init { m[460693433] = "Unknown" to "نامشخص" }
    init { m[1303256168] = "Unpin" to "برداشتن سنجاق" }
    init { m[581402496] = "Tap here to update." to "برای به‌روزرسانی اینجا را لمس کنید" }
    init { m[1428769036] = "Downloading update... %1\$d%%" to "در حال دانلود به‌روزرسانی... %1\$d%%" }
    init { m[1523764882] = "Update available" to "آپدیت در دسترس است" }
    init { m[1012663644] = "Upload" to "آپلود" }
    init { m[1807401086] = "UR account failed" to "ساخت حساب URnetwork ناموفق بود" }
    init { m[543490986] = "UR account ready" to "حساب URnetwork آماده شد" }
    init { m[760797097] = "Connect once to load the country list." to "برای دیدن فهرست کشورها یک‌بار متصل شوید." }
    init { m[974034163] = "Auto" to "خودکار" }
    init { m[150485272] = "Opening your UR account..." to "در حال ساختن حساب URnetwork..." }
    init { m[173154958] = "Exit country" to "کشور خروجی" }
    init { m[1897648411] = "No provider connected - change the exit country and try again" to "هیچ ارائه‌دهنده‌ای وصل نشد؛ کشور خروجی را عوض کن و دوباره تلاش کن" }
    init { m[1674107877] = "%1\$d providers connected - the count moves live" to "%1\$d ارائه‌دهنده متصل - تعداد به‌صورت زنده تغییر می‌کند" }
    init { m[935459974] = "%1\$d connected" to "%1\$d وصل" }
    init { m[1056154711] = "Starting the UR core" to "راه‌اندازی هسته URnetwork" }
    init { m[778398686] = "%1\$d checking" to "%1\$d در حال بررسی" }
    init { m[544797378] = "Testing data pass-through" to "آزمایش عبور داده" }
    init { m[581604020] = "Finding providers" to "یافتن ارائه‌دهنده‌ها" }
    init { m[2026063857] = "Registering this device" to "ثبت این گوشی در حساب" }
    init { m[1121167082] = "Status" to "وضعیت" }
    init { m[394722295] = "Accept &amp; create account" to "می‌پذیرم و حساب بساز" }
    init { m[685559163] = "Before using the URnetwork engine, URnetwork's terms must be accepted once. Accepting opens a free anonymous account on your device - no email, no sign-up; a recovery phrase is stored so the account can come back on a new install." to "پیش از استفاده از موتور URnetwork، یک‌بار باید قوانین آن پذیرفته شود. پذیرش، یک حساب بی‌نام رایگان روی دستگاه شما می‌سازد - بدون ایمیل و بدون ثبت‌نام؛ عبارت بازیابی ذخیره می‌شود تا حساب روی نصب بعدی هم برگردد." }
    init { m[1503632213] = "Cancel" to "لغو" }
    init { m[1352604643] = "URnetwork terms" to "قوانین URnetwork" }
    init { m[2001256769] = "Vault is empty - find configs in Search, then move the alive ones here." to "مخزن خالی است - در صفحه‌ی جستجو کانفیگ پیدا کن و سالم‌ها را اینجا منتقل کن." }
    init { m[1181855383] = "Version" to "نسخه" }
    init { m[1375552166] = "View Logs" to "مشاهده لاگ‌ها" }
    init { m[142272369] = "View Swift log" to "مشاهده لاگ Swift" }
    init { m[282434664] = "View Xray log" to "مشاهده لاگ Xray" }
    init { m[186991458] = "1. Tap \"Search\" to find configs." to "۱. برای پیدا کردن کانفیگ «جستجو» را بزنید." }
    init { m[170213839] = "2. Run a ping on the configs." to "۲. پینگ کانفیگ‌ها را بررسی کنید." }
    init { m[153436220] = "3. Move the alive configs to the pool." to "۳. کانفیگ‌های سالم را به مخزن انتقال دهید." }
    init { m[136658601] = "4. To connect, go to the Pool tab and tap a config once to select it, or twice to connect." to "۴. برای اتصال به تب مخزن بروید و یک کانفیگ را با یک لمس انتخاب و یا با دوبار لمس متصل کنید." }
    init { m[1084455966] = "Log is empty - connect first" to "لاگ خالی است - ابتدا وصل شوید" }
}
