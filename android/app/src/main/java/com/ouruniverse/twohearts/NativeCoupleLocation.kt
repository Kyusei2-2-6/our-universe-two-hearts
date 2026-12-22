package com.ouruniverse.twohearts

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LocationOn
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
import androidx.core.content.ContextCompat
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
private data class NativeLiveLocation(
    val universe_id: String,
    val user_id: String,
    val latitude: Double,
    val longitude: Double,
    val accuracy: Double? = null,
    val altitude: Double? = null,
    val heading: Double? = null,
    val speed: Double? = null,
    val sharing: Boolean = false,
    val recorded_at: String = "",
    val updated_at: String = ""
)

private object NativeCoupleLocationRepository {
    suspend fun load(universeId: String): List<NativeLiveLocation> =
        DeyandaryBackend.client.from("couple_live_locations").select {
            filter { eq("universe_id", universeId) }
        }.decodeList<NativeLiveLocation>()

    suspend fun publish(
        universeId: String,
        userId: String,
        location: Location,
        live: Boolean
    ) {
        DeyandaryBackend.client.from("couple_live_locations").upsert(buildJsonObject {
            put("universe_id", universeId)
            put("user_id", userId)
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            location.accuracy.takeIf { location.hasAccuracy() }?.let { put("accuracy", it) }
            if (location.hasAltitude()) put("altitude", location.altitude)
            if (location.hasBearing()) put("heading", location.bearing.toDouble())
            if (location.hasSpeed()) put("speed", location.speed.toDouble())
            put("sharing", live)
            put("recorded_at", Instant.ofEpochMilli(location.time).toString())
            put("updated_at", Instant.now().toString())
        })
    }

    suspend fun pause(universeId: String, userId: String) {
        DeyandaryBackend.client.from("couple_live_locations").update(
            buildJsonObject {
                put("sharing", false)
                put("updated_at", Instant.now().toString())
            }
        ) {
            filter {
                eq("universe_id", universeId)
                eq("user_id", userId)
            }
        }
    }
}

