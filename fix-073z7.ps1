# 073z7: restore leadingCc on the UR sheet row call site.
# 073z4 wrongly replaced 'leading = "", leadingCc = c.cc,' with
# 'leading = flagOf(c.cc),' -> the rows lost their country for CountryFlag
# and fell back to the emoji Text, which Windows renders as two letters.
# The bundled-PNG CountryFlag in SheetRow is correct; only the call site
# needs its leadingCc back. Single literal replacement, idempotent.
$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073z7: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("leading = flagOf(c.cc),")) { $idx = $i; break }
}
if ($idx -lt 0) {
    if (([regex]::Matches(([string]::Join("`n", $lines)), [regex]::Escape("leadingCc = c.cc,"))).Count -gt 0) {
        Write-Host "073z7: leadingCc already restored - nothing to do"; exit 0
    }
    throw "DIAGNOSTIC: 'leading = flagOf(c.cc),' not found - send Select-String 'leadingCc|flagOf\(c.cc' output"
}
$lines[$idx] = $lines[$idx].Replace("leading = flagOf(c.cc),", 'leading = "", leadingCc = c.cc,')
[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z7: line $($idx + 1) restored to leadingCc = c.cc -> rows use the bundled CountryFlag now"
Write-Host "073z7: ALL DONE - rebuild: .\gradlew.bat --stop ; .\gradlew.bat :composeApp:run"
