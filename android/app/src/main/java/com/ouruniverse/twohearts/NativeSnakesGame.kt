package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

@Serializable
private data class NativeGameMessage(
    val id: String, val universe_id: String, val sender_id: String,
    val recipient_id: String, val kind: String, val body: String? = null,
    val metadata: JsonObject = JsonObject(emptyMap()), val created_at: String = ""
)

private data class NativeSnakesState(
    val gameId: String? = null, val players: List<String> = emptyList(),
    val phase: String? = null, val ready: Map<String, Boolean> = emptyMap(), val luck: Map<String, Int> = emptyMap(),
    val board: Map<Int, Int> = emptyMap(), val positions: Map<String, Int> = emptyMap(),
    val turn: String? = null, val seq: Int = 0, val winner: String? = null,
    val lastRoll: Int? = null
)

private object NativeSnakesRepository {
    suspend fun context(): Triple<String, String, String> {
        val client = DeyandaryBackend.client
        val userId = (client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
        val members = client.from("universe_members").select().decodeList<NativeUniverseMember>()
        val mine = members.firstOrNull { it.user_id == userId } ?: error("Hubungkan akun ke Universe terlebih dahulu.")
        val partner = members.firstOrNull { it.universe_id == mine.universe_id && it.user_id != userId }
            ?: error("Pasanganmu belum bergabung ke Universe.")
        return Triple(mine.universe_id, userId, partner.user_id)
    }

    suspend fun load(universeId: String): List<NativeGameMessage> =
        DeyandaryBackend.client.from("couple_messages").select {
            filter { eq("universe_id", universeId) }
            order("created_at", Order.DESCENDING)
            limit(500)
        }.decodeList<NativeGameMessage>()
            .filter { it.metadata["game"]?.jsonPrimitive?.contentOrNull == "arcade" }
            .sortedWith(compareBy<NativeGameMessage> { it.created_at }.thenBy { it.id })

    suspend fun send(universeId: String, senderId: String, recipientId: String, metadata: JsonObject, body: String) {
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
            put("universe_id", universeId); put("sender_id", senderId); put("recipient_id", recipientId)
            put("kind", "text"); put("body", body); put("metadata", metadata)
        })
    }
}

private fun nativePickFirst(gameId: String, players: List<String>, luck: Map<String, Int>): String? {
    val ordered = players.sorted()
    if (ordered.isEmpty() || ordered.any { luck[it] == null }) return null
    val key = gameId + "|" + ordered.joinToString("|") { "$it:${luck[it]}" }
    var hash = 2166136261L
    key.forEach { ch -> hash = ((hash xor ch.code.toLong()) * 16777619L) and 0xffffffffL }
    return ordered[(hash % ordered.size).toInt()]
}

