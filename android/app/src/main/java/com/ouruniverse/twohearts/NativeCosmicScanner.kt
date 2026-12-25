package com.ouruniverse.twohearts

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private object NativeCosmicScannerRepository {
    private const val BUCKET = "universe-files"
    private const val MAX_PHOTO_BYTES = 8 * 1024 * 1024

    suspend fun shareMoment(
        universeId: String,
        userId: String,
        partnerId: String,
        file: File,
        width: Int,
        height: Int
    ) {
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        require(bytes.isNotEmpty()) { "Foto tidak dapat dibaca." }
        require(bytes.size <= MAX_PHOTO_BYTES) { "Ukuran foto maksimal 12 MB." }

        val path = "$universeId/profiles/$userId/cosmic/${UUID.randomUUID()}-selfie.jpg"
        DeyandaryBackend.client.storage.from(BUCKET).upload(path, bytes) {
            upsert = false
            contentType = ContentType.Image.JPEG
        }
        try {
            DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
                put("universe_id", universeId)
                put("sender_id", userId)
                put("recipient_id", partnerId)
                put("kind", "text")
                put("body", "✨ Momen Cosmic Scanner tersimpan")
                put("metadata", buildJsonObject {
                    put("feature", "cosmic")
                    put("type", "capture")
                    put("attachment", buildJsonObject {
                        put("type", "image")
                        put("path", path)
                        put("mime", "image/jpeg")
                        put("width", width)
                        put("height", height)
                    })
                })
            })
        } catch (error: Exception) {
            runCatching { DeyandaryBackend.client.storage.from(BUCKET).delete(path) }
            throw error
        } finally {
            bytes.fill(0)
        }
    }
}


/**
 * Keeps the on-device preview and uploaded copy bounded on low-memory phones.
 * The original camera capture is temporary and is deleted after this succeeds.
 */
private fun optimizeCosmicCapture(cacheDir: File, source: File): Pair<File, Bitmap> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.absolutePath, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Foto tidak dapat dibuka." }

    val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (maxDimension / sampleSize > 1600) sampleSize *= 2

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val bitmap = BitmapFactory.decodeFile(source.absolutePath, options)
        ?: error("Foto tidak dapat diproses.")

    val optimized = File(cacheDir, "deyandary-cosmic-optimized-${UUID.randomUUID()}.jpg")
    try {
        FileOutputStream(optimized).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) {
                "Foto tidak dapat dikompres."
            }
            output.flush()
        }
        require(optimized.length() in 1..(8L * 1024L * 1024L)) {
            "Foto hasil kompresi masih terlalu besar."
        }
        return optimized to bitmap
    } catch (error: Exception) {
        optimized.delete()
        bitmap.recycle()
        throw error
    }
}

