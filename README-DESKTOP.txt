KUVAVpn Desktop — FULL Android codebase on Windows JVM (BUILD SUCCESSFUL)
==========================================================================
The ENTIRE Android app (all 56 Kotlin files, same UI, same ViewModels,
same Room SQL schema, same settings) now compiles for the Windows JVM
target — the "move the files" plan, completed through to a green build.

ARCHITECTURE
  composeApp/src/jvmMain/kotlin/com/kuva/vpn/...   <- Android code, kept as-is
  composeApp/src/jvmMain/kotlin/android/...        <- thin shims (Context/Uri/
                                                      Base64/Bitmap/Toast...)
  composeApp/src/jvmMain/kotlin/libv2ray|go        <- engine binding stubs
  composeApp/src/jvmMain/kotlin/com/kuva/vpn/di/DesktopGraph.kt  <- manual DI
                                                     (replaces Hilt)
  composeApp/src/jvmMain/kotlin/com/kuva/vpn/R.kt + KuvaStrings.kt
                                                   <- GENERATED from strings.xml
                                                      (398 en + fa strings,
                                                      stable hash ids)
  composeApp/src/jvmMain/resources/drawable/       <- 114 flag/icon PNGs from res
  composeApp/libs/                                 <- vendored jars (json, zxing,
                                                      okhttp, sqlite-jdbc)

WHAT RUNS NATIVELY ON WINDOWS
  - xray engine: subprocess (engines/xray/xray.exe) — socks 10808 / http 10809
  - ping/speed tests: temp cores on ports 10812+ (same rule as before)
  - database: the SAME Room schema v3 on xerial SQLite (kuva.db)
  - settings: DataStore-compatible property store
  - strings: full EN/FA table, language toggle works
  - QR: zxing renders the same QRs

WHAT NEEDS YOUR MACHINE (next patches)
  - engines/xray/xray.exe: drop the Xray windows binary into
    composeApp/../engines/xray/ (or app dir) to enable connect
  - Swift/UR engines: windows cores go into engines/ (stubs return false
    until then — dashboard hides them automatically)
  - QR camera scan: replaced by paste-import on desktop (no webcam scanner)

HOW TO BUILD ON WINDOWS
  copy gradlew, gradlew.bat, gradle/wrapper from the Android repo here, then
    .\gradlew.bat :composeApp:run                                  # launch
    .\gradlew.bat :composeApp:packageDistributionForCurrentOS      # MSI/EXE
