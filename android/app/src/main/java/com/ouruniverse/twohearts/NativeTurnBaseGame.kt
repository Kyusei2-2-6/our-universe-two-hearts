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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.random.Random

@Serializable
private data class TurnBaseMessage(
    val id: String, val universe_id: String, val sender_id: String,
    val recipient_id: String, val kind: String, val body: String? = null,
    val metadata: JsonObject = JsonObject(emptyMap()), val created_at: String = ""
)

private data class TBCard(val id: String, val label: String, val value: Int, val type: String = "number")
private data class TBChance(val id: String, val label: String, val icon: String, val description: String, val uid: String)
private data class TurnBaseState(
    val gameId: String? = null, val players: List<String> = emptyList(),
    val phase: String? = null, val ready: Map<String, Boolean> = emptyMap(),
    val luck: Map<String, Int> = emptyMap(),
    val target: Int = 35, val turn: String? = null, val seq: Int = 0,
    val total: Int = 0, val deck: List<TBCard> = emptyList(),
    val hands: Map<String, List<TBCard>> = emptyMap(),
    val chanceHands: Map<String, List<TBChance>> = emptyMap(),
    val effects: Map<String, Map<String, Boolean>> = emptyMap(),
    val scores: Map<String, Int> = emptyMap(), val winner: String? = null,
    val lastAction: String? = null
)

private object NativeTurnBaseRepository {
    suspend fun context(): Triple<String, String, String> {
        val client = DeyandaryBackend.client
        val userId = (client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)?.session?.user?.id
            ?: error("Sesi akun tidak ditemukan.")
        val members = client.from("universe_members").select().decodeList<NativeUniverseMember>()
        val mine = members.firstOrNull { it.user_id == userId } ?: error("Hubungkan akun ke Universe terlebih dahulu.")
        val partner = members.firstOrNull { it.universe_id == mine.universe_id && it.user_id != userId }
            ?: error("Pasanganmu belum bergabung ke Universe.")
        return Triple(mine.universe_id, userId, partner.user_id)
    }
    suspend fun load(universeId: String): List<TurnBaseMessage> =
        DeyandaryBackend.client.from("couple_messages").select {
            filter { eq("universe_id", universeId) }
            order("created_at", Order.DESCENDING)
            limit(500)
        }.decodeList<TurnBaseMessage>()
            .filter { it.metadata["game"]?.jsonPrimitive?.contentOrNull == "arcade" }
            .sortedWith(compareBy<TurnBaseMessage> { it.created_at }.thenBy { it.id })
    suspend fun send(universeId: String, senderId: String, recipientId: String, metadata: JsonObject, body: String) {
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
            put("universe_id", universeId); put("sender_id", senderId); put("recipient_id", recipientId)
            put("kind", "text"); put("body", body); put("metadata", metadata)
        })
    }
}

private fun tbCardJson(card: TBCard) = buildJsonObject {
    put("id", card.id); put("label", card.label); put("value", card.value); put("type", card.type)
}
private fun tbChanceJson(card: TBChance) = buildJsonObject {
    put("id", card.id); put("label", card.label); put("icon", card.icon)
    put("desc", card.description); put("uid", card.uid)
}
private fun tbParseCards(element: JsonElement?): List<TBCard> = (element as? JsonArray)?.mapNotNull {
    val o = it as? JsonObject ?: return@mapNotNull null
    val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
    TBCard(id, o["label"]?.jsonPrimitive?.contentOrNull ?: "?", o["value"]?.jsonPrimitive?.intOrNull ?: 0,
        o["type"]?.jsonPrimitive?.contentOrNull ?: "number")
} ?: emptyList()
private fun tbParseChance(element: JsonElement?): List<TBChance> = (element as? JsonArray)?.mapNotNull {
    val o = it as? JsonObject ?: return@mapNotNull null
    val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
    TBChance(id, o["label"]?.jsonPrimitive?.contentOrNull ?: id, o["icon"]?.jsonPrimitive?.contentOrNull ?: "✦",
        o["desc"]?.jsonPrimitive?.contentOrNull ?: "", o["uid"]?.jsonPrimitive?.contentOrNull ?: id)
} ?: emptyList()
private fun tbCardsJson(cards: List<TBCard>) = buildJsonArray { cards.forEach { add(tbCardJson(it)) } }
private fun tbChanceJsonArray(cards: List<TBChance>) = buildJsonArray { cards.forEach { add(tbChanceJson(it)) } }

