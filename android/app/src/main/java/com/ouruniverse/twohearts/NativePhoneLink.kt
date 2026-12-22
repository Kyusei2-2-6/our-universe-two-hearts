package com.ouruniverse.twohearts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

@Serializable
private data class PhoneLinkDevice(
    val id: String,
    val universe_id: String,
    val user_id: String,
    val device_key: String,
    val device_name: String,
    val endpoint_url: String,
    val updated_at: String = ""
)

private object NativePhoneLinkRepository {
    suspend fun load(universeId: String): List<PhoneLinkDevice> =
        DeyandaryBackend.client.from("phone_link_devices").select {
            filter { eq("universe_id", universeId) }
        }.decodeList<PhoneLinkDevice>()

    suspend fun publish(
        universeId: String,
        userId: String,
        deviceKey: String,
        deviceName: String,
        endpoint: String
    ) {
        val normalized = endpoint.trim()
        if (normalized.isNotEmpty()) {
            val uri = Uri.parse(normalized)
            require(uri.scheme == "https" && !uri.host.isNullOrBlank()) {
                "Gunakan alamat HTTPS yang valid."
            }
        }
        DeyandaryBackend.client.from("phone_link_devices").upsert(buildJsonObject {
            put("universe_id", universeId)
            put("user_id", userId)
            put("device_key", deviceKey)
            put("device_name", deviceName)
            put("endpoint_url", normalized)
            put("updated_at", Instant.now().toString())
        })
    }
}

@Composable
internal fun NativePhoneLinkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { android.os.Build.MODEL.orEmpty().ifBlank { "Android" } }
    val manufacturer = remember { android.os.Build.MANUFACTURER.orEmpty() }
    val deviceKey = remember {
        val identity = "${manufacturer} ${model}".lowercase()
        when {
            identity.contains("infinix") -> "infinix"
            identity.contains("black shark") || identity.contains("blackshark") -> "blackshark"
            else -> "other"
        }
    }
    val deviceName = remember { model }
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<PhoneLinkDevice>>(emptyList()) }
    var endpointDraft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        val space = universeId ?: return
        try {
            devices = NativePhoneLinkRepository.load(space)
            endpointDraft = devices.firstOrNull { it.device_key == deviceKey }?.endpoint_url.orEmpty()
            errorMessage = null
        } catch (e: Exception) {
            errorMessage = e.message ?: "Data Phone Link belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        try {
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan. Silakan masuk kembali.")
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            userId = uid
            universeId = shared.first.id
            refresh()
        } catch (e: Exception) {
            errorMessage = e.message ?: "Phone Link belum dapat dibuka."
            loading = false
        }
    }

    LaunchedEffect(universeId) {
        val space = universeId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("native-phone-link-$space")
        try {
            launch {
                channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "phone_link_devices"
                }.collect { refresh() }
            }
            channel.subscribe(blockUntilSubscribed = true)
            awaitCancellation()
        } catch (_: Exception) {
        } finally {
            client.realtime.removeChannel(channel)
        }
    }

    fun openEndpoint(value: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }
            .onFailure { errorMessage = "Tidak ada aplikasi yang dapat membuka alamat ini." }
    }

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("TWO DEVICES · ONE CLOUD", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                Text("Phone Link", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { scope.launch { loading = true; refresh() } }, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, "Segarkan", tint = Violet)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(21.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("NATIVE CLOUD LINK", color = Violet, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text("Kelola alamat koneksi langsung dari Deyandary.", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Data disimpan di Universe kalian dan diperbarui realtime ke perangkat lain. Tidak lagi membaca GitHub Gist atau membuka halaman Phone Link web.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("PERANGKAT INI", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                Text(deviceName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("ID perangkat: $deviceKey", color = Muted, fontSize = 10.sp)
                OutlinedTextField(
                    value = endpointDraft,
                    onValueChange = { endpointDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Alamat HTTPS perangkat") },
                    placeholder = { Text("https://alamat-koneksi-perangkat") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet
                    )
                )
                Button(
                    onClick = {
                        val space = universeId ?: return@Button
                        val uid = userId ?: return@Button
                        scope.launch {
                            saving = true
                            errorMessage = null
                            infoMessage = null
                            try {
                                NativePhoneLinkRepository.publish(space, uid, deviceKey, deviceName, endpointDraft)
                                refresh()
                                infoMessage = if (endpointDraft.isBlank()) "Alamat perangkat dihapus dari cloud." else "Alamat perangkat berhasil disimpan dan disinkronkan."
                            } catch (e: Exception) {
                                errorMessage = e.message ?: "Alamat belum berhasil disimpan."
                            } finally { saving = false }
                        }
                    },
                    enabled = !saving && universeId != null,
                    modifier = Modifier.fillMaxWidth().height(45.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text("Simpan ke cloud", fontSize = 11.sp)
                }
            }
        }

        Text("PERANGKAT TERHUBUNG", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet)
        devices.filter { it.device_key != deviceKey }.forEach { device ->
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(device.device_name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Diperbarui: ${device.updated_at.take(16).replace('T', ' ')}", color = Muted, fontSize = 9.sp)
                    if (device.endpoint_url.isNotBlank()) {
                        Text("Alamat tersedia", color = Aqua, fontSize = 10.sp)
                        OutlinedButton(onClick = { openEndpoint(device.endpoint_url) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Buka alamat perangkat", color = Violet, fontSize = 11.sp)
                        }
                    } else Text("Belum ada alamat yang dibagikan.", color = Muted, fontSize = 10.sp)
                }
            }
        }
        if (devices.none { it.device_key != deviceKey }) {
            Text("Belum ada alamat dari perangkat lain. Simpan alamat dari HP satunya melalui halaman ini.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
        }
        errorMessage?.let { Text(it, color = Rose, fontSize = 10.sp, lineHeight = 15.sp) }
        infoMessage?.let { Text(it, color = Aqua, fontSize = 10.sp, lineHeight = 15.sp) }
        Spacer(Modifier.height(8.dp))
        Text("Catatan: fitur native ini mengelola dan menyinkronkan alamat cloud. Layanan tujuan/tunnel pada masing-masing HP tetap harus berjalan agar alamat tersebut benar-benar dapat diakses.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(18.dp))
    }
}
