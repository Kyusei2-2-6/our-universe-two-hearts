package com.ouruniverse.twohearts

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
private data class NativeTimeCapsuleEntry(
    val id: String,
    val universe_id: String,
    val title: String,
    val unlock_at: String,
    val created_by: String,
    val created_at: String = ""
)

@Serializable
private data class NativeTimeCapsuleSecret(
    val entry_id: String,
    val payload: kotlinx.serialization.json.JsonObject? = null
)

private object NativeTimeCapsuleRepository {
    suspend fun list(universeId: String): List<NativeTimeCapsuleEntry> =
        DeyandaryBackend.client.from("entries").select {
            filter {
                eq("universe_id", universeId)
                eq("type", "capsule")
            }
        }.decodeList<NativeTimeCapsuleEntry>()
            .sortedBy { runCatching { Instant.parse(it.unlock_at) }.getOrDefault(Instant.MAX) }

    suspend fun create(universeId: String, userId: String, title: String, unlockAt: Instant, body: String) {
        val entry = DeyandaryBackend.client.from("entries").insert(buildJsonObject {
            put("universe_id", universeId)
            put("type", "capsule")
            put("title", title.trim())
            put("unlock_at", unlockAt.toString())
            put("created_by", userId)
            put("updated_by", userId)
        }) { select() }.decodeSingle<NativeTimeCapsuleEntry>()
        try {
            DeyandaryBackend.client.from("entry_secrets").insert(buildJsonObject {
                put("entry_id", entry.id)
                put("universe_id", universeId)
                put("payload", buildJsonObject { put("body", body.trim()) })
                put("encrypted_payload", JsonNull)
                put("password_protected", false)
                put("created_by", userId)
            })
        } catch (error: Exception) {
            runCatching {
                DeyandaryBackend.client.from("entries").delete {
                    filter { eq("id", entry.id); eq("created_by", userId) }
                }
            }
            throw error
        }
    }

    suspend fun read(entryId: String): NativeTimeCapsuleSecret? =
        DeyandaryBackend.client.from("entry_secrets").select {
            filter { eq("entry_id", entryId) }
        }.decodeList<NativeTimeCapsuleSecret>().firstOrNull()

    suspend fun delete(entryId: String, userId: String) {
        DeyandaryBackend.client.from("entries").delete {
            filter { eq("id", entryId); eq("created_by", userId) }
        }
    }
}

