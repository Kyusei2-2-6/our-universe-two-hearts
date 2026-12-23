package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.YearMonth
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
private data class StatsEntry(
    val type: String? = null, val created_by: String? = null,
    val created_at: String? = null, val event_date: String? = null,
    val favorite: Boolean = false
)
@Serializable
private data class StatsAttachment(val kind: String? = null)
@Serializable
private data class StatsPlanet(val created_by: String? = null, val created_at: String? = null)
@Serializable
private data class StatsCalendar(
    val event_type: String? = null, val start_at: String? = null,
    val timeline_enabled: Boolean = false, val owner_id: String? = null
)
@Serializable
private data class StatsTimeline(val moment_at: String? = null, val owner_id: String? = null)
@Serializable
private data class StatsPulse(
    val pulse_type: String? = null, val sender_id: String? = null, val created_at: String? = null
)
@Serializable
private data class StatsMessage(
    val sender_id: String? = null, val created_at: String? = null, val metadata: JsonObject? = null
)
@Serializable
private data class StatsComment(val user_id: String? = null, val created_at: String? = null)

private data class RelationshipStats(
    val stories: Int = 0, val photos: Int = 0, val videos: Int = 0, val audio: Int = 0,
    val planets: Int = 0, val timeline: Int = 0, val meetups: Int = 0,
    val futureMeetups: Int = 0, val pulses: Int = 0, val messages: Int = 0,
    val comments: Int = 0, val favorites: Int = 0, val mine: Int = 0,
    val partner: Int = 0, val monthly: List<Pair<String, Int>> = emptyList()
) {
    val totalContribution get() = (mine + partner).coerceAtLeast(1)
}

private object NativeRelationshipStatsRepository {
    suspend fun load(universeId: String, userId: String): RelationshipStats {
        val client = DeyandaryBackend.client
        val entries = client.from("entries").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsEntry>()
        val attachments = client.from("attachments").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsAttachment>()
        val planets = client.from("planets").select { filter { eq("universe_id", universeId) }; limit(1000) }.decodeList<StatsPlanet>()
        val calendar = client.from("couple_calendar_events").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsCalendar>()
        val timeline = client.from("love_timeline_moments").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsTimeline>()
        val pulses = client.from("bond_pulses").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsPulse>()
        val rawMessages = client.from("couple_messages").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsMessage>()
        val comments = client.from("comments").select { filter { eq("universe_id", universeId) }; limit(2000) }.decodeList<StatsComment>()

        val messages = rawMessages.filterNot {
            it.metadata?.get("game")?.jsonPrimitive?.contentOrNull == "snakes" ||
                it.metadata?.get("feature")?.jsonPrimitive?.contentOrNull == "qotd"
        }
        val now = Instant.now()
        val futureMeetups = calendar.count { it.event_type == "meetup" && parseInstant(it.start_at)?.isAfter(now) == true }
        val contributionOwners = buildList {
            entries.forEach { add(it.created_by) }
            planets.forEach { add(it.created_by) }
            calendar.forEach { add(it.owner_id) }
            timeline.forEach { add(it.owner_id) }
            pulses.forEach { add(it.sender_id) }
            messages.forEach { add(it.sender_id) }
            comments.forEach { add(it.user_id) }
        }
        val moments = buildList {
            entries.forEach { add(it.event_date ?: it.created_at) }
            calendar.forEach { add(it.start_at) }
            timeline.forEach { add(it.moment_at) }
            pulses.forEach { add(it.created_at) }
            messages.forEach { add(it.created_at) }
            comments.forEach { add(it.created_at) }
            planets.forEach { add(it.created_at) }
        }
        val monthNow = YearMonth.now()
        val monthLabels = (5 downTo 0).map { offset ->
            val month = monthNow.minusMonths(offset.toLong())
            val label = month.format(DateTimeFormatter.ofPattern("MMM", java.util.Locale("id", "ID")))
            label to moments.count { value -> parseInstant(value)?.atZone(ZoneId.systemDefault())?.let { YearMonth.from(it) == month } == true }
        }
        return RelationshipStats(
            stories = entries.size,
            photos = attachments.count { it.kind == "image" },
            videos = attachments.count { it.kind == "video" },
            audio = attachments.count { it.kind == "audio" },
            planets = planets.size,
            timeline = timeline.size + calendar.count { it.timeline_enabled },
            meetups = calendar.count { it.event_type == "meetup" },
            futureMeetups = futureMeetups,
            pulses = pulses.size,
            messages = messages.size,
            comments = comments.size,
            favorites = entries.count { it.favorite },
            mine = contributionOwners.count { it == userId },
            partner = contributionOwners.count { it != null && it != userId },
            monthly = monthLabels
        )
    }

