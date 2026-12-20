package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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

@Serializable
private data class CalendarEntry(
    val id: String,
    val title: String,
    val body: String? = null,
    val event_date: String? = null,
    val type: String = "timeline",
)

@Composable
internal fun NativeCalendarSection() {
    var events by remember { mutableStateOf<List<CalendarEntry>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var note by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun loadEvents() {
        loading = true
        errorMessage = null
        try {
            events = DeyandaryBackend.client.from("entries").select()
                .decodeList<CalendarEntry>()
                .filter { !it.event_date.isNullOrBlank() }
                .sortedBy { it.event_date }
        } catch (e: Exception) {
            errorMessage = e.message ?: "Kalender belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadEvents() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("KALENDER BERSAMA", color = Violet, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
            Text("Tanggal-tanggal penting kalian.", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Agenda tersimpan sebagai bagian dari Universe yang sama dan terlihat oleh kedua akun.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)

            OutlinedTextField(
                value = title, onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Nama agenda", color = Muted) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet)
            )
            OutlinedTextField(
                value = date, onValueChange = { date = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Tanggal (YYYY-MM-DD)", color = Muted) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet)
            )
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 3,
                label = { Text("Catatan (opsional)", color = Muted) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet)
            )
            Button(
                enabled = !saving && title.isNotBlank() && runCatching { java.time.LocalDate.parse(date) }.isSuccess,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D)),
                onClick = {
                    scope.launch {
                        saving = true
                        errorMessage = null
                        infoMessage = null
                        try {
                            val userId = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
                            val universeId = NativeUniverseRepository.currentUniverseId()
                            val day = java.time.LocalDate.parse(date)
                            DeyandaryBackend.client.from("entries").insert(buildJsonObject {
                                put("universe_id", universeId)
                                put("type", "timeline")
                                put("title", title.trim())
                                if (note.isNotBlank()) put("body", note.trim())
                                put("event_date", day.atTime(12, 0).atZone(java.time.ZoneId.of("Asia/Jakarta")).toInstant().toString())
                                put("created_by", userId)
                                put("updated_by", userId)
                            })
                            title = ""
                            note = ""
                            infoMessage = "Agenda tersimpan di kalender bersama."
                            loadEvents()
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Agenda belum berhasil disimpan."
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (saving) "Menyimpan..." else "Tambah agenda") }

            errorMessage?.let { Text(it, color = Rose, fontSize = 11.sp) }
            infoMessage?.let { Text(it, color = Aqua, fontSize = 11.sp) }
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Agenda kalian", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { scope.launch { loadEvents() } }, enabled = !loading) { Text("Muat ulang", color = Violet, fontSize = 10.sp) }
            }
            when {
                loading -> CircularProgressIndicator(color = Violet, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                events.isEmpty() -> Text("Belum ada agenda bertanggal. Tambahkan tanggal penting pertama kalian.", color = Muted, fontSize = 11.sp)
                else -> events.forEach { event ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        Column(Modifier.width(78.dp)) {
                            Text(event.event_date.orEmpty().take(10), color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(event.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            event.body?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, fontSize = 10.sp) }
                        }
                    }
                    HorizontalDivider(color = Line.copy(alpha = .5f))
                }
            }
        }
    }
}
