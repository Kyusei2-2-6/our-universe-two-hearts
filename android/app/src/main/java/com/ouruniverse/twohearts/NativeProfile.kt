package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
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
        val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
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
internal fun NativeProfileScreen() {
    if (!DeyandaryBackend.isConfigured()) {
        AuthScreen()
        return
    }

    val sessionStatus by DeyandaryBackend.client.auth.sessionStatus.collectAsState()
    when (sessionStatus) {
        is SessionStatus.Authenticated -> {
            val scope = rememberCoroutineScope()
            var signingOut by remember { mutableStateOf(false) }
            var signOutError by remember { mutableStateOf<String?>(null) }

            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(17.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("YOUR IDENTITY", color = Violet, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp)
                    Text("Profile", color = Color.White, fontSize = 29.sp,
                        fontWeight = FontWeight.Bold)
                    Text("Ruang pribadi untuk identitas dan akunmu.", color = Muted,
                        fontSize = 12.sp)
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(68.dp).clip(CircleShape)
                                .background(Violet.copy(alpha = .15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = null,
                                tint = Violet, modifier = Modifier.size(36.dp))
                        }
                        Spacer(Modifier.width(15.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Akun Deyandary", color = Color.White,
                                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Identitas pribadimu di shared universe.", color = Muted,
                                fontSize = 11.sp, lineHeight = 16.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(Aqua))
                                Spacer(Modifier.width(6.dp))
                                Text("Terhubung", color = Aqua, fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                NativeProfileCard()

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("PENGATURAN APLIKASI", color = Violet, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    UpdateCard()
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Panel)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Security, null, tint = Aqua)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Keamanan akun", color = Color.White,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Autentikasi dikelola secara aman oleh Supabase.",
                                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                            }
                        }
                    }
                }

                if (signOutError != null) {
                    Text(signOutError!!, color = Rose, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            signingOut = true
                            signOutError = null
                            try {
                                DeyandaryBackend.signOut()
                            } catch (error: Exception) {
                                signOutError = error.message ?: "Gagal keluar dari akun."
                            } finally {
                                signingOut = false
                            }
                        }
                    },
                    enabled = !signingOut,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose)
                ) {
                    if (signingOut) {
                        CircularProgressIndicator(Modifier.size(17.dp), color = Rose,
                            strokeWidth = 2.dp)
                        Spacer(Modifier.width(9.dp))
                    } else {
                        Icon(Icons.Rounded.Logout, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (signingOut) "Keluar..." else "Keluar dari akun")
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        else -> AuthScreen()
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
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel2)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Badge, null, tint = Violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("INFORMASI PROFIL", color = Violet, fontSize = 10.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { loadProfile() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Refresh, "Muat ulang profil", tint = Muted,
                        modifier = Modifier.size(17.dp))
                }
            }
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Violet,
                        strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Mengambil profil dari database...", color = Muted, fontSize = 12.sp)
                }
                profile != null -> {
                    Text(profile!!.display_name, color = Color.White, fontSize = 22.sp,
                        fontWeight = FontWeight.Bold)
                    if (profile!!.nickname?.isNotBlank() == true)
                        ProfileLine("Nama panggilan", profile!!.nickname!!)
                    ProfileLine("Email", profile!!.email)
                    if (profile!!.bio.isNotBlank()) ProfileLine("Tentang", profile!!.bio)
                    if (!profile!!.birth_date.isNullOrBlank())
                        ProfileLine("Tanggal lahir", profile!!.birth_date!!)
                    if (!profile!!.hometown.isNullOrBlank())
                        ProfileLine("Asal", profile!!.hometown!!)
                    if (!profile!!.love_language.isNullOrBlank())
                        ProfileLine("Love language", profile!!.love_language!!)
                    if (!profile!!.favorite_things.isNullOrBlank())
                        ProfileLine("Hal favorit", profile!!.favorite_things!!)
                    if (!profile!!.personal_quote.isNullOrBlank())
                        ProfileLine("Kutipan pribadi", profile!!.personal_quote!!)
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
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Muted, fontSize = 10.sp)
        Text(value, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
