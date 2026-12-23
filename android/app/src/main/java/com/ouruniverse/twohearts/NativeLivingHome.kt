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
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
private data class LivingHomeRelationship(
    val connected_on: String? = null,
    val started_on: String? = null,
    val connection_title: String? = null
)

@Composable
internal fun NativeLivingHomeSummary(onOpenUniverse: () -> Unit, onOpenBond: () -> Unit) {
    var universe by remember { mutableStateOf<NativeUniverse?>(null) }
    var members by remember { mutableIntStateOf(0) }
    var days by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        failed = false
        try {
            val result = NativeUniverseRepository.getMyUniverse()
            universe = result?.first
            members = result?.second?.size ?: 0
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
                    LivingHomeMemberDot("1", Violet)
                    LivingHomeMemberDot("2", Rose)
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                loading -> "Memeriksa keanggotaan..."
                                members >= 2 -> "Dua anggota dalam satu Universe"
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
private fun LivingHomeMemberDot(label: String, accent: Color) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(accent.copy(alpha = .16f)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
