package com.ouruniverse.twohearts

import android.graphics.Bitmap
import android.util.LruCache

import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
internal data class NativeFeedAttachment(
    val id: String,
    val universe_id: String,
    val entry_id: String,
    val kind: String = "image",
    val file_path: String,
    val file_name: String,
    val mime_type: String? = null,
    val size_bytes: Long = 0,
    val sort_order: Int = 0,
)

internal object NativeAttachmentsRepository {
    private const val BUCKET = "universe-files"

    suspend fun forFeed(universeId: String): List<NativeFeedAttachment> =
        DeyandaryBackend.client.from("attachments")
            .select {
                filter { eq("universe_id", universeId) }
                order("created_at", Order.DESCENDING)
                limit(2000)
            }
            .decodeList<NativeFeedAttachment>()

    suspend fun uploadImage(
        universeId: String,
        entryId: String,
        userId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ) {
        require(bytes.isNotEmpty()) { "Foto kosong atau tidak dapat dibaca." }
        require(bytes.size <= 25 * 1024 * 1024) { "Ukuran foto maksimal 25 MB." }

        val extension = when (mimeType.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            else -> "jpg"
        }
        val storedName = "photo-${UUID.randomUUID()}.$extension"
        val path = "$universeId/$entryId/$storedName"
        val contentType = runCatching { ContentType.parse(mimeType) }
            .getOrDefault(ContentType.Image.JPEG)

        DeyandaryBackend.client.storage.from(BUCKET).upload(path, bytes) {
            upsert = false
            this.contentType = contentType
        }

        DeyandaryBackend.client.from("attachments").insert(buildJsonObject {
            put("universe_id", universeId)
            put("entry_id", entryId)
            put("kind", "image")
            put("file_path", path)
            put("file_name", fileName.ifBlank { storedName })
            put("mime_type", mimeType)
            put("size_bytes", bytes.size.toLong())
            put("created_by", userId)
        })
    }

    suspend fun downloadImage(path: String): ByteArray =
        DeyandaryBackend.client.storage.from(BUCKET).downloadAuthenticated(path)
}


/**
 * Small in-memory bitmap cache for gallery/feed images.
 * Thumbnail and full-size variants use separate keys so a grid preview
 * can never accidentally replace the full-resolution detail image.
 */
internal object NativeImageBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(path: String, thumbnail: Boolean): Bitmap? =
        cache.get((if (thumbnail) "thumb:" else "full:") + path)

    fun put(path: String, thumbnail: Boolean, bitmap: Bitmap) {
        if (!bitmap.isRecycled && bitmap.byteCount <= 24 * 1024 * 1024) {
            cache.put((if (thumbnail) "thumb:" else "full:") + path, bitmap)
        }
    }
}