private fun tbMakeDeck(): MutableList<TBCard> {
    val deck = mutableListOf<TBCard>()
    for (value in 1..10) repeat(4) { deck += TBCard("n$value-$it", value.toString(), value) }
    repeat(2) { deck += TBCard("r$it", "↶", 0, "reverse") }
    return deck.shuffled().toMutableList()
}
private fun tbDealChance(player: String): List<TBChance> {
    val catalog = listOf(
        Triple("trim", "Nebula Cut", "Kurangi total 5 poin."),
        Triple("double", "Supernova", "Gandakan nilai kartu angka berikutnya."),
        Triple("shield", "Perisai Kosmik", "Lindungi diri dari sekali melewati target."),
        Triple("gravity", "Gravitasi", "Kurangi total 3 poin."),
        Triple("echo", "Echo Turn", "Setelah kartu utama, giliranmu tetap."),
        Triple("jam", "Solar Flare", "Pasangan kehilangan giliran berikutnya."),
        Triple("meteor", "Meteor Shower", "Kurangi total 8 poin."),
        Triple("focus", "Quantum Focus", "Gandakan kartu angka berikutnya.")
    )
    return List(5) { i ->
        val item = catalog.random()
        TBChance(item.first, item.second, when(item.first) {
            "trim" -> "🌌"; "double" -> "☀️"; "shield" -> "🛡️"; "gravity" -> "🪐"
            "echo" -> "🔁"; "jam" -> "✨"; "meteor" -> "☄️"; else -> "🔭"
        }, item.third, "tb-$player-$i-${java.util.UUID.randomUUID()}")
    }
}
private fun tbPickFirst(gameId: String, players: List<String>, luck: Map<String, Int>): String? {
    val ordered = players.sorted()
    if (ordered.isEmpty() || ordered.any { luck[it] == null }) return null
    // Both players contribute an independently generated lobby draw. Replaying the
    // same two submitted draws yields the same starter on both devices.
    val key = gameId + "|" + ordered.joinToString("|") { "$it:${luck[it]}" }
    var hash = 2166136261L
    key.forEach { hash = ((hash xor it.code.toLong()) * 16777619L) and 0xffffffffL }
    return ordered[(hash % ordered.size).toInt()]
}
private fun tbReplay(rows: List<TurnBaseMessage>): TurnBaseState {
    var s = TurnBaseState()
    rows.forEach { row ->
        val meta = row.metadata
        if (meta["game"]?.jsonPrimitive?.contentOrNull != "arcade") return@forEach
        val a = (meta["action"] ?: meta["action_data"]) as? JsonObject ?: return@forEach
        val type = a["type"]?.jsonPrimitive?.contentOrNull ?: return@forEach
        if (type == "start") {
            val rawKind = a["kind"]?.jsonPrimitive?.contentOrNull
            if (rawKind != "turnbase" && rawKind != "galaxy") return@forEach
            val id = meta["gameId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val players = listOf(row.sender_id, row.recipient_id)
            val handsJson = a["hands"] as? JsonObject
            val hands = players.associateWith { tbParseCards(handsJson?.get(it)) }
            val chanceJson = a["chanceHands"] as? JsonObject
            val chance = players.associateWith { tbParseChance(chanceJson?.get(it)) }
            val deck = tbParseCards(a["deck"]).filter { it.value >= 0 }
            val waiting = a["phase"]?.jsonPrimitive?.contentOrNull == "waiting"
            s = TurnBaseState(gameId=id, players=players, phase=if(waiting) "waiting" else "playing",
                ready=if(waiting) players.associateWith { false } else emptyMap(),
                target=(a["target"]?.jsonPrimitive?.intOrNull ?: 35).coerceIn(5,999),
                turn=if(waiting) null else row.sender_id, deck=deck, hands=hands, chanceHands=chance,
                effects=players.associateWith { emptyMap() }, scores=players.associateWith { 0 })
            return@forEach
        }
        if (type == "end" && s.gameId != null && (meta["gameId"] == null || meta["gameId"]?.jsonPrimitive?.contentOrNull == s.gameId)) {
            s = TurnBaseState(); return@forEach
        }
        if (s.gameId == null || meta["gameId"]?.jsonPrimitive?.contentOrNull != s.gameId) return@forEach
        if (type == "ready" && s.phase == "waiting" && row.sender_id in s.players) {
            if (s.ready[row.sender_id] == true) return@forEach
            val draw = a["luck"]?.jsonPrimitive?.intOrNull?.coerceIn(1,100) ?: return@forEach
            val ready = s.ready + (row.sender_id to true)
            val luck = s.luck + (row.sender_id to draw)
            val both = s.players.all { ready[it] == true && luck[it] != null }
            s = s.copy(ready=ready, luck=luck, phase=if(both) "playing" else "waiting",
                turn=if(both) tbPickFirst(s.gameId!!,s.players,luck) else null, seq=s.seq+1)
            return@forEach
        }
        if (s.phase != "playing" || s.winner != null || row.sender_id != s.turn || meta["seq"]?.jsonPrimitive?.intOrNull != s.seq) return@forEach
        val other = s.players.firstOrNull { it != row.sender_id } ?: return@forEach
        val currentFx = (s.effects[row.sender_id] ?: emptyMap()).toMutableMap()
        if (currentFx["skip"] == true) {
            currentFx["skip"] = false
            s = s.copy(seq = s.seq + 1, turn = other, effects = s.effects + (row.sender_id to currentFx),
                lastAction = "⏳ Giliran dilewati karena Solar Flare.")
            return@forEach
        }
        if (type == "chance") {
            val hand = (s.chanceHands[row.sender_id] ?: emptyList()).toMutableList()
            val index = a["index"]?.jsonPrimitive?.intOrNull ?: return@forEach
            val cardId = a["cardId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (hand.getOrNull(index)?.uid != cardId) return@forEach
            val card = hand.removeAt(index)
            val fx = (s.effects[row.sender_id] ?: emptyMap()).toMutableMap()
            var total = s.total
            when(card.id) {
                "trim" -> total = (total-5).coerceAtLeast(0)
                "gravity" -> total = (total-3).coerceAtLeast(0)
                "meteor" -> total = (total-8).coerceAtLeast(0)
                "double", "focus" -> fx["doubleNext"] = true
                "shield" -> fx["shield"] = true
                "echo" -> fx["echo"] = true
                "jam" -> { val otherFx=(s.effects[other]?:emptyMap()).toMutableMap(); otherFx["skip"]=true
                    s=s.copy(effects=s.effects+(other to otherFx)) }
            }
            s=s.copy(seq=s.seq+1,total=total,chanceHands=s.chanceHands+(row.sender_id to hand),effects=s.effects+(row.sender_id to fx),lastAction="${card.icon} ${card.label}")
            return@forEach
        }
        if (type == "card") {
            val hand = (s.hands[row.sender_id] ?: emptyList()).toMutableList()
            val index = a["index"]?.jsonPrimitive?.intOrNull ?: return@forEach
            val supplied = a["card"] as? JsonObject ?: return@forEach
            val card = hand.getOrNull(index) ?: return@forEach
            if (supplied["id"]?.jsonPrimitive?.contentOrNull != card.id || card.value < 0) return@forEach
            hand.removeAt(index)
            val fx=(s.effects[row.sender_id]?:emptyMap()).toMutableMap()
            val value=card.value * if(fx["doubleNext"]==true) 2 else 1
            fx["doubleNext"]=false
            var total=s.total+value
            var deck=s.deck.toMutableList()
            if(deck.isNotEmpty()) hand.add(deck.removeAt(0))
            val hands=s.hands+(row.sender_id to hand)
            var effects=s.effects+(row.sender_id to fx)
            var scores=s.scores
            var winner:String?=null
            var turn:String?=other
            if(total>s.target) {
                if(fx["shield"]==true) { total=(s.target-1).coerceAtLeast(0);fx["shield"]=false;turn=other;effects=effects+(row.sender_id to fx) }
                else { winner=other;scores=scores+(other to ((scores[other]?:0)+3));turn=null }
            } else if(total==s.target) {
                winner=row.sender_id;scores=scores+(row.sender_id to ((scores[row.sender_id]?:0)+3));turn=null
            } else if(fx["echo"]==true) { fx["echo"]=false;turn=row.sender_id;effects=effects+(row.sender_id to fx) }
            else if(card.type=="reverse") turn=row.sender_id
            s=s.copy(seq=s.seq+1,total=total,deck=deck,hands=hands,effects=effects,scores=scores,winner=winner,turn=turn,lastAction="Kartu ${card.label} dimainkan")
        }
    }
    return s
}

@Composable
internal fun NativeTurnBaseGameScreen(onBack: () -> Unit) {
    var universeId by remember { mutableStateOf<String?>(null) }
    var myId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf(TurnBaseState()) }
    var targetInput by remember { mutableStateOf("35") }
    var selectedCard by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val refreshMutex = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun refresh(expectedGameId: String? = null) = refreshMutex.withLock {
        val id = universeId ?: return@withLock
        val attempts = if (expectedGameId == null) 1 else 6
        repeat(attempts) { attempt ->
            val loaded = tbReplay(NativeTurnBaseRepository.load(id))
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
        try { val ctx=NativeTurnBaseRepository.context();universeId=ctx.first;myId=ctx.second;partnerId=ctx.third;refresh() }
        catch(e:Exception){error=e.message ?: "Game belum dapat disiapkan."}
        finally{loading=false}
    }
    LaunchedEffect(universeId) {
        val id=universeId ?: return@LaunchedEffect
        val client=DeyandaryBackend.client;val channel=client.channel("native-turnbase-$id")
        try {
            launch { channel.postgresChangeFlow<PostgresAction>(schema="public"){this.table="couple_messages"}.collect { try{refresh()}catch(_:Exception){} } }
            channel.subscribe(blockUntilSubscribed=true)
            while(true){delay(5000);try{refresh()}catch(_:Exception){}}
        } catch(e:Exception){error=e.message ?: "Realtime belum tersambung."}
        finally{client.realtime.removeChannel(channel)}
    }
    fun send(action: JsonObject, body: String, newGameId: String? = null) {
        val uid=universeId ?: return;val sender=myId ?: return;val recipient=partnerId ?: return
        scope.launch {
            busy=true;error=null
            try {
                val metadata=buildJsonObject {
                    put("game","arcade");put("type","event")
                    put("gameId",newGameId ?: state.gameId.orEmpty());put("seq",if(newGameId!=null) 0 else state.seq)
                    put("action",action)
                }
                NativeTurnBaseRepository.send(uid,sender,recipient,metadata,body);refresh(newGameId)
            } catch(e:Exception){error=e.message ?: "Aksi belum terkirim."}
            finally{busy=false;selectedCard=null}
        }
    }
    val mine=myId?.let { state.hands[it] ?: emptyList() } ?: emptyList()
    val chances=myId?.let { state.chanceHands[it] ?: emptyList() } ?: emptyList()
    val isReady=myId?.let { state.ready[it]==true } ?: false
    val myTurn=myId!=null && state.turn==myId
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=onBack){Text("← Kembali",color=Violet)}
            Spacer(Modifier.weight(1f));Text("GAME ZONE · NATIVE",color=Muted,fontSize=9.sp,letterSpacing=1.3.sp)
        }
        Text("Turn Base",fontSize=28.sp,fontWeight=FontWeight.Bold,color=Color.White)
        Text("Capai target tepat. Jangan sampai total melewatinya.",fontSize=11.sp,color=Muted)
        when {
            loading -> CircularProgressIndicator(color=Violet,modifier=Modifier.size(22.dp))
            universeId==null -> Text(error ?: "Universe belum terhubung.",color=Rose,fontSize=12.sp)
            state.gameId==null -> {
                Text("Buat room bersama. Kalian berdua harus menekan SIAP sebelum bermain.",color=Muted,fontSize=12.sp)
                OutlinedTextField(value=targetInput,onValueChange={targetInput=it.filter(Char::isDigit).take(3)},
                    label={Text("Target angka (5–999)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Button(onClick={
                    val id=java.util.UUID.randomUUID().toString();val players=listOfNotNull(myId,partnerId)
                    val deck=tbMakeDeck();val hands=players.associateWith { deck.take(3).also { repeat(3){if(deck.isNotEmpty())deck.removeAt(0)} } }
                    val chance=players.associateWith { tbDealChance(it) }
                    val target=(targetInput.toIntOrNull() ?: 35).coerceIn(5,999)
                    val action=buildJsonObject {
                        put("type","start");put("kind","turnbase");put("phase","waiting");put("target",target)
                        put("deck",tbCardsJson(deck));put("hands",buildJsonObject{hands.forEach{(k,v)->put(k,tbCardsJson(v))}})
                        put("chanceHands",buildJsonObject{chance.forEach{(k,v)->put(k,tbChanceJsonArray(v))}})
                    }
                    send(action,"🌌 Turn Base: room menunggu kedua pemain siap.",id)
                },enabled=!busy && partnerId!=null,modifier=Modifier.fillMaxWidth(),
                    colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF51466D))) {Text(if(busy)"Menyiapkan..." else "Buat room · target ${(targetInput.toIntOrNull()?:35).coerceIn(5,999)}")}
            }
            state.phase=="waiting" -> Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    Text("ROOM MENUNGGU",color=Violet,fontWeight=FontWeight.Bold,fontSize=10.sp)
                    Text("Target: ${state.target}",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    state.players.forEach { p->
                        val draw=state.luck[p]
                        Text("${if(state.ready[p]==true)"✓" else "○"}  ${if(p==myId)"Kamu" else "Pasangan"} · ${if(draw!=null)"Angka luck $draw" else "Belum menekan luck"}",color=if(draw!=null)Aqua else Muted)
                    }
                    Text("Kalian berdua harus menekan tombol luck. Hasil undian menentukan siapa yang mulai.",color=Muted,fontSize=10.sp)
                    Button(onClick={
                        val draw=Random.nextInt(1,101)
                        send(buildJsonObject{put("type","ready");put("luck",draw)},"🍀 Aku menekan luck: $draw")
                    },enabled=!busy&&!isReady,modifier=Modifier.fillMaxWidth()){
                        Text(if(isReady)"Luck terkirim · menunggu pasangan" else "🍀 TEKAN LUCK")
                    }
                }
            }
            else -> {
                Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("TARGET ${state.target}",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.4.sp)
                        Text(state.total.toString(),color=Color.White,fontSize=48.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())
                        LinearProgressIndicator(progress={ (state.total.toFloat()/state.target).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth(),color=if(state.total>state.target)Rose else Aqua)
                        Text(if(state.winner==myId)"Kamu menang! 🏆" else if(state.winner!=null)"Pasangan menang! 🏆" else if(myTurn)"Giliranmu" else "Giliran pasangan",
                            color=if(state.winner!=null)Aqua else Violet,fontWeight=FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text("Kamu · ${state.scores[myId]?:0}",color=Violet,fontSize=11.sp)
                            Text("Pasangan · ${state.scores[partnerId]?:0}",color=Rose,fontSize=11.sp)
                        }
                        state.lastAction?.let { Text(it,color=Muted,fontSize=10.sp) }
                    }
                }
                if(state.winner==null) {
                    Text("KARTU KESEMPATAN",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.2.sp)
                    if(chances.isEmpty()) Text("Tidak ada kartu kesempatan tersisa.",color=Muted,fontSize=11.sp)
                    else chances.forEachIndexed { index, card ->
                        OutlinedButton(onClick={send(buildJsonObject{put("type","chance");put("index",index);put("cardId",card.uid)},"${card.icon} ${card.label}")},
                            enabled=!busy&&myTurn,modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("${card.icon} ${card.label}",fontWeight=FontWeight.SemiBold)
                                Text(card.description,fontSize=9.sp,color=Muted)
                            }
                        }
                    }
                    Text("KARTU UTAMA",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.2.sp)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        mine.forEachIndexed { index, card ->
                            Card(modifier=Modifier.weight(1f),shape=RoundedCornerShape(15.dp),
                                colors=CardDefaults.cardColors(containerColor=if(selectedCard==index)Color(0xFF463765) else Panel2),
                                onClick={selectedCard=if(selectedCard==index)null else index}) {
                                Column(Modifier.fillMaxWidth().padding(vertical=16.dp,horizontal=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                    Text(card.label,fontSize=24.sp,fontWeight=FontWeight.Bold,color=Color.White)
                                    Text(if(card.type=="reverse")"Balik" else "Angka",fontSize=9.sp,color=Muted)
                                }
                            }
                        }
                    }
                    Button(onClick={
                        val index=selectedCard ?: return@Button
                        val card=mine.getOrNull(index) ?: return@Button
                        send(buildJsonObject{put("type","card");put("index",index);put("card",tbCardJson(card))},
                            "🌌 Turn Base: kartu ${card.label}")
                    },enabled=!busy&&myTurn&&selectedCard!=null,modifier=Modifier.fillMaxWidth(),
                        colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF51466D))) {
                        Text(if(busy)"Menyinkronkan..." else if(myTurn)"Mainkan kartu terpilih" else "Menunggu giliran pasangan")
                    }
                } else {
                    Button(onClick={
                        val id=java.util.UUID.randomUUID().toString();val players=listOfNotNull(myId,partnerId)
                        val deck=tbMakeDeck();val hands=players.associateWith { deck.take(3).also { repeat(3){if(deck.isNotEmpty())deck.removeAt(0)} } }
                        val chance=players.associateWith { tbDealChance(it) }
                        val action=buildJsonObject {
                            put("type","start");put("kind","turnbase");put("phase","waiting");put("target",state.target)
                            put("deck",tbCardsJson(deck));put("hands",buildJsonObject{hands.forEach{(k,v)->put(k,tbCardsJson(v))}})
                            put("chanceHands",buildJsonObject{chance.forEach{(k,v)->put(k,tbChanceJsonArray(v))}})
                        }
                        send(action,"🌌 Turn Base: rematch menunggu SIAP.",id)
                    },enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Main lagi · room baru")}
                }
            }
        }
        error?.let { Text(it,color=Rose,fontSize=10.sp) }
    }
}
