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
import java.util.UUID

@Serializable
private data class RouletteMessage(
    val id:String,val universe_id:String,val sender_id:String,val recipient_id:String,
    val kind:String,val body:String?=null,val metadata:JsonObject=JsonObject(emptyMap()),val created_at:String=""
)
private data class RouletteChance(val id:String,val label:String,val icon:String,val desc:String,val uid:String)
private data class RouletteState(
    val gameId:String?=null,val players:List<String> = emptyList(),val phase:String?=null,
    val ready:Map<String,Boolean> = emptyMap(),val luck:Map<String,Int> = emptyMap(),val turn:String?=null,val seq:Int=0,
    val capsules:List<String> = emptyList(),val chance:Map<String,List<RouletteChance>> = emptyMap(),
    val effects:Map<String,Map<String,Boolean>> = emptyMap(),val scores:Map<String,Int> = emptyMap(),
    val winner:String?=null,val lastAction:String?=null
)
private object NativeRouletteRepository {
    suspend fun context():Triple<String,String,String>{
        val client=DeyandaryBackend.client
        val uid=(client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)?.session?.user?.id
            ?: error("Sesi akun tidak ditemukan.")
        val members=client.from("universe_members").select().decodeList<NativeUniverseMember>()
        val mine=members.firstOrNull{it.user_id==uid}?:error("Hubungkan akun ke Universe terlebih dahulu.")
        val partner=members.firstOrNull{it.universe_id==mine.universe_id&&it.user_id!=uid}
            ?:error("Pasanganmu belum bergabung ke Universe.")
        return Triple(mine.universe_id,uid,partner.user_id)
    }
    suspend fun load(universeId:String):List<RouletteMessage> =
        DeyandaryBackend.client.from("couple_messages").select {
            filter { eq("universe_id", universeId) }
            order("created_at", Order.DESCENDING)
            limit(500)
        }.decodeList<RouletteMessage>()
            .filter { it.metadata["game"]?.jsonPrimitive?.contentOrNull == "arcade" }
            .sortedWith(compareBy<RouletteMessage> { it.created_at }.thenBy { it.id })
    suspend fun send(universeId:String,sender:String,recipient:String,metadata:JsonObject,body:String){
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject{
            put("universe_id",universeId);put("sender_id",sender);put("recipient_id",recipient)
            put("kind","text");put("body",body);put("metadata",metadata)
        })
    }
}
private val rouletteCatalog=listOf(
    listOf("shield","Bomb Shield","🛡️","Selamat dari satu bom yang kamu buka."),
    listOf("defuse","Defuser","🧰","Jinakkan satu kapsul bom secara acak."),
    listOf("peek","X-Ray","👁️","Tandai kapsul bom agar bisa dihindari."),
    listOf("double","Lucky Star","⭐","Kapsul aman berikutnya memberi 2 poin."),
    listOf("steal","Score Swipe","🪄","Ambil 1 poin dari pasangan."),
    listOf("shuffle","Chaos Shuffle","🔀","Acak ulang posisi kapsul tersisa."),
    listOf("bonus","Golden Fuse","🏅","Dapatkan 2 poin langsung."),
    listOf("freeze","Time Freeze","⏳","Lewati giliran pasangan berikutnya.")
)
private fun rouletteDeal(player:String)=List(5){i->
    val item=rouletteCatalog.random()
    RouletteChance(item[0],item[1],item[2],item[3],"$player-$i-${UUID.randomUUID()}")
}
private fun rouletteChanceJson(c:RouletteChance)=buildJsonObject{
    put("id",c.id);put("label",c.label);put("icon",c.icon);put("desc",c.desc);put("uid",c.uid)
}
private fun rouletteParseChance(e:JsonElement?): List<RouletteChance> =(e as? JsonArray)?.mapNotNull{
    val o=it as? JsonObject?:return@mapNotNull null
    val id=o["id"]?.jsonPrimitive?.contentOrNull?:return@mapNotNull null
    RouletteChance(id,o["label"]?.jsonPrimitive?.contentOrNull?:id,o["icon"]?.jsonPrimitive?.contentOrNull?:"✦",
        o["desc"]?.jsonPrimitive?.contentOrNull?:"",o["uid"]?.jsonPrimitive?.contentOrNull?:id)
}?:emptyList()
private fun roulettePickFirst(gameId:String,players:List<String>,luck:Map<String,Int>):String?{
    val ordered=players.sorted();if(ordered.isEmpty()||ordered.any{luck[it]==null})return null
    val key=gameId+"|"+ordered.joinToString("|"){"$it:${luck[it]}"};var hash=2166136261L
    key.forEach{hash=((hash xor it.code.toLong())*16777619L) and 0xffffffffL}
    return ordered[(hash%ordered.size).toInt()]
}
private fun rouletteShuffle(items:List<String>):List<String>{
    val result=items.toMutableList()
    for(i in result.lastIndex downTo 1){val j=kotlin.random.Random.nextInt(i+1);val x=result[i];result[i]=result[j];result[j]=x}
    return result
}
private fun rouletteReplay(rows:List<RouletteMessage>):RouletteState{
    var s=RouletteState()
    rows.forEach{row->
        val meta=row.metadata
        if(meta["game"]?.jsonPrimitive?.contentOrNull!="arcade")return@forEach
        val a=(meta["action"]?:meta["action_data"]) as? JsonObject?:return@forEach
        val type=a["type"]?.jsonPrimitive?.contentOrNull?:return@forEach
        if(type=="start"){
            if(a["kind"]?.jsonPrimitive?.contentOrNull!="roulette")return@forEach
            val id=meta["gameId"]?.jsonPrimitive?.contentOrNull?:return@forEach
            val players=listOf(row.sender_id,row.recipient_id)
            val waiting=a["phase"]?.jsonPrimitive?.contentOrNull=="waiting"
            val ch=a["chanceHands"] as? JsonObject
            s=RouletteState(gameId=id,players=players,phase=if(waiting)"waiting" else "playing",
                ready=if(waiting)players.associateWith{false}else emptyMap(),luck=emptyMap(),
                turn=if(waiting)null else row.sender_id,
                capsules=(a["capsules"] as? JsonArray)?.mapNotNull{it.jsonPrimitive.contentOrNull}?:listOf("safe","safe","safe","safe","bomb"),
                chance=players.associateWith{rouletteParseChance(ch?.get(it))},
                effects=players.associateWith{emptyMap()},scores=players.associateWith{0})
            return@forEach
        }
        if(type=="end"&&s.gameId!=null&&(meta["gameId"]==null||meta["gameId"]?.jsonPrimitive?.contentOrNull==s.gameId)){
            s=RouletteState();return@forEach
        }
        if(s.gameId==null||meta["gameId"]?.jsonPrimitive?.contentOrNull!=s.gameId)return@forEach
        if(type=="ready"&&s.phase=="waiting"&&row.sender_id in s.players){
            if(s.ready[row.sender_id]==true)return@forEach
            val draw=a["luck"]?.jsonPrimitive?.intOrNull?.takeIf{it in 1..100}?:return@forEach
            val ready=s.ready+(row.sender_id to true);val luck=s.luck+(row.sender_id to draw)
            val both=s.players.all{ready[it]==true&&luck[it]!=null}
            s=s.copy(ready=ready,luck=luck,phase=if(both)"playing" else "waiting",turn=if(both)roulettePickFirst(s.gameId!!,s.players,luck) else null,seq=s.seq+1)
            return@forEach
        }
        if(s.phase!="playing"||s.winner!=null||row.sender_id!=s.turn||meta["seq"]?.jsonPrimitive?.intOrNull!=s.seq)return@forEach
        val other=s.players.firstOrNull{it!=row.sender_id}?:return@forEach
        val effects=s.effects.mapValues{it.value.toMutableMap()}.toMutableMap()
        val own=effects[row.sender_id]?:mutableMapOf()
        if (own["skip"] == true) {
            own["skip"] = false
            effects[row.sender_id] = own
            s = s.copy(seq = s.seq + 1, turn = other, effects = effects.mapValues { it.value.toMap() },
                lastAction = "⏳ Giliran dilewati karena Time Freeze.")
            return@forEach
        }
        var capsules=s.capsules
        var scores=s.scores
        var turn: String?=other
        var winner:String?=null
        if(type=="chance"){
            val hand=(s.chance[row.sender_id]?:emptyList()).toMutableList()
            val index=a["index"]?.jsonPrimitive?.intOrNull?:return@forEach
            val cardId=a["cardId"]?.jsonPrimitive?.contentOrNull?:return@forEach
            if(hand.getOrNull(index)?.uid!=cardId)return@forEach
            val card=hand.removeAt(index)
            when(card.id){
                "shield"->own["shield"]=true
                "defuse"->{val indexBomb=capsules.indexOf("bomb");if(indexBomb>=0)capsules=capsules.toMutableList().also{it[indexBomb]="safe"}}
                "peek"->own["peek"]=true
                "double"->own["doubleNext"]=true
                "steal"->scores=scores+(row.sender_id to ((scores[row.sender_id]?:0)+1))+(other to ((scores[other]?:0)-1).coerceAtLeast(0))
                "shuffle"->capsules=(a["shuffledCapsules"] as? JsonArray)?.mapNotNull{it.jsonPrimitive.contentOrNull}?:capsules
                "bonus"->scores=scores+(row.sender_id to ((scores[row.sender_id]?:0)+2))
                "freeze"->{val fx=effects[other]?:mutableMapOf();fx["skip"]=true;effects[other]=fx}
            }
            effects[row.sender_id]=own
            s=s.copy(seq=s.seq+1,chance=s.chance+(row.sender_id to hand),capsules=capsules,
                effects=effects.mapValues{it.value.toMap()},scores=scores,lastAction="${card.icon} ${card.label}")
            return@forEach
        }
        if(type=="roulette"){
            val index=a["index"]?.jsonPrimitive?.intOrNull?:return@forEach
            if(index !in capsules.indices)return@forEach
            val result=capsules[index];capsules=capsules.toMutableList().also{it.removeAt(index)}
            own["peek"]=false
            if(result=="bomb"&&own["shield"]==true){
                own["shield"]=false;scores=scores+(row.sender_id to ((scores[row.sender_id]?:0)+1))
                
            }else if(result=="bomb"){
                winner=other;scores=scores+(other to ((scores[other]?:0)+3));turn=null
            }else{
                val points=if(own["doubleNext"]==true)2 else 1
                own["doubleNext"]=false;scores=scores+(row.sender_id to ((scores[row.sender_id]?:0)+points))
                
            }
            if(capsules.isEmpty())capsules=(a["nextCapsules"] as? JsonArray)?.mapNotNull{it.jsonPrimitive.contentOrNull}?:emptyList()
            effects[row.sender_id]=own
            s=s.copy(seq=s.seq+1,capsules=capsules,effects=effects.mapValues{it.value.toMap()},scores=scores,
                winner=winner,turn=turn,lastAction=if(result=="bomb")"💥 Kapsul berisi bom!" else "✨ Kapsul aman! + poin")
        }
    }
    return s
}

