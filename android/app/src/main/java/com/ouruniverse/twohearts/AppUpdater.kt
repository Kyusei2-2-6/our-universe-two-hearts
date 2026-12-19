package com.ouruniverse.twohearts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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

                val update = DeyandaryUpdate(
                    versionCode = data.getLong("versionCode"),
                    versionName = data.getString("versionName"),
                    releaseNotes = data.optString("releaseNotes", "Pembaruan Deyandary tersedia."),
                    apkUrl = data.getString("apkUrl"),
                    sha256 = data.getString("sha256").lowercase()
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

    suspend fun downloadUpdate(
        context: Context,
        update: DeyandaryUpdate
    ): File = withContext(Dispatchers.IO) {
        if (!update.apkUrl.startsWith(APK_BASE_URL)) {
            throw IOException("Alamat APK tidak dikenal.")
        }
        if (!update.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            throw IOException("Kode verifikasi APK tidak valid.")
        }

        val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Folder unduhan tidak dapat dibuat.")
        }

        val apkFile = File(directory, "Deyandary-${update.versionName}.apk")
        val connection = URL(update.apkUrl).openConnection() as HttpURLConnection
        val digest = MessageDigest.getInstance("SHA-256")

        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = true
            connection.connect()

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Unduhan gagal: HTTP ${connection.responseCode}")
            }

            connection.inputStream.use { input ->
                apkFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }

            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(update.sha256, ignoreCase = true)) {
                apkFile.delete()
                throw IOException("Verifikasi APK gagal. File pembaruan tidak digunakan.")
            }

            apkFile
        } catch (error: Exception) {
            apkFile.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    fun installOrRequestPermission(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }
}
