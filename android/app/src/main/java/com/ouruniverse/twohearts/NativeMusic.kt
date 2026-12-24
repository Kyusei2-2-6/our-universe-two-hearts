package com.ouruniverse.twohearts

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.io.File

@Serializable
internal data class NativeMusicEntry(
    val id: String,
    val universe_id: String,
    val title: String,
    val body: String? = null,
    val type: String = "music",
    val status: String = "active",
    val created_at: String = ""
)

@Serializable
internal data class NativeMusicAttachment(
    val id: String,
    val universe_id: String,
    val entry_id: String,
    val kind: String,
    val file_path: String,
    val file_name: String,
    val mime_type: String? = null,
    val sort_order: Int = 0
)

internal data class NativeMusicTrack(
    val entry: NativeMusicEntry,
    val attachment: NativeMusicAttachment
)

internal object NativeMusicRepository {
    suspend fun playlist(universeId: String): List<NativeMusicTrack> {
        val entries = DeyandaryBackend.client.from("entries").select {
            filter {
                eq("universe_id", universeId)
                eq("type", "music")
                eq("status", "active")
            }
        }.decodeList<NativeMusicEntry>()
        if (entries.isEmpty()) return emptyList()

        val audio = DeyandaryBackend.client.from("attachments").select {
            filter {
                eq("universe_id", universeId)
                eq("kind", "audio")
            }
        }.decodeList<NativeMusicAttachment>()
        val byEntry = audio.groupBy { it.entry_id }
        return entries.sortedByDescending { it.created_at }.flatMap { entry ->
            byEntry[entry.id].orEmpty().sortedBy { it.sort_order }.map { NativeMusicTrack(entry, it) }
        }
    }

    suspend fun download(path: String): ByteArray =
        DeyandaryBackend.client.storage.from("universe-files").downloadAuthenticated(path)

    suspend fun uploadAudio(universeId: String, entryId: String, userId: String, fileName: String, mimeType: String, bytes: ByteArray) {
        require(bytes.isNotEmpty()) { "File audio kosong atau tidak dapat dibaca." }
        require(bytes.size <= 50 * 1024 * 1024) { "Ukuran audio maksimal 50 MB." }
        val extension = when (mimeType.substringAfter("/", "").lowercase()) {
            "mpeg", "mp3" -> "mp3"
            "wav", "x-wav" -> "wav"
            "ogg", "opus" -> "ogg"
            "mp4", "m4a", "aac" -> "m4a"
            "flac" -> "flac"
            else -> "audio"
        }
        val storedName = "track-${UUID.randomUUID()}.$extension"
        val path = "$universeId/$entryId/$storedName"
        val contentType = runCatching { ContentType.parse(mimeType) }.getOrDefault(ContentType.Audio.MPEG)
        DeyandaryBackend.client.storage.from("universe-files").upload(path, bytes) {
            upsert = false
            this.contentType = contentType
        }
        try {
            DeyandaryBackend.client.from("attachments").insert(buildJsonObject {
                put("universe_id", universeId)
                put("entry_id", entryId)
                put("kind", "audio")
                put("file_path", path)
                put("file_name", fileName.ifBlank { storedName })
                put("mime_type", mimeType)
                put("size_bytes", bytes.size.toLong())
                put("created_by", userId)
            })
        } catch (error: Exception) {
            runCatching { DeyandaryBackend.client.storage.from("universe-files").delete(path) }
            throw error
        }
    }
}

