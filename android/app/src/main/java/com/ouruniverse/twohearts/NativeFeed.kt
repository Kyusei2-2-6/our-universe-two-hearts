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
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.Serializable

@Serializable
private data class NativeFeedEntry(
    val id: String,
    val type: String,
    val title: String,
    val body: String? = null,
    val event_date: String? = null,
    val location: String? = null,
    val mood: String? = null,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val created_at: String = "",
    val unlock_at: String? = null
)

private object NativeFeedRepository {
    suspend fun recentEntries(): List<NativeFeedEntry> {
        val rows = DeyandaryBackend.client.from("entries").select().decodeList<NativeFeedEntry>()
        return rows
            .filter { it.unlock_at == null || it.unlock_at <= java.time.Instant.now().toString() }
            .sortedByDescending { it.event_date ?: it.created_at }
    }
}

@Composable
internal fun NativeFeedSection() {
    var entries by remember { mutableStateOf<List<NativeFeedEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        loading = true
        error = null
        try {
            entries = NativeFeedRepository.recentEntries()
        } catch (e: Exception) {
            error = e.message ?: "Kenangan belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        when {
            loading -> Text("Memuat kenangan kalian...", color = Muted, fontSize = 11.sp)
            error != null -> {
                Text(error!!, color = Rose, fontSize = 11.sp)
                TextButton(onClick = { kotlinx.coroutines.MainScope().launch { load() } }) {
                    Text("Coba lagi", color = Violet)
                }
            }
            entries.isEmpty() -> Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Belum ada kenangan tersimpan", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Momen yang kalian buat akan muncul di sini.", color = Muted, fontSize = 11.sp)
                }
            }
            else -> entries.forEach { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(entry.type.replaceFirstChar { it.uppercase() }, color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Text((entry.event_date ?: entry.created_at).take(10), color = Muted, fontSize = 9.sp)
                        }
                        Text(entry.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        entry.body?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                        val metadata = listOfNotNull(entry.location, entry.mood).filter { it.isNotBlank() }
                        if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "), color = Aqua, fontSize = 10.sp)
                        if (entry.tags.isNotEmpty()) Text(entry.tags.joinToString("  ") { "#$it" }, color = Muted, fontSize = 10.sp)
                        if (entry.favorite) Text("♥  Favorite memory", color = Rose, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}
