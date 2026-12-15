TUN toggle bilingual title - final fixes (053-w5)
Three one-line edits, done BY HAND in Android Studio or any editor:

1) composeApp/src/jvmMain/kotlin/com/kuva/vpn/R.kt
   Find this line:      val auto_reconnect = 1770699736
   Add AFTER it:
        val desktop_tun_title = 1255321696

2) composeApp/src/jvmMain/kotlin/com/kuva/vpn/KuvaStrings.kt
   Find this line (the auto_reconnect entry, starts with):    init { m[1770699736] =
   Add AFTER it:
    init { m[1255321696] = "Full-system TUN mode" to "حالت TUN کل سیستم" }

3) composeApp/src/jvmMain/kotlin/com/kuva/vpn/ui/settings/SettingsScreen.kt
   Find the switch row (has desktop_tun_title or the inline Persian title)
   and make it exactly:
            SwitchRow(stringResource(R.string.desktop_tun_title), null, s.desktopTun, viewModel::setDesktopTun)

Then:  .\gradlew.bat --stop   &&   .\gradlew.bat :composeApp:run
Test: EN language -> "Full-system TUN mode" ; FA -> «حالت TUN کل سیستم»
Toggle off + connect -> route print shows NO /1 rows ; toggle on -> 198.18.x.1 rows.
NOTE: also add the string to the Android repo strings.xml (values/ + values-fa/)
before the next R.kt/KuvaStrings regeneration, or it will be dropped.
