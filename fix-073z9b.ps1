# 073z9b: isActive is an extension property - FQN is invalid. The file
# already imports kotlinx.coroutines.isActive (073x3 compiles with it);
# drop the qualifier.
$ErrorActionPreference = "Stop"
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "073z9b: file not found" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $s).Path)
$fixed = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("while (kotlinx.coroutines.isActive) {")) {
        $lines[$i] = $lines[$i].Replace("while (kotlinx.coroutines.isActive) {", "while (isActive) {")
        $fixed++
    }
}
if ($fixed -eq 0) { Write-Host "073z9b: nothing to fix"; exit 0 }
[System.IO.File]::WriteAllLines((Resolve-Path $s).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z9b: $fixed line(s) fixed - rebuild: .\gradlew.bat :composeApp:run"
