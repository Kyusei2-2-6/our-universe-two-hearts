package com.ouruniverse.twohearts

import android.os.Build
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class NativeRemoteDeviceEnrollment(
    val id: String,
    val universe_id: String,
    val user_id: String,
    val device_name: String,
    val platform: String = "android",
    val public_key: String,
    val key_fingerprint: String,
    val state: String = "pending",
    val created_at: String = ""
)

internal object NativeRemoteDeviceRegistry {
    suspend fun registerThisDevice(): String {
        val session = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
            ?: error("Masuk ke akun Deyandary terlebih dahulu.")
        val userId = session.session.user?.id
            ?: error("Identitas akun tidak tersedia.")
        val universeId = NativeUniverseRepository.currentUniverseId()
        val identity = NativeDeviceIdentity.getOrCreate()
        val devices = DeyandaryBackend.client.from("remote_device_enrollments").select {
            filter {
                eq("universe_id", universeId)
                eq("user_id", userId)
                eq("key_fingerprint", identity.fingerprint)
            }
        }.decodeList<NativeRemoteDeviceEnrollment>()
        val existing = devices.firstOrNull()
        val deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }.joinToString(" ").take(100).ifBlank { "Android device" }

        if (existing == null) {
            DeyandaryBackend.client.from("remote_device_enrollments").insert(buildJsonObject {
                put("universe_id", universeId)
                put("user_id", userId)
                put("device_name", deviceName)
                put("platform", "android")
                put("public_key", identity.publicKeyBase64)
                put("key_fingerprint", identity.fingerprint)
                put("state", "pending")
            })
        } else {
            DeyandaryBackend.client.from("remote_device_enrollments").update(buildJsonObject {
                put("device_name", deviceName)
                put("public_key", identity.publicKeyBase64)
                put("state", "pending")
                put("revoked_at", kotlinx.serialization.json.JsonNull)
            }) {
                filter { eq("id", existing.id); eq("user_id", userId) }
            }
        }
        return identity.fingerprint
    }

    suspend fun listUniverseDevices(): List<NativeRemoteDeviceEnrollment> {
        val universeId = NativeUniverseRepository.currentUniverseId()
        return DeyandaryBackend.client.from("remote_device_enrollments").select {
            filter { eq("universe_id", universeId) }
        }.decodeList()
    }
}
