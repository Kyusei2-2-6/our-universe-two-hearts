package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID

@Serializable
private data class NativePlanet(val id: String, val universe_id: String, val name: String, val description: String? = null, val cover_path: String? = null, val planet_style: String = "ocean", val accent_color: String = "#7C8CFF", val mode: String = "free", val is_favorite: Boolean = false, val sort_order: Int = 0)

@Serializable
private data class NativePlanetEntry(val id: String, val universe_id: String, val type: String, val title: String, val body: String? = null, val created_by: String, val created_at: String = "")

@Serializable
private data class NativePlanetLink(val entry_id: String, val sort_order: Int = 0)

@Serializable
private data class NativePlanetStory(val id: String, val universe_id: String, val planet_id: String, val entry_id: String, val expires_at: String)

private object NativePlanetsRepository {
    suspend fun planets(universeId: String): List<NativePlanet> =
        DeyandaryBackend.client.from("planets").select {
            filter { eq("universe_id", universeId) }
            order("is_favorite", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            order("sort_order", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
        }.decodeList()

    suspend fun entries(universeId: String, planetId: String): List<NativePlanetEntry> {
        val links = DeyandaryBackend.client.from("planet_entries").select {
            filter { eq("universe_id", universeId); eq("planet_id", planetId) }
            order("sort_order", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
        }.decodeList<NativePlanetLink>()
        if (links.isEmpty()) return emptyList()
        val records = DeyandaryBackend.client.from("entries").select {
            filter { eq("universe_id", universeId); isIn("id", links.map { it.entry_id }) }
        }.decodeList<NativePlanetEntry>().associateBy { it.id }
        return links.mapNotNull { records[it.entry_id] }
    }

    suspend fun stories(universeId: String, planetId: String): List<NativePlanetStory> =
        DeyandaryBackend.client.from("stories").select {
            filter {
                eq("universe_id", universeId)
                eq("planet_id", planetId)
                gt("expires_at", Instant.now().toString())
            }
            order("expires_at", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
            limit(100)
        }.decodeList()

    suspend fun updatePlanet(universeId: String, planetId: String, userId: String, name: String, description: String, style: String, accent: String, favorite: Boolean, coverPath: String?) {
        DeyandaryBackend.client.from("planets").update(buildJsonObject {
            put("name", name.trim()); put("description", description.trim())
            put("planet_style", style); put("accent_color", accent)
            put("is_favorite", favorite); put("updated_by", userId)
            if (coverPath != null) put("cover_path", coverPath)
        }) { filter { eq("id", planetId); eq("universe_id", universeId) } }
    }

    suspend fun uploadCover(universeId: String, planetId: String, mimeType: String, bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Foto sampul kosong." }
        require(bytes.size <= 25 * 1024 * 1024) { "Ukuran sampul maksimal 25 MB." }
        val ext = when (mimeType.lowercase()) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val path = "$universeId/planets/$planetId/cover-${UUID.randomUUID()}.$ext"
        val type = runCatching { ContentType.parse(mimeType) }.getOrDefault(ContentType.Image.JPEG)
        DeyandaryBackend.client.storage.from("universe-files").upload(path, bytes) {
            upsert = false
            this.contentType = type
        }
        return path
    }

    suspend fun createPlanet(universeId: String, userId: String, name: String, description: String) {
        DeyandaryBackend.client.from("planets").insert(buildJsonObject {
            put("universe_id", universeId); put("name", name.trim()); put("description", description.trim())
            put("planet_style", "ocean"); put("accent_color", "#7C8CFF"); put("mode", "free")
            put("created_by", userId); put("updated_by", userId)
        })
    }

    suspend fun createPost(universeId: String, userId: String, planetId: String, title: String, body: String, type: String, story: Boolean): String {
        val entryId = UUID.randomUUID().toString()
        DeyandaryBackend.client.from("entries").insert(buildJsonObject {
            put("id", entryId); put("universe_id", universeId); put("created_by", userId); put("updated_by", userId)
            put("type", type); put("title", title.trim()); put("body", body.trim())
            put("event_date", Instant.now().toString()); put("status", "active")
        })
        try {
            DeyandaryBackend.client.from("planet_entries").insert(buildJsonObject {
                put("planet_id", planetId); put("entry_id", entryId); put("universe_id", universeId)
                put("added_by", userId); put("sort_order", 0)
            })
            if (story) DeyandaryBackend.client.from("stories").insert(buildJsonObject {
                put("universe_id", universeId); put("planet_id", planetId); put("entry_id", entryId)
                put("created_by", userId); put("expires_at", Instant.now().plusSeconds(86400).toString())
                put("keep_permanently", true)
            })
        } catch (error: Exception) {
            runCatching { DeyandaryBackend.client.from("entries").delete { filter { eq("id", entryId) } } }
            throw error
        }
        return entryId
    }
}

@Composable
internal fun NativePlanetsScreen(onBack: () -> Unit) {
    var universeId by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf<String?>(null) }
    var planets by remember { mutableStateOf<List<NativePlanet>>(emptyList()) }
    var selected by remember { mutableStateOf<NativePlanet?>(null) }
    var posts by remember { mutableStateOf<List<NativePlanetEntry>>(emptyList()) }
    var stories by remember { mutableStateOf<List<NativePlanetStory>>(emptyList()) }
    var planetAttachments by remember { mutableStateOf<List<NativeFeedAttachment>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showPlanetForm by remember { mutableStateOf(false) }
    var showPostForm by remember { mutableStateOf(false) }
    var showPlanetSettings by remember { mutableStateOf(false) }
    var settingsName by remember { mutableStateOf("") }
    var settingsDescription by remember { mutableStateOf("") }
    var settingsStyle by remember { mutableStateOf("ocean") }
    var settingsAccent by remember { mutableStateOf("#7C8CFF") }
    var settingsFavorite by remember { mutableStateOf(false) }
    var settingsCoverUri by remember { mutableStateOf<Uri?>(null) }
    var planetName by remember { mutableStateOf("") }
    var planetDescription by remember { mutableStateOf("") }
    var postTitle by remember { mutableStateOf("") }
    var postBody by remember { mutableStateOf("") }
    var postType by remember { mutableStateOf("memory") }
    var asStory by remember { mutableStateOf(false) }
    var postPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val context = LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> postPhotoUri = uri }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> settingsCoverUri = uri }
    var planetQuery by remember { mutableStateOf("") }
    var postQuery by remember { mutableStateOf("") }
    var postCategory by remember { mutableStateOf("Semua") }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true; error = null
            try {
                val uid = NativeUniverseRepository.currentUniverseId()
                val user = (DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
                universeId = uid; userId = user
                planets = NativePlanetsRepository.planets(uid)
                selected?.let { current ->
                    selected = planets.firstOrNull { it.id == current.id }
                    if (selected != null) { posts = NativePlanetsRepository.entries(uid, current.id); stories = NativePlanetsRepository.stories(uid, current.id); planetAttachments = NativeAttachmentsRepository.forFeed(uid) }
                }
            } catch (e: Exception) { error = e.message ?: "Planet belum dapat dimuat." }
            finally { loading = false }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (selected != null) selected = null else onBack() }) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("SHARED WORLDS", color = Violet, fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text(selected?.name ?: "Planets", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { refresh() }) { Icon(Icons.Rounded.Refresh, "Muat ulang", tint = Muted) }
            if (selected != null) IconButton(onClick = { selected?.let { p -> settingsName = p.name; settingsDescription = p.description.orEmpty(); settingsStyle = p.planet_style; settingsAccent = p.accent_color; settingsFavorite = p.is_favorite; settingsCoverUri = null }; showPlanetSettings = true }) { Icon(Icons.Rounded.Settings, "Atur planet", tint = Violet) }
            IconButton(onClick = { if (selected == null) showPlanetForm = true else showPostForm = true }) { Icon(Icons.Rounded.Add, "Tambah", tint = Violet) }
        }
        if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Violet) }
        else if (selected == null) {
            Text("Setiap planet adalah ruang terpisah untuk cerita dan hal yang kalian simpan bersama.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = planetQuery, onValueChange = { planetQuery = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari planet…") }, leadingIcon = { Text("⌕") })
            val visiblePlanets = planets.filter { planet -> planet.name.contains(planetQuery, true) || (planet.description ?: "").contains(planetQuery, true) }
            Spacer(Modifier.height(10.dp))
            if (planets.isEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("🪐", fontSize = 34.sp); Text("Semesta masih punya ruang kosong", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Ciptakan planet pertama untuk mulai menyimpan isi Universe dengan rapi.", color = Muted, fontSize = 11.sp)
                        Button(onClick = { showPlanetForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))) { Text("Ciptakan planet") }
                    }
                }
            } else if (visiblePlanets.isEmpty()) {
                Text("Tidak ada planet yang cocok dengan pencarian ini.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(visiblePlanets, key = { it.id }) { planet ->
                    Card(Modifier.fillMaxWidth().clickable {
                        selected = planet
                        scope.launch {
                            loading = true
                            try {
                                val uid = universeId ?: NativeUniverseRepository.currentUniverseId()
                                posts = NativePlanetsRepository.entries(uid, planet.id)
                                stories = NativePlanetsRepository.stories(uid, planet.id)
                                planetAttachments = NativeAttachmentsRepository.forFeed(uid)
                            }
                            catch (e: Exception) { error = e.message }
                            finally { loading = false }
                        }
                    }, shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            planet.cover_path?.takeIf { it.isNotBlank() }?.let { NativeAttachmentImage(it) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("✦", color = Violet, fontSize = 19.sp); Spacer(Modifier.width(9.dp))
                                Text(planet.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                if (planet.is_favorite) Text("★", color = Rose)
                            }
                            Text(planet.description?.takeIf { it.isNotBlank() } ?: "Ruang privat untuk hal-hal yang kalian simpan bersama.", color = Muted, fontSize = 12.sp)
                            Text("Gaya " + planet.planet_style + " · " + planet.mode, color = Aqua, fontSize = 10.sp)
                        }
                    }
                }
            }
        } else {
            selected?.cover_path?.takeIf { it.isNotBlank() }?.let { NativeAttachmentImage(it) }
            Text(selected?.description.orEmpty(), color = Muted, fontSize = 12.sp)
            TextButton(onClick = { selected?.let { p -> settingsName = p.name; settingsDescription = p.description.orEmpty(); settingsStyle = p.planet_style; settingsAccent = p.accent_color; settingsFavorite = p.is_favorite; settingsCoverUri = null }; showPlanetSettings = true }) { Text("⚙ Atur planet", color = Violet) }
            OutlinedTextField(value = postQuery, onValueChange = { postQuery = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari postingan di planet ini…") }, leadingIcon = { Text("⌕") })
            val categories = listOf("Semua", "memory", "gallery", "note", "letter", "wish", "timeline", "music", "file", "capsule")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                categories.forEach { category ->
                    FilterChip(selected = postCategory == category, onClick = { postCategory = category }, label = { Text(if (category == "Semua") category else category.replaceFirstChar { it.uppercase() }) })
                }
            }
            val visiblePosts = posts.filter { entry ->
                (postCategory == "Semua" || entry.type.equals(postCategory, true)) &&
                    (entry.title.contains(postQuery, true) || (entry.body ?: "").contains(postQuery, true))
            }
            if (stories.isNotEmpty()) {
                Text("STORY AKTIF · 24 JAM", color = Rose, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { stories.take(5).forEachIndexed { index, _ ->
                    Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF392C4A)) { Text("✦ Story " + (index + 1), color = Rose, fontSize = 10.sp, modifier = Modifier.padding(10.dp)) }
                } }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("POSTINGAN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
                Text(visiblePosts.size.toString() + " dari " + posts.size + " isi", color = Muted, fontSize = 10.sp)
            }
            if (posts.isEmpty()) Text("Belum ada isi di planet ini. Tambahkan postingan pertama kalian.", color = Muted, fontSize = 12.sp)
            else if (visiblePosts.isEmpty()) Text("Tidak ada postingan yang cocok. Coba kata kunci atau kategori lain.", color = Muted, fontSize = 12.sp)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(visiblePosts, key = { it.id }) { entry ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(entry.type.uppercase(), color = Aqua, fontSize = 9.sp, letterSpacing = 1.2.sp)
                            Text(entry.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            entry.body?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, fontSize = 12.sp, lineHeight = 18.sp) }
                            planetAttachments.filter { it.entry_id == entry.id && it.kind == "image" }.forEach { attachment -> NativeAttachmentImage(attachment.file_path) }
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = Rose, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)) }
    }

    if (showPlanetSettings) {
        val styles = listOf("ocean", "moon", "saturn", "aurora", "ember", "ice")
        val accents = listOf("#7C8CFF", "#8DDBD5", "#EEA4D0", "#D2BFFF", "#E6B86A")
        AlertDialog(
            onDismissRequest = { if (!busy) showPlanetSettings = false },
            title = { Text("Pengaturan planet") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(settingsName, { settingsName = it }, label = { Text("Nama planet") }, singleLine = true)
                OutlinedTextField(settingsDescription, { settingsDescription = it }, label = { Text("Deskripsi") }, minLines = 2)
                Text("Gaya visual", color = Muted, fontSize = 11.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    styles.forEach { style -> FilterChip(selected = settingsStyle == style, onClick = { settingsStyle = style }, label = { Text(style.replaceFirstChar { it.uppercase() }) }) }
                }
                Text("Warna aksen", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    accents.forEach { accent -> Surface(
                        modifier = Modifier.size(30.dp).clickable { settingsAccent = accent },
                        shape = RoundedCornerShape(50), color = Color(android.graphics.Color.parseColor(accent)),
                        border = if (settingsAccent == accent) androidx.compose.foundation.BorderStroke(3.dp, Color.White) else null
                    ) {} }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = settingsFavorite, onCheckedChange = { settingsFavorite = it })
                    Text("Sematkan sebagai planet favorit", color = Muted, fontSize = 11.sp)
                }
                OutlinedButton(onClick = { coverPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (settingsCoverUri == null) "Pilih sampul planet" else "Ganti sampul pilihan") }
                settingsCoverUri?.let { Text("Sampul baru siap diunggah", color = Aqua, fontSize = 10.sp) }
            } },
            confirmButton = { TextButton(enabled = !busy && settingsName.isNotBlank(), onClick = {
                scope.launch {
                    busy = true
                    try {
                        val planet = selected ?: error("Planet tidak dipilih.")
                        val uid = universeId ?: NativeUniverseRepository.currentUniverseId()
                        val author = userId ?: error("Sesi akun tidak ditemukan.")
                        val coverPath = settingsCoverUri?.let { uri ->
                            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: error("Sampul tidak dapat dibaca.")
                            NativePlanetsRepository.uploadCover(uid, planet.id, context.contentResolver.getType(uri) ?: "image/jpeg", bytes)
                        }
                        NativePlanetsRepository.updatePlanet(universeId ?: NativeUniverseRepository.currentUniverseId(), planet.id, author, settingsName, settingsDescription, settingsStyle, settingsAccent, settingsFavorite, coverPath)
                        showPlanetSettings = false
                        refresh()
                    } catch (e: Exception) { error = e.message ?: "Pengaturan planet gagal disimpan." }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Menyimpan…" else "Simpan") } },
            dismissButton = { TextButton(onClick = { showPlanetSettings = false }) { Text("Batal") } }
        )
    }

    if (showPlanetForm) AlertDialog(onDismissRequest = { showPlanetForm = false }, title = { Text("Ciptakan planet") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(planetName, { planetName = it }, label = { Text("Nama planet") }, singleLine = true)
            OutlinedTextField(planetDescription, { planetDescription = it }, label = { Text("Deskripsi") }, minLines = 2)
        } },
        confirmButton = { TextButton(enabled = !busy && planetName.isNotBlank(), onClick = {
            scope.launch { busy = true; try {
                NativePlanetsRepository.createPlanet(universeId ?: NativeUniverseRepository.currentUniverseId(), userId ?: error("Sesi akun tidak ditemukan."), planetName, planetDescription)
                showPlanetForm = false; planetName = ""; planetDescription = ""; refresh()
            } catch (e: Exception) { error = e.message } finally { busy = false } }
        }) { Text(if (busy) "Menyimpan…" else "Buat") } },
        dismissButton = { TextButton(onClick = { showPlanetForm = false }) { Text("Batal") } }
    )

    if (showPostForm) AlertDialog(onDismissRequest = { showPostForm = false }, title = { Text("Posting ke " + (selected?.name ?: "planet")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(postTitle, { postTitle = it }, label = { Text("Judul") }, singleLine = true)
            OutlinedTextField(postBody, { postBody = it }, label = { Text("Cerita") }, minLines = 3)
            var expanded by remember { mutableStateOf(false) }
            Box { OutlinedButton(onClick = { expanded = true }) { Text("Jenis: " + postType) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf("memory", "gallery", "note", "letter", "wish", "timeline").forEach { type -> DropdownMenuItem(text = { Text(type) }, onClick = { postType = type; expanded = false }) }
                }
            }
            OutlinedButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (postPhotoUri == null) "＋ Tambah foto" else "Ganti foto pilihan") }
            postPhotoUri?.let { uri -> Text("Foto dipilih: ${uri.lastPathSegment ?: "gambar"}", color = Aqua, fontSize = 10.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = asStory, onCheckedChange = { asStory = it }); Text("Tambahkan ke story 24 jam", color = Muted, fontSize = 11.sp) }
        } },
        confirmButton = { TextButton(enabled = !busy && postTitle.isNotBlank() && postBody.isNotBlank(), onClick = {
            scope.launch { busy = true; try {
                val planet = selected ?: error("Planet tidak dipilih.")
                val uid = universeId ?: NativeUniverseRepository.currentUniverseId()
                val author = userId ?: error("Sesi akun tidak ditemukan.")
                val entryId = NativePlanetsRepository.createPost(uid, author, planet.id, postTitle, postBody, postType, asStory)
                var photoWarning: String? = null
                postPhotoUri?.let { uri ->
                    try {
                        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: error("Foto tidak dapat dibaca.")
                        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "planet-photo"
                        NativeAttachmentsRepository.uploadImage(uid, entryId, author, name, mime, bytes)
                    } catch (uploadError: Exception) {
                        photoWarning = "Postingan tersimpan, tetapi foto gagal diunggah: " + (uploadError.message ?: "coba lagi nanti")
                    }
                }
                showPostForm = false; postTitle = ""; postBody = ""; asStory = false; postPhotoUri = null; refresh()
                if (photoWarning != null) error = photoWarning
            } catch (e: Exception) { error = e.message } finally { busy = false } }
        }) { Text(if (busy) "Menyimpan…" else "Bagikan") } },
        dismissButton = { TextButton(onClick = { showPostForm = false }) { Text("Batal") } }
    )
}