    private fun parseInstant(value: String?): Instant? =
        value?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

@Composable
internal fun NativeRelationshipStatsSection(universeId: String, userId: String) {
    var stats by remember(universeId) { mutableStateOf<RelationshipStats?>(null) }
    var loading by remember(universeId) { mutableStateOf(true) }
    var error by remember(universeId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try { stats = NativeRelationshipStatsRepository.load(universeId, userId) }
        catch (e: Exception) { error = e.message ?: "Statistik belum dapat dimuat." }
        finally { loading = false }
    }
    LaunchedEffect(universeId, userId) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("RELATIONSHIP STATS", color = Violet, fontSize = 10.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
            Text("Jejak semesta kalian", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("Dihitung dari item yang tersimpan di Universe privat.", color = Muted, fontSize = 10.sp)
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet, trackColor = Panel2)
            error != null -> {
                Text("Statistik belum dapat dimuat. Periksa koneksi dan akses tabel, lalu coba lagi.", color = Rose, fontSize = 10.sp)
                TextButton(onClick = { scope.launch { refresh() } }) { Text("Coba lagi", color = Violet) }
            }
            stats != null -> {
                val value = stats!!
                val cards = listOf(
                    Triple("✦", value.stories.toString(), "Cerita tersimpan"),
                    Triple("▧", value.photos.toString(), "Foto bersama"),
                    Triple("◉", value.planets.toString(), "Planet dibuat"),
                    Triple("⌁", value.timeline.toString(), "Momen timeline"),
                    Triple("♡", value.meetups.toString(), "Jadwal ketemuan"),
                    Triple("♢", value.pulses.toString(), "Heartbeat terkirim"),
                    Triple("✉", value.messages.toString(), "Pesan pasangan"),
                    Triple("∞", value.favorites.toString(), "Cerita favorit")
                )
                cards.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        pair.forEach { (icon, number, label) ->
                            Card(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(icon, color = Violet, fontSize = 17.sp)
                                    Text(number, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text(label, color = Muted, fontSize = 9.sp)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("KONTRIBUSI BERDUA", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text("Kamu  ${value.mine} item", color = Color.White, fontSize = 11.sp)
                        Box(Modifier.fillMaxWidth().height(7.dp).background(Panel2, RoundedCornerShape(8.dp))) {
                            Box(Modifier.fillMaxWidth(value.mine.toFloat() / value.totalContribution).fillMaxHeight().background(Violet, RoundedCornerShape(8.dp)))
                        }
                        Text("Pasangan  ${value.partner} item", color = Color.White, fontSize = 11.sp)
                        Box(Modifier.fillMaxWidth().height(7.dp).background(Panel2, RoundedCornerShape(8.dp))) {
                            Box(Modifier.fillMaxWidth(value.partner.toFloat() / value.totalContribution).fillMaxHeight().background(Rose, RoundedCornerShape(8.dp)))
                        }
                        Text("Termasuk cerita, planet, agenda, timeline, Heartbeat, pesan, dan komentar yang memiliki identitas pembuat.", color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
                    }
                }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("AKTIVITAS 6 BULAN TERAKHIR", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                        val max = value.monthly.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                        Row(Modifier.fillMaxWidth().height(94.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                            value.monthly.forEach { (label, count) ->
                                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                    Text(count.toString(), color = Muted, fontSize = 8.sp)
                                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                                        Box(Modifier.fillMaxWidth(0.62f).fillMaxHeight((count.toFloat() / max).coerceAtLeast(if (count == 0) 0f else 0.06f)).background(Violet, RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)))
                                    }
                                    Text(label, color = Muted, fontSize = 8.sp)
                                }
                            }
                        }
                        Text("${value.videos} video · ${value.audio} audio · ${value.comments} komentar · ${value.futureMeetups} agenda mendatang", color = Muted, fontSize = 9.sp)
                    }
                }
                TextButton(onClick = { scope.launch { refresh() } }, enabled = !loading) { Text("Perbarui statistik", color = Violet) }
            }
        }
    }
}
