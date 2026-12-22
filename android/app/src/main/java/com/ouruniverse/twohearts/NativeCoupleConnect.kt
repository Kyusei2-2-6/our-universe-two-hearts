package com.ouruniverse.twohearts

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.broadcast
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@Serializable
private data class NativeCoupleMessage(
    val id: String,
    val universe_id: String,
    val sender_id: String,
    val recipient_id: String,
    val kind: String = "text",
    val body: String? = null,
    val metadata: JsonObject? = null,
    val read_at: String? = null,
    val created_at: String = ""
)

@Serializable
private data class NativeTypingEvent(val user_id: String, val active: Boolean, val at: Long)

private object NativeCoupleConnectRepository {
    private const val BUCKET = "universe-files"

    suspend fun messages(universeId: String): List<NativeCoupleMessage> =
        DeyandaryBackend.client.from("couple_messages").select {
            filter {
                eq("universe_id", universeId)
            }
        }.decodeList<NativeCoupleMessage>()
            .sortedBy { it.created_at }
            .takeLast(500)

    suspend fun send(
        universeId: String, senderId: String, recipientId: String,
        kind: String, body: String?, metadata: JsonObject? = null
    ) {
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
            put("universe_id", universeId)
            put("sender_id", senderId)
            put("recipient_id", recipientId)
            put("kind", kind)
            if (body == null) put("body", kotlinx.serialization.json.JsonNull) else put("body", body)
            if (metadata != null) put("metadata", metadata)
        })
    }

    suspend fun uploadChatPhoto(universeId: String, userId: String, fileName: String, mimeType: String, bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Foto tidak dapat dibaca." }
        require(bytes.size <= 12 * 1024 * 1024) { "Ukuran foto maksimal 12 MB." }
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "Format foto harus JPG, PNG, atau WebP." }
        val extension = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "-").takeLast(60).ifBlank { "foto.$extension" }
        val path = "$universeId/profiles/$userId/chat/${UUID.randomUUID()}-$safeName"
        DeyandaryBackend.client.storage.from(BUCKET).upload(path, bytes) {
            upsert = false
            contentType = ContentType.parse(mimeType)
        }
        return path
    }

    suspend fun downloadChatPhoto(path: String): Bitmap? {
        val bytes = DeyandaryBackend.client.storage.from(BUCKET).downloadAuthenticated(path)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    suspend fun uploadChatAudio(universeId: String, userId: String, bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Rekaman suara kosong." }
        require(bytes.size <= 12 * 1024 * 1024) { "Ukuran pesan suara maksimal 12 MB." }
        val path = universeId + "/profiles/" + userId + "/chat/" + UUID.randomUUID() + "-voice.m4a"
        DeyandaryBackend.client.storage.from(BUCKET).upload(path, bytes) {
            upsert = false
            contentType = ContentType.parse("audio/mp4")
        }
        return path
    }

    suspend fun downloadChatAudio(path: String): ByteArray =
        DeyandaryBackend.client.storage.from(BUCKET).downloadAuthenticated(path)

    suspend fun markRead(universeId: String, recipientId: String, unreadIds: List<String>) {
        unreadIds.forEach { messageId ->
            DeyandaryBackend.client.from("couple_messages").update(
                buildJsonObject { put("read_at", Instant.now().toString()) }
            ) {
                filter {
                    eq("id", messageId)
                    eq("universe_id", universeId)
                    eq("recipient_id", recipientId)
                }
            }
        }
    }
}

