package com.ouruniverse.twohearts

import android.Manifest
import android.app.Activity
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun NativePhoneLinkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val model = remember {
        listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
            .filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android" }
    }
    val identity = remember {
        val value = "${Build.MANUFACTURER} ${Build.MODEL}".lowercase()
        when {
            value.contains("infinix") -> "Infinix Note 8"
            value.contains("black shark") || value.contains("blackshark") -> "Black Shark 1"
            else -> model
        }
    }
    val deviceIdentity = remember { runCatching { NativeDeviceIdentity.getOrCreate() }.getOrNull() }
    var running by remember { mutableStateOf(NativeRemoteAgentService.isRunning) }
    var permissionDenied by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionDenied = !granted
        if (granted || Build.VERSION.SDK_INT < 33) {
            NativeRemoteAgentService.start(context)
            running = true
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            running = NativeRemoteAgentService.isRunning
            kotlinx.coroutines.delay(1000)
        }
    }

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Kembali", color = Violet) }
            Spacer(Modifier.weight(1f))
            Text("NATIVE DEVICE AGENT", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        }

        Text("Remote Access", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text(
            "Tautkan dua HP sekali saja. Setelah disetujui di HP pasangan, Deyandary menyimpan hubungan perangkat dengan aman.",
            color = Muted, fontSize = 12.sp, lineHeight = 18.sp
        )

        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("PERANGKAT INI", color = Violet, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text(identity, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("Model terdeteksi: $model", color = Muted, fontSize = 10.sp)
                Divider(color = Color(0x223F4968))
                Text("IDENTITAS KRIPTOGRAFI", color = Violet, fontSize = 9.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                if (deviceIdentity != null) {
                    Text(
                        deviceIdentity.fingerprint,
                        color = Aqua,
                        fontSize = 9.sp,
                        lineHeight = 14.sp
                    )
                    Text("Kunci privat dibuat dan disimpan di Android Keystore. Kunci tidak diekspor dari perangkat.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                } else {
                    Text("Identitas aman belum dapat dibuat pada perangkat ini. Coba mulai ulang aplikasi.", color = Rose, fontSize = 10.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (running) Color(0x263FC9A6) else Color(0x26AAB2CA)
                    ) {
                        Text(
                            if (running) "AGENT AKTIF" else "AGENT NONAKTIF",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            color = if (running) Aqua else Muted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text("Layanan native lokal", color = Muted, fontSize = 10.sp)
                }
                if (!running) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                NativeRemoteAgentService.start(context)
                                running = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                    ) { Text("Aktifkan layanan perangkat", color = Color.White) }
                } else {
                    OutlinedButton(
                        onClick = {
                            NativeRemoteAgentService.stop(context)
                            running = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Matikan layanan perangkat", color = Rose) }
                }
                if (permissionDenied) {
                    Text("Izin notifikasi ditolak. Aktifkan notifikasi Deyandary dari Pengaturan agar status layanan terlihat.", color = Rose, fontSize = 10.sp)
                }
            }
        }

        NativeRemotePairingCard()
        NativeRemoteSharedFolderCard()
        NativeRemoteFileManagerCard()
        NativeRemoteScreenShareCard()
        NativeRemoteControlConsentCard()

        Text("FITUR REMOTE ACCESS", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        listOf(
            "Pairing dua arah dengan identitas perangkat Android Keystore",
            "Koneksi WebRTC P2P dengan frame terenkripsi dan konfigurasi STUN/TURN",
            "Penjelajahan serta transfer file dalam folder yang disetujui pemilik",
            "Live screen melalui izin MediaProjection Android",
            "Kontrol layar melalui AccessibilityService dan persetujuan per sesi"
        ).forEachIndexed { index, item ->
            Row(
                Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(14.dp)).padding(13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("0${index + 1}", color = Aqua, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(item, color = Color.White, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Catatan kesiapan: komponen native sudah tersedia di aplikasi, tetapi koneksi antar-HP tetap memerlukan pairing aktif dan konfigurasi backend Supabase yang sesuai. TURN relay memerlukan server coturn serta secret di Supabase; tanpa itu aplikasi mencoba jalur STUN langsung. Pengujian nyata antara kedua HP masih diperlukan.",
            color = Muted, fontSize = 10.sp, lineHeight = 15.sp
        )
    }
}


@Composable
private fun NativeRemoteSharedFolderCard() {
    val context = LocalContext.current
    var folderName by remember { mutableStateOf(NativeRemoteFileAccess.approvedFolderName(context)) }
    var itemCount by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refreshFolder() {
        folderName = NativeRemoteFileAccess.approvedFolderName(context)
        itemCount = if (folderName != null) {
            runCatching { NativeRemoteFileAccess.list(context).size }.getOrNull()
        } else null
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                NativeRemoteFileAccess.saveApprovedTree(
                    context,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                error = null
                refreshFolder()
            }.onFailure {
                error = it.message ?: "Folder tidak dapat diizinkan."
            }
        }
    }

    LaunchedEffect(Unit) { refreshFolder() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("RUANG FILE YANG DIIZINKAN", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            Text("Pilih folder untuk akses jarak jauh", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Deyandary hanya dapat membaca dan menulis di folder yang kamu pilih sendiri melalui pemilih folder Android. Penyimpanan lain tidak otomatis terbuka.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
            if (folderName != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(13.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("▣", color = Aqua, fontSize = 18.sp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(folderName ?: "Folder terpilih", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            itemCount?.let { "$it item di folder utama" } ?: "Folder disetujui",
                            color = Muted, fontSize = 9.sp
                        )
                    }
                }
            } else {
                Text("Belum ada folder yang dibagikan.", color = Muted, fontSize = 10.sp)
            }
            Button(
                onClick = { folderPicker.launch(null) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
            ) { Text(if (folderName == null) "Pilih folder" else "Ganti folder") }
            if (folderName != null) {
                OutlinedButton(
                    onClick = {
                        NativeRemoteFileAccess.clearApprovedTree(context)
                        folderName = null
                        itemCount = null
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cabut izin folder", color = Rose, fontSize = 10.sp) }
            }
            error?.let { Text(it, color = Rose, fontSize = 10.sp, lineHeight = 14.sp) }
            Text(
                "Folder ini menjadi batas akses file untuk penelusuran dan transfer terenkripsi melalui koneksi P2P.",
                color = Muted, fontSize = 9.sp, lineHeight = 14.sp
            )
        }
    }
}


@Composable
private fun NativeRemoteFileManagerCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connectionStatus by remember { mutableStateOf(NativeRemoteAgentService.connectionStatus) }
    var remotePath by remember { mutableStateOf("") }
    var remoteEntries by remember { mutableStateOf<List<NativeRemoteFileAccess.Entry>>(emptyList()) }
    var localPath by remember { mutableStateOf("") }
    var localEntries by remember { mutableStateOf<List<NativeRemoteFileAccess.Entry>>(emptyList()) }
    var transferStatus by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val approvedFolder = NativeRemoteFileAccess.approvedFolderName(context)
    val connected = connectionStatus.startsWith("Koneksi P2P aktif")

    val transferListener = remember {
        object : NativeRemoteFileTransferProtocol.Listener {
            override fun onDirectory(path: String, entries: List<NativeRemoteFileAccess.Entry>) {
                scope.launch {
                    remotePath = path
                    remoteEntries = entries
                    error = null
                }
            }

            override fun onTransferStatus(transferId: String, status: String) {
                scope.launch { transferStatus = status }
            }

            override fun onError(message: String) {
                scope.launch { error = message }
            }
        }
    }

    DisposableEffect(transferListener) {
        NativeRemoteAgentService.setFileTransferListener(transferListener)
        onDispose { NativeRemoteAgentService.setFileTransferListener(null) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            connectionStatus = NativeRemoteAgentService.connectionStatus
            kotlinx.coroutines.delay(1000)
        }
    }

    LaunchedEffect(localPath, approvedFolder) {
        if (approvedFolder == null) {
            localEntries = emptyList()
        } else {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { NativeRemoteFileAccess.list(context, localPath) }
            }
            result.onSuccess {
                localEntries = it
                error = null
            }.onFailure {
                localEntries = emptyList()
                error = it.message ?: "Folder lokal tidak dapat dibaca."
            }
        }
    }

    fun requestRemote(path: String) {
        val requestId = NativeRemoteAgentService.requestRemoteDirectory(path)
        if (requestId == null) error = "Koneksi agent belum siap."
        else {
            remotePath = path
            transferStatus = "Memuat folder perangkat pasangan…"
            error = null
        }
    }

    fun parent(path: String): String = path.substringBeforeLast('/', "")

    fun sizeLabel(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("FILE MANAGER REMOTE", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            Text("Pertukaran file antar-HP", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (connected) "Kanal terenkripsi aktif. File hanya dapat diakses dalam folder yang disetujui masing-masing pemilik."
                else "Sambungkan kedua HP melalui agent foreground terlebih dahulu.",
                color = if (connected) Aqua else Muted, fontSize = 10.sp, lineHeight = 15.sp
            )

            Button(
                onClick = { requestRemote(remotePath) },
                enabled = connected && approvedFolder != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
            ) { Text("Muat folder perangkat pasangan") }

            Text("PERANGKAT PASANGAN", color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("/${remotePath}", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                if (remotePath.isNotBlank()) {
                    TextButton(onClick = { requestRemote(parent(remotePath)) }) {
                        Text("Naik", color = Aqua, fontSize = 10.sp)
                    }
                }
            }
            if (remoteEntries.isEmpty()) {
                Text("Belum ada daftar folder. Tekan muat folder setelah koneksi aktif.", color = Muted, fontSize = 10.sp)
            } else {
                remoteEntries.take(30).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(if (entry.isDirectory) "▣" else "▤", color = if (entry.isDirectory) Aqua else Violet, fontSize = 15.sp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(entry.name, color = Color.White, fontSize = 10.sp, maxLines = 1)
                            if (!entry.isDirectory) Text(sizeLabel(entry.sizeBytes), color = Muted, fontSize = 8.sp)
                        }
                        TextButton(
                            onClick = {
                                if (entry.isDirectory) requestRemote(entry.relativePath)
                                else {
                                    val id = NativeRemoteAgentService.downloadRemoteFile(entry.relativePath)
                                    if (id == null) error = "Koneksi file remote belum siap."
                                    else transferStatus = "Meminta ${entry.name}…"
                                }
                            },
                            enabled = connected
                        ) { Text(if (entry.isDirectory) "Buka" else "Unduh", color = Aqua, fontSize = 9.sp) }
                    }
                }
                if (remoteEntries.size > 30) Text("Menampilkan 30 dari ${remoteEntries.size} item.", color = Muted, fontSize = 8.sp)
            }

            Divider(color = Panel2)
            Text("FILE DI HP INI", color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(approvedFolder ?: "Pilih folder yang diizinkan di kartu atas.", color = Muted, fontSize = 9.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (localPath.isBlank()) "/" else "/$localPath", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                if (localPath.isNotBlank()) {
                    TextButton(onClick = { localPath = parent(localPath) }) {
                        Text("Naik", color = Aqua, fontSize = 10.sp)
                    }
                }
            }
            if (localEntries.isEmpty()) {
                Text("Folder ini kosong atau belum dipilih.", color = Muted, fontSize = 10.sp)
            } else {
                localEntries.take(30).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(if (entry.isDirectory) "▣" else "▤", color = if (entry.isDirectory) Aqua else Violet, fontSize = 15.sp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(entry.name, color = Color.White, fontSize = 10.sp, maxLines = 1)
                            if (!entry.isDirectory) Text(sizeLabel(entry.sizeBytes), color = Muted, fontSize = 8.sp)
                        }
                        TextButton(
                            onClick = {
                                if (entry.isDirectory) localPath = entry.relativePath
                                else {
                                    val destination = listOf(remotePath, entry.name).filter { it.isNotBlank() }.joinToString("/")
                                    val id = NativeRemoteAgentService.uploadLocalFile(entry.relativePath, destination)
                                    if (id == null) error = "Koneksi file remote belum siap."
                                    else transferStatus = "Mengirim ${entry.name}…"
                                }
                            },
                            enabled = if (entry.isDirectory) true else connected
                        ) { Text(if (entry.isDirectory) "Buka" else "Kirim", color = Aqua, fontSize = 9.sp) }
                    }
                }
                if (localEntries.size > 30) Text("Menampilkan 30 dari ${localEntries.size} item.", color = Muted, fontSize = 8.sp)
            }

            transferStatus?.let { Text(it, color = Aqua, fontSize = 9.sp, lineHeight = 14.sp) }
            error?.let { Text(it, color = Rose, fontSize = 9.sp, lineHeight = 14.sp) }
        }
    }
}


@Composable
private fun NativeRemoteScreenShareCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connectionStatus by remember { mutableStateOf(NativeRemoteAgentService.connectionStatus) }
    var isSharing by remember { mutableStateOf(NativeRemoteAgentService.isScreenSharing) }
    var screenImage by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var frameSize by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var controlStatus by remember { mutableStateOf<String?>(null) }
    var textToSend by remember { mutableStateOf("") }
    var remoteControlPermission by remember { mutableStateOf(false) }
    val connected = connectionStatus.startsWith("Koneksi P2P aktif")
    val frameDecodeInProgress = remember { AtomicBoolean(false) }

    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            NativeRemoteAgentService.startScreenCapture(context, result.resultCode, data)
            error = null
        } else {
            error = "Izin berbagi layar dibatalkan."
        }
    }

    val frameListener = remember {
        object : NativeRemoteAgentService.ScreenFrameListener {
            override fun onFrame(width: Int, height: Int, jpeg: ByteArray) {
                // Screen frames are live state, not a queue: drop stale frames while
                // decoding so a slower phone never accumulates obsolete bitmaps.
                if (!frameDecodeInProgress.compareAndSet(false, true)) return
                val copy = jpeg.copyOf()
                scope.launch {
                    try {
                        val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            BitmapFactory.decodeByteArray(copy, 0, copy.size)?.asImageBitmap()
                        }
                        if (decoded != null) {
                            screenImage = decoded
                            frameSize = "${width} × ${height}"
                        }
                    } catch (e: Exception) {
                        error = e.message ?: "Frame layar tidak dapat ditampilkan."
                    } finally {
                        copy.fill(0)
                        frameDecodeInProgress.set(false)
                    }
                }
            }
        }
    }

    DisposableEffect(frameListener) {
        NativeRemoteAgentService.setScreenFrameListener(frameListener)
        onDispose {
            NativeRemoteAgentService.setScreenFrameListener(null)
            frameDecodeInProgress.set(false)
        }
    }

    val permissionListener = remember {
        object : NativeRemoteAgentService.RemoteControlPermissionListener {
            override fun onPermissionChanged(allowed: Boolean) {
                scope.launch { remoteControlPermission = allowed }
            }
        }
    }

    DisposableEffect(permissionListener) {
        NativeRemoteAgentService.setRemoteControlPermissionListener(permissionListener)
        onDispose { NativeRemoteAgentService.setRemoteControlPermissionListener(null) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            connectionStatus = NativeRemoteAgentService.connectionStatus
            isSharing = NativeRemoteAgentService.isScreenSharing
            kotlinx.coroutines.delay(1000)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("LIVE SCREEN", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            Text("Layar perangkat pasangan", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Berbagi layar hanya dimulai setelah pemilik HP menyetujui dialog sistem Android. Siaran dihentikan dari tombol di bawah atau ketika agent terputus.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
            when {
                screenImage != null -> {
                    Image(
                        bitmap = screenImage!!,
                        contentDescription = "Tampilan layar perangkat pasangan",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(screenImage!!.width.toFloat() / screenImage!!.height.toFloat())
                            .heightIn(max = 420.dp)
                            .pointerInput(screenImage) {
                                detectTapGestures { offset ->
                                    val x = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val y = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    controlStatus = if (remoteControlPermission && NativeRemoteAgentService.sendRemoteTap(x, y)) {
                                        "Tap dikirim ke perangkat pasangan."
                                    } else {
                                        "Perintah belum terkirim. Pastikan izin remote control aktif di HP pasangan."
                                    }
                                }
                            },
                        contentScale = ContentScale.Fit
                    )
                    frameSize?.let { Text("Frame masuk · $it · ketuk layar untuk tap remote", color = Aqua, fontSize = 9.sp) }
                }
                else -> Text("Belum ada frame layar dari perangkat pasangan.", color = Muted, fontSize = 10.sp)
            }
            if (connected) {
                Text("KONTROL PERANGKAT PASANGAN", color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (remoteControlPermission) "Pemilik perangkat mengizinkan remote control untuk sesi ini."
                    else "Menunggu pemilik perangkat mengaktifkan izin remote control.",
                    color = if (remoteControlPermission) Aqua else Muted, fontSize = 9.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "Back" to { NativeRemoteAgentService.sendRemoteBack() },
                        "Home" to { NativeRemoteAgentService.sendRemoteHome() },
                        "Recent" to { NativeRemoteAgentService.sendRemoteRecents() }
                    ).forEach { (label, action) ->
                        OutlinedButton(
                            onClick = {
                                controlStatus = if (action()) "$label dikirim." else "Perintah gagal dikirim."
                            },
                            modifier = Modifier.weight(1f),
                            enabled = remoteControlPermission
                        ) { Text(label, fontSize = 9.sp, color = Aqua) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "←" to floatArrayOf(0.75f, 0.5f, 0.25f, 0.5f),
                        "↑" to floatArrayOf(0.5f, 0.75f, 0.5f, 0.25f),
                        "↓" to floatArrayOf(0.5f, 0.25f, 0.5f, 0.75f),
                        "→" to floatArrayOf(0.25f, 0.5f, 0.75f, 0.5f)
                    ).forEach { (label, points) ->
                        OutlinedButton(
                            onClick = {
                                controlStatus = if (NativeRemoteAgentService.sendRemoteSwipe(
                                    points[0], points[1], points[2], points[3]
                                )) "Swipe $label dikirim." else "Swipe gagal dikirim."
                            },
                            modifier = Modifier.weight(1f),
                            enabled = remoteControlPermission
                        ) { Text(label, fontSize = 13.sp, color = Aqua) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = textToSend,
                        onValueChange = { if (it.length <= 500) textToSend = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Kirim teks ke kolom aktif", fontSize = 9.sp) }
                    )
                    Button(
                        onClick = {
                            controlStatus = if (NativeRemoteAgentService.sendRemoteText(textToSend)) {
                                textToSend = ""
                                "Teks dikirim."
                            } else "Teks gagal dikirim."
                        },
                        enabled = textToSend.isNotEmpty() && remoteControlPermission
                    ) { Text("Kirim", fontSize = 9.sp) }
                }
                controlStatus?.let { Text(it, color = Aqua, fontSize = 9.sp) }

                Button(
                    onClick = {
                        if (isSharing) {
                            NativeRemoteAgentService.stopScreenCapture(context)
                            isSharing = false
                        } else {
                            val manager = context.getSystemService(MediaProjectionManager::class.java)
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSharing) Color(0xFF7A3F60) else Color(0xFF51466D)
                    )
                ) {
                    Text(if (isSharing) "Hentikan berbagi layar HP ini" else "Bagikan layar HP ini")
                }
            } else {
                Text(
                    "Belum siap: koneksi P2P belum aktif. Pada kedua HP, buka PERANGKAT TERTAUT lalu tekan Sambungkan. Tunggu sampai status Koneksi P2P aktif; setelah itu tombol berbagi layar muncul di HP yang akan dibagikan.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }
            error?.let { Text(it, color = Rose, fontSize = 9.sp, lineHeight = 14.sp) }
        }
    }
}


@Composable
private fun NativeRemoteControlConsentCard() {
    val context = LocalContext.current
    var accessibilityAvailable by remember { mutableStateOf(NativeRemoteControlAccessibilityService.isAvailable()) }
    var screenSharing by remember { mutableStateOf(NativeRemoteAgentService.isScreenSharing) }
    var allowed by remember { mutableStateOf(NativeRemoteAgentService.remoteControlAllowed) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            accessibilityAvailable = NativeRemoteControlAccessibilityService.isAvailable()
            screenSharing = NativeRemoteAgentService.isScreenSharing
            allowed = NativeRemoteAgentService.remoteControlAllowed
            if (!accessibilityAvailable && allowed) {
                NativeRemoteAgentService.setRemoteControlAllowed(false)
                allowed = false
            }
            kotlinx.coroutines.delay(1000)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("IZIN REMOTE CONTROL", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            Text("Persetujuan pemilik perangkat", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Kontrol hanya dapat dilakukan setelah AccessibilityService diaktifkan sendiri oleh pemilik, layar sedang dibagikan, dan sakelar izin sesi ini dinyalakan.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("AccessibilityService", color = Color.White, fontSize = 11.sp)
                    Text(
                        if (accessibilityAvailable) "Aktif di Android" else "Belum diaktifkan",
                        color = if (accessibilityAvailable) Aqua else Rose,
                        fontSize = 9.sp
                    )
                }
                if (!accessibilityAvailable) {
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }) { Text("Buka pengaturan", color = Aqua, fontSize = 9.sp) }
                }
            }
            Divider(color = Panel2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Izinkan kontrol untuk sesi ini", color = Color.White, fontSize = 11.sp)
                    Text(
                        if (!screenSharing) "Bagikan layar terlebih dahulu"
                        else if (!accessibilityAvailable) "Aktifkan AccessibilityService terlebih dahulu"
                        else "Izin akan mati saat layar/agent dihentikan",
                        color = Muted, fontSize = 9.sp
                    )
                }
                Switch(
                    checked = allowed,
                    onCheckedChange = { enabled ->
                        val accepted = NativeRemoteAgentService.setRemoteControlAllowed(enabled)
                        allowed = accepted
                        status = if (accepted) "Remote control diizinkan untuk sesi ini."
                        else if (enabled) "Syarat izin belum terpenuhi." else "Remote control dinonaktifkan."
                    },
                    enabled = screenSharing && accessibilityAvailable
                )
            }
            status?.let { Text(it, color = if (allowed) Aqua else Muted, fontSize = 9.sp) }
        }
    }
}
