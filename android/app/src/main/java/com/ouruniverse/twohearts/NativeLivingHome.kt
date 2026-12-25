package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
private data class LivingHomeRelationship(
    val connected_on: String? = null,
    val started_on: String? = null,
    val connection_title: String? = null
)

@Serializable
private data class LivingHomeMemberProfile(val id: String, val display_name: String = "")

@Serializable
private data class LivingHomePlanet(val id: String)

@Serializable
private data class LivingHomePlanetEntry(val entry_id: String)

@Serializable
private data class LivingHomeStory(val id: String)

@Composable
internal fun NativeLivingHomeSummary(onOpenUniverse: () -> Unit, onOpenBond: () -> Unit) {
    var universe by remember { mutableStateOf<NativeUniverse?>(null) }
    var members by remember { mutableIntStateOf(0) }
    var myDisplayName by remember { mutableStateOf("Kamu") }
    var partnerDisplayName by remember { mutableStateOf("Pasangan") }
    var days by remember { mutableStateOf<Long?>(null) }
    var planetCount by remember { mutableIntStateOf(0) }
    var memoryCount by remember { mutableIntStateOf(0) }
    var storyCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        failed = false
        try {
            val auth = DeyandaryBackend.client.auth
            // Wait for Supabase Auth to restore its persisted session before querying RLS-protected data.
            auth.sessionStatus.first { it !is SessionStatus.Initializing }
            var result: Pair<NativeUniverse, List<NativeUniverseMember>>? = null
            var lastError: Exception? = null
            repeat(3) { attempt ->
                try {
                    result = NativeUniverseRepository.getMyUniverse()
                    lastError = null
                    return@repeat
                } catch (e: Exception) {
                    lastError = e
                    if (attempt < 2) delay(700L * (attempt + 1))
                }
            }
            lastError?.let { throw it }
            universe = result?.first
            members = result?.second?.size ?: 0
            val myId = (DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated)?.session?.user?.id
            val visibleProfiles = if (result != null) {
                DeyandaryBackend.client.from("profiles").select().decodeList<LivingHomeMemberProfile>()
            } else emptyList()
            val myMember = result?.second?.firstOrNull { it.user_id == myId }
            val partnerMember = result?.second?.firstOrNull { it.user_id != myId }
            myDisplayName = visibleProfiles.firstOrNull { it.id == myMember?.user_id }?.display_name?.takeIf { it.isNotBlank() } ?: "Kamu"
            partnerDisplayName = visibleProfiles.firstOrNull { it.id == partnerMember?.user_id }?.display_name?.takeIf { it.isNotBlank() } ?: "Pasangan"
            val spaceId = result?.first?.id
            if (spaceId != null) {
                val planets = DeyandaryBackend.client.from("planets").select {
                    filter { eq("universe_id", spaceId) }
                    limit(2000)
                }.decodeList<LivingHomePlanet>()
                val links = DeyandaryBackend.client.from("planet_entries").select {
                    filter { eq("universe_id", spaceId) }
                    limit(2000)
                }.decodeList<LivingHomePlanetEntry>()
                val activeStories = DeyandaryBackend.client.from("stories").select {
                    filter { eq("universe_id", spaceId); gt("expires_at", java.time.Instant.now().toString()) }
                    limit(2000)
                }.decodeList<LivingHomeStory>()
                planetCount = planets.size
                memoryCount = links.size
                storyCount = activeStories.size
            } else {
                planetCount = 0
                memoryCount = 0
                storyCount = 0
            }
            val profile = result?.first?.let { space ->
                DeyandaryBackend.client.from("couple_relationship_profiles").select {
                    filter { eq("universe_id", space.id) }
                }.decodeList<LivingHomeRelationship>().firstOrNull()
            }
            val date = profile?.connected_on ?: profile?.started_on
            days = date?.let { runCatching {
                ChronoUnit.DAYS.between(LocalDate.parse(it), LocalDate.now()).coerceAtLeast(0)
            }.getOrNull() }
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Panel2)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("YOUR SHARED UNIVERSE", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                        Text(universe?.name ?: if (loading) "Menyelaraskan ruang..." else "Universe kalian", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Rose, modifier = Modifier.size(22.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    LivingHomeMemberDot(myDisplayName.take(1).uppercase(), Violet)
                    LivingHomeMemberDot(partnerDisplayName.take(1).uppercase(), Rose)
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                loading -> "Memeriksa keanggotaan..."
                                members >= 2 -> "$myDisplayName & $partnerDisplayName"
                                members == 1 -> "Universe menunggu pasangan"
                                else -> "Hubungkan akun ke Universe"
                            },
                            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium
                        )
                        Text("Akses privat untuk dua akun terdaftar", color = Muted, fontSize = 9.sp)
                    }
                    TextButton(onClick = onOpenUniverse) { Text("Buka", color = Violet, fontSize = 10.sp) }
                }
                HorizontalDivider(color = Line)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { LivingHomeMetric("PLANET", planetCount.toString()) }
                    Box(Modifier.weight(1f)) { LivingHomeMetric("KENANGAN", memoryCount.toString()) }
                    Box(Modifier.weight(1f)) { LivingHomeMetric("STORY AKTIF", storyCount.toString()) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("PERJALANAN KALIAN", color = Muted, fontSize = 9.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
                        Text(days?.let { "$it hari bersama" } ?: "Tanggal perjalanan belum diatur", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onOpenBond) { Text("Our Bond", color = Violet, fontSize = 10.sp) }
                }
            }
        }
        if (failed) {
            Text("Ringkasan belum dapat dimuat. Periksa koneksi lalu coba lagi.", color = Muted, fontSize = 10.sp)
            TextButton(onClick = { scope.launch { refresh() } }) { Text("Coba lagi", color = Violet) }
        }
    }
}

@Composable
private fun LivingHomeMetric(label: String, value: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Panel).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 8.sp, letterSpacing = .5.sp, maxLines = 1)
    }
}

@Composable
private fun LivingHomeMemberDot(label: String, accent: Color) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(accent.copy(alpha = .16f)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
