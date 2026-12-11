KUVAVpn Desktop — KMP skeleton (VERIFIED: compileKotlinJvm BUILD SUCCESSFUL)
=============================================================================

This is the Kotlin Multiplatform skeleton you asked for: the Android UI
will live in commonMain and compile AS-IS for the Windows JVM target.

Structure:
  settings.gradle.kts          — tencent/huawei mirrors (same as Android repo)
  composeApp/build.gradle.kts  — kotlin multiplatform 2.0.21 + compose 1.7.3,
                                 jvm() target, MSI/EXE packaging config ready
  composeApp/src/commonMain/kotlin/com/kuva/   <- Android UI goes here
  composeApp/src/jvmMain/kotlin/com/kuva/desktop/Main.kt  <- Windows entry point
  composeApp/icons/kuva.ico    <- put the app icon here for the MSI/EXE

BUILD ON WINDOWS (Android Studio terminal or PowerShell):
  .\gradlew.bat :composeApp:compileKotlinJvm      # compile
  .\gradlew.bat :composeApp:run                   # launch the window
  .\gradlew.bat :composeApp:packageDistributionForCurrentOS   # MSI/EXE

NOTE: copy gradlew, gradlew.bat, gradle/wrapper/* from the Android repo
into this folder (they were intentionally not bundled).

MIGRATION MAP (Android repo v1.4.0 -> this skeleton):
  DIRECT COPY to commonMain (Compose-only, no changes):
    ui/ (theme, components, screens), ui/navigation (KMP navigation-compose)
  SMALL SHIM (expected/actual):
    stringResource/R.string  -> expect/actual resource strings
    painterResource          -> compose resources (compose.components.resources)
  REPLACED ENGINE (jvmMain actuals):
    VpnService/TUN           -> xray subprocess (socks 10808 / http 10809)
    UrnetCoreManager         -> urnet windows core subprocess
    DataStore android        -> org.jetbrains.androidx.datastore (jvm artifact)
    Hilt                     -> manual ViewModel factory
    KuvaVpnService/notifications/tray -> Compose Desktop Tray + window
