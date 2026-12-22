package com.ouruniverse.twohearts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val PHONE_LINK_GIST_ID = "f8149046e1167774326cc43927b363c4"
private const val PHONE_LINK_REFRESH_MS = 20_000L

private data class PhoneLinkSnapshot(
    val infinix: String = "",
    val blackshark: String = "",
    val updatedAt: String = ""
) {
    fun endpoint(key: String): String = if (key == "blackshark") blackshark else infinix
}

private object NativePhoneLinkSource {
    private val http = HttpClient(OkHttp)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchLatest(): PhoneLinkSnapshot {
        val response = http.get("https://api.github.com/gists/$PHONE_LINK_GIST_ID?t=${System.currentTimeMillis()}") {
            header("Accept", "application/vnd.github+json")
            header("Cache-Control", "no-cache")
            header("User-Agent", "Deyandary-Android")
        }
        val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
        val file = root["files"]?.jsonObject?.get("links.json")?.jsonObject
            ?: error("File links.json tidak ditemukan pada Phone Link Gist.")
        val raw = file["content"]?.jsonPrimitive?.content
            ?: error("Isi links.json kosong atau tidak dapat dibaca.")
        val data = json.parseToJsonElement(raw).jsonObject
        return PhoneLinkSnapshot(
            infinix = data["infinix"]?.jsonPrimitive?.content.orEmpty().trim(),
            blackshark = data["blackshark"]?.jsonPrimitive?.content.orEmpty().trim(),
            updatedAt = root["updated_at"]?.jsonPrimitive?.content.orEmpty()
        )
    }
}

@Composable
internal fun NativePhoneLinkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { android.os.Build.MODEL.orEmpty().ifBlank { "Android" } }
    val manufacturer = remember { android.os.Build.MANUFACTURER.orEmpty() }
    val deviceKey = remember {
        val identity = "${manufacturer} ${model}".lowercase()
        when {
            identity.contains("infinix") -> "infinix"
            identity.contains("black shark") || identity.contains("blackshark") -> "blackshark"
            else -> "infinix"
        }
    }
    var snapshot by remember { mutableStateOf<PhoneLinkSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lastChecked by remember { mutableStateOf("") }

    suspend fun refresh() {
        try {
            snapshot = NativePhoneLinkSource.fetchLatest()
            errorMessage = null
            lastChecked = java.time.LocalTime.now().toString().take(8)
        } catch (e: Exception) {
            errorMessage = e.message ?: "Tidak dapat mengambil alamat tunnel terbaru."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        while (isActive) {
            delay(PHONE_LINK_REFRESH_MS)
            refresh()
        }
    }

    fun openEndpoint(value: String) {
        val uri = Uri.parse(value)
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) {
            errorMessage = "Alamat tunnel belum valid atau belum tersedia."
            return
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { errorMessage = "Tidak ada aplikasi yang dapat membuka alamat ini." }
    }

    val ownEndpoint = snapshot?.endpoint(deviceKey).orEmpty()
    val peerKey = if (deviceKey == "blackshark") "infinix" else "blackshark"
    val peerName = if (peerKey == "blackshark") "Black Shark 1" else "Infinix Note 8"
    val peerEndpoint = snapshot?.endpoint(peerKey).orEmpty()

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("TWO DEVICES · ONE CLOUD", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                Text("Phone Link", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { loading = true; scope.launch { refresh() } }, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, "Segarkan", tint = Violet)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(21.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("LIVE TUNNEL DISCOVERY", color = Violet, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text("Alamat tunnel mengikuti link aktif terbaru.", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Deyandary membaca links.json dari GitHub Gist yang sama dengan halaman Phone Link lama. Pemeriksaan otomatis setiap 20 detik, jadi alamat yang berubah setelah tunnel restart akan ikut diperbarui tanpa input manual.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("PERANGKAT INI", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                Text(model, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("ID perangkat: $deviceKey", color = Muted, fontSize = 10.sp)
                if (ownEndpoint.isNotBlank()) {
                    Text("Tunnel aktif terdeteksi", color = Aqua, fontSize = 11.sp)
                    Text(ownEndpoint, color = Muted, fontSize = 10.sp)
                    OutlinedButton(onClick = { openEndpoint(ownEndpoint) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Buka tunnel perangkat ini", color = Violet, fontSize = 11.sp)
                    }
                } else {
                    Text("Belum ada link aktif untuk perangkat ini. Pastikan proses tunnel dan publisher Gist di HP ini sedang berjalan.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }

        Text("PERANGKAT LAIN", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(peerName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (peerEndpoint.isNotBlank()) {
                    Text("Link tunnel terbaru tersedia", color = Aqua, fontSize = 10.sp)
                    Text(peerEndpoint, color = Muted, fontSize = 10.sp)
                    Button(onClick = { openEndpoint(peerEndpoint) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) {
                        Text("Hubungkan ke $peerName", fontSize = 11.sp)
                    }
                } else Text("Belum ada link aktif dari perangkat ini.", color = Muted, fontSize = 11.sp)
            }
        }

        Text(
            if (loading) "Mengambil link terbaru…" else "Pemeriksaan otomatis · terakhir: ${lastChecked.ifBlank { "belum ada" }}",
            color = Muted, fontSize = 10.sp
        )
        snapshot?.updatedAt?.takeIf { it.isNotBlank() }?.let {
            Text("Gist diperbarui: ${it.replace('T', ' ').take(19)} UTC", color = Muted, fontSize = 9.sp)
        }
        errorMessage?.let { Text(it, color = Rose, fontSize = 10.sp, lineHeight = 15.sp) }
        Spacer(Modifier.height(18.dp))
    }
}
