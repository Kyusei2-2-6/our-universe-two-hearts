package com.ouruniverse.twohearts

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/**
 * Owner-approved file scope for native remote access.
 *
 * The app can only browse/read/write inside the directory explicitly selected
 * through Android's Storage Access Framework. It never scans arbitrary storage.
 */
internal object NativeRemoteFileAccess {
    private const val PREFS = "deyandary_remote_file_scope"
    private const val TREE_URI = "approved_tree_uri"
    private const val MAX_PATH_SEGMENTS = 32

    data class Entry(
        val name: String,
        val relativePath: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val modifiedAtMillis: Long,
        val mimeType: String?
    )

    fun saveApprovedTree(context: Context, uri: Uri, grantFlags: Int) {
        val allowedFlags = grantFlags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(allowedFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            "Izin membaca folder tidak diberikan."
        }
        context.contentResolver.takePersistableUriPermission(uri, allowedFlags)
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(TREE_URI, uri.toString()).commit()) {
            "Pilihan folder tidak dapat disimpan."
        }
        requireRoot(context) // Verify the persisted tree can be opened.
    }

    fun approvedTreeUri(context: Context): Uri? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(TREE_URI, null)?.let(Uri::parse)

    fun approvedFolderName(context: Context): String? =
        approvedRoot(context)?.name

    fun clearApprovedTree(context: Context) {
        val uri = approvedTreeUri(context)
        if (uri != null) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(TREE_URI).apply()
    }

    fun list(context: Context, relativePath: String = ""): List<Entry> {
        val directory = resolve(context, relativePath)
        require(directory.isDirectory) { "Lokasi yang dipilih bukan folder." }
        return directory.listFiles().map { file ->
            val name = file.name ?: "Tanpa nama"
            val path = listOf(relativePath.trim('/'), name)
                .filter { it.isNotBlank() }.joinToString("/")
            Entry(
                name = name,
                relativePath = path,
                isDirectory = file.isDirectory,
                sizeBytes = file.length(),
                modifiedAtMillis = file.lastModified(),
                mimeType = file.type
            )
        }.sortedWith(compareByDescending<Entry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    fun stat(context: Context, relativePath: String): Entry {
        val file = resolve(context, relativePath)
        val name = file.name ?: "Tanpa nama"
        return Entry(
            name = name,
            relativePath = relativePath.trim('/'),
            isDirectory = file.isDirectory,
            sizeBytes = file.length(),
            modifiedAtMillis = file.lastModified(),
            mimeType = file.type
        )
    }

    fun ensureDirectory(context: Context, relativePath: String) {
        var current = requireRoot(context)
        for (segment in normalizePath(relativePath)) {
            val existing = current.findFile(segment)
            current = if (existing != null) {
                require(existing.isDirectory) { "Path tujuan berisi file, bukan folder." }
                existing
            } else {
                current.createDirectory(segment) ?: error("Folder tujuan tidak dapat dibuat.")
            }
        }
    }

    fun openRead(context: Context, relativePath: String) =
        context.contentResolver.openInputStream(resolve(context, relativePath).uri)
            ?: error("File tidak dapat dibuka.")

    fun openWrite(context: Context, relativePath: String, truncate: Boolean = true) =
        context.contentResolver.openOutputStream(
            resolve(context, relativePath).uri,
            if (truncate) "wt" else "wa"
        ) ?: error("File tidak dapat ditulis.")

    fun createDirectory(context: Context, relativePath: String): String {
        val (parent, name) = resolveParent(context, relativePath)
        require(parent.isDirectory) { "Folder induk tidak ditemukan." }
        check(parent.findFile(name) == null) { "Nama file/folder sudah digunakan." }
        return parent.createDirectory(name)?.uri?.toString()
            ?: error("Folder baru tidak dapat dibuat.")
    }

    fun createFile(context: Context, relativePath: String, mimeType: String): Uri {
        val (parent, name) = resolveParent(context, relativePath)
        require(parent.isDirectory) { "Folder induk tidak ditemukan." }
        check(parent.findFile(name) == null) { "Nama file sudah digunakan." }
        return parent.createFile(mimeType.ifBlank { "application/octet-stream" }, name)?.uri
            ?: error("File baru tidak dapat dibuat.")
    }

    fun delete(context: Context, relativePath: String) {
        val document = resolve(context, relativePath)
        check(document.uri != approvedTreeUri(context)) { "Folder utama yang dibagikan tidak boleh dihapus." }
        check(document.delete()) { "File/folder tidak dapat dihapus." }
    }

    private fun approvedRoot(context: Context): DocumentFile? =
        approvedTreeUri(context)?.let { DocumentFile.fromTreeUri(context, it) }

    private fun requireRoot(context: Context): DocumentFile =
        approvedRoot(context)?.takeIf { it.exists() && it.isDirectory }
            ?: error("Folder yang disetujui tidak lagi tersedia.")

    private fun resolve(context: Context, relativePath: String): DocumentFile {
        var current = requireRoot(context)
        val segments = normalizePath(relativePath)
        for (segment in segments) {
            current = current.findFile(segment)
                ?: error("Lokasi tidak ditemukan: $segment")
        }
        return current
    }

    private fun resolveParent(context: Context, relativePath: String): Pair<DocumentFile, String> {
        val segments = normalizePath(relativePath)
        require(segments.isNotEmpty()) { "Nama file/folder tidak boleh kosong." }
        val name = segments.last()
        val parentPath = segments.dropLast(1).joinToString("/")
        return resolve(context, parentPath) to name
    }

    private fun normalizePath(path: String): List<String> {
        val segments = path.split('/').filter { it.isNotBlank() }
        require(segments.size <= MAX_PATH_SEGMENTS) { "Path terlalu dalam." }
        require(segments.all { it != "." && it != ".." && !it.contains('\\') }) {
            "Path file tidak valid."
        }
        return segments
    }
}
