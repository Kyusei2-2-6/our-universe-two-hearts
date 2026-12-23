package com.ouruniverse.twohearts

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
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

internal fun nativeRemoteUserError(error: Throwable, fallback: String): String {
    val detail = error.message.orEmpty()
    return when {
        detail.contains("remote_device_enrollments", ignoreCase = true) ||
            detail.contains("schema cache", ignoreCase = true) ->
            "Database Remote Access belum disiapkan. Migration native remote-device registry perlu diterapkan di Supabase."
        detail.contains("JWT", ignoreCase = true) ||
            detail.contains("token", ignoreCase = true) ||
            detail.contains("authorization", ignoreCase = true) ->
            "Sesi akun tidak dapat diverifikasi. Masuk ulang ke Deyandary lalu coba lagi."
        else -> fallback
    }
}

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
        }.decodeList<NativeRemoteDeviceEnrollment>()
    }
}


@androidx.compose.runtime.Composable
internal fun NativeRemoteDeviceRegistryCard() {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var devices by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<NativeRemoteDeviceEnrollment>>(emptyList()) }
    var loading by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var registering by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var error by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var message by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                devices = NativeRemoteDeviceRegistry.listUniverseDevices()
            } catch (e: Exception) {
                error = nativeRemoteUserError(e, "Daftar perangkat belum dapat dimuat.")
            } finally {
                loading = false
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { refresh() }

    androidx.compose.material3.Card(
        modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Panel)
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = androidx.compose.ui.Modifier.padding(17.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
        ) {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Column(modifier = androidx.compose.ui.Modifier.weight(1f)) {
                    androidx.compose.material3.Text("PERANGKAT DI UNIVERSE", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    androidx.compose.material3.Text("Device registry", color = androidx.compose.ui.graphics.Color.White, fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
                androidx.compose.material3.IconButton(onClick = { refresh() }, enabled = !loading) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Refresh, "Muat ulang perangkat", tint = Muted)
                }
            }
            androidx.compose.material3.Text(
                "Daftarkan HP ini ke Universe bersama. Perangkat baru tetap berstatus menunggu verifikasi dan belum bisa mengakses HP lain.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
            androidx.compose.material3.Button(
                onClick = {
                    scope.launch {
                        registering = true
                        error = null
                        message = null
                        try {
                            val fingerprint = NativeRemoteDeviceRegistry.registerThisDevice()
                            message = "Perangkat terdaftar sebagai pending. Fingerprint: $fingerprint"
                            devices = NativeRemoteDeviceRegistry.listUniverseDevices()
                        } catch (e: Exception) {
                            error = nativeRemoteUserError(e, "Pendaftaran perangkat gagal.")
                        } finally {
                            registering = false
                        }
                    }
                },
                enabled = !registering,
                modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF51466D))
            ) {
                if (registering) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = androidx.compose.ui.Modifier.size(16.dp),
                        color = androidx.compose.ui.graphics.Color.White,
                        strokeWidth = 2.dp
                    )
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(8.dp))
                }
                androidx.compose.material3.Text(if (registering) "Mendaftarkan..." else "Daftarkan HP ini")
            }
            if (loading) androidx.compose.material3.LinearProgressIndicator(modifier = androidx.compose.ui.Modifier.fillMaxWidth(), color = Violet)
            message?.let { androidx.compose.material3.Text(it, color = Aqua, fontSize = 10.sp, lineHeight = 15.sp) }
            error?.let { androidx.compose.material3.Text(it, color = Rose, fontSize = 10.sp, lineHeight = 15.sp) }
            if (devices.isEmpty() && !loading) {
                androidx.compose.material3.Text("Belum ada perangkat yang terdaftar.", color = Muted, fontSize = 11.sp)
            }
            devices.forEach { device ->
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                        .background(Panel2, androidx.compose.foundation.shape.RoundedCornerShape(13.dp))
                        .padding(12.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
                ) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.material3.Text(device.device_name, color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = androidx.compose.ui.Modifier.weight(1f))
                        androidx.compose.material3.Text(
                            if (device.state == "revoked") "DICABUT" else "PENDING",
                            color = if (device.state == "revoked") Rose else Violet,
                            fontSize = 8.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                    }
                    androidx.compose.material3.Text(device.key_fingerprint, color = Muted, fontSize = 8.sp, lineHeight = 12.sp)
                }
            }
        }
    }
}
