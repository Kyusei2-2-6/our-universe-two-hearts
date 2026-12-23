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
internal fun NativeUniverseScreen(onGame: (Game) -> Unit, onCalendar: () -> Unit, onCollection: (String) -> Unit, onCreateType: (String) -> Unit, onMusic: () -> Unit, onDailyQuestion: () -> Unit, onSecretRoom: () -> Unit, onCoupleConnect: () -> Unit, onOurBond: () -> Unit, onHeartbeat: () -> Unit, onCosmicScanner: () -> Unit, onPhoneLink: () -> Unit, onLocation: () -> Unit, onTimeline: () -> Unit, onTimeCapsules: () -> Unit, onSkyTonight: () -> Unit, onPlanets: () -> Unit) {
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
            UniverseFeatureCatalog(onGame = onGame, onCalendar = onCalendar, onCollection = onCollection, onCreateType = onCreateType, onMusic = onMusic, onDailyQuestion = onDailyQuestion, onSecretRoom = onSecretRoom, onCoupleConnect = onCoupleConnect, onOurBond = onOurBond, onHeartbeat = onHeartbeat, onCosmicScanner = onCosmicScanner, onPhoneLink = onPhoneLink, onLocation = onLocation, onTimeline = onTimeline, onTimeCapsules = onTimeCapsules, onSkyTonight = onSkyTonight, onPlanets = onPlanets)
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
private fun UniverseFeatureCatalog(onGame: (Game) -> Unit, onCalendar: () -> Unit, onCollection: (String) -> Unit, onCreateType: (String) -> Unit, onMusic: () -> Unit, onDailyQuestion: () -> Unit, onSecretRoom: () -> Unit, onCoupleConnect: () -> Unit, onOurBond: () -> Unit, onHeartbeat: () -> Unit, onCosmicScanner: () -> Unit, onPhoneLink: () -> Unit, onLocation: () -> Unit, onTimeline: () -> Unit, onTimeCapsules: () -> Unit, onSkyTonight: () -> Unit, onPlanets: () -> Unit) {
    data class Feature(val title: String, val emoji: String, val description: String, val available: Boolean = false, val gameId: String? = null, val calendar: Boolean = false)
    data class Room(val title: String, val subtitle: String, val features: List<Feature>)

    val rooms = listOf(
        Room("Kenangan", "Foto, cerita, dan hal-hal yang ingin kalian simpan.", listOf(
            Feature("Memories", "📸", "Momen dan kenangan bersama"),
            Feature("Gallery", "🖼️", "Kumpulan foto kalian"),
            Feature("Letters", "💌", "Surat untuk satu sama lain"),
            Feature("Notes", "📝", "Catatan pribadi bersama"),
            Feature("Wishes", "✨", "Harapan dan rencana kalian"),
            Feature("Timeline", "🗓️", "Perjalanan hubungan", true),
            Feature("Time Capsules", "⏳", "Pesan untuk masa depan")
        )),
        Room("Keseharian", "Ruang untuk rutinitas kecil dan rencana bersama.", listOf(
            Feature("Calendar", "📅", "Agenda dan tanggal penting", true, calendar = true),
            Feature("Music", "🎧", "Soundtrack Universe"),
            Feature("Location", "📍", "Tempat penting kalian"),
            Feature("Sky Tonight", "🌙", "Langit malam")
        )),
        Room("Komunikasi", "Tetap dekat lewat pesan, pertanyaan, dan ruang privat.", listOf(
            Feature("Daily Question", "❔", "Pertanyaan harian"),
            Feature("Secret Room", "🔐", "Ruang rahasia berdua"),
            Feature("Couple Connect", "💞", "Sinyal dan pesan singkat"),
            Feature("Heartbeat", "💗", "Suasana hati dan detak berdua", true)
        )),
        Room("Arcade", "Main bersama, bergantian, dan uji keberuntungan.", listOf(
            Feature("Turn Base", "🌌", "Strategi kartu berdua", true, "turnbase"),
            Feature("Bomb Roulette", "💣", "Uji keberuntungan", true, "roulette"),
            Feature("Snakes & Ladders", "🐍", "Balapan menuju garis akhir", true, "snakes")
        )),
        Room("Tools & Universe", "Pengelolaan ruang dan alat pendamping kalian.", listOf(
            Feature("Our Bond", "💗", "Statistik perjalanan kalian", true),
            Feature("Phone Link", "📱", "Pusat koneksi dua HP", true),
            Feature("Planets", "🪐", "Ruang tematik kalian", true),
            Feature("Cosmic Scanner", "🔭", "Jelajahi semesta"),
            Feature("Files", "📁", "Berkas Universe"),
            Feature("Search", "🔎", "Cari isi Universe"),
            Feature("Memory Replay", "🎞️", "Putar ulang kenangan"),
            Feature("Studio", "🎨", "Ruang kreasi"),
            Feature("Settings", "⚙️", "Pengaturan ruang"),
            Feature("About Us", "🤍", "Tentang Deyandary")
        ))
    )

    var selected by remember { mutableStateOf<Feature?>(null) }

    fun openFeature(feature: Feature) {
        when {
            feature.gameId != null -> games.firstOrNull { it.id == feature.gameId }?.let(onGame)
            feature.title == "Timeline" -> onTimeline()
            feature.title == "Time Capsules" -> onTimeCapsules()
            feature.title == "Sky Tonight" -> onSkyTonight()
            feature.title == "Planets" -> onPlanets()
            feature.calendar -> onCalendar()
            feature.title == "Memories" -> onCollection("memory")
            feature.title == "Gallery" -> onCollection("gallery")
            feature.title == "Letters" -> onCollection("letter")
            feature.title == "Notes" -> onCollection("note")
            feature.title == "Wishes" -> onCollection("wish")
            feature.title == "Music" -> onMusic()
            feature.title == "Daily Question" -> onDailyQuestion()
            feature.title == "Secret Room" -> onSecretRoom()
            feature.title == "Couple Connect" -> onCoupleConnect()
            feature.title == "Our Bond" -> onOurBond()
            feature.title == "Heartbeat" -> onHeartbeat()
            feature.title == "Cosmic Scanner" -> onCosmicScanner()
            feature.title == "Phone Link" -> onPhoneLink()
            feature.title == "Location" -> onLocation()
            else -> selected = feature
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("YOUR UNIVERSE", color = Violet, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
            Text("Ruang kalian", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("Semua hal punya ruangnya sendiri. Pilih kategori, lalu buka ruang yang ingin kalian kunjungi.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
        }

        rooms.forEach { room ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(room.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(room.subtitle, color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                }
                room.features.chunked(3).forEach { rowFeatures ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        rowFeatures.forEach { feature ->
                            Card(
                                modifier = Modifier.weight(1f).height(112.dp),
                                shape = RoundedCornerShape(17.dp),
                                colors = CardDefaults.cardColors(containerColor = Panel),
                                onClick = { openFeature(feature) }
                            ) {
                                Column(
                                    Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Box(Modifier.size(42.dp).background(Panel2, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                        Text(feature.emoji, fontSize = 23.sp)
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    Text(feature.title, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    if (!feature.available) Text("Segera hadir", color = Muted, fontSize = 8.sp)
                                }
                            }
                        }
                        repeat(3 - rowFeatures.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    selected?.let { feature ->
        AlertDialog(
            onDismissRequest = { selected = null },
            containerColor = Panel2,
            title = { Text(feature.title, color = Color.White) },
            text = { Text("Ruang ini sudah masuk dalam peta Universe, tetapi halaman native-nya belum selesai dimigrasikan. Tombol ini tidak akan diarahkan ke halaman kosong atau berpura-pura fiturnya sudah aktif.", color = Muted) },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Mengerti", color = Violet) } }
        )
    }
}
