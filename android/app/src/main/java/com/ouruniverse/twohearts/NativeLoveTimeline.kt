package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
private data class TimelineMomentRow(val id:String,val universe_id:String,val title:String,val story:String?=null,val moment_at:String,val kind:String="memory",val owner_id:String)
@Serializable
private data class TimelineCalendarRow(val id:String,val title:String,val notes:String?=null,val location:String?=null,val start_at:String,val timeline_enabled:Boolean=false,val event_type:String="personal")

@Composable
internal fun NativeLoveTimelineScreen(onBack:()->Unit) {
 var moments by remember { mutableStateOf<List<TimelineMomentRow>>(emptyList()) }
 var events by remember { mutableStateOf<List<TimelineCalendarRow>>(emptyList()) }
 var title by remember { mutableStateOf("") }; var story by remember { mutableStateOf("") }
 var date by remember { mutableStateOf(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))) }
 var kind by remember { mutableStateOf("memory") }; var loading by remember { mutableStateOf(true) }
 var saving by remember { mutableStateOf(false) }; var editor by remember { mutableStateOf(false) }
 var error by remember { mutableStateOf<String?>(null) }; var filter by remember { mutableStateOf("all") }
 val scope= rememberCoroutineScope()
 suspend fun load() {
  loading=true; error=null
  try {
   val universeId = NativeUniverseRepository.currentUniverseId()
   moments=DeyandaryBackend.client.from("love_timeline_moments").select {
    filter { eq("universe_id", universeId) }
    order("moment_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
    limit(300)
   }.decodeList<TimelineMomentRow>()
   events=DeyandaryBackend.client.from("couple_calendar_events").select {
    filter { eq("universe_id", universeId); eq("timeline_enabled", true) }
    order("start_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
    limit(300)
   }.decodeList<TimelineCalendarRow>()
  } catch(e:Exception){error=e.message?: "Timeline gagal dimuat."} finally{loading=false}
 }
 LaunchedEffect(Unit){load()}
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  TextButton(onClick=onBack){Text("‹ Kembali",color=Violet)}
  Text("Perjalanan kalian.",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.Bold)
  Text("Momen pilihan dan agenda kalender yang ditandai akan muncul di sini.",color=Muted,fontSize=12.sp)
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=Panel)){
   Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
    Text("TAMBAHKAN MOMEN",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold)
    OutlinedButton(onClick={editor=!editor},modifier=Modifier.fillMaxWidth()){Text(if(editor)"Tutup" else "＋ Tambah momen",color=Violet)}
    if(editor){
     OutlinedTextField(title,{title=it},label={Text("Judul momen")},modifier=Modifier.fillMaxWidth())
     OutlinedTextField(date,{date=it},label={Text("Tanggal & waktu (YYYY-MM-DDTHH:mm)")},modifier=Modifier.fillMaxWidth())
     OutlinedTextField(story,{story=it},label={Text("Cerita singkat")},modifier=Modifier.fillMaxWidth(),minLines=3)
     Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("memory","first","date","promise","milestone","celebration").forEach{v->FilterChip(kind==v,{kind=v},label={Text(v)})}}
     Button(enabled=!saving&&title.isNotBlank()&&runCatching{LocalDateTime.parse(date)}.isSuccess,onClick={
      scope.launch{saving=true;error=null
       try{
        val session=DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated ?: throw IllegalStateException("Silakan masuk kembali.")
        val uid=session.session.user?.id ?: throw IllegalStateException("Silakan masuk kembali."); val universe=NativeUniverseRepository.currentUniverseId()
        val instant=LocalDateTime.parse(date).atZone(ZoneId.of("Asia/Jakarta")).toInstant().toString()
        DeyandaryBackend.client.from("love_timeline_moments").insert(buildJsonObject{
         put("universe_id",universe);put("owner_id",uid);put("title",title.trim());put("story",story.trim().ifBlank{null})
         put("moment_at",instant);put("kind",kind);put("emoji","♡");put("color","rose")
        })
        title="";story="";editor=false;load()
       }catch(e:Exception){error=e.message?:"Gagal menyimpan momen."}finally{saving=false}
      }
     },modifier=Modifier.fillMaxWidth()){Text(if(saving)"Menyimpan..." else "Simpan momen")}
    }
   }
  }
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("all","moment","calendar").forEach{v->FilterChip(filter==v,{filter=v},label={Text(when(v){"all"->"Semua";"moment"->"Momen";else->"Kalender"})})}}
  if(loading) CircularProgressIndicator(color=Violet)
  else {
   if(filter!="calendar") moments.forEach{m->
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=Panel)){
     Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
      Text(m.kind.uppercase(),color=Violet,fontSize=9.sp,fontWeight=FontWeight.Bold)
      Text(m.title,color=Color.White,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
      m.story?.let{Text(it,color=Muted,fontSize=11.sp)}
      Text(m.moment_at,color=Aqua,fontSize=10.sp)
     }
    }
   }
   if(filter!="moment") events.forEach{e->
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=Panel)){
     Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
      Text("DARI KALENDER",color=Rose,fontSize=9.sp,fontWeight=FontWeight.Bold)
      Text(e.title,color=Color.White,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
      e.notes?.let{Text(it,color=Muted,fontSize=11.sp)};e.location?.let{Text("⌖ $it",color=Muted,fontSize=10.sp)}
      Text(e.start_at,color=Aqua,fontSize=10.sp)
     }
    }
   }
   if(moments.isEmpty()&&events.isEmpty()) Text("Belum ada cerita. Tambahkan momen pertama atau tandai agenda kalender agar masuk ke timeline.",color=Muted,fontSize=12.sp)
  }
  error?.let{Text(it,color=Rose,fontSize=11.sp)}
  OutlinedButton(onClick={scope.launch{load()}},enabled=!loading,modifier=Modifier.fillMaxWidth()){Text("Muat ulang",color=Violet)}
 }
}