private fun nativeReplaySnakes(rows: List<NativeGameMessage>): NativeSnakesState {
    var state = NativeSnakesState()
    rows.forEach { row ->
        val meta = row.metadata
        if (meta["game"]?.jsonPrimitive?.contentOrNull != "arcade") return@forEach
        val action = (meta["action"] ?: meta["action_data"]) as? JsonObject ?: return@forEach
        when (action["type"]?.jsonPrimitive?.contentOrNull) {
            "start" -> {
                if (action["kind"]?.jsonPrimitive?.contentOrNull != "snakes") return@forEach
                val gameId = meta["gameId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val boardJson = action["board"] as? JsonObject ?: JsonObject(emptyMap())
                val board = boardJson.mapNotNull { (key, value) ->
                    key.toIntOrNull()?.let { from -> value.jsonPrimitive.intOrNull?.let { from to it } }
                }.toMap()
                val waiting = action["phase"]?.jsonPrimitive?.contentOrNull == "waiting"
                state = NativeSnakesState(
                    gameId = gameId, players = listOf(row.sender_id, row.recipient_id),
                    phase = if (waiting) "waiting" else "playing",
                    ready = if (waiting) mapOf(row.sender_id to false, row.recipient_id to false) else emptyMap(),
                    board = board, positions = mapOf(row.sender_id to 0, row.recipient_id to 0),
                    turn = if (waiting) null else row.sender_id
                )
            }
            "ready" -> {
                if (state.phase != "waiting" ||
                    meta["gameId"]?.jsonPrimitive?.contentOrNull != state.gameId ||
                    row.sender_id !in state.players || state.ready[row.sender_id] == true) return@forEach
                val draw = action["luck"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..100 } ?: return@forEach
                val ready = state.ready + (row.sender_id to true)
                val luck = state.luck + (row.sender_id to draw)
                val both = state.players.all { ready[it] == true && luck[it] != null }
                state = state.copy(ready = ready, luck = luck, phase = if (both) "playing" else "waiting",
                    turn = if (both) nativePickFirst(state.gameId.orEmpty(), state.players, luck) else null,
                    seq = state.seq + 1)
            }
            "roll" -> {
                if (state.phase != "playing" || state.winner != null || row.sender_id != state.turn) return@forEach
                if (action["gameId"]?.jsonPrimitive?.contentOrNull != state.gameId ||
                    meta["seq"]?.jsonPrimitive?.intOrNull != state.seq) return@forEach
                val roll = action["roll"]?.jsonPrimitive?.intOrNull ?: return@forEach
                if (roll !in 1..6) return@forEach
                val old = state.positions[row.sender_id] ?: 0
                val landed = old + roll
                val next = if (landed > 100) old else state.board[landed] ?: landed
                val winner = if (next == 100) row.sender_id else null
                state = state.copy(positions = state.positions + (row.sender_id to next), seq = state.seq + 1,
                    winner = winner, turn = when { winner != null -> null; roll == 6 -> row.sender_id
                        else -> state.players.firstOrNull { it != row.sender_id } }, lastRoll = roll)
            }
        }
    }
    return state
}

private fun nativeRandomBoard(): JsonObject {
    val starts = mutableSetOf<Int>(); val destinations = mutableSetOf<Int>()
    val board = linkedMapOf<String, Int>()
    fun add(up: Boolean) {
        var tries = 0
        while (tries++ < 700) {
            val from = Random.nextInt(2, 98)
            val span = if (up) Random.nextInt(8, 36) else Random.nextInt(8, 42)
            val to = if (up) minOf(99, from + span) else maxOf(2, from - span)
            if (to == from || from in starts || to in starts || from in destinations || to in destinations) continue
            starts += from; destinations += to; board[from.toString()] = to; return
        }
    }
    repeat(6) { add(true) }; repeat(6) { add(false) }
    return buildJsonObject { board.forEach { (from, to) -> put(from, to) } }
}

@Composable
internal fun NativeSnakesGameScreen(onBack: () -> Unit) {
    var universeId by remember { mutableStateOf<String?>(null) }
    var myId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf(NativeSnakesState()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val refreshMutex = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun refresh(expectedGameId: String? = null) = refreshMutex.withLock {
        val id = universeId ?: return@withLock
        val attempts = if (expectedGameId == null) 1 else 6
        repeat(attempts) { attempt ->
            val loaded = nativeReplaySnakes(NativeSnakesRepository.load(id))
            if (expectedGameId == null || loaded.gameId == expectedGameId) {
                state = loaded
                error = null
                return@withLock
            }
            if (attempt < attempts - 1) delay(250)
        }
        error = "Room tersimpan, tetapi belum terbaca. Sedang mencoba sinkronisasi; tarik ulang beberapa saat lagi."
    }

    LaunchedEffect(Unit) {
        try {
            val ctx = NativeSnakesRepository.context()
            universeId = ctx.first; myId = ctx.second; partnerId = ctx.third
            refresh()
        } catch (e: Exception) { error = e.message ?: "Game belum dapat disiapkan." }
        finally { loading = false }
    }

    LaunchedEffect(universeId) {
        val id = universeId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("native-snakes-$id")
        try {
            launch {
                channel.postgresChangeFlow<PostgresAction>(schema = "public") { this.table = "couple_messages" }.collect {
                    try { refresh() } catch (e: Exception) { error = e.message ?: "Sinkronisasi tertunda." }
                }
            }
            channel.subscribe(blockUntilSubscribed = true)
            while (true) { delay(5000); try { refresh() } catch (_: Exception) { } }
        } catch (e: Exception) { error = e.message ?: "Realtime belum tersambung." }
        finally { client.realtime.removeChannel(channel) }
    }

    fun sendAction(action: JsonObject, body: String) {
        val uid = universeId ?: return; val sender = myId ?: return; val recipient = partnerId ?: return
        scope.launch {
            busy = true; error = null
            try {
                val metadata = buildJsonObject {
                    put("game", "arcade"); put("type", "event")
                    state.gameId?.let { put("gameId", it) }
                    put("seq", state.seq)
                    put("action", action)
                }
                NativeSnakesRepository.send(uid, sender, recipient, metadata, body); refresh(if (action["type"]?.jsonPrimitive?.contentOrNull == "start") metadata["gameId"]?.jsonPrimitive?.contentOrNull else null)
            } catch (e: Exception) { error = e.message ?: "Aksi belum terkirim." }
            finally { busy = false }
        }
    }

    val myPosition = myId?.let { state.positions[it] } ?: 0
    val partnerPosition = partnerId?.let { state.positions[it] } ?: 0
    val isReady = myId?.let { state.ready[it] == true } ?: false
    val isMyTurn = myId != null && state.turn == myId

    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
        .padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Kembali", color = Violet) }
            Spacer(Modifier.weight(1f))
            Text("GAME ZONE · NATIVE", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
        }
        Text("Ular Tangga", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Room dua pemain · papan acak bersama.", color = Muted, fontSize = 11.sp)
        when {
            loading -> CircularProgressIndicator(color = Violet, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            error != null && universeId == null -> Text(error.orEmpty(), color = Rose, fontSize = 12.sp)
            state.gameId == null -> {
                Text("Belum ada room aktif. Mulai pertandingan bersama pasanganmu.", color = Muted, fontSize = 12.sp)
                Button(onClick = {
                    val id = java.util.UUID.randomUUID().toString()
                    val uid = universeId; val sender = myId; val recipient = partnerId
                    if (uid != null && sender != null && recipient != null) scope.launch {
                        busy = true
                        try {
                            val action = buildJsonObject {
                                put("type", "start"); put("kind", "snakes"); put("phase", "waiting")
                                put("board", nativeRandomBoard())
                            }
                            val metadata = buildJsonObject { put("game", "arcade"); put("type", "event"); put("gameId", id); put("action", action) }
                            NativeSnakesRepository.send(uid, sender, recipient, metadata, "🎲 Ular Tangga: room baru menunggu dua pemain siap.")
                            refresh()
                        } catch (e: Exception) { error = e.message ?: "Room belum dapat dibuat." }
                        finally { busy = false }
                    }
                }, enabled = !busy && partnerId != null, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                    Text(if (busy) "Menyiapkan room..." else "Buat room permainan")
                }
            }
            state.phase == "waiting" -> {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("ROOM MENUNGGU", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text("Kedua pemain harus menekan tombol luck sebelum urutan mulai diundi.", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        state.players.forEach { player ->
                            val draw = state.luck[player]
                            Text("${if (draw != null) "✓" else "○"}  ${if (player == myId) "Kamu" else "Pasangan"} · ${draw?.let { "Angka luck $it" } ?: "belum menekan luck"}",
                                color = if (draw != null) Aqua else Muted, fontSize = 12.sp)
                        }
                        Button(onClick = {
                            val draw = Random.nextInt(1, 101)
                            sendAction(buildJsonObject { put("type", "ready"); put("luck", draw) }, "🍀 Aku menekan luck: $draw")
                        }, enabled = !busy && !isReady, modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                            Text(if (isReady) "Luck terkirim · menunggu pasangan" else "🍀 TEKAN LUCK")
                        }
                    }
                }
            }
            else -> {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(when {
                            state.winner == myId -> "Kamu menang! 🏆"
                            state.winner != null -> "Pasangan menang! 🏆"
                            isMyTurn -> "Giliranmu · lempar dadu"
                            else -> "Giliran pasangan"
                        }, color = if (state.winner != null) Aqua else Violet, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Kamu · $myPosition", color = Violet, fontSize = 11.sp)
                            Text("Pasangan · $partnerPosition", color = Rose, fontSize = 11.sp)
                        }
                        for (rowIndex in 0 until 10) {
                            val boardRow = 9 - rowIndex
                            val nums = (0 until 10).map { col ->
                                if (boardRow % 2 == 0) boardRow * 10 + col + 1 else boardRow * 10 + 10 - col
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                nums.forEach { number ->
                                    val you = myPosition == number; val them = partnerPosition == number
                                    val jump = state.board[number]
                                    Box(Modifier.weight(1f).aspectRatio(1f).background(
                                        when { you && them -> Color(0xFF51466D); you -> Violet.copy(alpha=.32f)
                                            them -> Rose.copy(alpha=.28f); else -> if ((number + rowIndex) % 2 == 0) Panel2 else Panel },
                                        RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(number.toString(), color = Muted, fontSize = 8.sp, lineHeight = 9.sp)
                                            if (jump != null) Text(if (jump > number) "↗" else "↘", color = if (jump > number) Aqua else Rose, fontSize = 8.sp, lineHeight = 8.sp)
                                            if (you || them) Text("●", color = if (you) Violet else Rose, fontSize = 7.sp, lineHeight = 8.sp)
                                        }
                                    }
                                }
                            }
                        }
                        Text("Layout papan tersimpan pada room sehingga kedua HP memakai susunan sama.", color = Muted, fontSize = 9.sp)
                        state.lastRoll?.let { Text("Lemparan terakhir: 🎲 $it", color = Muted, fontSize = 11.sp) }
                        Button(onClick = {
                            val roll = Random.nextInt(1, 7)
                            sendAction(buildJsonObject {
                                put("type", "roll"); put("gameId", state.gameId.orEmpty())
                                put("seq", state.seq); put("roll", roll)
                            }, "🎲 Ular Tangga: aku melempar dadu.")
                        }, enabled = !busy && isMyTurn && state.winner == null, modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                            Text(if (busy) "Mengirim..." else if (isMyTurn) "🎲 Lempar dadu" else "Menunggu giliran")
                        }
                        if (state.winner != null) {
                            OutlinedButton(onClick = {
                                val uid = universeId; val sender = myId; val recipient = partnerId
                                if (uid != null && sender != null && recipient != null) scope.launch {
                                    busy = true
                                    try {
                                        val id = java.util.UUID.randomUUID().toString()
                                        val action = buildJsonObject {
                                            put("type", "start"); put("kind", "snakes"); put("phase", "waiting")
                                            put("board", nativeRandomBoard())
                                        }
                                        val metadata = buildJsonObject { put("game", "arcade"); put("type", "event"); put("gameId", id); put("action", action) }
                                        NativeSnakesRepository.send(uid, sender, recipient, metadata, "🎲 Rematch Ular Tangga: room baru menunggu dua pemain.")
                                        refresh()
                                    } catch (e: Exception) { error = e.message ?: "Room baru gagal dibuat." }
                                    finally { busy = false }
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Main lagi · room baru") }
                        }
                    }
                }
            }
        }
        error?.takeIf { universeId != null }?.let { Text(it, color = Rose, fontSize = 10.sp) }
    }
}
