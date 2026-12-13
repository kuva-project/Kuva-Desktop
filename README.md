# KUVA-Desktop

Kotlin Multiplatform desktop port of the KUVAVpn Android app (Compose for
Desktop, JVM target). Runs the real Xray core (`xray.exe`) as a subprocess
serving local SOCKS 10808 / HTTP 10809.

## Requirements
- JDK 21 (Temurin recommended)
- Windows 10/11
- Xray core binary at `engines/xray/xray.exe` (NOT included — download from
  the official XTLS/Xray-core releases, windows/amd64, and place it there).
  Optional geo assets: `engines/xray/geoip.dat`, `geosite.dat` (the app
  falls back gracefully without them).

## Run
```
.\gradlew.bat :composeApp:run
```

## Layout
- `composeApp/src/jvmMain/kotlin/com/kuva/vpn/` — app source (ported from Android)
- `composeApp/src/jvmMain/kotlin/android|androidx|dagger|javax|libv2ray/` — desktop shims
- `composeApp/libs/` — jars (okhttp, json, sqlite-jdbc, zxing, kotlin-reflect)
- `PROJECT-HANDOFF.md` — project state + open issues for contributors
- Version banner: `Main.kt` prints `[KUVA-DESKTOP] build NNN` at startup (current: 052)

## Status
See `PROJECT-HANDOFF.md` for what works, what is open, and conventions.
