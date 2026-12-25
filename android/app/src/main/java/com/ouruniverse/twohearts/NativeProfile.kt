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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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

    suspend fun updateMyProfile(
        displayName: String,
        bio: String,
        nickname: String,
        birthDate: String,
        hometown: String,
        loveLanguage: String,
        favoriteThings: String,
        personalQuote: String
    ) {
        val authenticated = DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated
        val userId = authenticated?.session?.user?.id
            ?: error("Sesi akun tidak ditemukan. Silakan masuk kembali.")
        if (displayName.isBlank()) error("Nama tampilan tidak boleh kosong.")
        val values = buildJsonObject {
            put("display_name", displayName.trim())
            put("bio", bio.trim())
            put("nickname", nickname.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("birth_date", birthDate.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("hometown", hometown.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("love_language", loveLanguage.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("favorite_things", favoriteThings.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("personal_quote", personalQuote.trim().takeIf { it.isNotEmpty() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
        }
        DeyandaryBackend.client.from("profiles").update(values) {
            filter { eq("id", userId) }
        }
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
                    NativeStorageCard()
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
private fun NativeStorageCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<NativeStorageMaintenance.Snapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reclaimedBytes by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                snapshot = withContext(Dispatchers.IO) {
                    NativeStorageMaintenance.snapshot(context.applicationContext)
                }
            } catch (_: Exception) {
                errorMessage = "Informasi penyimpanan belum dapat dibaca."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Storage, null, tint = Aqua)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("PENYIMPANAN APLIKASI", color = Aqua, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text(
                        snapshot?.let { "Data privat " + formatStorageBytes(it.totalBytes) }
                            ?: "Mengukur penggunaan ruang aplikasi…",
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(onClick = { refresh() }, enabled = !loading) {
                    Icon(Icons.Rounded.Refresh, "Perbarui ukuran", tint = Muted)
                }
            }
            snapshot?.let { value ->
                StorageUsageLine("File aplikasi", value.appFilesBytes)
                StorageUsageLine("Cache", value.cacheBytes)
                StorageUsageLine("Code cache", value.codeCacheBytes)
                StorageUsageLine("File aplikasi eksternal", value.externalFilesBytes)
            }
            Text(
                "Pembersihan hanya menyentuh foto sementara Cosmic Scanner yang tertinggal lebih dari 24 jam. Kenangan, dokumen, dan file pribadi tidak dihapus.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
            reclaimedBytes?.let {
                Text(
                    if (it > 0L) "Cache sementara dibersihkan: " + formatStorageBytes(it)
                    else "Tidak ada file sementara lama yang perlu dibersihkan.",
                    color = Aqua, fontSize = 10.sp
                )
            }
            errorMessage?.let { Text(it, color = Rose, fontSize = 10.sp) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        loading = true
                        reclaimedBytes = null
                        errorMessage = null
                        try {
                            reclaimedBytes = withContext(Dispatchers.IO) {
                                NativeStorageMaintenance.cleanupExpiredTemporaryFiles(context.applicationContext)
                            }
                            snapshot = withContext(Dispatchers.IO) {
                                NativeStorageMaintenance.snapshot(context.applicationContext)
                            }
                        } catch (_: Exception) {
                            errorMessage = "Cache sementara belum dapat dibersihkan."
                        } finally {
                            loading = false
                        }
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Bersihkan cache sementara")
            }
        }
    }
}

@Composable
private fun StorageUsageLine(label: String, bytes: Long) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
        Text(formatStorageBytes(bytes), color = Color.White, fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold)
    }
}

private fun formatStorageBytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0)
    else String.format("%.1f MB", mb)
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
                profile != null -> NativeProfileDetails(profile!!, onSaved = { loadProfile() })
                else -> {
                    Text(errorMessage ?: "Profil belum tersedia.", color = Rose, fontSize = 12.sp)
                    OutlinedButton(onClick = { loadProfile() }) { Text("Coba lagi") }
                }
            }
        }
    }
}
 
@Composable
private fun NativeProfileDetails(profile: NativeProfile, onSaved: () -> Unit) {
    var editing by remember(profile.id) { mutableStateOf(false) }
    var displayName by remember(profile.id) { mutableStateOf(profile.display_name) }
    var bio by remember(profile.id) { mutableStateOf(profile.bio) }
    var nickname by remember(profile.id) { mutableStateOf(profile.nickname.orEmpty()) }
    var birthDate by remember(profile.id) { mutableStateOf(profile.birth_date.orEmpty()) }
    var hometown by remember(profile.id) { mutableStateOf(profile.hometown.orEmpty()) }
    var loveLanguage by remember(profile.id) { mutableStateOf(profile.love_language.orEmpty()) }
    var favoriteThings by remember(profile.id) { mutableStateOf(profile.favorite_things.orEmpty()) }
    var personalQuote by remember(profile.id) { mutableStateOf(profile.personal_quote.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    if (!editing) {
        Text(profile.display_name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (!profile.nickname.isNullOrBlank()) ProfileLine("Nama panggilan", profile.nickname)
        ProfileLine("Email", profile.email)
        if (profile.bio.isNotBlank()) ProfileLine("Tentang", profile.bio)
        if (!profile.birth_date.isNullOrBlank()) ProfileLine("Tanggal lahir", profile.birth_date)
        if (!profile.hometown.isNullOrBlank()) ProfileLine("Asal", profile.hometown)
        if (!profile.love_language.isNullOrBlank()) ProfileLine("Love language", profile.love_language)
        if (!profile.favorite_things.isNullOrBlank()) ProfileLine("Hal favorit", profile.favorite_things)
        if (!profile.personal_quote.isNullOrBlank()) ProfileLine("Kutipan pribadi", profile.personal_quote)
        OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text("Edit profil")
        }
    } else {
        Text("Ubah identitasmu", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        ProfileEditField("Nama tampilan *", displayName) { displayName = it }
        ProfileEditField("Nama panggilan", nickname) { nickname = it }
        ProfileEditField("Bio", bio, minLines = 2) { bio = it }
        ProfileEditField("Tanggal lahir (YYYY-MM-DD)", birthDate) { birthDate = it }
        ProfileEditField("Asal / kota", hometown) { hometown = it }
        ProfileEditField("Love language", loveLanguage) { loveLanguage = it }
        ProfileEditField("Hal favorit", favoriteThings, minLines = 2) { favoriteThings = it }
        ProfileEditField("Kutipan pribadi", personalQuote, minLines = 2) { personalQuote = it }
        Text("Email akun: ${profile.email}", color = Muted, fontSize = 11.sp)
        if (saveError != null) Text(saveError!!, color = Rose, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            OutlinedButton(onClick = { editing = false }, enabled = !saving, modifier = Modifier.weight(1f)) {
                Text("Batal")
            }
            Button(
                onClick = {
                    scope.launch {
                        saving = true
                        saveError = null
                        try {
                            NativeProfileRepository.updateMyProfile(
                                displayName, bio, nickname, birthDate, hometown,
                                loveLanguage, favoriteThings, personalQuote
                            )
                            editing = false
                            onSaved()
                        } catch (error: Exception) {
                            saveError = error.message ?: "Profil gagal disimpan."
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled = !saving && displayName.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Simpan")
            }
        }
    }
}

@Composable
private fun ProfileEditField(
    label: String,
    value: String,
    minLines: Int = 1,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        minLines = minLines,
        maxLines = if (minLines > 1) 4 else 1,
        singleLine = minLines == 1
    )
}

@Composable
private fun ProfileLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Muted, fontSize = 10.sp)
        Text(value, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
