# 073z11: bump the desktop build banner 070a -> 073 (end of the 073 series).
# Finds every .kt under composeApp/src that still prints "build 070a" and
# swaps the banner literal. Idempotent: already-bumped files are skipped.
$ErrorActionPreference = "Stop"
$hits = Get-ChildItem -Recurse "composeApp\src" -Filter "*.kt" |
    Select-String -Pattern "build 070a" -List
if (-not $hits) {
    if (Get-ChildItem -Recurse "composeApp\src" -Filter "*.kt" |
            Select-String -Pattern "build 073" -List) {
        Write-Host "073z11: banner already says 073 - nothing to do"
    } else {
        throw "073z11: no 'build 070a' or 'build 073' banner found - banner shape changed"
    }
    exit 0
}
foreach ($h in $hits) {
    $p = $h.Path
    $t = [IO.File]::ReadAllText($p)
    $t = $t.Replace("build 070a", "build 073")
    [IO.File]::WriteAllText($p, $t, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host ("073z11: bumped banner in " + $p)
}
Write-Host "073z11: done - rebuild to see: [KUVA-DESKTOP] build 073 ..."
