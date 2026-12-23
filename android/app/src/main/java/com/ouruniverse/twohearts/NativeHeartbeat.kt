package com.ouruniverse.twohearts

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
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
private data class BondMoodRow(val universe_id:String,val user_id:String,val mood:String,val note:String?=null,val intensity:Int=3)
@Serializable
private data class BondPulseRow(val id:String,val universe_id:String,val sender_id:String,val recipient_id:String,val pulse_type:String,val intensity:Int=3,val created_at:String)

private object HeartbeatStore {
 suspend fun moods(space:String)=DeyandaryBackend.client.from("bond_emotions").select { filter { eq("universe_id",space) } }.decodeList<BondMoodRow>()
 suspend fun pulses(space:String)=DeyandaryBackend.client.from("bond_pulses").select { filter { eq("universe_id",space) } }.decodeList<BondPulseRow>().sortedByDescending { it.created_at }.take(12)
 suspend fun save(row:BondMoodRow,exists:Boolean) {
  val body=buildJsonObject { put("universe_id",row.universe_id);put("user_id",row.user_id);put("mood",row.mood);put("note",row.note?.let(::JsonPrimitive) ?: JsonNull);put("intensity",row.intensity) }
  if(exists) DeyandaryBackend.client.from("bond_emotions").update(body) { filter { eq("universe_id",row.universe_id);eq("user_id",row.user_id) } }
  else DeyandaryBackend.client.from("bond_emotions").insert(body)
 }
 suspend fun send(space:String,from:String,to:String,type:String,intensity:Int) {
  DeyandaryBackend.client.from("bond_pulses").insert(buildJsonObject {
   put("universe_id",space);put("sender_id",from);put("recipient_id",to);put("pulse_type",type);put("intensity",intensity.coerceIn(1,5))
  })
 }
}
private data class MoodChoice(val id:String,val label:String,val emoji:String)
private val moodChoices=listOf(MoodChoice("loved","Disayang","🥰"),MoodChoice("calm","Tenang","🌙"),MoodChoice("missing","Kangen","💗"),MoodChoice("excited","Semangat","✨"),MoodChoice("tired","Lelah","☁️"),MoodChoice("sad","Butuh peluk","🥺"))
private val pulseChoices=listOf(Triple("heartbeat","Detak hati","♡"),Triple("hug","Peluk virtual","🤍"),Triple("kiss","Cium jauh","💋"),Triple("support","Aku di sini","🫶"))

