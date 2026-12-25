package com.ouruniverse.twohearts

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
private data class NativeCapsule(
    val id: String,
    val universe_id: String,
    val created_by: String,
    val title: String,
    val hint: String? = null,
    val unlock_at: String,
    val password_protected: Boolean = false,
    val created_at: String = ""
)

@Serializable
private data class NativeCapsuleSecret(
    val capsule_id: String,
    val universe_id: String,
    val created_by: String,
    val payload: JsonObject? = null,
    val encrypted_payload: JsonObject? = null,
    val password_protected: Boolean = false
)

private object NativeCapsuleCrypto {
    private const val ITERATIONS = 250_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun encrypt(body: String, password: String): JsonObject {
        require(password.length >= 4) { "Kata sandi minimal 4 karakter." }
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val key = derive(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val plain = buildJsonObject { put("body", body) }.toString().toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(plain)
        return buildJsonObject {
            put("version", 1)
            put("algorithm", "AES-GCM")
            put("kdf", "PBKDF2-SHA256")
            put("iterations", ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
    }

    fun decrypt(bundle: JsonObject, password: String): String {
        try {
            val iterations = bundle["iterations"]?.toString()?.toIntOrNull() ?: ITERATIONS
            require(iterations in 100_000..1_000_000)
            val salt = Base64.decode(bundle.getValue("salt").toString().trim('"'), Base64.DEFAULT)
            val iv = Base64.decode(bundle.getValue("iv").toString().trim('"'), Base64.DEFAULT)
            val data = Base64.decode(bundle.getValue("data").toString().trim('"'), Base64.DEFAULT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, derive(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
            val plain = cipher.doFinal(data).toString(StandardCharsets.UTF_8)
            return Json.parseToJsonElement(plain).jsonObject["body"]?.toString()?.trim('"').orEmpty()
        } catch (_: Exception) {
            throw IllegalArgumentException("Kata sandi tidak cocok atau isi kapsul rusak.")
        }
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

private object NativeCapsuleRepository {
    suspend fun list(universeId: String): List<NativeCapsule> =
        DeyandaryBackend.client.from("bond_capsules").select {
            filter { eq("universe_id", universeId) }
        }.decodeList<NativeCapsule>().sortedBy { runCatching { Instant.parse(it.unlock_at) }.getOrDefault(Instant.MAX) }

    suspend fun create(
        universeId: String, userId: String, title: String, hint: String?,
        unlockAt: Instant, body: String, password: String
    ) {
        val protected = password.isNotEmpty()
        val capsule = DeyandaryBackend.client.from("bond_capsules").insert(buildJsonObject {
            put("universe_id", universeId)
            put("created_by", userId)
            put("title", title.trim())
            if (hint.isNullOrBlank()) put("hint", kotlinx.serialization.json.JsonNull) else put("hint", hint.trim())
            put("unlock_at", unlockAt.toString())
            put("password_protected", protected)
        }) { select() }.decodeSingle<NativeCapsule>()

        try {
            val encrypted = if (protected) NativeCapsuleCrypto.encrypt(body, password) else null
            val payload = if (protected) null else buildJsonObject { put("body", body) }
            DeyandaryBackend.client.from("bond_capsule_secrets").insert(buildJsonObject {
                put("capsule_id", capsule.id)
                put("universe_id", universeId)
                put("created_by", userId)
                put("password_protected", protected)
                if (payload != null) put("payload", payload) else put("payload", kotlinx.serialization.json.JsonNull)
                if (encrypted != null) put("encrypted_payload", encrypted) else put("encrypted_payload", kotlinx.serialization.json.JsonNull)
            })
        } catch (error: Exception) {
            runCatching {
                DeyandaryBackend.client.from("bond_capsules").delete {
                    filter { eq("id", capsule.id); eq("created_by", userId) }
                }
            }
            throw error
        }
    }

    suspend fun readSecret(universeId: String, capsuleId: String): NativeCapsuleSecret? =
        DeyandaryBackend.client.from("bond_capsule_secrets").select {
            filter {
                eq("universe_id", universeId)
                eq("capsule_id", capsuleId)
            }
            limit(1)
        }.decodeList<NativeCapsuleSecret>().firstOrNull()

    suspend fun delete(universeId: String, capsuleId: String, userId: String) {
        DeyandaryBackend.client.from("bond_capsules").delete {
            filter {
                eq("universe_id", universeId)
                eq("id", capsuleId)
                eq("created_by", userId)
            }
        }
    }
}

@Composable
internal fun NativeSecretRoomScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var capsules by remember { mutableStateOf<List<NativeCapsule>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var unlockAt by remember { mutableStateOf(LocalDateTime.now().plusDays(1).withSecond(0).withNano(0)) }
    var selectedCapsule by remember { mutableStateOf<NativeCapsule?>(null) }
    var openedBody by remember { mutableStateOf<String?>(null) }
    var passwordDraft by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<NativeCapsule?>(null) }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }

    suspend fun refresh() {
        try {
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            universeId = shared.first.id
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            userId = uid
            capsules = NativeCapsuleRepository.list(shared.first.id)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Secret Room belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            delay(15_000)
            clock = System.currentTimeMillis()
            if (!saving && !showEditor) refresh()
        }
    }

    fun chooseUnlockDateTime() {
        val initial = unlockAt
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val date = LocalDate.of(year, month + 1, day)
                TimePickerDialog(context, { _, hour, minute ->
                    unlockAt = date.atTime(hour, minute)
                }, initial.hour, initial.minute, true).show()
            },
            initial.year, initial.monthValue - 1, initial.dayOfMonth
        ).show()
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
                Text("SEALED FOR THE RIGHT TIME", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                Text("Secret Room", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { scope.launch { loading = true; refresh() } }, enabled = !loading) {
                Text("Muat ulang", color = Violet, fontSize = 10.sp)
            }
        }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("☾  KAPSUL UNTUK MASA DEPAN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Tulis sesuatu sekarang. Biarkan waktu yang menyerahkannya.", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp)
                Text("Judul dan petunjuk terlihat bersama. Isi rahasia hanya bisa dibaca setelah waktu buka tiba.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                Button(onClick = { showEditor = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                    Text("＋  Buat kapsul rahasia")
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet)
        error?.let { Text(it, color = Rose, fontSize = 11.sp) }
        if (!loading && error == null && capsules.isEmpty()) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Secret Room masih kosong", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Buat kapsul pertama untuk hari jadi, janji, atau pesan yang baru boleh dibuka nanti.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        capsules.forEach { capsule ->
            val unlock = runCatching { Instant.parse(capsule.unlock_at) }.getOrNull()
            val unlocked = unlock != null && !unlock.isAfter(now)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, tint = if (unlocked) Aqua else Violet)
                        Spacer(Modifier.width(8.dp))
                        Text(if (unlocked) "READY TO OPEN" else "SEALED IN TIME", color = if (unlocked) Aqua else Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (capsule.password_protected) Text("🔐 Password", color = Rose, fontSize = 9.sp)
                    }
                    Text(capsule.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(capsule.hint?.takeIf { it.isNotBlank() } ?: "Tidak ada petunjuk. Hanya waktu yang tahu.", color = Muted, fontSize = 11.sp)
                    Text(
                        if (unlocked) "Sudah dapat dibuka" else "Terbuka dalam " + countdown(unlock!!, now),
                        color = if (unlocked) Aqua else Muted, fontSize = 10.sp
                    )
                    Text(
                        "Dibuat " + runCatching { Instant.parse(capsule.created_at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID"))) }.getOrDefault(""),
                        color = Muted, fontSize = 9.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (unlocked) {
                            Button(onClick = { selectedCapsule = capsule; openedBody = null; passwordDraft = "" }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                                Text("Buka isi rahasia", fontSize = 10.sp)
                            }
                        }
                        if (capsule.created_by == userId) {
                            TextButton(onClick = { deleting = capsule }, enabled = !saving) {
                                Text("Hapus", color = Rose, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { if (!saving) showEditor = false },
            containerColor = Panel2,
            title = { Text("Kapsul untuk masa depan", color = Color.White) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(title, { if (it.length <= 120) title = it }, label = { Text("Judul (terlihat bersama)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(hint, { if (it.length <= 180) hint = it }, label = { Text("Petunjuk kecil (opsional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(body, { if (it.length <= 12_000) body = it }, label = { Text("Isi rahasia") }, minLines = 4, maxLines = 7, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { chooseUnlockDateTime() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Waktu buka: " + unlockAt.format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm")))
                    }
                    OutlinedTextField(password, { if (it.length <= 120) password = it }, label = { Text("Kata sandi tambahan (opsional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Tanpa kata sandi, isi tetap dilindungi akun, RLS, dan waktu buka. Dengan kata sandi, isi juga dienkripsi AES-GCM di perangkat sebelum disimpan.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && title.isNotBlank() && body.isNotBlank() && (password.isEmpty() || password.length >= 4),
                    onClick = {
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
                                NativeCapsuleRepository.create(space, uid, title, hint, selectedTime, body, password)
                                title = ""; hint = ""; body = ""; password = ""; showEditor = false
                                refresh()
                            } catch (e: Exception) {
                                error = e.message ?: "Kapsul belum berhasil disegel."
                            } finally { saving = false }
                        }
                    }
                ) { Text(if (saving) "Menyegel…" else "Segel kapsul", color = Violet) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }, enabled = !saving) { Text("Batal", color = Muted) } }
        )
    }

    selectedCapsule?.let { capsule ->
        AlertDialog(
            onDismissRequest = { selectedCapsule = null; openedBody = null },
            containerColor = Panel2,
            title = { Text(capsule.title, color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (openedBody != null) {
                        Text(openedBody!!, color = Color.White, fontSize = 13.sp, lineHeight = 20.sp)
                    } else if (capsule.password_protected) {
                        OutlinedTextField(passwordDraft, { passwordDraft = it }, label = { Text("Kata sandi kapsul") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Kata sandi tidak dikirim ke server.", color = Muted, fontSize = 10.sp)
                    } else {
                        Text("Memuat isi kapsul…", color = Muted, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                if (openedBody == null) TextButton(onClick = {
                    scope.launch {
                        try {
                            val secret = NativeCapsuleRepository.readSecret(universeId ?: error("Universe aktif tidak ditemukan."), capsule.id) ?: error("Isi belum tersedia. Pastikan waktu buka sudah tiba.")
                            openedBody = if (secret.password_protected) {
                                NativeCapsuleCrypto.decrypt(secret.encrypted_payload ?: error("Data enkripsi tidak lengkap."), passwordDraft)
                            } else {
                                secret.payload?.get("body")?.toString()?.trim('"') ?: "Kapsul ini tidak memiliki isi."
                            }
                        } catch (e: Exception) { error = e.message ?: "Kapsul belum dapat dibuka." }
                    }
                }) { Text("Buka", color = Violet) }
                else TextButton(onClick = { selectedCapsule = null; openedBody = null }) { Text("Tutup", color = Violet) }
            },
            dismissButton = { if (openedBody == null) TextButton(onClick = { selectedCapsule = null }) { Text("Batal", color = Muted) } }
        )
    }

    deleting?.let { capsule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Panel2,
            title = { Text("Hapus kapsul?", color = Color.White) },
            text = { Text("“${capsule.title}” dan isi rahasianya akan dihapus permanen.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    val uid = userId ?: return@TextButton
                    scope.launch {
                        saving = true
                        try {
                            NativeCapsuleRepository.delete(universeId ?: error("Universe aktif tidak ditemukan."), capsule.id, uid)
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