@Composable
internal fun NativeCoupleLocationScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locationManager = remember { context.getSystemService(LocationManager::class.java) }
    var universeId by remember { mutableStateOf<String?>(null) }
    var myId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var locations by remember { mutableStateOf<List<NativeLiveLocation>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var sharing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var listener by remember { mutableStateOf<LocationListener?>(null) }
    var lastSentAt by remember { mutableLongStateOf(0L) }
    var lastSentLocation by remember { mutableStateOf<Location?>(null) }
    var pendingLiveStart by remember { mutableStateOf(false) }
    var pendingSingleStart by remember { mutableStateOf(false) }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun pauseRemoteSharing() {
        val space = universeId
        val uid = myId
        if (space != null && uid != null) NativeCoupleLocationRepository.pause(space, uid)
    }

    fun stopDeviceUpdates() {
        listener?.let { runCatching { locationManager.removeUpdates(it) } }
        listener = null
        sharing = false
    }

    fun leaveLocationScreen() {
        stopDeviceUpdates()
        scope.launch {
            runCatching { pauseRemoteSharing() }
            onBack()
        }
    }


    suspend fun refreshLocations() {
        val id = universeId ?: return
        try {
            locations = NativeCoupleLocationRepository.load(id)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Lokasi belum dapat dimuat."
        } finally {
            loading = false
        }
    }

    fun sendLocation(location: Location, live: Boolean) {
        val space = universeId ?: return
        val uid = myId ?: return
        val now = System.currentTimeMillis()
        val previous = lastSentLocation
        if (live && now - lastSentAt < 5_000 && previous != null && previous.distanceTo(location) < 12f) return
        scope.launch {
            try {
                NativeCoupleLocationRepository.publish(space, uid, location, live)
                lastSentAt = now
                lastSentLocation = Location(location)
                sharing = live
                info = if (live) "Lokasi live sedang dibagikan kepada pasangan." else "Lokasi terakhir berhasil diperbarui."
                refreshLocations()
            } catch (e: Exception) {
                error = e.message ?: "Lokasi belum berhasil dikirim."
            }
        }
    }

    fun beginLocationUpdates(live: Boolean) {
        if (!hasLocationPermission()) {
            error = "Izin lokasi belum diberikan."
            return
        }
        val provider = when {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            error = "Aktifkan GPS atau layanan lokasi perangkat terlebih dahulu."
            return
        }
        stopDeviceUpdates()
        val nextListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                sendLocation(location, live)
                if (!live) {
                    runCatching { locationManager.removeUpdates(this) }
                    if (listener === this) listener = null
                    busy = false
                }
            }
            @Deprecated("Deprecated by Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        try {
            listener = nextListener
            locationManager.requestLocationUpdates(provider, if (live) 6_000L else 0L, if (live) 12f else 0f, nextListener, Looper.getMainLooper())
            if (live) {
                sharing = true
                info = "Mencari posisi GPS untuk berbagi langsung…"
            } else {
                busy = true
                info = "Mengambil posisi perangkat satu kali…"
            }
            if (!live) {
                scope.launch {
                    delay(25_000)
                    if (listener === nextListener) {
                        runCatching { locationManager.removeUpdates(nextListener) }
                        listener = null
                        busy = false
                        error = "GPS belum memberi lokasi. Coba lagi di area dengan sinyal lebih baik."
                    }
                }
            }
        } catch (e: SecurityException) {
            error = "Izin lokasi belum tersedia. Periksa izin aplikasi."
            stopDeviceUpdates()
        } catch (e: Exception) {
            error = e.message ?: "Layanan lokasi tidak dapat dimulai."
            stopDeviceUpdates()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        if (granted && pendingLiveStart) beginLocationUpdates(true)
        else if (granted && pendingSingleStart) beginLocationUpdates(false)
        else if (!granted) error = "Izin lokasi ditolak. Kamu tetap bisa melihat lokasi terakhir yang pernah dibagikan."
        pendingLiveStart = false
        pendingSingleStart = false
    }

    LaunchedEffect(Unit) {
        try {
            val uid = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            myId = uid
            universeId = shared.first.id
            partnerId = shared.second.firstOrNull { it.user_id != uid }?.user_id
            refreshLocations()
        } catch (e: Exception) {
            error = e.message ?: "Ruang lokasi belum dapat dibuka."
            loading = false
        }
    }

    LaunchedEffect(universeId) {
        val id = universeId ?: return@LaunchedEffect
        val client = DeyandaryBackend.client
        val channel = client.channel("native-couple-live-location-$id")
        try {
            launch {
                channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "couple_live_locations"
                }.collect {
                    refreshLocations()
                }
            }
            channel.subscribe(blockUntilSubscribed = true)
            awaitCancellation()
        } catch (_: Exception) {
        } finally {
            client.realtime.removeChannel(channel)
        }
    }

    DisposableEffect(universeId, myId) {
        onDispose {
            stopDeviceUpdates()
            val space = universeId
            val uid = myId
            if (space != null && uid != null) {
                scope.launch { runCatching { NativeCoupleLocationRepository.pause(space, uid) } }
            }
        }
    }

    BackHandler { leaveLocationScreen() }

    val mine = locations.firstOrNull { it.user_id == myId }
    val partner = locations.firstOrNull { it.user_id == partnerId }
    val distance = if (mine != null && partner != null) distanceBetween(mine, partner) else null

    fun openMap(location: NativeLiveLocation) {
        val uri = Uri.parse("geo:${location.latitude},${location.longitude}?q=${location.latitude},${location.longitude}")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { error = "Aplikasi peta tidak tersedia." }
    }

    Column(
        Modifier.fillMaxSize().background(Ink).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { leaveLocationScreen() }) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("TWO HEARTS · LIVE MAP", color = Violet, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                Text("Lokasi Berdua", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { scope.launch { loading = true; refreshLocations() } }, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, "Segarkan", tint = Violet)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("JARAK KALIAN", color = Violet, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text(distance?.let(::formatLocationDistance) ?: "Belum tersedia", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (distance == null) "Kedua akun perlu membagikan lokasi terlebih dahulu."
                    else "Jarak garis lurus berdasarkan koordinat terakhir yang dibagikan.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }
        }

        LocationPersonCard("Lokasimu", mine, sharing || (mine?.sharing == true && isLocationFresh(mine.recorded_at)), ::openMap)
        LocationPersonCard("Lokasi pasangan", partner, partner?.sharing == true && isLocationFresh(partner.recorded_at), ::openMap)

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Violet)
        error?.let { Text(it, color = Rose, fontSize = 10.sp, lineHeight = 15.sp) }
        info?.let { Text(it, color = Aqua, fontSize = 10.sp, lineHeight = 15.sp) }

        Button(
            onClick = {
                error = null
                if (hasLocationPermission()) beginLocationUpdates(true)
                else {
                    pendingLiveStart = true
                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                }
            },
            enabled = !sharing && !busy,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
        ) { Text(if (sharing) "Berbagi live aktif" else "Bagikan lokasi langsung", fontSize = 12.sp) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            OutlinedButton(
                onClick = {
                    if (hasLocationPermission()) beginLocationUpdates(false)
                    else {
                        pendingSingleStart = true
                        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }
                },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(13.dp), enabled = !busy
            ) { Text("Perbarui sekali", color = Violet, fontSize = 10.sp) }
            OutlinedButton(
                onClick = {
                    stopDeviceUpdates()
                    val space = universeId
                    val uid = myId
                    if (space != null && uid != null) scope.launch {
                        busy = true
                        try {
                            NativeCoupleLocationRepository.pause(space, uid)
                            info = "Berbagi lokasi sudah dijeda."
                            refreshLocations()
                        } catch (e: Exception) {
                            error = e.message ?: "Berbagi lokasi belum berhasil dijeda."
                        } finally { busy = false }
                    }
                },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(13.dp), enabled = sharing || mine?.sharing == true
            ) { Text("Jeda berbagi", color = Rose, fontSize = 10.sp) }
        }

        Spacer(Modifier.weight(1f))
        Text(
            "Privasi: lokasi hanya dibagikan setelah kamu menekan tombol. Pembaruan live berjalan saat halaman ini terbuka; keluar dari halaman atau menekan Jeda akan menghentikan berbagi.",
            color = Muted, fontSize = 10.sp, lineHeight = 15.sp
        )
    }
}

