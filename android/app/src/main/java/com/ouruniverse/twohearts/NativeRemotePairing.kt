package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyPair

@Composable
internal fun NativeRemotePairingCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeSessions = remember { mutableStateMapOf<String, JsonObject>() }
    val ephemeralKeys = remember { mutableStateMapOf<String, KeyPair>() }
    val submittedProofs = remember { mutableStateMapOf<String, Boolean>() }
    var devices by remember { mutableStateOf<List<NativeRemoteDeviceEnrollment>>(emptyList()) }
    var pending by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var activePairs by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var ownDevice by remember { mutableStateOf<NativeRemoteDeviceEnrollment?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var connectionState by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
                    ?: kotlin.error("Masuk ke Deyandary terlebih dahulu.")
                val userId = authenticated.session.user?.id ?: kotlin.error("Akun tidak ditemukan.")
                val identity = NativeDeviceIdentity.getOrCreate()
                devices = NativeRemoteDeviceRegistry.listUniverseDevices()
                var currentDevice = devices.firstOrNull {
                    it.user_id == userId && it.key_fingerprint == identity.fingerprint && it.state == "pending"
                }
                if (currentDevice == null) {
                    NativeRemoteDeviceRegistry.registerThisDevice()
                    devices = NativeRemoteDeviceRegistry.listUniverseDevices()
                    currentDevice = devices.firstOrNull { it.user_id == userId && it.key_fingerprint == identity.fingerprint && it.state == "pending" }
                }
                ownDevice = currentDevice
                val own = ownDevice
                pending = if (own != null) NativeRemotePairingApi.listPending(own.id) else emptyList()
                activePairs = if (own != null) NativeRemotePairingApi.listActivePairs(own.id) else emptyList()
                activePairs.forEach { pair ->
                    val sessionId = pair["session_id"]?.jsonPrimitive?.content ?: return@forEach
                    if (!ephemeralKeys.containsKey(sessionId)) {
                        NativeRemoteEphemeralStore.load(context, sessionId)?.let { ephemeralKeys[sessionId] = it }
                    }
                    runCatching { NativeRemotePairingApi.status(sessionId) }
                        .onSuccess { activeSessions[sessionId] = it }
                }
            } catch (e: Exception) {
                errorMessage = nativeRemoteUserError(e, "Data pairing belum dapat dimuat.")
            } finally {
                loading = false
            }
        }
    }

    fun startPair(target: NativeRemoteDeviceEnrollment) {
        val own = ownDevice ?: run { errorMessage = "Daftarkan HP ini terlebih dahulu."; return }
        scope.launch {
            busyId = target.id
            errorMessage = null
            message = null
            try {
                val session = NativeRemotePairingApi.begin(own.id, target.id)
                val sessionId = session["id"]!!.jsonPrimitive.content
                val ephemeral = NativeRemoteSessionCrypto.createEphemeralKeyPair()
                NativeRemoteEphemeralStore.save(context, sessionId, ephemeral)
                ephemeralKeys[sessionId] = ephemeral
                val published = NativeRemotePairingApi.publishEphemeral(
                    sessionId, own.id, NativeRemoteSessionCrypto.encodePublicKey(ephemeral.public)
                )
                activeSessions[sessionId] = published
                message = "Permintaan pairing dikirim. Terima dari HP pasangan dalam 5 menit."
                refresh()
            } catch (e: Exception) {
                errorMessage = nativeRemoteUserError(e, "Tidak dapat memulai pairing.")
            } finally {
                busyId = null
            }
        }
    }

    fun acceptPair(session: JsonObject) {
        val own = ownDevice ?: run { errorMessage = "Daftarkan HP ini terlebih dahulu."; return }
        val sessionId = session["id"]?.jsonPrimitive?.content ?: return
        scope.launch {
            busyId = sessionId
            errorMessage = null
            message = null
            try {
                val ephemeral = NativeRemoteSessionCrypto.createEphemeralKeyPair()
                NativeRemoteEphemeralStore.save(context, sessionId, ephemeral)
                ephemeralKeys[sessionId] = ephemeral
                val published = NativeRemotePairingApi.publishEphemeral(
                    sessionId, own.id, NativeRemoteSessionCrypto.encodePublicKey(ephemeral.public)
                )
                activeSessions[sessionId] = published
                message = "Persetujuan awal dikirim. Menunggu bukti kedua perangkat."
                refresh()
            } catch (e: Exception) {
                ephemeralKeys.remove(sessionId)
                NativeRemoteEphemeralStore.remove(context, sessionId)
                errorMessage = nativeRemoteUserError(e, "Tidak dapat menerima pairing.")
            } finally {
                busyId = null
            }
        }
    }

    suspend fun pollSessions() {
        val own = ownDevice ?: return
        val inbox = runCatching { NativeRemotePairingApi.listPending(own.id) }.getOrDefault(emptyList())
        pending = inbox
        activePairs = runCatching { NativeRemotePairingApi.listActivePairs(own.id) }.getOrDefault(activePairs)
        activeSessions.keys.toList().forEach { sessionId ->
            runCatching {
                var session = NativeRemotePairingApi.status(sessionId)
                val state = session["state"]?.jsonPrimitive?.content
                if (state == "awaiting_proofs" && ephemeralKeys.containsKey(sessionId) && submittedProofs[sessionId] != true) {
                    val signature = NativeRemoteSessionCrypto.signTranscript(
                        NativeRemotePairingApi.canonicalTranscript(session)
                    )
                    val result = NativeRemotePairingApi.prove(sessionId, own.id, signature)
                    submittedProofs[sessionId] = true
                    if (result["paired"]?.jsonPrimitive?.content == "true") {
                        message = "Kedua HP berhasil diverifikasi. Pairing aman sudah aktif."
                        submittedProofs.remove(sessionId)
                    }
                    session = NativeRemotePairingApi.status(sessionId)
                }
                activeSessions[sessionId] = session
                if ((session["state"]?.jsonPrimitive?.content ?: "") in listOf("expired", "revoked")) {
                    ephemeralKeys.remove(sessionId)
                    NativeRemoteEphemeralStore.remove(context, sessionId)
                    submittedProofs.remove(sessionId)
                }
                if (session["state"]?.jsonPrimitive?.content == "paired") {
                    message = "Kedua HP berhasil diverifikasi. Pairing aman sudah aktif."
                }
            }.onFailure { e ->
                if (e.message?.contains("kedaluwarsa", ignoreCase = true) == true) {
                    activeSessions.remove(sessionId)
                    ephemeralKeys.remove(sessionId)
                    NativeRemoteEphemeralStore.remove(context, sessionId)
                    submittedProofs.remove(sessionId)
                    message = "Sesi pairing kedaluwarsa. Mulai lagi dari awal."
                }
            }
        }
    }

    fun connectToPair(pair: JsonObject) {
        val own = ownDevice ?: run { errorMessage = "Perangkat ini belum terdaftar."; return }
        val pairId = pair["id"]?.jsonPrimitive?.content ?: return
        val sessionId = pair["session_id"]?.jsonPrimitive?.content.orEmpty()
        scope.launch {
            busyId = pairId
            errorMessage = null
            try {
                NativeRemoteAgentService.connect(context, own.id, pairId)
                // The service consumes the encrypted ephemeral key exactly once.
                // Remove the in-memory copy too, preventing a second tap from
                // presenting the same transcript as a fresh transport session.
                ephemeralKeys.remove(sessionId)
                connectionState = "Layanan foreground sedang menyiapkan koneksi aman…"
                message = "Koneksi dijalankan oleh agent native dan dapat bertahan saat halaman ditutup."
            } catch (e: Exception) {
                errorMessage = nativeRemoteUserError(e, "Tidak dapat memulai koneksi P2P.")
            } finally {
                busyId = null
            }
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        var ticks = 0
        while (true) {
            delay(1000)
            connectionState = NativeRemoteAgentService.connectionStatus
            ticks += 1
            if (!loading && ticks % 3 == 0) pollSessions()
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("PAIRING DUA HP", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                Text("Hubungkan perangkat", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Setelah perangkat tertaut, mulai koneksi dari kedua HP. Koneksi baru dianggap siap saat status berubah menjadi Koneksi P2P aktif.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }

            if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
            if (ownDevice == null) {
                Text("Menyiapkan identitas HP ini secara otomatis…", color = Muted, fontSize = 11.sp)
            } else {
                devices.filter { it.user_id != ownDevice?.user_id && it.state == "pending" }.forEach { target ->
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(13.dp)).padding(11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(target.device_name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text("Perangkat pasangan · menunggu pairing", color = Muted, fontSize = 9.sp)
                        }
                        Button(
                            onClick = { startPair(target) },
                            enabled = busyId == null,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                        ) { Text(if (busyId == target.id) "..." else "Hubungkan", fontSize = 10.sp) }
                    }
                }
                if (pending.isNotEmpty()) {
                    Text("PERMINTAAN MASUK", color = Violet, fontSize = 9.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                    pending.forEach { session ->
                        val id = session["id"]?.jsonPrimitive?.content.orEmpty()
                        val initiator = devices.firstOrNull {
                            it.id == session["initiator_device_id"]?.jsonPrimitive?.content
                        }?.device_name ?: "HP pasangan"
                        Row(
                            modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(13.dp)).padding(11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(initiator, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Permintaan pairing · berlaku 5 menit", color = Muted, fontSize = 9.sp)
                            }
                            Button(
                                onClick = { acceptPair(session) },
                                enabled = busyId == null && session["state"]?.jsonPrimitive?.content == "awaiting_keys",
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                            ) { Text(if (busyId == id) "..." else "Terima", fontSize = 10.sp) }
                        }
                    }
                }
            }

            if (activePairs.isNotEmpty()) {
                Text("PERANGKAT TERTAUT", color = Violet, fontSize = 9.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                activePairs.forEach { pair ->
                    val pairId = pair["id"]?.jsonPrimitive?.content.orEmpty()
                    val sessionId = pair["session_id"]?.jsonPrimitive?.content.orEmpty()
                    val peerInfo = pair["peer_device"]?.jsonObject
                    val peerName = peerInfo?.get("device_name")?.jsonPrimitive?.content ?: "HP pasangan"
                    // Fresh transport transcripts replace reuse of the original pairing key.
                    val canConnect = true
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(13.dp)).padding(11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(peerName, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text("Pairing aktif · identitas terverifikasi", color = Aqua, fontSize = 9.sp)
                        }
                        Button(
                            onClick = { connectToPair(pair) },
                            enabled = busyId == null && canConnect,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                        ) { Text(if (busyId == pairId) "..." else "Sambungkan", fontSize = 10.sp) }
                    }
                    val peerDeviceId = peerInfo?.get("id")?.jsonPrimitive?.content
                    val peerDevice = devices.firstOrNull { it.id == peerDeviceId }
                    OutlinedButton(
                        onClick = { peerDevice?.let { startPair(it) } },
                        enabled = busyId == null && peerDevice != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Buat kunci baru & pair ulang", color = Violet, fontSize = 10.sp) }
                    Text(
                        "Gunakan ini jika koneksi gagal atau jaringan berganti. HP pasangan harus menerima permintaan baru; kunci sesi baru dibuat agar nonce enkripsi tidak dipakai ulang.",
                        color = Muted, fontSize = 9.sp, lineHeight = 14.sp
                    )
                    if (!canConnect) {
                        Text("Koneksi memakai sesi aman baru. Agent Remote Access perlu aktif di kedua HP agar negosiasi selesai.", color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
                    }
                }
            }
            connectionState?.let { state ->
                val active = state.startsWith("Koneksi P2P aktif")
                Text(
                    if (active) "TERHUBUNG" else "STATUS KONEKSI",
                    color = if (active) Aqua else Violet,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(state, color = if (active) Aqua else Muted, fontSize = 10.sp, lineHeight = 15.sp)
                if (!active && state != "Agent aktif · tidak ada koneksi remote" && state != "Agent nonaktif") {
                    Text(
                        "Live Screen masih terkunci sampai koneksi P2P aktif. Periksa status ini pada kedua HP.",
                        color = Muted, fontSize = 9.sp, lineHeight = 14.sp
                    )
                }
            }
            if (NativeRemoteAgentService.isRunning && connectionState != "Agent aktif · tidak ada koneksi remote") {
                OutlinedButton(
                    onClick = {
                        NativeRemoteAgentService.disconnect(context)
                        connectionState = "Memutuskan koneksi…"
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Putuskan koneksi", color = Rose, fontSize = 10.sp) }
            }

            activeSessions.values.forEach { session ->
                val id = session["id"]?.jsonPrimitive?.content.orEmpty()
                val state = session["state"]?.jsonPrimitive?.content.orEmpty()
                val title = when (state) {
                    "awaiting_keys" -> "Menunggu kunci dari HP pasangan"
                    "awaiting_proofs" -> "Memverifikasi kedua identitas perangkat"
                    "paired" -> "Pairing berhasil · perangkat terverifikasi"
                    "expired" -> "Sesi pairing kedaluwarsa"
                    "revoked" -> "Pairing dicabut"
                    else -> "Menyiapkan sesi aman"
                }
                Text(title, color = if (state == "paired") Aqua else Muted, fontSize = 10.sp, lineHeight = 15.sp)
                if (state == "awaiting_keys" || state == "awaiting_proofs") {
                    Text("Sesi ${id.take(8)} · jangan tutup halaman sampai verifikasi selesai.", color = Muted, fontSize = 9.sp)
                }
            }

            message?.let { Text(it, color = Aqua, fontSize = 10.sp, lineHeight = 15.sp) }
            errorMessage?.let { Text(it, color = Rose, fontSize = 10.sp, lineHeight = 15.sp) }
            OutlinedButton(
                onClick = { refresh() },
                enabled = !loading && busyId == null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Perbarui status perangkat", color = Violet, fontSize = 10.sp) }
            Text(
                "Setelah status P2P aktif, buka LIVE SCREEN. Di HP yang layarnya ingin dibagikan, tekan Bagikan layar HP ini dan setujui dialog Android. Remote control memerlukan izin Accessibility serta persetujuan sesi dari pemilik HP.",
                color = Muted, fontSize = 9.sp, lineHeight = 14.sp
            )
        }
    }
}
