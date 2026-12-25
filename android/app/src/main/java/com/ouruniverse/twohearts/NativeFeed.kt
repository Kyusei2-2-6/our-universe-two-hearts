package com.ouruniverse.twohearts

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
private data class NativeFeedEntry(
    val id: String,
    val universe_id: String,
    val type: String,
    val title: String,
    val body: String? = null,
    val event_date: String? = null,
    val location: String? = null,
    val mood: String? = null,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val created_at: String = "",
)

@Serializable
private data class NativeFeedComment(
    val id: String,
    val entry_id: String,
    val universe_id: String,
    val user_id: String,
    val body: String,
    val created_at: String = "",
)

@Serializable
private data class NativeFeedReaction(
    val id: String,
    val entry_id: String,
    val universe_id: String,
    val user_id: String,
    val emoji: String,
)

private object NativeFeedRepository {
    suspend fun recentEntries(universeId: String): List<NativeFeedEntry> =
        DeyandaryBackend.client.from("entries").select {
            filter { eq("universe_id", universeId) }
            order("created_at", Order.DESCENDING)
            order("id", Order.DESCENDING)
            limit(300)
        }.decodeList<NativeFeedEntry>()



    suspend fun galleryPage(universeId: String, offset: Long, pageSize: Long): List<NativeFeedEntry> =
        DeyandaryBackend.client.from("entries").select {
            filter {
                eq("universe_id", universeId)
                eq("type", "gallery")
            }
            order("created_at", Order.DESCENDING)
            order("id", Order.DESCENDING)
            range(offset..(offset + pageSize - 1))
        }.decodeList<NativeFeedEntry>()

    suspend fun comments(universeId: String): List<NativeFeedComment> =
        DeyandaryBackend.client.from("comments").select {
            filter { eq("universe_id", universeId) }
            order("created_at", Order.ASCENDING)
            limit(1000)
        }.decodeList<NativeFeedComment>()

    suspend fun reactions(universeId: String): List<NativeFeedReaction> =
        DeyandaryBackend.client.from("reactions").select {
            filter { eq("universe_id", universeId) }
            limit(2000)
        }.decodeList<NativeFeedReaction>()

    suspend fun addComment(entry: NativeFeedEntry, userId: String, body: String) {
        DeyandaryBackend.client.from("comments").insert(buildJsonObject {
            put("universe_id", entry.universe_id)
            put("entry_id", entry.id)
            put("user_id", userId)
            put("body", body.trim())
        })
    }

    suspend fun toggleHeart(entry: NativeFeedEntry, userId: String, existing: NativeFeedReaction?) {
        if (existing != null) {
            DeyandaryBackend.client.from("reactions").delete {
                filter {
                    eq("id", existing.id)
                    eq("entry_id", entry.id)
                    eq("user_id", userId)
                }
            }
        } else {
            DeyandaryBackend.client.from("reactions").insert(buildJsonObject {
                put("universe_id", entry.universe_id)
                put("entry_id", entry.id)
                put("user_id", userId)
                put("emoji", "❤️")
            })
        }
    }
}

