package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.*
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CalendarZone = ZoneId.of("Asia/Jakarta")
private val CalendarDisplayFormat = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm")

@Serializable
private data class CalendarEntry(
    val id: String,
    val owner_id: String,
    val title: String,
    val notes: String? = null,
    val location: String? = null,
    val start_at: String,
    val end_at: String? = null,
    val all_day: Boolean = false,
    val color: String = "rose",
    val event_type: String = "personal",
    val countdown_enabled: Boolean = false,
    val timeline_enabled: Boolean = false
)

@Composable
internal fun NativeCalendarSection() {
    var events by remember { mutableStateOf<List<CalendarEntry>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf("09:00") }
    var note by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var eventType by remember { mutableStateOf("personal") }
    var allDay by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(false) }
    var addToTimeline by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun loadEvents() {
        loading = true
        errorMessage = null
        try {
            val universeId = NativeUniverseRepository.currentUniverseId()
            events = DeyandaryBackend.client.from("couple_calendar_events")
                .select {
                    filter { eq("universe_id", universeId) }
                    order("start_at", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                    limit(300)
                }
                .decodeList<CalendarEntry>()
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
            Text("Atur waktu kalian.", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Agenda disimpan di couple_calendar_events, mengikuti skema dan izin akses Universe yang digunakan aplikasi web.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)

            CalendarField(title, { title = it }, "Nama agenda")
            CalendarField(date, { date = it }, "Tanggal (YYYY-MM-DD)")
            if (!allDay) CalendarField(time, { time = it }, "Waktu mulai (HH:mm)")
            CalendarField(location, { location = it }, "Lokasi (opsional)")
            CalendarField(note, { note = it }, "Catatan (opsional)", minLines = 2)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allDay, onCheckedChange = { allDay = it })
                Text("Seharian", color = Color.White, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = eventType == "meetup", onCheckedChange = {
                    eventType = if (it) "meetup" else "personal"
                    if (!it) countdown = false
                })
                Text("Jadwal ketemuan", color = Color.White, fontSize = 12.sp)
            }
            if (eventType == "meetup") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = countdown, onCheckedChange = { countdown = it })
                    Text("Aktifkan countdown ketemuan", color = Color.White, fontSize = 12.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = addToTimeline, onCheckedChange = { addToTimeline = it })
                Text("Masukkan juga ke Love Timeline", color = Color.White, fontSize = 12.sp)
            }

            Button(
                enabled = !saving && title.isNotBlank() && runCatching {
                    LocalDate.parse(date)
                    if (!allDay) java.time.LocalTime.parse(time)
                }.isSuccess,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D)),
                onClick = {
                    scope.launch {
                        saving = true
                        errorMessage = null
                        infoMessage = null
                        try {
                            val universeId = NativeUniverseRepository.currentUniverseId()
                            val localStart = if (allDay) LocalDate.parse(date).atStartOfDay()
                                else LocalDateTime.of(LocalDate.parse(date), java.time.LocalTime.parse(time))
                            val startAt = localStart.atZone(CalendarZone).toInstant().toString()
                            DeyandaryBackend.client.postgrest.rpc(
                                "save_couple_calendar_event_v470",
                                parameters = buildJsonObject {
                                    put("p_event_id", JsonNull)
                                    put("p_universe_id", universeId)
                                    put("p_title", title.trim())
                                    put("p_notes", note.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
                                    put("p_location", location.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
                                    put("p_start_at", startAt)
                                    put("p_end_at", JsonNull)
                                    put("p_all_day", allDay)
                                    put("p_color", "violet")
                                    put("p_event_type", eventType)
                                    put("p_countdown_enabled", countdown)
                                    put("p_timeline_enabled", addToTimeline)
                                }
                            )
                            title = ""
                            note = ""
                            location = ""
                            countdown = false
                            addToTimeline = false
                            infoMessage = "Agenda berhasil disimpan ke kalender bersama."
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Agenda kalian", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { scope.launch { loadEvents() } }, enabled = !loading) {
                    Text("Muat ulang", color = Violet, fontSize = 10.sp)
                }
            }
            when {
                loading -> CircularProgressIndicator(color = Violet, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                events.isEmpty() -> Text("Belum ada agenda. Tambahkan tanggal penting pertama kalian.", color = Muted, fontSize = 11.sp)
                else -> events.forEach { event ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val start = runCatching { java.time.Instant.parse(event.start_at).atZone(CalendarZone).format(CalendarDisplayFormat) }
                            .getOrElse { event.start_at.take(16) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(start, color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            if (event.event_type == "meetup") Text(if (event.countdown_enabled) "♡ COUNTDOWN" else "♡ MEETUP", color = Rose, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(event.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        event.location?.takeIf { it.isNotBlank() }?.let { Text("📍 $it", color = Muted, fontSize = 10.sp) }
                        event.notes?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, fontSize = 10.sp) }
                        if (event.timeline_enabled) Text("Muncul juga di Love Timeline", color = Violet, fontSize = 9.sp)
                    }
                    HorizontalDivider(color = Line.copy(alpha = .5f))
                }
            }
        }
    }
}

@Composable
private fun CalendarField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    minLines: Int = 1
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = Muted, fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = minLines == 1,
        minLines = minLines,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = Violet,
            unfocusedBorderColor = Line,
            cursorColor = Violet
        )
    )
}
