package com.ouruniverse.twohearts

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

private object NativeCoupleConnectRepository {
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
        kind: String, body: String?
    ) {
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
            put("universe_id", universeId)
            put("sender_id", senderId)
            put("recipient_id", recipientId)
            put("kind", kind)
            if (body == null) put("body", kotlinx.serialization.json.JsonNull) else put("body", body)
        })
    }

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
    var universeId by remember { mutableStateOf<String?>(null) }
    var myId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var messages by remember { mutableStateOf<List<NativeCoupleMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var signalBusy by remember { mutableStateOf(false) }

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

    LaunchedEffect(universeId) {
        val id = universeId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("native-couple-connect-$id")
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
            channel.subscribe(blockUntilSubscribed = true)
            awaitCancellation()
        } catch (_: Exception) {
        } finally {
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
                            Text(
                                signal ?: message.body.orEmpty(),
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                color = Color.White, fontSize = 13.sp, lineHeight = 19.sp
                            )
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
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 2000) draft = it },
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
