package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
internal data class NativeUniverseMember(val universe_id: String, val user_id: String, val role: String = "member")

@Serializable
internal data class NativeUniverse(val id: String, val name: String, val invite_code: String, val invite_closed_at: String? = null)

internal object NativeUniverseRepository {
    suspend fun currentUniverseId(): String {
        val memberships = DeyandaryBackend.client.from("universe_members").select().decodeList<NativeUniverseMember>()
        return memberships.firstOrNull()?.universe_id ?: error("Hubungkan akun ke Universe terlebih dahulu.")
    }

    suspend fun getMyUniverse(): Pair<NativeUniverse, List<NativeUniverseMember>>? {
        val memberships = DeyandaryBackend.client.from("universe_members").select().decodeList<NativeUniverseMember>()
        val mine = memberships.firstOrNull() ?: return null
        val universes = DeyandaryBackend.client.from("universes").select().decodeList<NativeUniverse>()
        val universe = universes.firstOrNull { it.id == mine.universe_id }
            ?: error("Universe tidak dapat dibaca. Periksa keanggotaan dan kebijakan akses.")
        return universe to memberships.filter { it.universe_id == mine.universe_id }
    }

    suspend fun create(name: String, displayName: String, partnerEmail: String): String {
        val result = DeyandaryBackend.client.postgrest.rpc("create_universe", parameters = buildJsonObject {
            put("p_name", name.trim())
            put("p_display_name", displayName.trim())
            put("p_partner_email", partnerEmail.trim())
        })
        return Json.parseToJsonElement(result.data).jsonObject["invite_code"]?.jsonPrimitive?.content
            ?: error("Universe dibuat, tetapi kode undangan tidak diterima.")
    }

    suspend fun join(code: String, displayName: String) {
        DeyandaryBackend.client.postgrest.rpc("join_universe", parameters = buildJsonObject {
            put("p_invite_code", code.trim().uppercase())
            put("p_display_name", displayName.trim())
        })
    }
}

@Composable
internal fun NativeUniverseScreen(onGame: (Game) -> Unit) {
    var universe by remember { mutableStateOf<NativeUniverse?>(null) }
    var members by remember { mutableStateOf<List<NativeUniverseMember>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var partnerEmail by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                val result = NativeUniverseRepository.getMyUniverse()
                universe = result?.first
                members = result?.second ?: emptyList()
            } catch (error: Exception) {
                errorMessage = error.message ?: "Universe belum dapat dimuat."
            } finally { loading = false }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 20.dp, vertical = 18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("YOUR SHARED SPACE", color = Violet, fontSize = 10.sp, letterSpacing = 2.4.sp, fontWeight = FontWeight.Bold)
        Text("Our Universe", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Satu ruang pribadi untuk dua akun kalian.", color = Muted, fontSize = 12.sp)

        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Violet, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Memeriksa Universe...", color = Muted, modifier = Modifier.padding(start = 10.dp))
            }
        } else if (universe != null) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("UNIVERSE KALIAN", color = Violet, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
                    Text(universe!!.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("${members.size} dari 2 anggota sudah terhubung", color = Muted, fontSize = 12.sp)
                    Text(if (members.size == 2) "Kalian sudah berada dalam satu Universe." else "Menunggu akun pasangan bergabung.", color = if (members.size == 2) Aqua else Rose, fontSize = 12.sp)
                    if (members.size < 2 && members.firstOrNull()?.role == "owner") {
                        Text("KODE UNDANGAN", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                        Text(universe!!.invite_code, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Text("Bagikan kode ini secara pribadi kepada pasangan yang emailnya sudah didaftarkan.", color = Muted, fontSize = 11.sp)
                    }
                }
            }
            Button(onClick = { refresh() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) { Text("Perbarui status") }
            NativeCalendarSection()
            Text("Game Zone", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            games.forEach { game -> TextButton(onClick = { onGame(game) }) { Text("${game.emoji}  ${game.name}  →", color = game.accent) } }
            UniverseFeatureCatalog()
        } else {
            Text("Belum ada Universe yang terhubung ke akun ini.", color = Muted, fontSize = 12.sp)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("BUAT UNIVERSE", color = Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    UniverseField(name, { name = it }, "Nama Universe")
                    UniverseField(displayName, { displayName = it }, "Nama tampilan kamu")
                    UniverseField(partnerEmail, { partnerEmail = it }, "Email akun pasangan")
                    Text("Pembuatan hanya berhasil untuk email penjaga pertama dan email pasangan yang sudah terdaftar pada konfigurasi instalasi.", color = Muted, fontSize = 10.sp)
                    Button(onClick = {
                        scope.launch {
                            busy = true; errorMessage = null; infoMessage = null
                            try {
                                val code = NativeUniverseRepository.create(name, displayName, partnerEmail)
                                infoMessage = "Universe berhasil dibuat. Kode undangan: $code"
                                refresh()
                            } catch (error: Exception) { errorMessage = error.message ?: "Universe gagal dibuat." }
                            finally { busy = false }
                        }
                    }, enabled = !busy && name.isNotBlank() && displayName.isNotBlank() && partnerEmail.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                        Text(if (busy) "Memproses..." else "Buat Universe")
                    }
                }
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("GABUNG KE UNIVERSE", color = Rose, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    UniverseField(displayName, { displayName = it }, "Nama tampilan kamu")
                    UniverseField(inviteCode, { inviteCode = it.uppercase() }, "Kode undangan")
                    Button(onClick = {
                        scope.launch {
                            busy = true; errorMessage = null; infoMessage = null
                            try {
                                NativeUniverseRepository.join(inviteCode, displayName)
                                infoMessage = "Berhasil bergabung. Universe kalian sedang dimuat."
                                refresh()
                            } catch (error: Exception) { errorMessage = error.message ?: "Belum berhasil bergabung." }
                            finally { busy = false }
                        }
                    }, enabled = !busy && inviteCode.isNotBlank() && displayName.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                        Text(if (busy) "Memproses..." else "Gabung")
                    }
                }
            }
        }
        errorMessage?.let { Text(it, color = Rose, fontSize = 11.sp) }
        infoMessage?.let { Text(it, color = Aqua, fontSize = 11.sp) }
    }
}

