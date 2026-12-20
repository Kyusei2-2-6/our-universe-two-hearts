package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
internal data class NativeProfile(
    val id: String,
    val email: String,
    val display_name: String = "Seseorang",
    val bio: String = "",
    val nickname: String? = null,
    val birth_date: String? = null,
    val hometown: String? = null,
    val love_language: String? = null,
    val favorite_things: String? = null,
    val personal_quote: String? = null,
    val accent: String = "violet"
)

internal object NativeProfileRepository {
    suspend fun getMyProfile(): NativeProfile {
        val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated
        val userId = authenticated?.session?.user?.id
            ?: error("Sesi akun tidak ditemukan. Silakan masuk kembali.")
        val visibleProfiles = DeyandaryBackend.client
            .from("profiles")
            .select()
            .decodeList<NativeProfile>()
        return visibleProfiles.firstOrNull { it.id == userId }
            ?: error("Data profil akun ini belum tersedia di database.")
    }
}

@Composable
internal fun NativeProfileCard() {
    var profile by remember { mutableStateOf<NativeProfile?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun loadProfile() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                profile = NativeProfileRepository.getMyProfile()
            } catch (error: Exception) {
                errorMessage = error.message ?: "Profil belum dapat dimuat."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadProfile() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel2)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("PROFIL AKUN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                    Text("Mengambil profil dari ruang kalian...", color = Muted, fontSize = 12.sp)
                }
                profile != null -> {
                    Text(profile!!.display_name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    if (profile!!.nickname?.isNotBlank() == true) ProfileLine("Nama panggilan", profile!!.nickname!!)
                    ProfileLine("Email", profile!!.email)
                    if (profile!!.bio.isNotBlank()) ProfileLine("Tentang", profile!!.bio)
                    if (!profile!!.birth_date.isNullOrBlank()) ProfileLine("Tanggal lahir", profile!!.birth_date!!)
                    if (!profile!!.hometown.isNullOrBlank()) ProfileLine("Asal", profile!!.hometown!!)
                    if (!profile!!.love_language.isNullOrBlank()) ProfileLine("Love language", profile!!.love_language!!)
                    if (!profile!!.favorite_things.isNullOrBlank()) ProfileLine("Hal favorit", profile!!.favorite_things!!)
                    if (!profile!!.personal_quote.isNullOrBlank()) ProfileLine("Kutipan", profile!!.personal_quote!!)
                }
                else -> {
                    Text(errorMessage ?: "Profil belum tersedia.", color = Rose, fontSize = 12.sp)
                    OutlinedButton(onClick = { loadProfile() }) { Text("Coba lagi") }
                }
            }
        }
    }
}

@Composable
private fun ProfileLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Muted, fontSize = 10.sp)
        Text(value, color = Color.White, fontSize = 13.sp)
    }
}
