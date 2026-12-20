package tech.tushardevx01.ari.device

import android.os.Build
import tech.tushardevx01.ari.BuildConfig

data class DeviceMetadata(
    val appName: String,
    val versionName: String,
    val versionCode: Int,
    val packageName: String,
    val androidVersion: String,
    val apiLevel: Int,
    val deviceModel: String,
)

interface DeviceInfoProvider {
    fun getMetadata(): DeviceMetadata
}

class AndroidDeviceInfoProvider : DeviceInfoProvider {
    override fun getMetadata(): DeviceMetadata = DeviceMetadata(
        appName = "ARI",
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        packageName = BuildConfig.APPLICATION_ID,
        androidVersion = Build.VERSION.RELEASE ?: "Unknown",
        apiLevel = Build.VERSION.SDK_INT,
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    )
}