@Composable
internal fun NativeMusicScreen(onBack: () -> Unit, onCreateMusic: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<NativeMusicTrack>>(emptyList()) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var cacheFile by remember { mutableStateOf<File?>(null) }
    var loading by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun releasePlayer() {
        player?.setOnCompletionListener(null)
        runCatching { player?.release() }
        player = null
        cacheFile?.delete()
        cacheFile = null
        playing = false
    }

    fun playTrack(index: Int) {
        if (tracks.isEmpty() || loading) return
        val safeIndex = (index + tracks.size) % tracks.size
        selectedIndex = safeIndex
        scope.launch {
            loading = true
            error = null
            releasePlayer()
            try {
                val track = tracks[safeIndex]
                val bytes = withContext(Dispatchers.IO) { NativeMusicRepository.download(track.attachment.file_path) }
                require(bytes.isNotEmpty()) { "File audio kosong." }
                val file = withContext(Dispatchers.IO) {
                    File.createTempFile("deyandary-audio-", ".cache", context.cacheDir).apply { writeBytes(bytes) }
                }
                cacheFile = file
                val nextPlayer = MediaPlayer()
                player = nextPlayer
                nextPlayer.setOnPreparedListener { prepared ->
                    prepared.start()
                    playing = true
                    loading = false
                }
                nextPlayer.setOnCompletionListener {
                    playing = false
                    if (tracks.size > 1) playTrack((safeIndex + 1) % tracks.size)
                }
                nextPlayer.setOnErrorListener { _, _, _ ->
                    playing = false
                    loading = false
                    error = "Audio tidak dapat diputar. Periksa format file."
                    releasePlayer()
                    true
                }
                nextPlayer.setDataSource(file.absolutePath)
                nextPlayer.prepareAsync()
            } catch (e: Exception) {
                releasePlayer()
                loading = false
                error = e.message ?: "Musik gagal diputar."
            }
        }
    }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                val universeId = NativeUniverseRepository.getMyUniverse()?.first?.id
                    ?: error("Universe aktif tidak ditemukan.")
                tracks = NativeMusicRepository.playlist(universeId)
                if (selectedIndex >= tracks.size) selectedIndex = 0
                if (tracks.isEmpty()) releasePlayer()
            } catch (e: Exception) {
                error = e.message ?: "Koleksi musik gagal dimuat."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }
    DisposableEffect(Unit) {
        onDispose { releasePlayer() }
    }

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("OUR UNIVERSE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                Text("Music Room", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onCreateMusic) { Text("+ Musik", color = Violet, fontSize = 11.sp) }
            TextButton(onClick = { refresh() }, enabled = !loading) { Text("Muat ulang", color = Violet, fontSize = 11.sp) }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(25.dp),
            colors = CardDefaults.cardColors(containerColor = Panel2)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(116.dp).clip(RoundedCornerShape(27.dp)).background(
                        androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFF65558D), Color(0xFF27344D), Panel))
                    ),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.MusicNote, null, tint = Violet, modifier = Modifier.size(52.dp)) }
                Text("NOW PLAYING", color = Violet, fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text(
                    tracks.getOrNull(selectedIndex)?.entry?.title ?: "Belum ada lagu",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    tracks.getOrNull(selectedIndex)?.attachment?.file_name ?: "Tambahkan audio ke koleksi musik web untuk memutarnya di sini.",
                    color = Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    IconButton(onClick = { playTrack(selectedIndex - 1) }, enabled = tracks.size > 1 && !loading) {
                        Icon(Icons.Rounded.SkipPrevious, "Sebelumnya", tint = Violet, modifier = Modifier.size(30.dp))
                    }
                    FilledIconButton(
                        onClick = {
                            when {
                                loading -> Unit
                                player != null && playing -> { player?.pause(); playing = false }
                                player != null -> { player?.start(); playing = true }
                                tracks.isNotEmpty() -> playTrack(selectedIndex)
                            }
                        },
                        enabled = tracks.isNotEmpty() && !loading,
                        modifier = Modifier.size(58.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Violet, contentColor = Ink)
                    ) {
                        if (loading) CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Ink, strokeWidth = 2.dp)
                        else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Jeda" else "Putar", modifier = Modifier.size(31.dp))
                    }
                    IconButton(onClick = { playTrack(selectedIndex + 1) }, enabled = tracks.size > 1 && !loading) {
                        Icon(Icons.Rounded.SkipNext, "Berikutnya", tint = Violet, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }

        Text("PLAYLIST KALIAN · ${tracks.size} LAGU", color = Violet, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        when {
            loading && tracks.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet, trackColor = Panel)
            error != null -> Text(error!!, color = Rose, fontSize = 11.sp)
            tracks.isEmpty() -> Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Belum ada audio di playlist", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Lagu yang disimpan sebagai entri Music dengan attachment audio di web akan muncul otomatis di sini. File tetap dibaca dari penyimpanan privat Universe.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                }
            }
            else -> tracks.forEachIndexed { index, track ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if (index == selectedIndex) Panel2 else Panel)
                        .clickable(enabled = !loading) { playTrack(index) }
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(39.dp).clip(CircleShape).background(Violet.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MusicNote, null, tint = if (index == selectedIndex) Violet else Muted, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.entry.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.attachment.file_name, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (index == selectedIndex && playing) Text("PLAYING", color = Aqua, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    else TextButton(onClick = { playTrack(index) }, enabled = !loading) { Text("Putar", color = Violet, fontSize = 10.sp) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
