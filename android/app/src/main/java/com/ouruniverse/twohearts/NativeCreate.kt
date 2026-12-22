package com.ouruniverse.twohearts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
private data class CreatedNativeEntry(val id: String)

private val entryTypes = listOf(
    "memory" to "Kenangan",
    "gallery" to "Galeri",
    "letter" to "Surat",
    "note" to "Catatan",
    "wish" to "Harapan",
    "timeline" to "Linimasa",
    "music" to "Musik"
)

@Composable
internal fun NativeCreateScreen(initialType: String = "memory") {
    var type by remember { mutableStateOf(initialType) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var selectedPhoto by remember { mutableStateOf<Uri?>(null) }
    var selectedAudio by remember { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedAudio = uri
        if (uri != null) { errorMessage = null; message = "Audio dipilih. File akan disimpan ke playlist bersama." }
    }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        selectedPhoto = uri
        if (uri != null) {
            errorMessage = null
            message = "Foto dipilih. Foto akan diunggah bersama momen."
        }
    }

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text("CREATE A MOMENT", color = Violet, fontSize = 10.sp, letterSpacing = 2.3.sp, fontWeight = FontWeight.Bold)
        Text("Simpan hal kecil\njadi kenangan.", color = Color.White, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
        Text("Cerita dan foto yang dibuat di sini tersimpan di Universe bersama kalian berdua.", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text("JENIS MOMEN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    entryTypes.forEach { option ->
                        val selected = type == option.first
                        FilterChip(
                            selected = selected,
                            onClick = { type = option.first },
                            label = { Text(option.second, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF403653),
                                selectedLabelColor = Violet,
                                containerColor = Panel2,
                                labelColor = Muted
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = Line,
                                selectedBorderColor = Violet.copy(alpha = .65f)
                            )
                        )
                    }
                }
                CreateField(title, { title = it }, "Judul momen", singleLine = true)
                CreateField(body, { body = it }, "Ceritakan momen ini", singleLine = false, minLines = 4)
                CreateField(location, { location = it }, "Lokasi (opsional)", singleLine = true)
                CreateField(mood, { mood = it }, "Suasana hati (opsional)", singleLine = true)
                CreateField(tags, { tags = it }, "Tag, pisahkan dengan koma", singleLine = true)

                if (type == "music") {
                    OutlinedButton(onClick = { audioPicker.launch("audio/*") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                        Text(if (selectedAudio == null) "♫  Pilih file audio" else "Ganti file audio", color = Color.White)
                    }
                    selectedAudio?.let {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Audio siap dilampirkan", color = Aqua, fontSize = 11.sp)
                            TextButton(onClick = { selectedAudio = null }) { Text("Hapus pilihan", color = Rose, fontSize = 10.sp) }
                        }
                    }
                } else OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp)
                ) {
                    Text(if (selectedPhoto == null) "＋  Pilih foto" else "Ganti foto", color = Color.White)
                }
                selectedPhoto?.let { uri ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Foto siap dilampirkan", color = Aqua, fontSize = 11.sp)
                        TextButton(onClick = { selectedPhoto = null }) {
                            Text("Hapus pilihan", color = Rose, fontSize = 10.sp)
                        }
                    }
                }

                errorMessage?.let { Text(it, color = Rose, fontSize = 11.sp) }
                message?.let { Text(it, color = Aqua, fontSize = 11.sp) }
                Button(
                    onClick = {
                        scope.launch {
                            saving = true
                            errorMessage = null
                            message = null
                            var entryCreated = false
                            try {
                                val user = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)
                                    ?.session?.user?.id ?: error("Sesi akun tidak ditemukan. Silakan masuk kembali.")
                                val universeId = NativeUniverseRepository.currentUniverseId()
                                val payload = buildJsonObject {
                                    put("universe_id", universeId)
                                    put("type", type)
                                    put("title", title.trim())
                                    if (body.isNotBlank()) put("body", body.trim())
                                    if (location.isNotBlank()) put("location", location.trim())
                                    if (mood.isNotBlank()) put("mood", mood.trim())
                                    put("tags", buildJsonArray {
                                        tags.split(",").map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                                    })
                                    put("created_by", user)
                                    put("updated_by", user)
                                }
                                val entry = DeyandaryBackend.client.from("entries").insert(payload) {
                                    select()
                                }.decodeSingle<CreatedNativeEntry>()
                                entryCreated = true

                                val photoUri = selectedPhoto
                                if (photoUri != null) {
                                    val mimeType = context.contentResolver.getType(photoUri)
                                        ?.takeIf { it.startsWith("image/") }
                                        ?: "image/jpeg"
                                    val bytes = context.contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
                                        ?: error("Foto tidak dapat dibaca dari perangkat.")
                                    NativeAttachmentsRepository.uploadImage(
                                        universeId = universeId,
                                        entryId = entry.id,
                                        userId = user,
                                        fileName = "Foto momen",
                                        mimeType = mimeType,
                                        bytes = bytes
                                    )
                                }

                                val audioUri = if (type == "music") selectedAudio else null
                                if (audioUri != null) {
                                    val mimeType = context.contentResolver.getType(audioUri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
                                    val bytes = context.contentResolver.openInputStream(audioUri)?.use { it.readBytes() }
                                        ?: error("File audio tidak dapat dibaca dari perangkat.")
                                    NativeMusicRepository.uploadAudio(universeId, entry.id, user, "Audio musik", mimeType, bytes)
                                }

                                title = ""; body = ""; location = ""; mood = ""; tags = ""
                                selectedPhoto = null; selectedAudio = null
                                message = "Momen berhasil disimpan ke Universe kalian."
                            } catch (e: Exception) {
                                errorMessage = if (entryCreated) {
                                    "Entri sudah tersimpan, tetapi lampiran belum terunggah. Coba tambahkan kembali file-nya. ${e.message.orEmpty()}"
                                } else {
                                    e.message ?: "Momen belum berhasil disimpan."
                                }
                            } finally {
                                saving = false
                            }
                        }
                    },
                    enabled = !saving && title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                ) { Text(if (saving) "Menyimpan..." else "Simpan ke Universe") }
            }
        }
        Text("Foto disimpan di penyimpanan privat dan hanya dapat diakses anggota Universe.", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun CreateField(value: String, onValueChange: (String) -> Unit, label: String, singleLine: Boolean, minLines: Int = 1) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, label = { Text(label, color = Muted, fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth(), singleLine = singleLine, minLines = minLines,
        shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = Violet, unfocusedBorderColor = Line, cursorColor = Violet
        )
    )
}
