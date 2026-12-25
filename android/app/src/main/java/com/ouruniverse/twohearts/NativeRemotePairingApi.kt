package com.ouruniverse.twohearts

import android.util.Base64
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * Authenticated native client for the server-verified device-pairing Edge Function.
 * All requests use the current Supabase access token and the public app key.
 * No service-role credential is present in the Android application.
 */
internal object NativeRemotePairingApi {
    private const val FUNCTION_NAME = "native-device-pairing"
    private const val DOMAIN = "Deyandary/native-device-pairing/v1"
    private val json = Json { ignoreUnknownKeys = true }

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
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { json.parseToJsonElement(responseText).jsonObject }
                .getOrElse { error("Respons pairing server tidak valid (HTTP $status).") }
            if (status !in 200..299) {
                error(response["error"]?.jsonPrimitive?.content ?: "Pairing gagal (HTTP $status).")
            }
            response
        } finally {
            connection.disconnect()
        }
    }

    suspend fun begin(deviceId: String, targetDeviceId: String): JsonObject =
        invoke(buildJsonObject {
            put("action", "begin")
            put("device_id", deviceId)
            put("target_device_id", targetDeviceId)
        }).getValue("session").jsonObject

    suspend fun listPending(deviceId: String): List<JsonObject> =
        invoke(buildJsonObject {
            put("action", "list_pending")
            put("device_id", deviceId)
        })["sessions"]?.let { element ->
            (element as? JsonArray)?.map { it.jsonObject }
        }.orEmpty()

    suspend fun publishEphemeral(
        sessionId: String,
        deviceId: String,
        ephemeralPublicKey: String
    ): JsonObject = invoke(buildJsonObject {
        put("action", "publish_ephemeral")
        put("session_id", sessionId)
        put("device_id", deviceId)
        put("ephemeral_public_key", ephemeralPublicKey)
    }).getValue("session").jsonObject

    suspend fun prove(sessionId: String, deviceId: String, signature: ByteArray): JsonObject {
        val encodedSignature = Base64.encodeToString(
            signature,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return invoke(buildJsonObject {
            put("action", "prove")
            put("session_id", sessionId)
            put("device_id", deviceId)
            put("signature", encodedSignature)
        })
    }

    /** Lists only active pairs whose devices and Universe memberships are still valid. */
    suspend fun listActivePairs(deviceId: String): List<JsonObject> =
        invoke(buildJsonObject {
            put("action", "list_pairs")
            put("device_id", deviceId)
        })["pairs"]?.let { element ->
            (element as? JsonArray)?.map { it.jsonObject }
        }.orEmpty()

    suspend fun status(sessionId: String): JsonObject =
        invoke(buildJsonObject {
            put("action", "status")
            put("session_id", sessionId)
        }).getValue("session").jsonObject

    /** Starts a fresh transport session for an already trusted pair. */
    suspend fun beginTransport(pairId: String, deviceId: String): JsonObject =
        invoke(buildJsonObject {
            put("action", "begin_transport")
            put("pair_id", pairId)
            put("device_id", deviceId)
        }).getValue("session").jsonObject

    /** Finds an in-progress transport negotiation involving this device. */
    suspend fun listTransportPending(deviceId: String): List<JsonObject> =
        invoke(buildJsonObject {
            put("action", "list_transport_pending")
            put("device_id", deviceId)
        })["sessions"]?.let { element ->
            (element as? JsonArray)?.map { it.jsonObject }
        }.orEmpty()

    suspend fun publishTransportEphemeral(
        sessionId: String,
        deviceId: String,
        ephemeralPublicKey: String
    ): JsonObject = invoke(buildJsonObject {
        put("action", "publish_transport_ephemeral")
        put("session_id", sessionId)
        put("device_id", deviceId)
        put("ephemeral_public_key", ephemeralPublicKey)
    }).getValue("session").jsonObject

    suspend fun proveTransport(
        sessionId: String,
        deviceId: String,
        signature: ByteArray
    ): JsonObject {
        val encodedSignature = Base64.encodeToString(
            signature,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return invoke(buildJsonObject {
            put("action", "prove_transport")
            put("session_id", sessionId)
            put("device_id", deviceId)
            put("signature", encodedSignature)
        })
    }

    suspend fun transportStatus(sessionId: String): JsonObject =
        invoke(buildJsonObject {
            put("action", "transport_status")
            put("session_id", sessionId)
        }).getValue("session").jsonObject

    /**
     * Must match transportTranscriptFor() in native-device-pairing Edge Function.
     * It binds the trusted pair, previous transport, both devices/accounts,
     * fresh nonces and ephemeral keys, and the server-issued expiry.
     */
    fun transportCanonicalTranscript(session: JsonObject): ByteArray {
        fun field(name: String) = session[name]?.jsonPrimitive?.content
            ?: error("Data sesi transport $name belum tersedia.")
        val fields = listOf(
            "Deyandary/native-device-transport-rekey/v1",
            "transport_rekey",
            field("id"),
            field("pair_id"),
            session["prior_transport_session_id"]?.let { value -> if (value == JsonNull) "" else value.jsonPrimitive.content }.orEmpty(),
            field("universe_id"),
            field("initiator_device_id"),
            field("target_device_id"),
            field("initiator_user_id"),
            field("target_user_id"),
            field("initiator_nonce"),
            field("target_nonce"),
            field("initiator_ephemeral_key"),
            field("target_ephemeral_key"),
            field("expires_at")
        )
        return buildJsonArray {
            fields.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString().toByteArray(Charsets.UTF_8)
    }

    suspend fun revokePair(pairId: String) {
        invoke(buildJsonObject {
            put("action", "revoke_pair")
            put("pair_id", pairId)
        })
    }

    /**
     * Must remain byte-for-byte identical to transcriptFor() in the Edge Function.
     * The transcript binds session identity, both accounts/devices, both nonces,
     * both ephemeral keys, and the exact server-issued expiry.
     */
    fun canonicalTranscript(session: JsonObject): ByteArray {
        fun field(name: String) = session[name]?.jsonPrimitive?.content
            ?: error("Data pairing $name belum tersedia.")
        val fields = listOf(
            DOMAIN,
            field("id"),
            field("universe_id"),
            field("initiator_device_id"),
            field("target_device_id"),
            field("initiator_user_id"),
            field("target_user_id"),
            field("initiator_nonce"),
            field("target_nonce"),
            field("initiator_ephemeral_key"),
            field("target_ephemeral_key"),
            field("expires_at")
        )
        return buildJsonArray {
            fields.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString().toByteArray(Charsets.UTF_8)
    }
}
