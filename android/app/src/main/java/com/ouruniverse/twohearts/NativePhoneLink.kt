package com.ouruniverse.twohearts

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
            "Fondasi akses dua perangkat yang dijalankan langsung oleh Deyandary. Tidak menggunakan Termux, PM2, ScreenStream, atau browser sebagai mesin remote.",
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

        NativeRemoteDeviceRegistryCard()
        NativeRemotePairingCard()
        NativeRemoteSharedFolderCard()

        Text("KOMPONEN SELANJUTNYA", color = Violet, fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        listOf(
            "Pairing dua arah dan identitas perangkat via Android Keystore",
            "Koneksi P2P WebRTC terenkripsi dengan konfigurasi STUN/TURN",
            "File manager dan transfer file native",
            "Live screen melalui MediaProjection Android",
            "Remote control melalui AccessibilityService dengan persetujuan pemilik"
        ).forEachIndexed { index, item ->
            Row(
                Modifier.fillMaxWidth().background(Panel2, RoundedCornerShape(14.dp)).padding(13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("0${index + 1}", color = Violet, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(item, color = Color.White, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Catatan: koneksi P2P terenkripsi kini tersedia dari halaman pairing selama sesi aplikasi aktif. Foreground agent belum mengelola sesi jaringan secara mandiri di latar belakang. Live screen, akses/transfer file, dan remote control belum diaktifkan.",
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
                "Ini adalah izin lokal yang disiapkan untuk file manager remote. Transfer file melalui koneksi P2P belum diaktifkan.",
                color = Muted, fontSize = 9.sp, lineHeight = 14.sp
            )
        }
    }
}