@Composable
internal fun NativeCosmicScannerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val cameraController = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }

    var cameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraActive by remember { mutableStateOf(false) }
    var photoFile by remember { mutableStateOf<File?>(null) }
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var partnerId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var capturing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPermission = granted
        cameraActive = granted
        if (!granted) errorMessage = "Izin kamera tidak diberikan. Kamu tetap bisa kembali tanpa mengambil foto."
    }

    DisposableEffect(cameraActive, cameraPermission, lifecycleOwner) {
        if (cameraActive && cameraPermission) {
            cameraController.bindToLifecycle(lifecycleOwner)
        }
        onDispose { cameraController.unbind() }
    }

    LaunchedEffect(Unit) {
        try {
            val me = (DeyandaryBackend.client.auth.sessionStatus.value as? SessionStatus.Authenticated)
                ?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val shared = NativeUniverseRepository.getMyUniverse()
                ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            universeId = shared.first.id
            userId = me
            partnerId = shared.second.firstOrNull { it.user_id != me }?.user_id
        } catch (_: Exception) {
            errorMessage = "Universe privat belum dapat dimuat. Periksa koneksi dan sesi akun."
        } finally {
            loading = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraController.unbind()
            photoFile?.delete()
            photoBitmap?.recycle()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Ink).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("NATIVE CAMERA EXPERIENCE", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                Text("Cosmic Scanner", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Text("✦", color = Violet, fontSize = 25.sp)
        }

        Card(
            Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Panel2)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    photoBitmap != null -> Image(
                        bitmap = photoBitmap!!.asImageBitmap(),
                        contentDescription = "Pratinjau selfie Cosmic Scanner",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    cameraActive && cameraPermission -> AndroidView(
                        factory = { viewContext ->
                            PreviewView(viewContext).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                controller = cameraController
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("✧", color = Violet, fontSize = 58.sp)
                        Text("Two hearts, one moment.", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Buka kamera depan untuk mengabadikan momen. Kamera hanya aktif setelah kamu memberi izin.",
                            color = Muted, fontSize = 11.sp, lineHeight = 17.sp
                        )
                    }
                }
                if (capturing || saving) {
                    Surface(Modifier.align(Alignment.BottomCenter).padding(14.dp), color = Color(0xDD080A14), shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(15.dp), color = Violet, strokeWidth = 2.dp)
                            Text(if (saving) "Menyimpan momen…" else "Memproses foto…", Modifier.padding(start = 9.dp), color = Color.White, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        Text(
            if (partnerId == null) "Pasangan belum bergabung. Foto dapat dicoba, tetapi belum bisa dibagikan."
            else "Foto dibagikan hanya ke akun pasangan dalam Universe privat.",
            color = Muted, fontSize = 10.sp
        )

        if (photoBitmap == null) {
            Button(
                onClick = {
                    errorMessage = null
                    if (cameraPermission) cameraActive = true
                    else permissionLauncher.launch(Manifest.permission.CAMERA)
                },
                enabled = !loading && !capturing,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
            ) { Text(if (cameraActive) "Kamera siap" else "Aktifkan kamera depan") }

            OutlinedButton(
                onClick = {
                    val file = File(context.cacheDir, "deyandary-cosmic-${UUID.randomUUID()}.jpg")
                    capturing = true
                    errorMessage = null
                    val options = ImageCapture.OutputFileOptions.Builder(file).build()
                    cameraController.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                            scope.launch {
                                try {
                                    val optimized = withContext(Dispatchers.IO) {
                                        optimizeCosmicCapture(context.cacheDir, file)
                                    }
                                    photoFile?.delete()
                                    file.delete()
                                    photoFile = optimized.first
                                    photoBitmap?.recycle()
                                    photoBitmap = optimized.second
                                    cameraActive = false
                                    infoMessage = "Periksa hasilnya. Foto belum dibagikan."
                                } catch (_: Exception) {
                                    file.delete()
                                    errorMessage = "Foto belum berhasil diproses. Coba ambil ulang."
                                } finally { capturing = false }
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            file.delete()
                            capturing = false
                            errorMessage = "Kamera gagal mengambil foto. Periksa izin dan coba lagi."
                        }
                    })
                },
                enabled = cameraActive && cameraPermission && !capturing && !saving,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("◎   Ambil foto") }
        } else {
            Button(
                onClick = {
                    photoFile?.delete()
                    photoFile = null
                    photoBitmap?.recycle()
                    photoBitmap = null
                    infoMessage = null
                    errorMessage = null
                    cameraActive = cameraPermission
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Panel2)
            ) { Text("Ambil ulang", color = Violet) }

            Button(
                onClick = {
                    val file = photoFile ?: return@Button
                    val space = universeId ?: return@Button
                    val mine = userId ?: return@Button
                    val partner = partnerId ?: run {
                        errorMessage = "Akun pasangan belum bergabung ke Universe."
                        return@Button
                    }
                    val bitmap = photoBitmap ?: return@Button
                    scope.launch {
                        saving = true
                        errorMessage = null
                        try {
                            NativeCosmicScannerRepository.shareMoment(space, mine, partner, file, bitmap.width, bitmap.height)
                            file.delete()
                            photoFile = null
                            photoBitmap?.recycle()
                            photoBitmap = null
                            cameraActive = false
                            infoMessage = "Momen berhasil disimpan dan dibagikan ke Couple Connect."
                        } catch (_: Exception) {
                            errorMessage = "Momen belum tersimpan. Periksa koneksi dan akses penyimpanan Universe."
                        } finally { saving = false }
                    }
                },
                enabled = !saving && !loading && partnerId != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink)
            ) { Text(if (saving) "Menyimpan…" else "Simpan & bagikan ke pasangan") }
        }

        errorMessage?.let { Text(it, color = Rose, fontSize = 10.sp) }
        infoMessage?.let { Text(it, color = Aqua, fontSize = 10.sp) }
        Text("Privat · Tanpa audio · Tidak ada pengambilan foto otomatis.", color = Muted, fontSize = 9.sp)
    }
}
