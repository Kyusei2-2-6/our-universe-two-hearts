package com.ouruniverse.twohearts

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class DeyandaryUpdate(
    val versionCode: Long,
    val versionName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val sha256: String
)

object AppUpdater {
    private const val MANIFEST_URL =
        "https://github.com/Kyusei2-2-6/our-universe-two-hearts/releases/latest/download/latest.json"

    private const val APK_BASE_URL =
        "https://github.com/Kyusei2-2-6/our-universe-two-hearts/releases/download/"

    suspend fun checkForUpdate(context: Context): DeyandaryUpdate? =
        withContext(Dispatchers.IO) {
            val connection = URL(MANIFEST_URL).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.instanceFollowRedirects = true
                connection.connect()

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Gagal memeriksa pembaruan: HTTP ${connection.responseCode}")
                }

                val json = connection.inputStream.bufferedReader().use { it.readText() }
                val data = JSONObject(json)
                // Prefer a device-specific APK; old manifests remain supported.
                val preferredAbi = Build.SUPPORTED_ABIS.firstOrNull {
                    it == "arm64-v8a" || it == "armeabi-v7a"
                }
                val abiSuffix = when (preferredAbi) {
                    "arm64-v8a" -> "Arm64"
                    "armeabi-v7a" -> "Arm32"
                    else -> null
                }
                val selectedUrl = abiSuffix?.let { data.optString("apkUrl" + it).takeIf { value -> value.isNotBlank() } }
                val selectedSha = abiSuffix?.let { data.optString("sha256" + it).takeIf { value -> value.isNotBlank() } }
                val apkUrl = selectedUrl ?: data.getString("apkUrl")
                val sha256 = (selectedSha ?: data.getString("sha256")).lowercase()

                if (!apkUrl.startsWith(APK_BASE_URL) ||
                    !sha256.matches(Regex("[a-f0-9]{64}"))
                ) {
                    throw IOException("Informasi pembaruan tidak valid.")
                }

                val update = DeyandaryUpdate(
                    versionCode = data.getLong("versionCode"),
                    versionName = data.getString("versionName"),
                    releaseNotes = data.optString("releaseNotes", "Pembaruan Deyandary tersedia."),
                    apkUrl = apkUrl,
                    sha256 = sha256
                )

                val currentVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong()
                }

                if (update.versionCode > currentVersion) update else null
            } finally {
                connection.disconnect()
            }
        }
}
