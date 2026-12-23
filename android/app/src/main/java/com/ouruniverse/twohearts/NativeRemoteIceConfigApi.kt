package com.ouruniverse.twohearts

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.webrtc.PeerConnection
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches short-lived TURN REST credentials from the authenticated Edge Function.
 *
 * This API never contains the TURN shared secret. It must only be called for a
 * server-verified active pair and the current enrolled device. Returned ICE
 * credentials are ephemeral and must not be persisted or logged.
 */
internal object NativeRemoteIceConfigApi {
    private const val FUNCTION_NAME = "native-device-ice-config"
    private val json = Json { ignoreUnknownKeys = true }

    data class IceConfig(
        val servers: List<PeerConnection.IceServer>,
        val expiresAtEpochSeconds: Long,
        val relayAvailable: Boolean
    ) {
        fun shouldRefresh(nowEpochSeconds: Long = System.currentTimeMillis() / 1000): Boolean =
            expiresAtEpochSeconds - nowEpochSeconds <= REFRESH_SKEW_SECONDS
    }

    private const val REFRESH_SKEW_SECONDS = 90L

    private fun accessToken(): String {
        val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
            ?: error("Masuk ke Deyandary terlebih dahulu.")
        return authenticated.session.accessToken
    }

    suspend fun fetch(deviceId: String, pairId: String): IceConfig = withContext(Dispatchers.IO) {
        require(deviceId.isNotBlank() && pairId.isNotBlank()) { "Identitas perangkat/pairing tidak valid." }
        check(DeyandaryBackend.isConfigured()) { "Konfigurasi Supabase belum tersedia." }

        val connection = (URL(
            "${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/$FUNCTION_NAME"
        ).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${accessToken()}")
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-store")
        }

        try {
            val request = buildJsonObject {
                put("device_id", deviceId)
                put("pair_id", pairId)
            }
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { json.parseToJsonElement(responseText).jsonObject }
                .getOrElse { error("Respons konfigurasi jaringan tidak valid (HTTP $status).") }
            if (status !in 200..299) {
                error(response["error"]?.jsonPrimitive?.contentOrNull
                    ?: "Konfigurasi jaringan gagal (HTTP $status).")
            }

            val expiresAt = response["expires_at"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: error("Waktu kedaluwarsa kredensial TURN tidak tersedia.")
            val serverArray = response["ice_servers"] as? JsonArray
                ?: error("Daftar server ICE tidak tersedia.")

            val servers = serverArray.map { element ->
                val item = element.jsonObject
                val urlsElement = item["urls"] ?: error("URL ICE tidak tersedia.")
                val urls = when (urlsElement) {
                    is JsonArray -> urlsElement.mapNotNull { it.jsonPrimitive.contentOrNull }
                    else -> listOfNotNull(urlsElement.jsonPrimitive.contentOrNull)
                }.filter { it.startsWith("stun:") || it.startsWith("turn:") || it.startsWith("turns:") }
                require(urls.isNotEmpty()) { "URL server ICE tidak valid." }

                val username = item["username"]?.jsonPrimitive?.contentOrNull
                val credential = item["credential"]?.jsonPrimitive?.contentOrNull
                if (username != null || credential != null) {
                    require(!username.isNullOrBlank() && !credential.isNullOrBlank()) {
                        "Kredensial TURN tidak lengkap."
                    }
                    PeerConnection.IceServer.builder(urls)
                        .setUsername(username)
                        .setPassword(credential)
                        .createIceServer()
                } else {
                    PeerConnection.IceServer.builder(urls).createIceServer()
                }
            }
            require(servers.isNotEmpty()) { "Tidak ada server ICE yang dapat digunakan." }
            val relayAvailable = response["relay_available"]?.jsonPrimitive?.booleanOrNull ?: false
            IceConfig(servers, expiresAt, relayAvailable)
        } finally {
            connection.disconnect()
        }
    }
}
