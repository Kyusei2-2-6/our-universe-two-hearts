package com.ouruniverse.twohearts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val PHONE_LINK_GIST = "https://api.github.com/gists/f8149046e1167774326cc43927b363c4"
private const val LEGACY_PHONE_LINK = "https://kyusei2-2-6.github.io/web-phone-link/"

private data class PhoneLinkSnapshot(
    val infinix: String? = null,
    val blackShark: String? = null
)

private object NativePhoneLinkRepository {
    suspend fun load(): PhoneLinkSnapshot = withContext(Dispatchers.IO) {
        val connection = (URL(PHONE_LINK_GIST).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "Deyandary-Android")
        }
        try {
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val files = JSONObject(response).getJSONObject("files")
            val content = files.getJSONObject("links.json").getString("content")
            val links = JSONObject(content)
            PhoneLinkSnapshot(
                infinix = links.optString("infinix").validPhoneLink(),
                blackShark = links.optString("blackshark").validPhoneLink()
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun String?.validPhoneLink(): String? {
        val value = this?.trim().orEmpty()
        if (value.isBlank() || value == "null") return null
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
        return value.takeIf { uri.scheme == "https" || uri.scheme == "http" }
    }
}

@Composable
internal fun NativePhoneLinkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(PhoneLinkSnapshot()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var lastUpdated by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun refreshLinks() {
        refreshing = true
        try {
            snapshot = NativePhoneLinkRepository.load()
            errorMessage = null
            lastUpdated = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        } catch (error: Exception) {
            errorMessage = error.message?.takeIf { it.isNotBlank() } ?: "Cloud link belum dapat dibaca."
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            refreshLinks()
            delay(120_000)
        }
    }

    fun openLink(value: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value)))
        }.onFailure {
            errorMessage = "Tidak ada aplikasi yang dapat membuka alamat koneksi ini."
        }
    }

    Column(
        Modifier.fillMaxSize().background(Ink).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("TWO DEVICES · ONE CLOUD", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                Text("Phone Link", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { scope.launch { refreshLinks() } }, enabled = !refreshing) {
                if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, "Segarkan", tint = Violet)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("CLOUD LINK STATUS", color = Violet, fontSize = 9.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                Text("Pusat koneksi dua perangkat", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Deyandary membaca alamat terbaru dari cloud yang sama dengan Phone Link versi web.",
                    color = Muted, fontSize = 11.sp, lineHeight = 17.sp
                )
                Text(
                    when {
                        loading -> "Mengambil data cloud..."
                        errorMessage != null -> "Pembaruan cloud belum berhasil"
                        snapshot.infinix != null || snapshot.blackShark != null -> "Data cloud berhasil diperbarui"
                        else -> "Belum ada perangkat yang mengirim alamat"
                    },
                    color = when {
                        errorMessage != null -> Rose
                        loading -> Muted
                        snapshot.infinix != null || snapshot.blackShark != null -> Aqua
                        else -> Rose
                    },
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                )
                lastUpdated?.let { Text("Terakhir diperiksa $it · refresh otomatis 2 menit", color = Muted, fontSize = 9.sp) }
            }
        }

        PhoneLinkDeviceCard(
            name = "Infinix Note 8",
            subtitle = "Perangkat Infinix",
            link = snapshot.infinix,
            loading = loading,
            onOpen = { snapshot.infinix?.let(::openLink) }
        )
        PhoneLinkDeviceCard(
            name = "Black Shark 1",
            subtitle = "Perangkat Black Shark",
            link = snapshot.blackShark,
            loading = loading,
            onOpen = { snapshot.blackShark?.let(::openLink) }
        )

        if (errorMessage != null) {
            Text(errorMessage!!, color = Rose, fontSize = 10.sp, lineHeight = 15.sp)
            TextButton(onClick = { scope.launch { refreshLinks() } }) { Text("Coba ambil ulang", color = Violet) }
        }

        Spacer(Modifier.weight(1f))
        Text(
            "Catatan: status ini menunjukkan alamat koneksi tersedia di cloud, bukan bukti bahwa HP tujuan sedang aktif. Koneksi aktual ditentukan oleh layanan tujuan.",
            color = Muted, fontSize = 10.sp, lineHeight = 15.sp
        )
        OutlinedButton(
            onClick = { openLink(LEGACY_PHONE_LINK) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) { Text("Buka Phone Link versi web", color = Violet) }
    }
}

@Composable
private fun PhoneLinkDeviceCard(
    name: String,
    subtitle: String,
    link: String?,
    loading: Boolean,
    onOpen: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, color = Muted, fontSize = 10.sp)
                }
                Surface(
                    color = when {
                        loading -> Panel2
                        link != null -> Color(0x243CBF9B)
                        else -> Color(0x24EEA4D0)
                    },
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        when { loading -> "Memeriksa"; link != null -> "Link tersedia"; else -> "Belum tersedia" },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = when { loading -> Muted; link != null -> Aqua; else -> Rose },
                        fontSize = 9.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Button(
                onClick = onOpen,
                enabled = link != null && !loading,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D), disabledContainerColor = Panel2)
            ) {
                Text(if (link != null) "Buka koneksi perangkat" else "Menunggu alamat cloud", fontSize = 11.sp)
            }
        }
    }
}
