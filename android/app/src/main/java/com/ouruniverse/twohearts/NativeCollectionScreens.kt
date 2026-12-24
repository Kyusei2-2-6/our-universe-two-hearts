package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
private data class NativeCollectionEntry(
    val id: String,
    val type: String,
    val title: String,
    val body: String? = null,
    val created_at: String = "",
    val event_date: String? = null,
    val favorite: Boolean = false,
    val progress: Int = 0,
    val status: String = "active",
    val location: String? = null
)

@Composable
internal fun NativeCollectionScreen(
    entryType: String,
    onBack: () -> Unit,
    onCreate: () -> Unit
) {
    var entries by remember(entryType) { mutableStateOf<List<NativeCollectionEntry>>(emptyList()) }
    var loading by remember(entryType) { mutableStateOf(true) }
    var error by remember(entryType) { mutableStateOf<String?>(null) }
    var selectedId by remember(entryType) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                val universeId = NativeUniverseRepository.currentUniverseId()
                entries = DeyandaryBackend.client.from("entries").select {
                    filter {
                        eq("universe_id", universeId)
                        eq("type", entryType)
                    }
                    order("created_at", Order.DESCENDING)
                    order("id", Order.DESCENDING)
                    limit(300)
                }.decodeList<NativeCollectionEntry>()
            } catch (e: Exception) {
                error = e.message ?: "Data belum dapat dimuat."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(entryType) { refresh() }

    val title = when (entryType) {
        "letter" -> "Letters"
        "note" -> "Notes"
        else -> "Wishes"
    }
    val subtitle = when (entryType) {
        "letter" -> "Kata-kata yang ingin tetap tinggal."
        "note" -> "Hal kecil yang tidak ingin terlupa."
        else -> "Impian yang bergerak mendekat."
    }
    val accent = when (entryType) {
        "letter" -> Rose
        "note" -> Violet
        else -> Aqua
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("OUR UNIVERSE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { refresh() }, enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "Muat ulang", tint = Muted)
            }
        }

        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Panel2)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    when (entryType) { "letter" -> "💌"; "note" -> "✎"; else -> "✧" },
                    fontSize = 28.sp
                )
                Text(subtitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when (entryType) {
                        "letter" -> "Ruang surat untuk pesan panjang, cerita, dan kata-kata personal."
                        "note" -> "Papan catatan bersama untuk ide, daftar, dan rencana sehari-hari."
                        else -> "Wishlist berdua untuk hal-hal yang ingin kalian wujudkan."
                    },
                    color = Muted, fontSize = 11.sp, lineHeight = 17.sp
                )
                Button(
                    onClick = onCreate,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D)),
                    shape = RoundedCornerShape(13.dp)
                ) {
                    Text(when (entryType) { "letter" -> "Tulis surat"; "note" -> "Catatan baru"; else -> "Tambah impian" })
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(when (entryType) { "letter" -> "KOTAK SURAT"; "note" -> "PAPAN CATATAN"; else -> "DAFTAR IMPIAN" }, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("${entries.size} item", color = Muted, fontSize = 10.sp)
        }
        Spacer(Modifier.height(9.dp))

        when {
            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Violet, strokeWidth = 2.dp)
            }
            error != null -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error!!, color = Rose, fontSize = 12.sp)
                TextButton(onClick = { refresh() }) { Text("Coba lagi", color = Violet) }
            }
            entries.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when (entryType) { "letter" -> "✉"; "note" -> "▤"; else -> "♡" }, color = accent, fontSize = 42.sp)
                    Text(when (entryType) { "letter" -> "Belum ada surat"; "note" -> "Notepad masih kosong"; else -> "Belum ada impian" }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(when (entryType) { "letter" -> "Surat pertama kalian akan tersimpan di sini."; "note" -> "Simpan ide kecil agar mudah ditemukan lagi."; else -> "Mulai tulis satu hal yang ingin kalian lakukan bersama." }, color = Muted, fontSize = 11.sp)
                }
            }
            else -> Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (entryType == "note") 8.dp else 11.dp)
            ) {
                entries.forEach { entry ->
                    val expanded = selectedId == entry.id
                    when (entryType) {
                        "letter" -> Card(
                            Modifier.fillMaxWidth().clickable { selectedId = if (expanded) null else entry.id },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = Panel)
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("✉  SURAT UNTUK KALIAN", color = Rose, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text((entry.event_date ?: entry.created_at).take(10), color = Muted, fontSize = 9.sp)
                                }
                                Text(entry.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                if (expanded) Text(entry.body.orEmpty().ifBlank { "Surat ini belum memiliki isi." }, color = Color(0xFFE0DCEB), fontSize = 13.sp, lineHeight = 21.sp)
                                else Text(entry.body.orEmpty(), color = Muted, fontSize = 11.sp, maxLines = 2, lineHeight = 17.sp)
                                Text(if (expanded) "Tutup surat" else "Buka surat  →", color = Rose, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        "note" -> Card(
                            Modifier.fillMaxWidth().clickable { selectedId = if (expanded) null else entry.id },
                            shape = RoundedCornerShape(15.dp),
                            colors = CardDefaults.cardColors(containerColor = if (entry.favorite) Color(0xFF29233D) else Panel)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
                                Box(Modifier.width(4.dp).height(if (expanded) 78.dp else 48.dp).background(if (entry.favorite) Rose else Violet, RoundedCornerShape(4.dp)))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(entry.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        if (entry.favorite) Text("♥", color = Rose)
                                    }
                                    Text(entry.body.orEmpty(), color = Muted, fontSize = 11.sp, maxLines = if (expanded) Int.MAX_VALUE else 2, lineHeight = 17.sp)
                                    Text((entry.event_date ?: entry.created_at).take(10), color = Muted.copy(alpha = .7f), fontSize = 9.sp)
                                }
                            }
                        }
                        else -> Card(
                            Modifier.fillMaxWidth().clickable { selectedId = if (expanded) null else entry.id },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = Panel)
                        ) {
                            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text("${entry.progress.coerceIn(0, 100)}%", color = Aqua, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(Modifier.fillMaxWidth().height(7.dp).background(Panel2, RoundedCornerShape(8.dp))) {
                                    Box(Modifier.fillMaxWidth(entry.progress.coerceIn(0, 100) / 100f).fillMaxHeight().background(Aqua, RoundedCornerShape(8.dp)))
                                }
                                Text(
                                    when (entry.status) { "completed" -> "Tercapai"; "in_progress" -> "Sedang dijalani"; "archived" -> "Diarsipkan"; else -> "Direncanakan" },
                                    color = if (entry.status == "completed") Aqua else Muted, fontSize = 10.sp
                                )
                                if (expanded) Text(entry.body.orEmpty(), color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                Text(if (expanded) "Tutup detail" else "Lihat detail  →", color = Aqua, fontSize = 10.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}
