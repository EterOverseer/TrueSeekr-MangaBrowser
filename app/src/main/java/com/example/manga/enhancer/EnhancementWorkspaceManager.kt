package com.example.manga.enhancer

import android.content.Context
import android.os.StatFs
import com.example.manga.formatBytes
import java.io.File

/**
 * Manages the dedicated persistent MangaEnhancer Workspace inside `filesDir`
 * (NEVER evictable `cacheDir`).
 *
 * Subdirectories:
 * - sources/   : copies of original CBZ files (originals remain untouched)
 * - work/      : intermediate pages & temp files (cleaned safely on cancel/finish)
 * - output/    : verified CBZ candidates awaiting explicit user approval
 * - backups/   : recoverable original backups created right before approved replacement
 * - previews/  : real original vs enhanced sample images for Before/After comparison
 */
class EnhancementWorkspaceManager(
    val rootDir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, "manga_enhancer"))

    val sourcesDir: File get() = File(rootDir, "sources")
    val workDir: File get() = File(rootDir, "work")
    val outputDir: File get() = File(rootDir, "output")
    val backupsDir: File get() = File(rootDir, "backups")
    val previewsDir: File get() = File(rootDir, "previews")
    val candidatesMetadataFile: File get() = File(rootDir, "candidates.json")

    fun ensureDirectories() {
        sourcesDir.mkdirs()
        workDir.mkdirs()
        outputDir.mkdirs()
        backupsDir.mkdirs()
        previewsDir.mkdirs()
    }

    fun sourceCopyFile(candidateId: String): File = File(sourcesDir, "${candidateId}_source.cbz")
    fun workJobDir(candidateId: String): File = File(workDir, candidateId)
    fun outputCbzFile(candidateId: String): File = File(outputDir, "${candidateId}_enhanced.cbz")
    fun backupOriginalFile(candidateId: String): File = File(backupsDir, "${candidateId}_backup.cbz")
    fun previewOriginalFile(candidateId: String): File = File(previewsDir, "${candidateId}_before.png")
    fun previewEnhancedFile(candidateId: String): File = File(previewsDir, "${candidateId}_after.png")

    fun availableStorageBytes(): Long {
        return try {
            ensureDirectories()
            StatFs(rootDir.absolutePath).availableBytes.coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
    }

    fun totalWorkspaceUsedBytes(): Long {
        if (!rootDir.exists()) return 0L
        return rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Estimates required persistent storage before starting enhancement.
     * Accounts for:
     * 1. Copy of original CBZ
     * 2. Temporary extracted/intermediate image data
     * 3. Enhanced image expansion (scale & format multiplier)
     * 4. Rebuilt output CBZ
     * 5. Safety headroom margin (20 MB minimum)
     */
    fun estimateRequiredStorageBytes(
        totalSourceCbzBytes: Long,
        scale: Int,
        outputFormat: EnhancementOutputFormat,
    ): Long {
        val safeSrc = totalSourceCbzBytes.coerceAtLeast(1L)
        val scaleFactor = if (scale >= 4) 3.8 else 2.0
        val formatFactor = when (outputFormat) {
            EnhancementOutputFormat.PNG -> 1.8
            EnhancementOutputFormat.WEBP -> 0.85
            EnhancementOutputFormat.JPEG -> 1.0
            EnhancementOutputFormat.PRESERVE -> 1.25
        }
        val sourceCopy = safeSrc
        val tempIntermediate = (safeSrc * 0.45).toLong()
        val enhancedData = (safeSrc * scaleFactor * formatFactor).toLong()
        val finalOutput = (enhancedData * 1.05).toLong()
        val safetyBuffer = 20L * 1024L * 1024L
        return sourceCopy + tempIntermediate + enhancedData + finalOutput + safetyBuffer
    }

    fun preflightStorageCheck(
        totalSourceCbzBytes: Long,
        scale: Int,
        outputFormat: EnhancementOutputFormat,
        availableBytesOverride: Long? = null,
    ): StoragePreflightResult {
        val required = estimateRequiredStorageBytes(totalSourceCbzBytes, scale, outputFormat)
        val available = availableBytesOverride ?: availableStorageBytes()
        val sufficient = available >= required
        val breakdown = "Need ~${formatBytes(required)} • Free: ${formatBytes(available)} (includes original copy, temp pages, ${scale}x output & 20 MB safety buffer)"
        val warning = if (!sufficient) {
            "Insufficient storage for safe ${scale}x enhancement. $breakdown. Please free space or switch to 2x / WebP."
        } else {
            null
        }
        return StoragePreflightResult(
            sufficient = sufficient,
            requiredBytes = required,
            availableBytes = available,
            breakdownSummary = breakdown,
            warningMessage = warning,
        )
    }

    /**
     * Cleans ONLY temporary intermediate files for a cancelled/finished job.
     * NEVER deletes original sources, backups, or awaiting-approval output candidates.
     */
    fun cleanupTempWorkForJob(candidateId: String) {
        try {
            workJobDir(candidateId).deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    /**
     * Removes workspace artifacts belonging strictly to a candidate the user has resolved
     * (either Keep Original or after verified Replace Original). Leaves backups intact if requested.
     */
    fun cleanupCandidateArtifacts(candidate: EnhancementCandidate, deleteBackup: Boolean = false) {
        try {
            workJobDir(candidate.candidateId).deleteRecursively()
            if (candidate.workspaceSourceCopyPath.isNotBlank()) {
                File(candidate.workspaceSourceCopyPath).delete()
            }
            if (candidate.outputCbzPath.isNotBlank()) {
                File(candidate.outputCbzPath).delete()
            }
            if (candidate.previewOriginalPath.isNotBlank()) {
                File(candidate.previewOriginalPath).delete()
            }
            if (candidate.previewEnhancedPath.isNotBlank()) {
                File(candidate.previewEnhancedPath).delete()
            }
            if (deleteBackup && candidate.backupOriginalPath.isNotBlank()) {
                File(candidate.backupOriginalPath).delete()
            }
        } catch (_: Throwable) {
        }
    }

    fun persistCandidates(items: List<EnhancementCandidate>) {
        try {
            ensureDirectories()
            val tmp = File(rootDir, "candidates.json.tmp")
            tmp.writeText(EnhancementCandidate.encodeList(items), Charsets.UTF_8)
            if (candidatesMetadataFile.exists()) candidatesMetadataFile.delete()
            if (!tmp.renameTo(candidatesMetadataFile)) {
                tmp.copyTo(candidatesMetadataFile, overwrite = true)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    fun loadCandidates(): List<EnhancementCandidate> {
        return try {
            if (candidatesMetadataFile.exists()) {
                EnhancementCandidate.decodeList(candidatesMetadataFile.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
