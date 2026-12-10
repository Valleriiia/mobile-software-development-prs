package app.energymonitor.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import app.energymonitor.domain.CertificateFingerprint

/** Відомості про встановлену збірку, підпис і пристрій. */
data class AppInfo(
    val versionName: String,
    val versionCode: Long,
    val debuggable: Boolean,
    /** SHA-256 відбиток сертифіката підпису або null, якщо його не вдалося прочитати. */
    val signatureSha256: String?,
    val androidRelease: String,
    val apiLevel: Int,
    val device: String
) {
    val buildType: String get() = if (debuggable) "debug" else "release"
}

object AppInfoReader {

    @Suppress("DEPRECATION")
    fun read(context: Context): AppInfo {
        val packageManager = context.packageManager
        val info = packageManager.getPackageInfo(context.packageName, 0)
        return AppInfo(
            versionName = info.versionName ?: "?",
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            signatureSha256 = signingCertificate(context)?.let(CertificateFingerprint::sha256),
            androidRelease = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            device = "${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }

    @Suppress("DEPRECATION")
    private fun signingCertificate(context: Context): ByteArray? = try {
        val packageManager = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                .signatures?.firstOrNull()?.toByteArray()
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
