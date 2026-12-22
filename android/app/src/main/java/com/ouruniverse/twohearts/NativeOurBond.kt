package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
private data class NativeRelationshipProfile(
    val universe_id: String,
    val started_on: String? = null,
    val first_met_on: String? = null,
    val anniversary_title: String = "Hari Kita",
    val connection_title: String = "Terhubung Sejak",
    val connected_on: String? = null,
    val first_chat_on: String? = null,
    val first_date_on: String? = null,
    val relationship_story: String = "",
    val updated_by: String
)

private object NativeOurBondRepository {
    suspend fun profile(universeId: String): NativeRelationshipProfile? =
        DeyandaryBackend.client.from("couple_relationship_profiles").select {
            filter { eq("universe_id", universeId) }
        }.decodeList<NativeRelationshipProfile>().firstOrNull()

    suspend fun save(profile: NativeRelationshipProfile, exists: Boolean) {
        val values = buildJsonObject {
            put("universe_id", profile.universe_id)
            put("started_on", profile.started_on?.let(::JsonPrimitive) ?: JsonNull)
            put("first_met_on", profile.first_met_on?.let(::JsonPrimitive) ?: JsonNull)
            put("anniversary_title", profile.anniversary_title)
            put("connection_title", profile.connection_title)
            put("connected_on", profile.connected_on?.let(::JsonPrimitive) ?: JsonNull)
            put("first_chat_on", profile.first_chat_on?.let(::JsonPrimitive) ?: JsonNull)
            put("first_date_on", profile.first_date_on?.let(::JsonPrimitive) ?: JsonNull)
            put("relationship_story", profile.relationship_story)
            put("updated_by", profile.updated_by)
        }
        if (exists) {
            DeyandaryBackend.client.from("couple_relationship_profiles").update(values) {
                filter { eq("universe_id", profile.universe_id) }
            }
        } else {
            DeyandaryBackend.client.from("couple_relationship_profiles").insert(values)
        }
    }
}