@Composable
private fun LocationPersonCard(
    title: String,
    location: NativeLiveLocation?,
    live: Boolean,
    onOpenMap: (NativeLiveLocation) -> Unit
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, null, tint = if (live) Aqua else Violet, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        location == null -> "Belum ada lokasi tersimpan"
                        live -> "Live aktif · ${relativeLocationTime(location.recorded_at)}"
                        else -> "Lokasi terakhir · ${relativeLocationTime(location.recorded_at)}"
                    },
                    color = Muted, fontSize = 9.sp
                )
                location?.accuracy?.let { Text("Akurasi ±${it.toInt()} m", color = Muted, fontSize = 9.sp) }
            }
            if (location != null) TextButton(onClick = { onOpenMap(location) }) { Text("Peta", color = Violet, fontSize = 10.sp) }
        }
    }
}

private fun distanceBetween(a: NativeLiveLocation, b: NativeLiveLocation): Double {
    val radius = 6_371_000.0
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * radius * atan2(sqrt(h), sqrt(1 - h))
}

private fun formatLocationDistance(meters: Double): String =
    if (meters < 1_000) "${meters.toInt()} m" else String.format(Locale.getDefault(), "%.2f km", meters / 1_000)

private fun isLocationFresh(value: String): Boolean = runCatching {
    System.currentTimeMillis() - Instant.parse(value).toEpochMilli() < 120_000
}.getOrDefault(false)

private fun relativeLocationTime(value: String): String = runCatching {
    val minutes = ((System.currentTimeMillis() - Instant.parse(value).toEpochMilli()) / 60_000).coerceAtLeast(0)
    when {
        minutes < 1 -> "baru saja"
        minutes < 60 -> "${minutes} menit lalu"
        minutes < 1_440 -> "${minutes / 60} jam lalu"
        else -> "${minutes / 1_440} hari lalu"
    }
}.getOrDefault("waktu tidak diketahui")