@Composable
internal fun NativeFeedSection(entryType: String? = null) {
    var entries by remember { mutableStateOf<List<NativeFeedEntry>>(emptyList()) }
    var comments by remember { mutableStateOf<List<NativeFeedComment>>(emptyList()) }
    var reactions by remember { mutableStateOf<List<NativeFeedReaction>>(emptyList()) }
    var attachments by remember { mutableStateOf<List<NativeFeedAttachment>>(emptyList()) }
    var currentUserId by remember { mutableStateOf<String?>(null) }
    var currentUniverseId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var expandedEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedGalleryEntryId by remember { mutableStateOf<String?>(null) }
    var galleryHasMore by remember { mutableStateOf(false) }
    var loadingMoreGallery by remember { mutableStateOf(false) }
    var commentDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var busyEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        loading = true
        error = null
        try {
            currentUserId = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val universeId = NativeUniverseRepository.getMyUniverse()?.first?.id
                ?: error("Universe aktif tidak ditemukan.")
            currentUniverseId = universeId
            if (entryType == "gallery") {
                val firstPage = NativeFeedRepository.galleryPage(universeId, offset = 0, pageSize = 18)
                entries = firstPage
                galleryHasMore = firstPage.size == 18
            } else {
                entries = NativeFeedRepository.recentEntries(universeId)
            }
            if (entryType != "gallery") {
                comments = NativeFeedRepository.comments(universeId)
                reactions = NativeFeedRepository.reactions(universeId)
            }
            attachments = NativeAttachmentsRepository.forFeed(universeId)
        } catch (e: Exception) {
            error = e.message ?: "Kenangan belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        load()
        val activeUniverseId = currentUniverseId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("universe-feed-live-$activeUniverseId")
        val tables = listOf("entries", "comments", "reactions", "attachments")
        try {
            tables.forEach { table ->
                launch {
                    channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                        this.table = table
                    }.collect {
                        // Refresh the shared feed after any member changes a moment,
                        // comment, reaction, or attachment. RLS still scopes all reads.
                        try {
                            if (entryType == "gallery") {
                                val firstPage = NativeFeedRepository.galleryPage(activeUniverseId, offset = 0, pageSize = 18)
                                entries = firstPage
                                galleryHasMore = firstPage.size == 18
                                selectedGalleryEntryId = null
                            } else {
                                entries = NativeFeedRepository.recentEntries(activeUniverseId)
                            }
                            if (entryType != "gallery") {
                                comments = NativeFeedRepository.comments(activeUniverseId)
                                reactions = NativeFeedRepository.reactions(activeUniverseId)
                            }
                            attachments = NativeAttachmentsRepository.forFeed(activeUniverseId)
                            error = null
                        } catch (e: Exception) {
                            error = e.message ?: "Pembaruan feed belum dapat dimuat."
                        }
                    }
                }
            }
            channel.subscribe(blockUntilSubscribed = true)
            awaitCancellation()
        } finally {
            client.realtime.removeChannel(channel)
        }
    }

    val visibleEntries = entries.filter { entryType == null || it.type == entryType }
    val galleryEntries = visibleEntries
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text(if (entryType == "gallery") "FOTO & GALERI" else if (entryType == "memory") "KENANGAN KALIAN" else "MOMEN TERBARU", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        when {
            loading -> Text("Memuat kenangan kalian...", color = Muted, fontSize = 11.sp)
            error != null -> {
                Text(error!!, color = Rose, fontSize = 11.sp)
                TextButton(onClick = { scope.launch { load() } }) {
                    Text("Coba lagi", color = Violet)
                }
            }
            visibleEntries.isEmpty() -> Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Belum ada kenangan tersimpan", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Momen yang kalian buat akan muncul di sini.", color = Muted, fontSize = 11.sp)
                }
            }
            else -> {
                if (entryType == "gallery") {
                    val selectedGalleryEntry = visibleEntries.firstOrNull { it.id == selectedGalleryEntryId }
                    if (selectedGalleryEntry != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Panel)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("FOTO DIPILIH", color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                    TextButton(onClick = { selectedGalleryEntryId = null }) { Text("Tutup", color = Muted, fontSize = 10.sp) }
                                }
                                Text(selectedGalleryEntry.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                attachments.filter { it.entry_id == selectedGalleryEntry.id && it.kind == "image" }.forEach { attachment ->
                                    NativeAttachmentImage(attachment.file_path)
                                }
                                selectedGalleryEntry.body?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                    galleryEntries.chunked(3).forEach { rowEntries ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowEntries.forEach { entry ->
                                val preview = attachments.firstOrNull { it.entry_id == entry.id && it.kind == "image" }
                                Card(
                                    modifier = Modifier.weight(1f).height(146.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = Panel),
                                    onClick = { selectedGalleryEntryId = entry.id }
                                ) {
                                    Column(Modifier.fillMaxSize()) {
                                        if (preview != null) {
                                            NativeAttachmentImage(preview.file_path, Modifier.fillMaxWidth().height(105.dp), thumbnail = true)
                                        } else {
                                            Box(Modifier.fillMaxWidth().height(105.dp).background(Panel2), contentAlignment = Alignment.Center) {
                                                Text("♡", color = Violet, fontSize = 25.sp)
                                            }
                                        }
                                        Text(entry.title, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                                    }
                                }
                            }
                            repeat(3 - rowEntries.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (galleryHasMore) {
                        TextButton(
                            enabled = !loadingMoreGallery,
                            onClick = {
                                scope.launch {
                                    loadingMoreGallery = true
                                    try {
                                        val universeId = currentUniverseId ?: error("Universe aktif tidak ditemukan.")
                                        val nextPage = NativeFeedRepository.galleryPage(
                                            universeId = universeId,
                                            offset = entries.size.toLong(),
                                            pageSize = 18
                                        )
                                        entries = entries + nextPage
                                        galleryHasMore = nextPage.size == 18
                                    } catch (e: Exception) {
                                        error = e.message ?: "Foto berikutnya belum dapat dimuat."
                                    } finally {
                                        loadingMoreGallery = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (loadingMoreGallery) "Memuat foto..." else "Muat 18 foto berikutnya",
                                color = Violet,
                                fontSize = 11.sp
                            )
                        }
                    }
                } else {
                    visibleEntries.forEach { entry ->
                val entryComments = comments.filter { it.entry_id == entry.id }
                val entryReactions = reactions.filter { it.entry_id == entry.id }
                val myHeart = entryReactions.firstOrNull { it.user_id == currentUserId && it.emoji == "❤️" }
                val entryAttachments = attachments.filter { it.entry_id == entry.id && it.kind == "image" }
                val expanded = entry.id in expandedEntryIds
                val busy = entry.id in busyEntryIds

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        entryAttachments.forEach { attachment ->
                            NativeAttachmentImage(attachment.file_path)
                        }

                        HorizontalDivider(color = Line.copy(alpha = .65f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                enabled = !busy && currentUserId != null,
                                onClick = {
                                    val userId = currentUserId ?: return@TextButton
                                    scope.launch {
                                        busyEntryIds = busyEntryIds + entry.id
                                        try {
                                            NativeFeedRepository.toggleHeart(entry, userId, myHeart)
                                            reactions = NativeFeedRepository.reactions(currentUniverseId ?: error("Universe aktif tidak ditemukan."))
                                        } catch (e: Exception) {
                                            error = e.message ?: "Reaksi belum berhasil disimpan."
                                        } finally {
                                            busyEntryIds = busyEntryIds - entry.id
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    (if (myHeart != null) "♥  " else "♡  ") + entryReactions.size,
                                    color = if (myHeart != null) Rose else Muted,
                                    fontSize = 11.sp
                                )
                            }
                            TextButton(onClick = {
                                expandedEntryIds = if (expanded) expandedEntryIds - entry.id else expandedEntryIds + entry.id
                            }) {
                                Text("Komentar · " + entryComments.size, color = Violet, fontSize = 11.sp)
                            }
                        }

                        if (expanded) {
                            entryComments.sortedBy { it.created_at }.forEach { comment ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (comment.user_id == currentUserId) "Kamu" else "Pasangan",
                                        color = Aqua,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(comment.body, color = Color.White, fontSize = 11.sp, lineHeight = 16.sp)
                                }
                            }
                            OutlinedTextField(
                                value = commentDrafts[entry.id].orEmpty(),
                                onValueChange = { value -> commentDrafts = commentDrafts + (entry.id to value) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Tulis komentar...", color = Muted, fontSize = 11.sp) },
                                shape = RoundedCornerShape(12.dp),
                                maxLines = 3,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Violet,
                                    unfocusedBorderColor = Line,
                                    cursorColor = Violet
                                )
                            )
                            Button(
                                enabled = !busy && !commentDrafts[entry.id].isNullOrBlank() && currentUserId != null,
                                onClick = {
                                    val userId = currentUserId ?: return@Button
                                    val draft = commentDrafts[entry.id].orEmpty()
                                    scope.launch {
                                        busyEntryIds = busyEntryIds + entry.id
                                        try {
                                            NativeFeedRepository.addComment(entry, userId, draft)
                                            commentDrafts = commentDrafts - entry.id
                                            comments = NativeFeedRepository.comments(currentUniverseId ?: error("Universe aktif tidak ditemukan."))
                                        } catch (e: Exception) {
                                            error = e.message ?: "Komentar belum berhasil dikirim."
                                        } finally {
                                            busyEntryIds = busyEntryIds - entry.id
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D)),
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text(if (busy) "Mengirim..." else "Kirim komentar", fontSize = 11.sp)
                            }
                        }
                    }
                }
                    }
                }
            }
        }
    }
}


@Composable
internal fun NativeAttachmentImage(path: String, modifier: Modifier = Modifier, thumbnail: Boolean = false) {
    var image by remember(path, thumbnail) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var failed by remember(path, thumbnail) { mutableStateOf(false) }

    LaunchedEffect(path, thumbnail) {
        try {
            val cached = NativeImageBitmapCache.get(path, thumbnail)
            val bitmap = cached ?: run {
                val bytes = NativeAttachmentsRepository.downloadImage(path)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = if (thumbnail) 4 else 1
                }
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                }?.also { NativeImageBitmapCache.put(path, thumbnail, it) }
            }
            image = bitmap?.asImageBitmap()
            failed = bitmap == null
        } catch (_: Exception) {
            failed = true
        }
    }

    when {
        image != null -> Image(
            bitmap = image!!,
            contentDescription = "Foto kenangan",
            modifier = modifier.fillMaxWidth().heightIn(max = 340.dp),
            contentScale = ContentScale.Crop
        )
        failed -> Text("Foto tidak dapat dimuat saat ini.", color = Muted, fontSize = 10.sp)
        else -> Text("Memuat foto...", color = Muted, fontSize = 10.sp)
    }
}