@Composable
internal fun NativeOurBondScreen(onBack: () -> Unit) {
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var profileExists by remember { mutableStateOf(false) }
    var connectionTitle by remember { mutableStateOf("Terhubung Sejak") }
    var connectedOn by remember { mutableStateOf("") }
    var firstMetOn by remember { mutableStateOf("") }
    var firstChatOn by remember { mutableStateOf("") }
    var firstDateOn by remember { mutableStateOf("") }
    var anniversaryTitle by remember { mutableStateOf("Hari Kita") }
    var story by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        loading = true
        errorMessage = null
        try {
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val space = NativeUniverseRepository.currentUniverseId()
            userId = uid
            universeId = space
            val saved = NativeOurBondRepository.profile(space)
            profileExists = saved != null
            connectionTitle = saved?.connection_title ?: "Terhubung Sejak"
            connectedOn = saved?.connected_on ?: saved?.started_on ?: ""
            firstMetOn = saved?.first_met_on ?: ""
            firstChatOn = saved?.first_chat_on ?: ""
            firstDateOn = saved?.first_date_on ?: ""
            anniversaryTitle = saved?.anniversary_title ?: "Hari Kita"
            story = saved?.relationship_story ?: ""
        } catch (e: Exception) {
            errorMessage = e.message ?: "Our Bond belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }
    val daysTogether = remember(connectedOn) {
        runCatching {
            val start = LocalDate.parse(connectedOn)
            ChronoUnit.DAYS.between(start, LocalDate.now()).coerceAtLeast(0)
        }.getOrNull()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("ONE PANEL · TWO HEARTS", color = Violet, fontSize = 9.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
                Text("Our Bond", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Perjalanan yang kalian bangun bersama.", color = Muted, fontSize = 11.sp)
            }
            TextButton(onClick = onBack) { Text("Kembali", color = Violet) }
        }

        when {
            loading -> CircularProgressIndicator(color = Violet, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            errorMessage != null -> {
                Text(errorMessage!!, color = Rose, fontSize = 11.sp)
                TextButton(onClick = { scope.launch { load() } }) { Text("Coba lagi", color = Violet) }
            }
            else -> {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("YOUR SHARED JOURNEY", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                        Text(if (daysTogether != null) daysTogether.toString() else "—", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold)
                        Text(if (daysTogether != null) "hari dalam satu orbit" else "Atur tanggal perjalanan kalian", color = Muted, fontSize = 11.sp)
                        HorizontalDivider(color = Line)
                        Text(anniversaryTitle, color = Rose, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (connectedOn.isBlank()) "Tanggal mulai belum diatur" else "Sejak $connectedOn", color = Muted, fontSize = 11.sp)
                    }
                }

                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Text("MILESTONES", color = Violet, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                        MilestoneLine("Pertama berkomunikasi", firstChatOn)
                        MilestoneLine("Pertama bertemu", firstMetOn)
                        MilestoneLine("Kencan pertama", firstDateOn)
                        MilestoneLine(connectionTitle, connectedOn)
                    }
                }

                if (story.isNotBlank()) {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("CERITA KALIAN", color = Violet, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                            Text(story, color = Color.White, fontSize = 12.sp, lineHeight = 19.sp)
                        }
                    }
                }

                OutlinedButton(onClick = { editing = !editing }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (editing) "Tutup pengaturan" else "Atur perjalanan", color = Violet)
                }

                if (editing) {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("TANGGAL & CERITA", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                            BondField(connectionTitle, { connectionTitle = it }, "Nama tanggal utama")
                            BondField(connectedOn, { connectedOn = it }, "Tanggal mulai (YYYY-MM-DD)")
                            BondField(firstChatOn, { firstChatOn = it }, "Pertama berkomunikasi")
                            BondField(firstMetOn, { firstMetOn = it }, "Pertama bertemu")
                            BondField(firstDateOn, { firstDateOn = it }, "Kencan pertama")
                            BondField(anniversaryTitle, { anniversaryTitle = it }, "Nama hari jadi")
                            OutlinedTextField(
                                value = story, onValueChange = { if (it.length <= 2400) story = it },
                                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                                label = { Text("Cerita hubungan kalian") },
                                shape = RoundedCornerShape(13.dp),
                                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet)
                            )
                            Text("Gunakan format tanggal YYYY-MM-DD. Tanggal pertama bertemu sebaiknya tidak setelah tanggal mulai.", color = Muted, fontSize = 10.sp)
                            Button(
                                enabled = !saving && connectionTitle.isNotBlank() && anniversaryTitle.isNotBlank() && validBondDates(connectedOn, firstMetOn, firstChatOn, firstDateOn),
                                onClick = {
                                    scope.launch {
                                        saving = true
                                        errorMessage = null
                                        infoMessage = null
                                        try {
                                            val space = universeId ?: error("Universe tidak ditemukan.")
                                            val uid = userId ?: error("Sesi akun tidak ditemukan.")
                                            val parsedStart = connectedOn.takeIf { it.isNotBlank() }
                                            val profile = NativeRelationshipProfile(
                                                universe_id = space,
                                                started_on = parsedStart,
                                                first_met_on = firstMetOn.takeIf { it.isNotBlank() },
                                                anniversary_title = anniversaryTitle.trim(),
                                                connection_title = connectionTitle.trim(),
                                                connected_on = parsedStart,
                                                first_chat_on = firstChatOn.takeIf { it.isNotBlank() },
                                                first_date_on = firstDateOn.takeIf { it.isNotBlank() },
                                                relationship_story = story.trim(),
                                                updated_by = uid
                                            )
                                            NativeOurBondRepository.save(profile, profileExists)
                                            profileExists = true
                                            editing = false
                                            infoMessage = "Perjalanan kalian berhasil disimpan."
                                            load()
                                        } catch (e: Exception) {
                                            errorMessage = e.message ?: "Perjalanan belum berhasil disimpan."
                                        } finally { saving = false }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                            ) { Text(if (saving) "Menyimpan..." else "Simpan perjalanan") }
                        }
                    }
                }
                errorMessage?.let { Text(it, color = Rose, fontSize = 11.sp) }
                infoMessage?.let { Text(it, color = Aqua, fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun MilestoneLine(label: String, date: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 11.sp)
        Text(date.ifBlank { "Belum diatur" }, color = if (date.isBlank()) Muted else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BondField(value: String, onValueChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label, color = Muted, fontSize = 11.sp) }, shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet)
    )
}

private fun validBondDates(vararg dates: String): Boolean {
    val parsed = dates.filter { it.isNotBlank() }.map { runCatching { LocalDate.parse(it) }.getOrNull() }
    if (parsed.any { it == null }) return false
    val start = dates.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val firstMet = dates.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return start == null || firstMet == null || firstMet <= start
}