@Composable
internal fun NativeCoupleConnectScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var universeId by remember { mutableStateOf<String?>(null) }
    var myId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var messages by remember { mutableStateOf<List<NativeCoupleMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var signalBusy by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var typingSender by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var typingStopJob by remember { mutableStateOf<Job?>(null) }
    var lastTypingSent by remember { mutableLongStateOf(0L) }
    var photoBusy by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var requestRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var recordingStartedAt by remember { mutableLongStateOf(0L) }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestRecording = true else error = "Izin mikrofon diperlukan untuk merekam pesan suara."
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val uid = myId
                val space = universeId
                val partner = partnerId
                if (uid == null || space == null || partner == null) return@launch
                photoBusy = true
                sending = true
                try {
                    val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
                    require(mime in setOf("image/jpeg", "image/png", "image/webp")) { "Pilih foto JPG, PNG, atau WebP." }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Foto tidak dapat dibuka.")
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "foto" } ?: "foto"
                    val storedPath = NativeCoupleConnectRepository.uploadChatPhoto(space, uid, name, mime, bytes)
                    val metadata = buildJsonObject {
                        put("attachment", buildJsonObject {
                            put("type", "image")
                            put("path", storedPath)
                            put("mime", mime)
                            put("size", bytes.size)
                        })
                    }
                    NativeCoupleConnectRepository.send(space, uid, partner, "text", "📷 Foto", metadata)
                    messages = NativeCoupleConnectRepository.messages(space)
                    NativeCoupleConnectRepository.markRead(
                        space, uid,
                        messages.filter { it.recipient_id == uid && it.read_at == null }.map { it.id }
                    )
                } catch (e: Exception) {
                    error = e.message ?: "Foto belum berhasil dikirim."
                } finally {
                    photoBusy = false
                    sending = false
                }
            }
        }
    }

    fun finishRecording() {
        val activeRecorder = recorder ?: return
        val file = recordingFile
        val duration = (System.currentTimeMillis() - recordingStartedAt).coerceAtLeast(0L)
        recording = false
        recorder = null
        recordingFile = null
        try { activeRecorder.stop() } catch (_: Exception) { }
        try { activeRecorder.release() } catch (_: Exception) { }
        if (file == null || duration < 800L || !file.exists() || file.length() == 0L) {
            file?.delete()
            error = "Rekaman terlalu singkat atau kosong."
            return
        }
        scope.launch {
            val uid = myId
            val space = universeId
            val partner = partnerId
            sending = true
            try {
                val bytes = file.readBytes()
                val safeSpace = space ?: throw IllegalStateException("Universe tidak ditemukan.")
                val safeUid = uid ?: throw IllegalStateException("Sesi akun tidak ditemukan.")
                val safePartner = partner ?: throw IllegalStateException("Pasangan belum bergabung.")
                val storedPath = NativeCoupleConnectRepository.uploadChatAudio(safeSpace, safeUid, bytes)
                val metadata = buildJsonObject {
                    put("attachment", buildJsonObject {
                        put("type", "audio")
                        put("path", storedPath)
                        put("mime", "audio/mp4")
                        put("size", bytes.size)
                        put("duration_ms", duration)
                    })
                }
                NativeCoupleConnectRepository.send(safeSpace, safeUid, safePartner, "text", "🎤 Pesan suara", metadata)
                messages = NativeCoupleConnectRepository.messages(safeSpace)
            } catch (e: Exception) {
                error = e.message ?: "Pesan suara belum berhasil dikirim."
            } finally {
                file.delete()
                sending = false
            }
        }
    }

    LaunchedEffect(requestRecording) {
        if (!requestRecording) return@LaunchedEffect
        requestRecording = false
        try {
            val file = File(context.cacheDir, "deyandary-voice-" + System.currentTimeMillis() + ".m4a")
            val next = MediaRecorder()
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioEncodingBitRate(64_000)
            next.setAudioSamplingRate(44_100)
            next.setMaxDuration(180_000)
            next.setOutputFile(file.absolutePath)
            next.prepare()
            next.start()
            recorder = next
            recordingFile = file
            recordingStartedAt = System.currentTimeMillis()
            recording = true
            error = null
        } catch (e: Exception) {
            try { recorder?.release() } catch (_: Exception) { }
            recorder = null
            recordingFile?.delete()
            recordingFile = null
            recording = false
            error = e.message ?: "Mikrofon tidak dapat digunakan."
        }
    }

    LaunchedEffect(recording) {
        if (recording) {
            delay(180_000)
            finishRecording()
        }
    }

    suspend fun refresh() {
        try {
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            val other = shared.second.firstOrNull { it.user_id != uid }?.user_id
                ?: error("Akun pasangan belum bergabung ke Universe.")
            myId = uid
            partnerId = other
            universeId = shared.first.id
            messages = NativeCoupleConnectRepository.messages(shared.first.id)
            NativeCoupleConnectRepository.markRead(shared.first.id, uid, messages.filter { it.recipient_id == uid && it.read_at == null }.map { it.id })
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Couple Connect belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            delay(5_000)
            if (!sending) refresh()
        }
    }

    LaunchedEffect(universeId, myId) {
        val id = universeId ?: return@LaunchedEffect
        val uid = myId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("native-couple-connect-$id")
        var typingTimeout: Job? = null
        try {
            launch {
                channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "couple_messages"
                }.collect {
                    try {
                        messages = NativeCoupleConnectRepository.messages(id)
                        myId?.let { NativeCoupleConnectRepository.markRead(id, it, messages.filter { message -> message.recipient_id == it && message.read_at == null }.map { message -> message.id }) }
                    } catch (_: Exception) { }
                }
            }
            launch {
                channel.broadcastFlow<NativeTypingEvent>(event = "typing").collect { event ->
                    if (event.user_id != uid) {
                        typing = event.active
                        typingTimeout?.cancel()
                        if (event.active) typingTimeout = launch { delay(2400); typing = false }
                    }
                }
            }
            channel.subscribe(blockUntilSubscribed = true)
            typingSender = { active ->
                scope.launch {
                    try { channel.broadcast("typing", message = NativeTypingEvent(uid, active, System.currentTimeMillis())) }
                    catch (_: Exception) { }
                }
            }
            awaitCancellation()
        } catch (_: Exception) {
        } finally {
            typingSender = null
            typingTimeout?.cancel()
            typing = false
            client.realtime.removeChannel(channel)
        }
    }

    val unread = messages.count { it.recipient_id == myId && it.read_at == null }
    Column(
        Modifier.fillMaxSize().background(Ink).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("YOUR PRIVATE LINE", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                Text("Couple Connect", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            if (unread > 0) Text("$unread baru", color = Aqua, fontSize = 10.sp)
        }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("♡", color = Rose, fontSize = 25.sp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(if (partnerId == null) "Menunggu pasangan" else "Ruang pribadi kalian", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Pesan dan sinyal hanya untuk dua anggota Universe.", color = Muted, fontSize = 10.sp)
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet)
        error?.let {
            Text(it, color = Rose, fontSize = 11.sp)
            TextButton(onClick = { scope.launch { loading = true; refresh() } }) { Text("Coba lagi", color = Violet) }
        }
        if (messages.isEmpty() && !loading && error == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Belum ada pesan. Mulai dengan menyapa atau mengirim hati.", color = Muted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val mine = message.sender_id == myId
                    val signal = when (message.kind) {
                        "poke" -> "👉  Colek kamu"
                        "heart" -> "❤️  Mengirim hati"
                        "miss_you" -> "🌙  Bilang kangen"
                        else -> null
                    }
                    val attachment = message.metadata?.get("attachment")?.jsonObject
                    val attachmentType = attachment?.get("type")?.jsonPrimitive?.content
                    val attachmentPath = attachment?.get("path")?.jsonPrimitive?.content
                    val attachmentDuration = attachment?.get("duration_ms")?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
                    ) {
                        Surface(
                            color = if (mine) Color(0xFF332B4D) else Panel,
                            shape = RoundedCornerShape(
                                topStart = 17.dp, topEnd = 17.dp,
                                bottomStart = if (mine) 17.dp else 5.dp,
                                bottomEnd = if (mine) 5.dp else 17.dp
                            ),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            if (attachmentType == "image" && !attachmentPath.isNullOrBlank() && attachmentPath.startsWith("$universeId/")) {
                                var photo by remember(message.id) { mutableStateOf<Bitmap?>(null) }
                                var failed by remember(message.id) { mutableStateOf(false) }
                                LaunchedEffect(attachmentPath) {
                                    try {
                                        photo = NativeCoupleConnectRepository.downloadChatPhoto(attachmentPath)
                                        if (photo == null) failed = true
                                    } catch (_: Exception) {
                                        failed = true
                                    }
                                }
                                if (photo != null) {
                                    Image(
                                        bitmap = photo!!.asImageBitmap(),
                                        contentDescription = "Foto dari chat",
                                        modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 220.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Text(
                                        if (failed) "Foto tidak dapat dimuat" else "Memuat foto…",
                                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        color = Muted, fontSize = 12.sp
                                    )
                                }
                            } else if (attachmentType == "audio" && !attachmentPath.isNullOrBlank() && attachmentPath.startsWith("$universeId/")) {
                                NativeVoiceMessageBubble(attachmentPath, attachmentDuration)
                            } else {
                                Text(
                                    signal ?: message.body.orEmpty(),
                                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    color = Color.White, fontSize = 13.sp, lineHeight = 19.sp
                                )
                            }
                        }
                        val time = runCatching {
                            Instant.parse(message.created_at).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("HH:mm", Locale("id", "ID")))
                        }.getOrDefault("")
                        Text(
                            time + if (mine && message.read_at != null) " · Dibaca" else "",
                            color = Muted, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        if (typing) Text("Pasangan sedang mengetik…", color = Aqua, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(start = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("poke" to "👉", "heart" to "❤️", "miss_you" to "🌙").forEach { (kind, icon) ->
                OutlinedButton(
                    onClick = {
                        val space = universeId ?: return@OutlinedButton
                        val mine = myId ?: return@OutlinedButton
                        val partner = partnerId ?: return@OutlinedButton
                        scope.launch {
                            signalBusy = true
                            try {
                                NativeCoupleConnectRepository.send(space, mine, partner, kind, null)
                                refresh()
                            } catch (e: Exception) { error = e.message ?: "Sinyal belum terkirim." }
                            finally { signalBusy = false }
                        }
                    },
                    enabled = !signalBusy && partnerId != null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) { Text(icon) }
            }
            OutlinedButton(
                onClick = { photoPicker.launch("image/*") },
                enabled = !sending && !photoBusy && partnerId != null,
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 10.dp)
            ) { Text("📷") }
            OutlinedButton(
                onClick = {
                    if (recording) finishRecording()
                    else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) requestRecording = true
                    else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !sending && partnerId != null,
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 10.dp)
            ) { Text(if (recording) "■" else "🎙") }
            OutlinedTextField(
                value = draft,
                onValueChange = {
                    if (it.length <= 2000) draft = it
                    if (partnerId != null) {
                        val now = System.currentTimeMillis()
                        if (it.isNotBlank() && now - lastTypingSent >= 900L) {
                            lastTypingSent = now
                            typingSender?.invoke(true)
                        }
                        typingStopJob?.cancel()
                        if (it.isNotBlank()) typingStopJob = scope.launch { delay(1800); typingSender?.invoke(false) }
                        else typingSender?.invoke(false)
                    }
                },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Tulis pesan…", fontSize = 11.sp) },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = Violet, unfocusedBorderColor = Line
                )
            )
            Button(
                onClick = {
                    val body = draft.trim()
                    val space = universeId ?: return@Button
                    val mine = myId ?: return@Button
                    val partner = partnerId ?: return@Button
                    if (body.isBlank()) return@Button
                    scope.launch {
                        sending = true
                        try {
                            NativeCoupleConnectRepository.send(space, mine, partner, "text", body)
                            draft = ""
                            typingStopJob?.cancel()
                            typingSender?.invoke(false)
                            refresh()
                        } catch (e: Exception) { error = e.message ?: "Pesan belum terkirim." }
                        finally { sending = false }
                    }
                },
                enabled = draft.isNotBlank() && !sending && partnerId != null,
                colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink),
                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 12.dp)
            ) { Text("➤") }
        }
    }
}


