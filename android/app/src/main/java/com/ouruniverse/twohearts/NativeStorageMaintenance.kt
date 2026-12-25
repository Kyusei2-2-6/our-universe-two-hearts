package com.ouruniverse.twohearts

import android.content.Context
import java.io.File

/**
 * Storage accounting and conservative cleanup for app-owned temporary files.
 *
 * Personal media, downloaded files, databases, and user-created content are
 * deliberately excluded. Only abandoned Cosmic Scanner cache captures are pruned.
 */
internal object NativeStorageMaintenance {
    data class Snapshot(
        val appFilesBytes: Long,
        val cacheBytes: Long,
        val codeCacheBytes: Long,
        val externalFilesBytes: Long
    ) {
        val totalBytes: Long
            get() = appFilesBytes + cacheBytes + codeCacheBytes + externalFilesBytes
    }

    private const val TEMP_FILE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    private val ownedTemporaryPrefixes = listOf(
        "deyandary-cosmic-",
        "deyandary-cosmic-optimized-",
        "deyandary-preview-"
    )

    /** Deletes only abandoned temporary captures created by Deyandary itself. */
    fun cleanupExpiredTemporaryFiles(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val roots = listOfNotNull(context.cacheDir, context.externalCacheDir)
        var reclaimedBytes = 0L

        roots.forEach { root ->
            if (!root.exists() || !root.isDirectory) return@forEach
            root.walkTopDown()
                .filter { file ->
                    file.isFile &&
                        ownedTemporaryPrefixes.any { prefix -> file.name.startsWith(prefix) } &&
                        file.lastModified() > 0L &&
                        nowMillis - file.lastModified() >= TEMP_FILE_MAX_AGE_MS
                }
                .toList()
                .forEach { file ->
                    val size = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        reclaimedBytes += size
                    }
                }
        }
        return reclaimedBytes
    }

    /** Reports app-private storage without scanning shared device storage. */
    fun snapshot(context: Context): Snapshot = Snapshot(
        appFilesBytes = directorySize(context.filesDir),
        cacheBytes = directorySize(context.cacheDir) + directorySize(context.externalCacheDir),
        codeCacheBytes = directorySize(context.codeCacheDir),
        externalFilesBytes = directorySize(context.getExternalFilesDir(null))
    )

    private fun directorySize(root: File?): Long {
        if (root == null || !root.exists()) return 0L
        var total = 0L
        root.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        return total
    }
}
