package android.content.pm
import android.content.Intent
class ApplicationInfo {
    var packageName: String = ""
    var flags: Int = 0
    fun loadLabel(pm: PackageManager): CharSequence = packageName
}
class PackageManager {
    fun getInstalledApplications(flags: Int): List<ApplicationInfo> = emptyList()
    fun getLaunchIntentForPackage(packageName: String): Intent? = null
    fun getPackageInfo(packageName: String, flags: Int): PackageInfo = PackageInfo()
    fun getApplicationLabel(info: ApplicationInfo): CharSequence = info.packageName
    fun getApplicationIcon(info: ApplicationInfo): android.graphics.drawable.Drawable = android.graphics.drawable.Drawable()
    fun getInstallSourceInfo(packageName: String): InstallSourceInfo = InstallSourceInfo()
    fun getInstallerPackageName(packageName: String): String? = null
}
class InstallSourceInfo {
    val installingPackageName: String? = null
    val initiatingPackageName: String? = null
    val originatingPackageName: String? = null

}
class PackageInfo {
    val versionName: String = com.kuva.vpn.BuildConfig.VERSION_NAME
    val versionCode: Int = 1
}
