# PATCH 073w+073x - drawn flags + provider-gated green button.
#
# 073w: Windows never renders regional-indicator flag emoji (Segoe UI Emoji
# shows two letters), so the dashboard DRAWS each country's flag with
# Canvas via the new FlagBadge.kt (shipped in this zip at
# composeApp/src/jvmMain/kotlin/com/kuva/vpn/ui/dashboard/FlagBadge.kt).
# The three emoji flagOf() call sites become FlagBadge renders; flagOf()
# itself stays untouched for Android parity.
#
# 073x: the power button goes green when the FIRST provider connects
# (urnet.provConnected >= 1), not when the relay socket is ready; 60 s
# fallback keeps the UI from locking (traffic already crosses the relay).

$ErrorActionPreference = "Stop"

# ================= 073w: DashboardScreen.kt =================
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $f)) { throw "DIAGNOSTIC: $f missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $f)

if (($lines -join "`n").Contains("PATCH 073w")) {
    Write-Host "073w: DashboardScreen already patched"
} else {
    # ---- 1. UrCountryCard chip: emoji Text -> FlagBadge Row ----
    $chip = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains('else flagOf(country) + " " + countryLabel,')) { $chip = $i; break }
    }
    if ($chip -lt 0) { throw "DIAGNOSTIC: UrCountryCard chip line not found" }
    if (-not $lines[$chip - 1].Contains("Text(")) { throw "DIAGNOSTIC: chip Text( opener not found above the if-line" }
    $close = -1
    for ($j = $chip; $j -lt [Math]::Min($chip + 12, $lines.Count); $j++) {
        if ($lines[$j].Trim() -eq ")") { $close = $j; break }
    }
    if ($close -lt 0) { throw "DIAGNOSTIC: chip Text( closer not found within 12 lines" }
    $ind = [regex]::Match($lines[$chip - 1], "^(\s*)").Groups[1].Value
    $chipBlock = [System.Collections.Generic.List[string]]@(
        $ind + "Row(verticalAlignment = Alignment.CenterVertically) {",
        $ind + "    // PATCH 073w: Windows cannot render flag emoji - the flag is",
        $ind + "    // DRAWN (FlagBadge); the globe emoji renders fine and stays.",
        $ind + '    if (country.isBlank()) {',
        $ind + '        Text(',
        $ind + '            "\uD83C\uDF0D " + countryLabel,',
        $ind + "            style = MaterialTheme.typography.bodyMedium,",
        $ind + "            color = GoldLight,",
        $ind + "            fontWeight = FontWeight.SemiBold,",
        $ind + "            maxLines = 1,",
        $ind + "            modifier = Modifier.basicMarquee(",
        $ind + "                iterations = Int.MAX_VALUE, repeatDelayMillis = 4000),",
        $ind + "        )",
        $ind + "    } else {",
        $ind + "        FlagBadge(country, 16.dp)",
        $ind + "        Spacer(Modifier.width(8.dp))",
        $ind + "        Text(",
        $ind + "            countryLabel,",
        $ind + "            style = MaterialTheme.typography.bodyMedium,",
        $ind + "            color = GoldLight,",
        $ind + "            fontWeight = FontWeight.SemiBold,",
        $ind + "            maxLines = 1,",
        $ind + "            modifier = Modifier.basicMarquee(",
        $ind + "                iterations = Int.MAX_VALUE, repeatDelayMillis = 4000),",
        $ind + "        )",
        $ind + "    }",
        $ind + "}"
    )
    $lines.RemoveRange($chip - 1, $close - ($chip - 1) + 1)
    $lines.InsertRange($chip - 1, $chipBlock)
    Write-Host "073w: UrCountryCard chip now draws the flag"

    # ---- 2. SheetRow: optional leadingCc renders FlagBadge ----
    $sr = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("private fun SheetRow(")) { $sr = $i; break }
    }
    if ($sr -lt 0) { throw "DIAGNOSTIC: private fun SheetRow( not found" }
    $lp = -1
    for ($i = $sr; $i -lt [Math]::Min($sr + 12, $lines.Count); $i++) {
        if ($lines[$i].Trim() -eq "leading: String,") { $lp = $i; break }
    }
    if ($lp -lt 0) { throw "DIAGNOSTIC: SheetRow 'leading: String,' not found" }
    $lines.Insert($lp + 1, "    // PATCH 073w: a drawn flag instead of the emoji the OS cannot render")
    $lines.Insert($lp + 2, "    leadingCc: String = `"`",")

    $tl = -1
    for ($i = $sr; $i -lt [Math]::Min($sr + 40, $lines.Count); $i++) {
        if ($lines[$i].Contains("Text(leading,")) { $tl = $i; break }
    }
    if ($tl -lt 0) { throw "DIAGNOSTIC: SheetRow Text(leading,...) not found" }
    $ind2 = [regex]::Match($lines[$tl], "^(\s*)").Groups[1].Value
    $tlBlock = [System.Collections.Generic.List[string]]@(
        $ind2 + "// PATCH 073w: drawn flag when the caller passes a country code",
        $ind2 + "if (leadingCc.isNotBlank()) {",
        $ind2 + "    FlagBadge(leadingCc, 18.dp)",
        $ind2 + "} else {",
        $ind2 + "    Text(leading, style = MaterialTheme.typography.titleMedium)",
        $ind2 + "}"
    )
    $lines.RemoveAt($tl)
    $lines.InsertRange($tl, $tlBlock)
    Write-Host "073w: SheetRow supports leadingCc"

    # ---- 3. country rows in the UR sheet pass the cc ----
    $cs = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("leading = flagOf(c.cc),")) { $cs = $i; break }
    }
    if ($cs -lt 0) { throw "DIAGNOSTIC: 'leading = flagOf(c.cc),' not found" }
    $lines[$cs] = $lines[$cs].Replace("leading = flagOf(c.cc),", "leading = `"`", leadingCc = c.cc,")
    Write-Host "073w: UR sheet rows pass leadingCc"

    # report any remaining flagOf call sites (info only)
    $remaining = @()
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("flagOf(") -and -not $lines[$i].Contains("private fun flagOf")) {
            $remaining += "  line $($i + 1): $($lines[$i].Trim())"
        }
    }
    if (0 -lt $remaining.Count) {
        Write-Host "073w: remaining flagOf call sites (left as-is):"
        $remaining | ForEach-Object { Write-Host $_ }
    }
    Set-Content -Path $f -Value $lines -Encoding UTF8
}