@Composable
internal fun NativeTimeCapsulesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var capsules by remember { mutableStateOf<List<NativeTimeCapsuleEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var unlockAt by remember { mutableStateOf(LocalDateTime.now().plusDays(1).withSecond(0).withNano(0)) }
    var selected by remember { mutableStateOf<NativeTimeCapsuleEntry?>(null) }
    var openedBody by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<NativeTimeCapsuleEntry?>(null) }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }

    suspend fun refresh() {
        loading = true
        try {
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            universeId = shared.first.id
            userId = uid
            capsules = NativeTimeCapsuleRepository.list(shared.first.id)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Time Capsules belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            kotlinx.coroutines.delay(30_000)
            clock = System.currentTimeMillis()
            if (!saving && !showEditor) refresh()
        }
    }

    fun chooseDateTime() {
        val initial = unlockAt
        DatePickerDialog(context, { _, year, month, day ->
            val date = java.time.LocalDate.of(year, month + 1, day)
            TimePickerDialog(context, { _, hour, minute ->
                unlockAt = date.atTime(hour, minute)
            }, initial.hour, initial.minute, true).show()
        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    val now = Instant.ofEpochMilli(clock)
    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("A MESSAGE FOR ANOTHER DAY", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                Text("Time Capsules", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { scope.launch { refresh() } }, enabled = !loading) {
                Text("Muat ulang", color = Violet, fontSize = 10.sp)
            }
        }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⏳  UNTUK KALIAN DI MASA DEPAN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Tulis pesan hari ini. Buka bersama saat waktunya tiba.", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp)
                Text("Judul dan tanggal buka terlihat bersama. Isi pesan dilindungi kebijakan akses Supabase sampai tanggal buka.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                Button(onClick = { showEditor = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                    Text("＋  Buat kapsul waktu")
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet)
        error?.let { Text(it, color = Rose, fontSize = 11.sp) }
        if (!loading && error == null && capsules.isEmpty()) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Belum ada kapsul waktu", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Simpan surat untuk hari jadi, rencana masa depan, atau pesan yang ingin kalian baca nanti.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        capsules.forEach { capsule ->
            val unlock = runCatching { Instant.parse(capsule.unlock_at) }.getOrNull()
            val unlocked = unlock != null && !unlock.isAfter(now)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (unlocked) "✦  SUDAH TIBA WAKTUNYA" else "☾  TERSEGEL SAMPAI WAKTUNYA", color = if (unlocked) Aqua else Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text(capsule.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (unlocked) "Pesan sudah dapat dibuka." else "Dibuka dalam " + countdown(unlock!!, now), color = if (unlocked) Aqua else Muted, fontSize = 10.sp)
                    Text("Dibuat " + runCatching { Instant.parse(capsule.created_at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID"))) }.getOrDefault(""), color = Muted, fontSize = 9.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (unlocked) Button(onClick = { selected = capsule; openedBody = null }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) { Text("Buka pesan", fontSize = 10.sp) }
                        if (capsule.created_by == userId) TextButton(onClick = { deleting = capsule }) { Text("Hapus", color = Rose, fontSize = 10.sp) }
                    }
                }
            }
        }
    }

    if (showEditor) AlertDialog(
        onDismissRequest = { if (!saving) showEditor = false },
        containerColor = Panel2,
        title = { Text("Kapsul untuk masa depan", color = Color.White) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(title, { if (it.length <= 180) title = it }, label = { Text("Judul yang terlihat bersama") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(body, { if (it.length <= 12000) body = it }, label = { Text("Isi pesan rahasia") }, minLines = 4, maxLines = 7, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { chooseDateTime() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Waktu buka: " + unlockAt.format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm")))
                }
                Text("Isi tidak dapat dibaca melalui aplikasi sebelum waktu buka. Fitur kata sandi tambahan belum disertakan pada tahap ini.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && title.isNotBlank() && body.isNotBlank(), onClick = {
                val uid = userId ?: return@TextButton
                val space = universeId ?: return@TextButton
                val selectedTime = unlockAt.atZone(ZoneId.systemDefault()).toInstant()
                if (!selectedTime.isAfter(Instant.now().plusSeconds(30))) {
                    error = "Waktu membuka harus berada di masa depan."
                    return@TextButton
                }
                scope.launch {
                    saving = true
                    try {
                        NativeTimeCapsuleRepository.create(space, uid, title, selectedTime, body)
                        title = ""; body = ""; showEditor = false
                        refresh()
                    } catch (e: Exception) {
                        error = e.message ?: "Kapsul belum berhasil disimpan."
                    } finally { saving = false }
                }
            }) { Text(if (saving) "Menyimpan…" else "Segel kapsul", color = Violet) }
        },
        dismissButton = { TextButton(onClick = { showEditor = false }, enabled = !saving) { Text("Batal", color = Muted) } }
    )

    selected?.let { capsule ->
        AlertDialog(
            onDismissRequest = { selected = null; openedBody = null },
            containerColor = Panel2,
            title = { Text(capsule.title, color = Color.White) },
            text = {
                if (openedBody != null) Text(openedBody!!, color = Color.White, fontSize = 13.sp, lineHeight = 20.sp)
                else Text("Isi kapsul akan dimuat setelah kamu menekan Buka.", color = Muted, fontSize = 11.sp)
            },
            confirmButton = {
                if (openedBody == null) TextButton(onClick = {
                    scope.launch {
                        try {
                            val secret = NativeTimeCapsuleRepository.read(capsule.id)
                                ?: error("Isi belum tersedia. Pastikan waktu buka sudah tiba.")
                            openedBody = secret.payload?.get("body")?.toString()?.trim('"')
                                ?: "Kapsul ini tidak memiliki isi."
                        } catch (e: Exception) { error = e.message ?: "Kapsul belum dapat dibuka." }
                    }
                }) { Text("Buka isi", color = Violet) }
                else TextButton(onClick = { selected = null; openedBody = null }) { Text("Tutup", color = Violet) }
            },
            dismissButton = { if (openedBody == null) TextButton(onClick = { selected = null }) { Text("Batal", color = Muted) } }
        )
    }

    deleting?.let { capsule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Panel2,
            title = { Text("Hapus kapsul?", color = Color.White) },
            text = { Text("“${capsule.title}” dan isinya akan dihapus permanen.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    val uid = userId ?: return@TextButton
                    scope.launch {
                        saving = true
                        try {
                            NativeTimeCapsuleRepository.delete(capsule.id, uid)
                            capsules = capsules.filterNot { it.id == capsule.id }
                            deleting = null
                        } catch (e: Exception) { error = e.message ?: "Kapsul gagal dihapus." }
                        finally { saving = false }
                    }
                }) { Text("Hapus permanen", color = Rose) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal", color = Muted) } }
        )
    }
}

private fun countdown(unlock: Instant, now: Instant): String {
    val seconds = (unlock.epochSecond - now.epochSecond).coerceAtLeast(0)
    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3_600
    val minutes = (seconds % 3_600) / 60
    val remain = seconds % 60
    return if (days > 0) "$days hari · $hours jam · $minutes menit"
    else "%02d:%02d:%02d".format(hours, minutes, remain)
}