@Composable
internal fun NativeCosmicRouletteScreen(onBack:()->Unit){
    var universeId by remember{mutableStateOf<String?>(null)}
    var myId by remember{mutableStateOf<String?>(null)}
    var partnerId by remember{mutableStateOf<String?>(null)}
    var state by remember{mutableStateOf(RouletteState())}
    var selectedChance by remember{mutableStateOf<Int?>(null)}
    var selectedCapsule by remember{mutableStateOf<Int?>(null)}
    var loading by remember{mutableStateOf(true)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val scope= rememberCoroutineScope()
    val refreshMutex = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun refresh(expectedGameId: String? = null) = refreshMutex.withLock {
        val id = universeId ?: return@withLock
        val attempts = if (expectedGameId == null) 1 else 6
        repeat(attempts) { attempt ->
            val loaded = rouletteReplay(NativeRouletteRepository.load(id))
            if (expectedGameId == null || loaded.gameId == expectedGameId) {
                state = loaded
                error = null
                return@withLock
            }
            if (attempt < attempts - 1) delay(250)
        }
        error = "Room tersimpan, tetapi belum terbaca. Sedang mencoba sinkronisasi; tarik ulang beberapa saat lagi."
    }
    LaunchedEffect(Unit){
        try{val ctx=NativeRouletteRepository.context();universeId=ctx.first;myId=ctx.second;partnerId=ctx.third;refresh()}
        catch(e:Exception){error=e.message?:"Game belum dapat disiapkan."}
        finally{loading=false}
    }
    LaunchedEffect(universeId){
        val id=universeId?:return@LaunchedEffect
        val client=DeyandaryBackend.client;val channel=client.channel("native-roulette-$id")
        try{
            launch{channel.postgresChangeFlow<PostgresAction>(schema="public"){this.table="couple_messages"}.collect{try{refresh()}catch(_:Exception){}}}
            channel.subscribe(blockUntilSubscribed=true)
            while(true){delay(5000);try{refresh()}catch(_:Exception){}}
        }catch(e:Exception){error=e.message?:"Realtime belum tersambung."}
        finally{client.realtime.removeChannel(channel)}
    }
    fun send(action:JsonObject,body:String,newGameId:String?=null){
        val uid=universeId?:return;val sender=myId?:return;val recipient=partnerId?:return
        scope.launch{
            busy=true;error=null
            try{
                val metadata=buildJsonObject{
                    put("game","arcade");put("type","event");put("gameId",newGameId?:state.gameId.orEmpty())
                    put("seq",if(newGameId!=null)0 else state.seq);put("action",action)
                }
                NativeRouletteRepository.send(uid,sender,recipient,metadata,body);refresh(newGameId)
            }catch(e:Exception){error=e.message?:"Aksi belum terkirim."}
            finally{busy=false;selectedChance=null;selectedCapsule=null}
        }
    }
    fun startRoom(){
        val id=UUID.randomUUID().toString();val players=listOfNotNull(myId,partnerId)
        val chance=players.associateWith{rouletteDeal(it)}
        val action=buildJsonObject{
            put("type","start");put("kind","roulette");put("phase","waiting")
            put("capsules",JsonArray(rouletteShuffle(listOf("safe","safe","safe","safe","bomb")).map{JsonPrimitive(it)}))
            put("chanceHands",buildJsonObject{chance.forEach{(k,v)->put(k,JsonArray(v.map(::rouletteChanceJson)))}})
        }
        send(action,"💣 Cosmic Bomb Roulette: room menunggu kedua pemain siap.",id)
    }
    val mine=myId?.let{state.chance[it]?:emptyList()}?:emptyList()
    val isReady=myId?.let{state.ready[it]==true}?:false
    val myTurn=myId!=null&&state.turn==myId
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick=onBack){Text("← Kembali",color=Violet)}
            Spacer(Modifier.weight(1f));Text("GAME ZONE · NATIVE",color=Muted,fontSize=9.sp,letterSpacing=1.2.sp)
        }
        Text("Cosmic Bomb Roulette",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color.White)
        Text("Pilih kapsul, kumpulkan poin, dan jangan sampai membuka bom.",fontSize=11.sp,color=Muted)
        when{
            loading->CircularProgressIndicator(color=Violet,modifier=Modifier.size(22.dp))
            universeId==null->Text(error?:"Universe belum terhubung.",color=Rose,fontSize=12.sp)
            state.gameId==null->{
                Text("Buat room bersama. Kedua pemain harus menekan SIAP sebelum permainan dimulai.",color=Muted,fontSize=12.sp)
                Button(onClick={startRoom()},enabled=!busy&&partnerId!=null,modifier=Modifier.fillMaxWidth()){
                    Text(if(busy)"Menyiapkan room..." else "Buat room baru")
                }
            }
            state.phase=="waiting"->Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text("ROOM MENUNGGU",color=Violet,fontWeight=FontWeight.Bold,fontSize=10.sp)
                    state.players.forEach{p->val draw=state.luck[p];Text("${if(draw!=null)"✓" else "○"}  ${if(p==myId)"Kamu" else "Pasangan"} · ${draw?.let{"Luck $it"}?:"Belum mengundi"}",
                        color=if(draw!=null)Aqua else Muted)}
                    Button(onClick={val draw=kotlin.random.Random.nextInt(1,101);send(buildJsonObject{put("type","ready");put("luck",draw)},"🍀 Aku menekan luck: $draw")},enabled=!busy&&!isReady,modifier=Modifier.fillMaxWidth()){
                        Text(if(isReady)"Luck terkirim · menunggu pasangan" else "🍀 TEKAN LUCK")
                    }
                }
            }
            else->{
                Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("SKOR",color=Violet,fontWeight=FontWeight.Bold,fontSize=10.sp,letterSpacing=1.3.sp)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text("Kamu · ${state.scores[myId]?:0}",color=Aqua,fontWeight=FontWeight.Bold)
                            Text("Pasangan · ${state.scores[partnerId]?:0}",color=Rose,fontWeight=FontWeight.Bold)
                        }
                        Text(if(state.winner==myId)"Kamu menang! 🏆" else if(state.winner!=null)"Pasangan menang! 🏆" else if(myTurn)"Giliranmu — pilih kapsul" else "Giliran pasangan memilih kapsul",
                            color=if(state.winner!=null)Aqua else Violet,fontWeight=FontWeight.SemiBold)
                        state.lastAction?.let{Text(it,color=Muted,fontSize=10.sp)}
                    }
                }
                if(state.winner==null){
                    Text("KARTU KESEMPATAN",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.2.sp)
                    mine.forEachIndexed{index,card->
                        OutlinedButton(onClick={selectedChance=index},enabled=myTurn&&!busy,modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.fillMaxWidth()){
                                Text("${card.icon} ${card.label}",fontWeight=FontWeight.SemiBold)
                                Text(card.desc,fontSize=9.sp,color=Muted)
                            }
                        }
                    }
                    if(selectedChance!=null){
                        val card=mine.getOrNull(selectedChance!!)
                        if(card!=null)Card(colors=CardDefaults.cardColors(containerColor=Panel2)){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("Gunakan ${card.label}?",color=Color.White,fontWeight=FontWeight.Bold)
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    TextButton(onClick={selectedChance=null}){Text("Batal")}
                                    Button(onClick={
                                        val action=buildJsonObject{
                                            put("type","chance");put("index",selectedChance!!);put("cardId",card.uid)
                                            if(card.id=="shuffle")put("shuffledCapsules",JsonArray(rouletteShuffle(state.capsules).map{JsonPrimitive(it)}))
                                        }
                                        send(action,"✨ ${card.label} digunakan.")
                                    },enabled=!busy){Text("Gunakan")}
                                }
                            }
                        }
                    }
                    Text("KAPSUL · ${state.capsules.size} TERSISA",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.2.sp)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        state.capsules.forEachIndexed{index,value->
                            val revealed=state.effects[myId]?.get("peek")==true&&value=="bomb"
                            Card(modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp),
                                colors=CardDefaults.cardColors(containerColor=if(revealed)Color(0xFF653B4B) else Panel2),
                                onClick={selectedCapsule=index}){
                                Column(Modifier.fillMaxWidth().padding(vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    Text(if(revealed)"💥" else "💣",fontSize=22.sp)
                                    Text("${index+1}",fontSize=9.sp,color=Muted)
                                }
                            }
                        }
                    }
                    if(selectedCapsule!=null&&selectedCapsule!! in state.capsules.indices){
                        Card(colors=CardDefaults.cardColors(containerColor=Panel2)){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("Buka kapsul nomor ${selectedCapsule!!+1}?",color=Color.White,fontWeight=FontWeight.Bold)
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    TextButton(onClick={selectedCapsule=null}){Text("Batal")}
                                    Button(onClick={
                                        val next=if(state.capsules.size==1)rouletteShuffle(listOf("safe","safe","safe","safe","bomb")) else emptyList()
                                        val action=buildJsonObject{
                                            put("type","roulette");put("index",selectedCapsule!!)
                                            if(next.isNotEmpty())put("nextCapsules",JsonArray(next.map{JsonPrimitive(it)}))
                                        }
                                        send(action,"🔮 Kapsul dibuka.")
                                    },enabled=myTurn&&!busy){Text("Buka kapsul")}
                                }
                            }
                        }
                    }
                }else{
                    Button(onClick={startRoom()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Main lagi · room baru")}
                }
            }
        }
        error?.let{Text(it,color=Rose,fontSize=10.sp)}
    }
}