@Composable
private fun NativeVoiceMessageBubble(path: String, durationMs: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) {
        onDispose { runCatching { player?.release() }; player = null }
    }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = !loading, onClick = {
            if (playing) {
                player?.pause()
                playing = false
            } else if (player != null) {
                player?.start()
                playing = true
            } else {
                loading = true
                scope.launch {
                    var temp: File? = null
                    try {
                        val bytes = NativeCoupleConnectRepository.downloadChatAudio(path)
                        temp = File(context.cacheDir, "deyandary-playback-" + UUID.randomUUID() + ".m4a")
                        temp.writeBytes(bytes)
                        val next = MediaPlayer()
                        player = next
                        next.setDataSource(temp.absolutePath)
                        next.setOnPreparedListener { it.start(); playing = true; loading = false }
                        next.setOnCompletionListener { playing = false; runCatching { it.release() }; player = null; temp?.delete() }
                        next.setOnErrorListener { mp, _, _ -> playing = false; loading = false; runCatching { mp.release() }; player = null; temp?.delete(); true }
                        next.prepareAsync()
                    } catch (_: Exception) {
                        loading = false
                        temp?.delete()
                    }
                }
            }
        }) { Text(if (loading) "…" else if (playing) "Ⅱ" else "▶", color = Violet) }
        Column(Modifier.widthIn(min = 100.dp)) {
            Text("Pesan suara", color = Color.White, fontSize = 12.sp)
            val seconds = (durationMs / 1000).coerceAtLeast(0)
            Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", color = Muted, fontSize = 10.sp)
        }
    }
}
