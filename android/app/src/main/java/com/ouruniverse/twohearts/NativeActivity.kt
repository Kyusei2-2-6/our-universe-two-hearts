package com.ouruniverse.twohearts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
private data class NativeActivityLog(
    val id: Long,
    val action: String,
    val entity_type: String,
    val entity_id: String? = null,
    val metadata: JsonObject = JsonObject(emptyMap()),
    val created_at: String = ""
)

private object NativeActivityRepository {
    suspend fun recent(): List<NativeActivityLog> =
        DeyandaryBackend.client.from("activity_logs").select()
            .decodeList<NativeActivityLog>()
            .sortedByDescending { it.created_at }
}

@Composable
internal fun NativeActivityScreen() {
    var items by remember { mutableStateOf<List<NativeActivityLog>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        errorMessage = null
        try { items = NativeActivityRepository.recent() }
        catch (e: Exception) { errorMessage = e.message ?: "Aktivitas belum dapat dimuat." }
        finally { loading = false }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("YOUR SHARED ACTIVITY", color = Violet, fontSize = 10.sp, letterSpacing = 2.2.sp, fontWeight = FontWeight.Bold)
        Text("Things happening\ntogether.", color = Color.White, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
        Text("Jejak perubahan di ruang pribadi kalian.", color = Muted, fontSize = 12.sp)
        when {
            loading -> CircularProgressIndicator(color = Violet, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            errorMessage != null -> {
                Text(errorMessage!!, color = Rose, fontSize = 11.sp)
                TextButton(onClick = { scope.launch { refresh() } }) { Text("Coba lagi", color = Violet) }
            }
            items.isEmpty() -> Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Belum ada aktivitas", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Saat kalian menambahkan kenangan, jejaknya akan muncul di sini.", color = Muted, fontSize = 11.sp)
                }
            }
            else -> items.forEach { item ->
                val title = item.metadata["title"]?.jsonPrimitive?.contentOrNull
                    ?: item.entity_type.replace('_', ' ').replaceFirstChar { it.uppercase() }
                val actionText = when (item.action) {
                    "insert" -> "menambahkan"
                    "update" -> "memperbarui"
                    "delete" -> "menghapus"
                    else -> item.action
                }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("$actionText · ${item.entity_type.replace('_', ' ')}", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.created_at.take(16).replace('T', ' '), color = Muted, fontSize = 9.sp)
                    }
                }
            }
        }
    }
}
