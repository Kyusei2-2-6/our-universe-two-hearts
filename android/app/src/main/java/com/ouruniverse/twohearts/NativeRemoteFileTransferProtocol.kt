package com.ouruniverse.twohearts

import android.content.Context
import android.util.Base64
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Chunked file transfer protocol carried inside the encrypted native DataChannel.
 * Every filesystem operation is scoped by NativeRemoteFileAccess to the folder
 * explicitly approved by the owner on that device.
 */
internal class NativeRemoteFileTransferProtocol(
    context: Context,
    private val sendFrame: (ByteArray) -> Boolean,
    private val listener: Listener
) : AutoCloseable {

    interface Listener {
        fun onDirectory(path: String, entries: List<NativeRemoteFileAccess.Entry>)
        fun onTransferStatus(transferId: String, status: String)
        fun onError(message: String)
    }

    private data class IncomingTransfer(
        val output: OutputStream,
        val path: String,
        val expectedBytes: Long,
        var receivedBytes: Long = 0,
        var nextSequence: Int = 0,
        @Volatile var lastActivityAtMillis: Long = SystemClock.elapsedRealtime()
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val incoming = ConcurrentHashMap<String, IncomingTransfer>()
    private val messageQueue = Channel<ByteArray>(capacity = 32)
    @Volatile private var closed = false

    init {
        scope.launch {
            for (frame in messageQueue) processMessage(frame)
        }
        scope.launch {
            while (true) {
                delay(TRANSFER_IDLE_TIMEOUT_MS / 2)
                val now = SystemClock.elapsedRealtime()
                incoming.entries.forEach { (transferId, transfer) ->
                    synchronized(transfer) {
                        if (now - transfer.lastActivityAtMillis >= TRANSFER_IDLE_TIMEOUT_MS &&
                            incoming.remove(transferId, transfer)
                        ) {
                            runCatching { transfer.output.close() }
                            runCatching { NativeRemoteFileAccess.delete(appContext, transfer.path) }
                            listener.onTransferStatus(transferId, "Transfer dibatalkan karena tidak ada aktivitas.")
                        }
                    }
                }
            }
        }
    }

    fun requestDirectory(path: String = ""): String {
        val requestId = UUID.randomUUID().toString()
        scope.launch {
            runCatching {
                sendJsonWithBackpressure(buildJsonObject {
                    put("type", "fs.list.request")
                    put("request_id", requestId)
                    put("path", path)
                })
            }.onFailure { listener.onError(it.message ?: "Permintaan daftar file gagal.") }
        }
        return requestId
    }

    fun downloadRemoteFile(path: String): String {
        val transferId = UUID.randomUUID().toString()
        scope.launch {
            runCatching {
                sendJsonWithBackpressure(buildJsonObject {
                    put("type", "fs.download.request")
                    put("transfer_id", transferId)
                    put("path", path)
                })
            }.onFailure {
                listener.onTransferStatus(transferId, "Gagal meminta file.")
                listener.onError(it.message ?: "Permintaan download gagal.")
            }
        }
        listener.onTransferStatus(transferId, "Meminta file dari perangkat pasangan…")
        return transferId
    }

    fun uploadLocalFile(path: String, remoteDestinationPath: String = path): String {
        val transferId = UUID.randomUUID().toString()
        scope.launch {
            try {
                val metadata = withContext(Dispatchers.IO) {
                    NativeRemoteFileAccess.stat(appContext, path)
                }
                require(!metadata.isDirectory) { "Pilih file, bukan folder." }
                require(metadata.sizeBytes in 0..MAX_TRANSFER_BYTES) { "Ukuran file melebihi batas 100 MiB." }
                sendJsonWithBackpressure(buildJsonObject {
                    put("type", "fs.upload.begin")
                    put("transfer_id", transferId)
                    put("path", remoteDestinationPath)
                    put("name", metadata.name)
                    put("mime_type", metadata.mimeType ?: "application/octet-stream")
                    put("size_bytes", metadata.sizeBytes)
                })
                listener.onTransferStatus(transferId, "Mengirim ${metadata.name}…")
                withContext(Dispatchers.IO) {
                    NativeRemoteFileAccess.openRead(appContext, path).use { input ->
                        sendChunks(transferId, input, metadata.sizeBytes)
                    }
                }
                sendJsonWithBackpressure(buildJsonObject {
                    put("type", "fs.transfer.end")
                    put("transfer_id", transferId)
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                sendError(transferId, error.message ?: "Upload file gagal.")
                listener.onError(error.message ?: "Upload file gagal.")
            }
        }
        return transferId
    }

    /** Call from the authenticated connection listener after secure-frame decryption. */
    fun onMessage(plaintext: ByteArray) {
        if (closed || plaintext.isEmpty() || plaintext.size > MAX_CONTROL_FRAME_BYTES) return
        val queued = messageQueue.trySend(plaintext.copyOf())
        if (queued.isFailure) {
            listener.onError("Antrean transfer penuh. Hentikan transfer lalu coba lagi.")
            close()
        }
    }

    private suspend fun processMessage(frame: ByteArray) {
        var transferId = ""
        try {
            val message = json.parseToJsonElement(frame.decodeToString()).jsonObject
            transferId = message["transfer_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            when (message["type"]?.jsonPrimitive?.contentOrNull) {
                "fs.list.request" -> handleListRequest(message)
                "fs.list.result" -> handleListResult(message)
                "fs.download.request" -> handleDownloadRequest(message)
                "fs.download.begin" -> handleDownloadBegin(message)
                "fs.upload.begin" -> handleUploadBegin(message)
                "fs.transfer.chunk" -> handleTransferChunk(message)
                "fs.transfer.end" -> handleTransferEnd(message)
                "fs.transfer.complete" -> {
                    val id = field(message, "transfer_id")
                    listener.onTransferStatus(id, "Transfer selesai.")
                }
                "fs.error" -> {
                    val id = message["transfer_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val reason = message["message"]?.jsonPrimitive?.contentOrNull ?: "Operasi file ditolak."
                    listener.onTransferStatus(id, "Gagal: $reason")
                    listener.onError(reason)
                }
                else -> error("Pesan file remote tidak dikenal.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: "Pesan file remote tidak dapat diproses."
            if (transferId.isNotBlank()) {
                incoming.remove(transferId)?.let { partial ->
                    runCatching { partial.output.close() }
                    runCatching { NativeRemoteFileAccess.delete(appContext, partial.path) }
                }
                sendError(transferId, reason)
            }
            listener.onError(reason)
        } finally {
            frame.fill(0)
        }
    }

    private suspend fun handleListRequest(message: JsonObject) {
        val requestId = field(message, "request_id")
        val path = message["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val entries = withContext(Dispatchers.IO) { NativeRemoteFileAccess.list(appContext, path).take(MAX_DIRECTORY_ENTRIES) }
        sendJsonWithBackpressure(buildJsonObject {
            put("type", "fs.list.result")
            put("request_id", requestId)
            put("path", path)
            put("entries", buildJsonArray {
                entries.forEach { entry ->
                    add(buildJsonObject {
                        put("name", entry.name)
                        put("relative_path", entry.relativePath)
                        put("is_directory", entry.isDirectory)
                        put("size_bytes", entry.sizeBytes)
                        put("modified_at", entry.modifiedAtMillis)
                        entry.mimeType?.let { put("mime_type", it) }
                    })
                }
            })
        })
    }

    private fun handleListResult(message: JsonObject) {
        val path = message["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val elements = message["entries"] as? JsonArray ?: JsonArray(emptyList())
        val entries = elements.map { element ->
            val item = element.jsonObject
            NativeRemoteFileAccess.Entry(
                name = field(item, "name"),
                relativePath = field(item, "relative_path"),
                isDirectory = item["is_directory"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                sizeBytes = item["size_bytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                modifiedAtMillis = item["modified_at"]?.jsonPrimitive?.longOrNull ?: 0L,
                mimeType = item["mime_type"]?.jsonPrimitive?.contentOrNull
            )
        }
        listener.onDirectory(path, entries)
    }

    private suspend fun handleDownloadRequest(message: JsonObject) {
        val transferId = field(message, "transfer_id")
        val path = field(message, "path")
        val metadata = withContext(Dispatchers.IO) { NativeRemoteFileAccess.stat(appContext, path) }
        require(!metadata.isDirectory) { "Lokasi yang diminta adalah folder." }
        require(metadata.sizeBytes in 0..MAX_TRANSFER_BYTES) { "File melebihi batas 100 MiB." }

        sendJsonWithBackpressure(buildJsonObject {
            put("type", "fs.download.begin")
            put("transfer_id", transferId)
            put("name", metadata.name)
            put("mime_type", metadata.mimeType ?: "application/octet-stream")
            put("size_bytes", metadata.sizeBytes)
        })
        listener.onTransferStatus(transferId, "Mengirim ${metadata.name}…")
        withContext(Dispatchers.IO) {
            NativeRemoteFileAccess.openRead(appContext, path).use { input ->
                sendChunks(transferId, input, metadata.sizeBytes)
            }
        }
        sendJsonWithBackpressure(buildJsonObject {
            put("type", "fs.transfer.end")
            put("transfer_id", transferId)
        })
    }

    private suspend fun handleDownloadBegin(message: JsonObject) {
        val transferId = field(message, "transfer_id")
        requireValidTransferId(transferId)
        if (incoming.size >= MAX_CONCURRENT_INCOMING_TRANSFERS) {
            sendError(transferId, "Perangkat sedang menerima terlalu banyak transfer.")
            return
        }
        if (incoming.containsKey(transferId)) {
            sendError(transferId, "ID transfer duplikat.")
            return
        }
        val name = safeFileName(field(message, "name"))
        val size = message["size_bytes"]?.jsonPrimitive?.longOrNull
            ?: error("Ukuran file download tidak valid.")
        require(size in 0..MAX_TRANSFER_BYTES) { "File melebihi batas 100 MiB." }
        val mimeType = message["mime_type"]?.jsonPrimitive?.contentOrNull ?: "application/octet-stream"
        val destination = withContext(Dispatchers.IO) {
            NativeRemoteFileAccess.ensureDirectory(appContext, RECEIVED_DIRECTORY)
            var candidate = "$RECEIVED_DIRECTORY/$name"
            var suffix = 1
            while (runCatching { NativeRemoteFileAccess.stat(appContext, candidate) }.isSuccess) {
                val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
                candidate = "$RECEIVED_DIRECTORY/${name.substring(0, dot)} ($suffix)${name.substring(dot)}"
                suffix += 1
            }
            candidate
        }
        val uri = withContext(Dispatchers.IO) {
            NativeRemoteFileAccess.createFile(appContext, destination, mimeType)
        }
        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: run {
                NativeRemoteFileAccess.delete(appContext, destination)
                error("File tujuan download tidak dapat dibuka.")
            }
        incoming[transferId] = IncomingTransfer(output, destination, size)
        listener.onTransferStatus(transferId, "Menerima file ke $destination…")
    }

    private suspend fun handleUploadBegin(message: JsonObject) {
        val transferId = field(message, "transfer_id")
        requireValidTransferId(transferId)
        if (incoming.size >= MAX_CONCURRENT_INCOMING_TRANSFERS) {
            sendError(transferId, "Perangkat sedang menerima terlalu banyak transfer.")
            return
        }
        if (incoming.containsKey(transferId)) {
            sendError(transferId, "ID transfer duplikat.")
            return
        }
        val path = field(message, "path")
        val size = message["size_bytes"]?.jsonPrimitive?.longOrNull
            ?: error("Ukuran file upload tidak valid.")
        require(size in 0..MAX_TRANSFER_BYTES) { "File melebihi batas 100 MiB." }
        val mimeType = message["mime_type"]?.jsonPrimitive?.contentOrNull ?: "application/octet-stream"
        val uri = withContext(Dispatchers.IO) {
            NativeRemoteFileAccess.createFile(appContext, path, mimeType)
        }
        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: run {
                NativeRemoteFileAccess.delete(appContext, path)
                error("File tujuan tidak dapat dibuka.")
            }
        incoming[transferId] = IncomingTransfer(output, path, size)
        listener.onTransferStatus(transferId, "Menerima file…")
    }

    private suspend fun handleTransferChunk(message: JsonObject) {
        val transferId = field(message, "transfer_id")
        val transfer = incoming[transferId] ?: error("Transfer file tidak ditemukan.")
        synchronized(transfer) {
            check(incoming[transferId] === transfer) { "Transfer file sudah kedaluwarsa." }
            val sequence = message["sequence"]?.jsonPrimitive?.intOrNull
                ?: error("Nomor urut chunk tidak valid.")
            check(sequence == transfer.nextSequence) { "Urutan chunk tidak valid." }
            val encoded = field(message, "data")
            val chunk = Base64.decode(encoded, Base64.NO_WRAP)
            try {
                require(chunk.isNotEmpty() && chunk.size <= CHUNK_BYTES) { "Ukuran chunk tidak valid." }
                require(transfer.receivedBytes + chunk.size <= transfer.expectedBytes) {
                    "Data yang diterima melebihi ukuran file."
                }
                transfer.output.write(chunk)
                transfer.receivedBytes += chunk.size
                transfer.nextSequence += 1
                transfer.lastActivityAtMillis = SystemClock.elapsedRealtime()
            } finally {
                chunk.fill(0)
            }
        }
    }

    private suspend fun handleTransferEnd(message: JsonObject) {
        val transferId = field(message, "transfer_id")
        val transfer = incoming.remove(transferId) ?: error("Transfer file tidak ditemukan.")
        try {
            check(transfer.receivedBytes == transfer.expectedBytes) {
                "Ukuran file tidak cocok; file hasil transfer dibuang."
            }
            transfer.output.flush()
            transfer.output.close()
            listener.onTransferStatus(transferId, "File diterima: ${transfer.path}")
            sendJsonWithBackpressure(buildJsonObject {
                put("type", "fs.transfer.complete")
                put("transfer_id", transferId)
            })
        } catch (error: Exception) {
            runCatching { transfer.output.close() }
            runCatching { NativeRemoteFileAccess.delete(appContext, transfer.path) }
            throw error
        }
    }

    private suspend fun sendChunks(transferId: String, input: java.io.InputStream, expectedBytes: Long) {
        val buffer = ByteArray(CHUNK_BYTES)
        var sent = 0L
        var sequence = 0
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(count > 0 && sent + count <= expectedBytes) { "Ukuran file berubah saat transfer." }
                val chunk = buffer.copyOf(count)
                val encoded = try {
                    Base64.encodeToString(chunk, Base64.NO_WRAP)
                } finally {
                    chunk.fill(0)
                }
                sendJsonWithBackpressure(buildJsonObject {
                    put("type", "fs.transfer.chunk")
                    put("transfer_id", transferId)
                    put("sequence", sequence)
                    put("data", encoded)
                })
                sent += count
                sequence += 1
            }
            check(sent == expectedBytes) { "File berubah atau terpotong saat transfer." }
        } finally {
            buffer.fill(0)
        }
    }

    private suspend fun sendJsonWithBackpressure(message: JsonObject) {
        var attempts = 0
        while (!sendJson(message)) {
            if (attempts++ >= MAX_SEND_RETRIES) error("Kanal data sedang penuh atau terputus.")
            delay(SEND_RETRY_DELAY_MS)
        }
    }

    private fun requireValidTransferId(transferId: String) {
        require(transferId.length <= 64 && runCatching { UUID.fromString(transferId) }.isSuccess) {
            "ID transfer tidak valid."
        }
    }

    private fun safeFileName(name: String): String {
        val cleaned = name.replace('/', '_').replace('\\', '_').trim()
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != ".." && cleaned.length <= 180) {
            "Nama file tidak valid."
        }
        return cleaned
    }

    private fun sendError(transferId: String, message: String) {
        runCatching {
            sendJson(buildJsonObject {
                put("type", "fs.error")
                put("transfer_id", transferId)
                put("message", message.take(240))
            })
        }
    }

    private fun sendJson(message: JsonObject): Boolean {
        check(!closed) { "Transfer file sudah ditutup." }
        val bytes = message.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_CONTROL_FRAME_BYTES) { "Pesan transfer terlalu besar." }
        return try {
            sendFrame(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private fun field(message: JsonObject, key: String): String =
        message[key]?.jsonPrimitive?.contentOrNull ?: error("Field $key tidak tersedia.")

    override fun close() {
        if (closed) return
        closed = true
        incoming.values.forEach {
            runCatching { it.output.close() }
            runCatching { NativeRemoteFileAccess.delete(appContext, it.path) }
        }
        incoming.clear()
        messageQueue.close()
        while (true) {
            val queued = messageQueue.tryReceive().getOrNull() ?: break
            queued.fill(0)
        }
        scope.cancel()
    }

    private companion object {
        const val CHUNK_BYTES = 128 * 1024
        const val MAX_TRANSFER_BYTES = 100L * 1024L * 1024L
        const val MAX_CONTROL_FRAME_BYTES = 512 * 1024
        const val MAX_SEND_RETRIES = 200
        const val SEND_RETRY_DELAY_MS = 25L
        const val RECEIVED_DIRECTORY = "Received"
        const val MAX_DIRECTORY_ENTRIES = 200
        const val MAX_CONCURRENT_INCOMING_TRANSFERS = 3
        const val TRANSFER_IDLE_TIMEOUT_MS = 60_000L
    }
}