@Composable
private fun UniverseField(value: String, onValueChange: (String) -> Unit, label: String) {
    OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label, color = Muted, fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet))
}


@Composable
private fun UniverseFeatureCatalog() {
    data class Feature(val group: String, val title: String, val detail: String, val status: String)
    val features = listOf(
        Feature("PERSONAL SPACE", "Planets", "Ruang tematik yang dapat dibuat dan diatur sesuai kebutuhan kalian.", "Belum dimigrasikan"),
        Feature("MEMORIES & STORIES", "Kenangan dan Galeri", "Foto, momen, dan cerita bersama.", "Tersedia · Home dan Create"),
        Feature("MEMORIES & STORIES", "Surat, Catatan, dan Harapan", "Simpan pesan dan hal yang ingin diwujudkan.", "Tersedia sebagian · Create"),
        Feature("MEMORIES & STORIES", "Linimasa", "Urutan perjalanan dan tanggal penting.", "Sebagian · Kalender bersama"),
        Feature("CONNECTION", "Daily Question", "Pertanyaan harian untuk saling mengenal.", "Belum dimigrasikan"),
        Feature("CONNECTION", "Secret Room", "Ruang pesan dan kejutan privat.", "Belum dimigrasikan"),
        Feature("CONNECTION", "Couple Connect", "Sinyal, pesan singkat, dan status.", "Belum dimigrasikan"),
        Feature("CONNECTION", "Location & Map", "Lokasi dan tempat penting kalian.", "Belum dimigrasikan"),
        Feature("CONNECTION", "Our Bond & Stats", "Perjalanan dan statistik hubungan.", "Belum dimigrasikan"),
        Feature("DISCOVER", "Cosmic Scanner", "Pemindai dari versi web.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Music", "Koleksi musik bersama.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Sky Tonight", "Langit malam dan momen pengamatan.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Time Capsules", "Pesan untuk dibuka di masa depan.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Files", "Berkas yang disimpan di Universe.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Search", "Pencarian lintas isi Universe.", "Belum dimigrasikan"),
        Feature("COLLECTIONS", "Memory Replay", "Putar kembali cerita kalian.", "Belum dimigrasikan"),
        Feature("CREATION", "Studio", "Ruang kreasi dan pengelolaan konten Universe.", "Belum dimigrasikan"),
        Feature("APP", "Settings", "Preferensi akun dan pengaturan Universe.", "Sebagian · Profile"),
        Feature("APP", "About Us", "Informasi dan cerita tentang Deyandary.", "Belum dimigrasikan")
    )
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("JELAJAHI UNIVERSE", color = Violet, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
        Text("Ruang dan fitur kalian", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Daftar ini mencakup ruang yang ada di versi web. Fitur bertanda belum dimigrasikan belum bisa dibuka di aplikasi native.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
        val shown = if (expanded) features else features.filter { it.status.startsWith("Tersedia") || it.status.startsWith("Sebagian") }
        shown.groupBy { it.group }.forEach { (group, items) ->
            Text(group, color = Violet, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            items.forEach { feature ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(feature.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(feature.detail, color = Muted, fontSize = 10.sp)
                        Text(feature.status, color = if (feature.status.startsWith("Belum")) Rose else Aqua, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "Tampilkan lebih sedikit" else "Lihat semua ruang web", color = Violet)
        }
    }
}
