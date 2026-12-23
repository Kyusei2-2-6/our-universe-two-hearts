package com.ouruniverse.twohearts

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * Authenticated native client for the short-lived WebRTC SDP/ICE inbox.
 *
 * This API transports signaling metadata only. Callers must validate the active
 * pairing/session before creating a peer and must never treat an inbox payload as
 * authenticated application data. The encrypted DataChannel remains the data plane.
 */
internal object NativeRemoteSignalingApi {
    private const val FUNCTION_NAME = "native-device-signaling"
    private const val MAX_SIGNAL_IDS = 50
    private val json = Json { ignoreUnknownKeys = true }

    enum class Kind(val wireValue: String) {
        OFFER("offer"),
        ANSWER("answer"),
        ICE("ice")
    }

    private fun accessToken(): String {
        val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
            ?: error("Masuk ke Deyandary terlebih dahulu.")
        return authenticated.session.accessToken
    }

    private suspend fun invoke(payload: JsonObject): JsonObject = withContext(Dispatchers.IO) {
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
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { json.parseToJsonElement(responseText).jsonObject }
                .getOrElse { error("Respons signaling tidak valid (HTTP $status).") }
            if (status !in 200..299) {
                error(response["error"]?.jsonPrimitive?.content ?: "Signaling gagal (HTTP $status).")
            }
            response
        } finally {
            connection.disconnect()
        }
    }

    suspend fun send(
        deviceId: String,
        pairId: String,
        recipientDeviceId: String,
        kind: Kind,
        signalPayload: JsonObject
    ): JsonObject {
        validatePayload(kind, signalPayload)
        return invoke(buildJsonObject {
            put("action", "send")
            put("device_id", deviceId)
            put("pair_id", pairId)
            put("recipient_device_id", recipientDeviceId)
            put("kind", kind.wireValue)
            put("payload", signalPayload)
        }).getValue("signal").jsonObject
    }

    suspend fun poll(deviceId: String, pairId: String? = null): List<JsonObject> {
        val response = invoke(buildJsonObject {
            put("action", "poll")
            put("device_id", deviceId)
            if (!pairId.isNullOrBlank()) put("pair_id", pairId)
        })
        return (response["signals"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
    }

    suspend fun acknowledge(deviceId: String, signalIds: List<String>): Int {
        val ids = signalIds.distinct().take(MAX_SIGNAL_IDS)
        if (ids.isEmpty()) return 0
        val response = invoke(buildJsonObject {
            put("action", "ack")
            put("device_id", deviceId)
            put("signal_ids", kotlinx.serialization.json.buildJsonArray {
                ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
        })
        return response["acknowledged"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
    }

    private fun validatePayload(kind: Kind, payload: JsonObject) {
        when (kind) {
            Kind.OFFER, Kind.ANSWER -> {
                require(payload["type"]?.jsonPrimitive?.content == kind.wireValue) {
                    "Jenis SDP tidak cocok dengan tipe signaling."
                }
                val sdp = payload["sdp"]?.jsonPrimitive?.content
                require(!sdp.isNullOrBlank() && sdp.length <= 40_000) {
                    "Deskripsi SDP kosong atau terlalu besar."
                }
            }
            Kind.ICE -> {
                val candidate = payload["candidate"]?.jsonPrimitive?.content
                require(!candidate.isNullOrBlank() && candidate.length <= 8_000) {
                    "Kandidat ICE kosong atau terlalu besar."
                }
                require(payload.containsKey("sdpMid") && payload.containsKey("sdpMLineIndex")) {
                    "Metadata ICE tidak lengkap."
                }
            }
        }
        require(payload.toString().toByteArray(Charsets.UTF_8).size <= 48_000) {
            "Payload signaling melebihi batas server."
        }
    }
}