@Composable
internal fun NativeHeartbeatScreen(onBack:()->Unit) {
 val scope= rememberCoroutineScope()
 var space by remember { mutableStateOf<String?>(null) };var uid by remember { mutableStateOf<String?>(null) };var partner by remember { mutableStateOf<String?>(null) }
 var moods by remember { mutableStateOf<List<BondMoodRow>>(emptyList()) };var pulses by remember { mutableStateOf<List<BondPulseRow>>(emptyList()) }
 var mood by remember { mutableStateOf("loved") };var note by remember { mutableStateOf("") };var strength by remember { mutableIntStateOf(3) }
 var exists by remember { mutableStateOf(false) };var loading by remember { mutableStateOf(true) };var saving by remember { mutableStateOf(false) };var sending by remember { mutableStateOf(false) }
 var errorMessage by remember { mutableStateOf<String?>(null) };var info by remember { mutableStateOf<String?>(null) };var lastSent by remember { mutableLongStateOf(0L) }
 suspend fun refresh(initial:Boolean=false) {
  if(initial) loading=true
  try {
   val me=(DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated)?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
   val universe=NativeUniverseRepository.currentUniverseId()
   val members=DeyandaryBackend.client.from("universe_members").select { filter { eq("universe_id",universe) } }.decodeList<NativeUniverseMember>()
   val other=members.firstOrNull { it.user_id!=me }?.user_id
   val rows=HeartbeatStore.moods(universe);val history=HeartbeatStore.pulses(universe)
   space=universe;uid=me;partner=other;moods=rows;pulses=history
   rows.firstOrNull { it.user_id==me }?.let { mood=it.mood;note=it.note.orEmpty();strength=it.intensity.coerceIn(1,5);exists=true } ?: run { exists=false }
   errorMessage=null
  } catch(e:Exception) { errorMessage="Heartbeat belum tersedia. Periksa database Our Bond v4.5 dan koneksi." }
  finally { loading=false }
 }
 LaunchedEffect(Unit) {
  refresh(true)
  val currentSpace = space
  if (currentSpace != null) {
   val client = DeyandaryBackend.client
   val channel = client.channel("heartbeat-presence-$currentSpace")
   try {
    launch {
     channel.postgresChangeFlow<PostgresAction>(schema = "public") {
      this.table = "bond_emotions"
     }.collect { refresh() }
    }
    launch {
     channel.postgresChangeFlow<PostgresAction>(schema = "public") {
      this.table = "bond_pulses"
     }.collect { refresh() }
    }
    channel.subscribe(blockUntilSubscribed = true)
    awaitCancellation()
   } finally {
    client.realtime.removeChannel(channel)
   }
  }
 }
 val mine=moods.firstOrNull { it.user_id==uid };val theirs=moods.firstOrNull { it.user_id==partner }
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) { Text("HEARTBEAT PRESENCE",color=Violet,fontSize=9.sp,letterSpacing=1.8.sp,fontWeight=FontWeight.Bold);Text("Detak Kita",color=Color.White,fontSize=28.sp,fontWeight=FontWeight.Bold);Text("Dekat, meski sedang berjauhan.",color=Muted,fontSize=11.sp) }
   TextButton(onClick=onBack){Text("Kembali",color=Violet)}
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel2)) {
   Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
    Text("TWO HEARTS, ONE ORBIT",color=Violet,fontSize=9.sp,letterSpacing=1.5.sp,fontWeight=FontWeight.Bold)
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
     listOf("Kamu" to mine,"Pasangan" to theirs).forEach { (label,row)->Card(Modifier.weight(1f),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(11.dp)){Text(label,color=Muted,fontSize=9.sp);Text(moodChoices.firstOrNull { it.id==row?.mood }?.emoji ?: "♡",fontSize=24.sp);Text(moodChoices.firstOrNull { it.id==row?.mood }?.label ?: "Belum berbagi",color=Color.White,fontSize=10.sp,fontWeight=FontWeight.SemiBold);if(!row?.note.isNullOrBlank())Text(row?.note.orEmpty(),color=Muted,fontSize=9.sp);Text(if(row==null)"Menunggu kabar" else "Intensitas "+row.intensity+"/5",color=Muted,fontSize=8.sp)}}}
    } 
    Text(if(partner==null)"Menunggu pasangan bergabung." else "Suasana hati diperbarui otomatis.",color=Muted,fontSize=10.sp)
   }
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel)) {
   Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
    Text("SUASANA HATIKU",color=Violet,fontSize=10.sp,letterSpacing=1.5.sp,fontWeight=FontWeight.Bold);Text("Apa yang sedang kamu rasakan?",color=Color.White,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
    moodChoices.chunked(3).forEach { group->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){group.forEach { choice->val selected=mood==choice.id;OutlinedButton(onClick={mood=choice.id},modifier=Modifier.weight(1f).heightIn(min=57.dp),contentPadding=PaddingValues(2.dp),shape=RoundedCornerShape(11.dp),border=androidx.compose.foundation.BorderStroke(1.dp,if(selected)Violet else Line),colors=ButtonDefaults.outlinedButtonColors(containerColor=if(selected)Violet.copy(alpha=.13f) else Color.Transparent,contentColor=if(selected)Violet else Color.White)){Column(horizontalAlignment=Alignment.CenterHorizontally){Text(choice.emoji,fontSize=17.sp);Text(choice.label,fontSize=8.sp,maxLines=1)}}}}}
    OutlinedTextField(value=note,onValueChange={if(it.length<=180)note=it},modifier=Modifier.fillMaxWidth(),label={Text("Pesan kecil untuk pasangan")},maxLines=3,shape=RoundedCornerShape(13.dp),colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,focusedBorderColor=Violet,unfocusedBorderColor=Line,cursorColor=Violet))
    Text("Intensitas: "+strength+"/5",color=Muted,fontSize=10.sp);Slider(value=strength.toFloat(),onValueChange={strength=it.toInt().coerceIn(1,5)},valueRange=1f..5f,steps=3)
    Button(enabled=!saving&&!loading&&space!=null,onClick={scope.launch{saving=true;try{HeartbeatStore.save(BondMoodRow(space!!,uid!!,mood,note.trim().ifBlank{null},strength),exists);exists=true;info="Suasana hatimu sudah dibagikan.";refresh()}catch(e:Exception){errorMessage="Suasana hati belum tersimpan. Periksa koneksi dan akses Universe."}finally{saving=false}}},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF51466D))){Text(if(saving)"Menyimpan…" else "Bagikan suasana hati")}
   }
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel)) {
   Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
    Text("KIRIM SINYAL",color=Violet,fontSize=10.sp,letterSpacing=1.5.sp,fontWeight=FontWeight.Bold);Text("Satu detak kecil saat kata-kata belum cukup.",color=Muted,fontSize=10.sp)
    pulseChoices.forEach { item->OutlinedButton(enabled=!sending&&!loading&&partner!=null,onClick={scope.launch{val now=System.currentTimeMillis();if(now-lastSent<4500)info="Tunggu sebentar sebelum mengirim sinyal lagi." else try{sending=true;lastSent=now;HeartbeatStore.send(space!!,uid!!,partner!!,item.first,mine?.intensity?:strength);info=item.second+" sudah terkirim.";pulses=HeartbeatStore.pulses(space!!)}catch(e:Exception){errorMessage="Sinyal belum terkirim. Coba lagi setelah koneksi pulih."}finally{sending=false}}},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),border=androidx.compose.foundation.BorderStroke(1.dp,Line),colors=ButtonDefaults.outlinedButtonColors(contentColor=Color.White)){Text(item.third+"   "+item.second)}}
   }
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel)) {
   Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
    Text("DETAK TERAKHIR",color=Violet,fontSize=10.sp,letterSpacing=1.5.sp,fontWeight=FontWeight.Bold)
    if(pulses.isEmpty())Text("Belum ada sinyal. Kirim detak pertama kalian.",color=Muted,fontSize=10.sp)
    pulses.take(8).forEach { pulse->val mineSent=pulse.sender_id==uid;val label=pulseChoices.firstOrNull{it.first==pulse.pulse_type}?.second?: "Sinyal";Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(if(mineSent)"♡" else "♥",color=if(mineSent)Violet else Rose,fontSize=20.sp);Column(Modifier.weight(1f).padding(start=9.dp)){Text((if(mineSent)"Kamu mengirim " else "Pasangan mengirim ")+label,color=Color.White,fontSize=10.sp);Text(formatNativePulseTime(pulse.created_at),color=Muted,fontSize=9.sp)};Text("♥".repeat(pulse.intensity.coerceIn(1,5)),color=Rose,fontSize=9.sp)};HorizontalDivider(color=Line)}
   }
  }
  if(loading)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Violet,trackColor=Panel2)
  errorMessage?.let{Text(it,color=Rose,fontSize=10.sp)};info?.let{Text(it,color=Aqua,fontSize=10.sp)}
  Text("Pembaruan langsung melalui Supabase Realtime · hanya dalam Universe privat kalian.",color=Muted,fontSize=9.sp)
 }
}
private fun formatNativePulseTime(value:String):String=runCatching{DateTimeFormatter.ofPattern("d MMM · HH:mm").withZone(ZoneId.systemDefault()).format(Instant.parse(value))}.getOrDefault(value)