# ================= 073x: KuvaVpnService.kt =================
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "DIAGNOSTIC: $s missing" }
$sl = [System.Collections.Generic.List[string]](Get-Content $s)
if (($sl -join "`n").Contains("PATCH 073x")) {
    Write-Host "073x: service already patched"
    return
}
$tn = -1
for ($i = 0; $i -lt $sl.Count; $i++) {
    if ($sl[$i].Contains("enable failed - proxy mode continues")) { $tn = $i; break }
}
if ($tn -lt 0) { throw "DIAGNOSTIC: '[tun] enable failed' anchor not found in service" }
$st = -1
for ($i = $tn; $i -lt [Math]::Min($tn + 10, $sl.Count); $i++) {
    if ($sl[$i].Contains("connectionRepo.setState(ConnectionState.Connected(")) { $st = $i; break }
}
if ($st -lt 0) { throw "DIAGNOSTIC: urnet-path setState(Connected) not found after the TUN anchor" }
$nc = -1
for ($i = $st + 1; $i -lt [Math]::Min($st + 5, $sl.Count); $i++) {
    if ($sl[$i].Contains("notifier.notifyConnected(")) { $nc = $i; break }
}
if ($nc -lt 0) { throw "DIAGNOSTIC: notifier.notifyConnected not found after setState" }
$ind3 = [regex]::Match($sl[$st], "^(\s*)").Groups[1].Value
$block = [System.Collections.Generic.List[string]]@(
    $ind3 + "// PATCH 073x: the button goes green when the FIRST provider actually",
    $ind3 + "// connects (urnet.provConnected >= 1), not when the relay socket is",
    $ind3 + "// ready. 60 s fallback keeps the UI honest without locking it -",
    $ind3 + "// traffic already crosses the relay while providers come up.",
    $ind3 + "serviceScope.launch {",
    $ind3 + "    val deadline = System.currentTimeMillis() + 60_000L",
    $ind3 + "    while (urnet.provConnected < 1 && System.currentTimeMillis() < deadline) {",
    $ind3 + "        kotlinx.coroutines.delay(250)",
    $ind3 + "    }",
    $ind3 + "    if (controller != null) {",
    $ind3 + "        connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))",
    $ind3 + "        notifier.notifyConnected(profile.name)",
    $ind3 + "    }",
    $ind3 + "}"
)
$sl.RemoveRange($st, $nc - $st + 1)
$sl.InsertRange($st, $block)
Set-Content -Path $s -Value $sl -Encoding UTF8
Write-Host "073x: Connected is now gated on the first provider (60 s fallback)"
Write-Host "073w+x: done - rebuild with .\gradlew.bat :composeApp:run"
