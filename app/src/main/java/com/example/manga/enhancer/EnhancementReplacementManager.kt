package com.example.manga.enhancer

import android.content.Context
import android.net.Uri
import com.example.manga.ImageInspector
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

sealed interface ReplacementResult {
    data class Success(val updatedCandidate: EnhancementCandidate) : ReplacementResult
    data class Aborted(val reason: String, val rolledBack: Boolean = false) : ReplacementResult
}

/**
 * Enforces mandatory user-approved, hash-verified, recoverable replacement of original CBZ files.
 *
 * Replacement Protocol:
 * 1. Candidate MUST have passed full verification.
 * 2. Original file MUST still exist and be readable.
 * 3. Recalculate original SHA-256 and compare against hash captured before processing. Abort if changed.
 * 4. Verify enhanced candidate CBZ SHA-256 matches stored hash.
 * 5. Save recoverable backup of original inside persistent `backups/`.
 * 6. Perform safe replacement (atomic temp+rename for local File, verified overwrite+rollback for SAF Uri).
 * 7. Re-read & verify SHA-256 of the replaced target equals candidate SHA-256.
 * 8. Automatically roll back from backup if ANY step after writing fails!
 */
class EnhancementReplacementManager(
    private val workspace: EnhancementWorkspaceManager,
) {
    fun replaceSafOriginalWithApproval(
        context: Context,
        candidate: EnhancementCandidate,
    ): ReplacementResult {
        if (!candidate.verificationPassed) {
            return ReplacementResult.Aborted("Cannot replace: output candidate has not passed verification.")
        }
        val candidateFile = File(candidate.outputCbzPath)
        if (!candidateFile.exists() || candidateFile.length() <= 0L) {
            return ReplacementResult.Aborted("Enhanced CBZ candidate is missing or empty.")
        }
        val actualCandidateSha = runCatching { ImageInspector.sha256Hex(candidateFile) }.getOrNull()
            ?: return ReplacementResult.Aborted("Cannot hash enhanced CBZ candidate.")
        if (candidate.outputSha256.isNotBlank() && !actualCandidateSha.equals(candidate.outputSha256, ignoreCase = true)) {
            return ReplacementResult.Aborted("Enhanced CBZ candidate integrity check failed (SHA-256 changed).")
        }

        val originalUri = runCatching { Uri.parse(candidate.originalUriString) }.getOrNull()
            ?: return ReplacementResult.Aborted("Invalid original file URI.")

        // Step 1-3: Confirm original exists & matches pre-processing SHA-256
        val backupFile = workspace.backupOriginalFile(candidate.candidateId)
        workspace.ensureDirectories()
        val copiedBackup = try {
            val inp = context.contentResolver.openInputStream(originalUri)
                ?: return ReplacementResult.Aborted("Original file no longer exists or cannot be opened.")
            inp.use { src ->
                BufferedOutputStream(FileOutputStream(backupFile)).use { out ->
                    src.copyTo(out, bufferSize = 16 * 1024)
                    out.flush()
                }
            }
            true
        } catch (e: Throwable) {
            backupFile.delete()
            return ReplacementResult.Aborted("Failed to read original for safety check: ${e.message}")
        }
        if (!copiedBackup || !backupFile.exists()) {
            return ReplacementResult.Aborted("Failed to create recoverable original backup.")
        }

        val currentOriginalSha = ImageInspector.sha256Hex(backupFile)
        if (candidate.originalSha256.isNotBlank() &&
            !currentOriginalSha.equals(candidate.originalSha256, ignoreCase = true)
        ) {
            backupFile.delete()
            return ReplacementResult.Aborted(
                "Original file changed since enhancement started (SHA-256 mismatch). Replacement aborted to prevent data loss.",
            )
        }

        // Step 6: Write enhanced candidate over target SAF document
        try {
            val outStream = context.contentResolver.openOutputStream(originalUri, "wt")
                ?: context.contentResolver.openOutputStream(originalUri, "w")
                ?: throw IllegalStateException("Cannot open original document for writing")
            outStream.use { dst ->
                BufferedInputStream(FileInputStream(candidateFile)).use { src ->
                    src.copyTo(dst, bufferSize = 16 * 1024)
                    dst.flush()
                }
            }

            // Step 7: Re-read target and verify written SHA-256 matches candidate SHA-256
            val writtenSha = context.contentResolver.openInputStream(originalUri)?.use { inp ->
                sha256Stream(inp)
            } ?: throw IllegalStateException("Could not re-open replaced CBZ for verification")
            if (!writtenSha.equals(actualCandidateSha, ignoreCase = true)) {
                throw IllegalStateException("Post-replacement SHA-256 mismatch")
            }

            val updated = candidate.copy(
                phase = EnhancementJobPhase.REPLACED,
                backupOriginalPath = backupFile.absolutePath,
                updatedAtUtcMs = System.currentTimeMillis(),
            )
            return ReplacementResult.Success(updated)
        } catch (e: Throwable) {
            // Step 8: Automatic rollback from backup
            val rolledBack = try {
                val restoreOut = context.contentResolver.openOutputStream(originalUri, "wt")
                    ?: context.contentResolver.openOutputStream(originalUri, "w")
                if (restoreOut != null) {
                    restoreOut.use { dst ->
                        BufferedInputStream(FileInputStream(backupFile)).use { src ->
                            src.copyTo(dst, bufferSize = 16 * 1024)
                            dst.flush()
                        }
                    }
                    true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
            return ReplacementResult.Aborted(
                reason = "Replacement failed (${e.message}). " +
                    if (rolledBack) "Original file was safely restored from backup." else "Backup retained at ${backupFile.absolutePath}.",
                rolledBack = rolledBack,
            )
        }
    }

    /**
     * Pure-File atomic staged replacement helper (directly unit-testable on JVM).
     */
    fun replaceLocalFileWithApproval(
        originalFile: File,
        candidate: EnhancementCandidate,
        simulateFailureAfterStage: Boolean = false,
    ): ReplacementResult {
        if (!candidate.verificationPassed) {
            return ReplacementResult.Aborted("Candidate has not passed verification.")
        }
        val candidateFile = File(candidate.outputCbzPath)
        if (!candidateFile.exists() || candidateFile.length() <= 0L) {
            return ReplacementResult.Aborted("Candidate CBZ is missing or empty.")
        }
        if (!originalFile.exists()) {
            return ReplacementResult.Aborted("Original file no longer exists.")
        }

        val currentOrigSha = ImageInspector.sha256Hex(originalFile)
        if (candidate.originalSha256.isNotBlank() &&
            !currentOrigSha.equals(candidate.originalSha256, ignoreCase = true)
        ) {
            return ReplacementResult.Aborted("Original file changed since processing started (SHA-256 mismatch).")
        }

        val candidateSha = ImageInspector.sha256Hex(candidateFile)
        if (candidate.outputSha256.isNotBlank() &&
            !candidateSha.equals(candidate.outputSha256, ignoreCase = true)
        ) {
            return ReplacementResult.Aborted("Enhanced candidate SHA-256 mismatch.")
        }

        workspace.ensureDirectories()
        val backupFile = workspace.backupOriginalFile(candidate.candidateId)
        originalFile.copyTo(backupFile, overwrite = true)
        val stageFile = File(originalFile.parentFile ?: workspace.rootDir, "${originalFile.name}.enhance_stage.tmp")

        return try {
            candidateFile.copyTo(stageFile, overwrite = true)
            val stagedSha = ImageInspector.sha256Hex(stageFile)
            check(stagedSha.equals(candidateSha, ignoreCase = true)) { "Staged file SHA-256 mismatch" }
            if (simulateFailureAfterStage) {
                throw IllegalStateException("Simulated replacement write failure")
            }
            if (!stageFile.renameTo(originalFile)) {
                stageFile.copyTo(originalFile, overwrite = true)
                stageFile.delete()
            }
            val finalSha = ImageInspector.sha256Hex(originalFile)
            check(finalSha.equals(candidateSha, ignoreCase = true)) { "Final replaced SHA-256 mismatch" }
            ReplacementResult.Success(
                candidate.copy(
                    phase = EnhancementJobPhase.REPLACED,
                    backupOriginalPath = backupFile.absolutePath,
                    updatedAtUtcMs = System.currentTimeMillis(),
                ),
            )
        } catch (e: Throwable) {
            stageFile.delete()
            val rolledBack = runCatching {
                backupFile.copyTo(originalFile, overwrite = true)
                ImageInspector.sha256Hex(originalFile).equals(currentOrigSha, ignoreCase = true)
            }.getOrDefault(false)
            ReplacementResult.Aborted(
                reason = "Replacement failed (${e.message}). Original rolled back=$rolledBack.",
                rolledBack = rolledBack,
            )
        }
    }

    fun keepOriginal(candidate: EnhancementCandidate): EnhancementCandidate {
        workspace.cleanupCandidateArtifacts(candidate, deleteBackup = true)
        return candidate.copy(
            phase = EnhancementJobPhase.KEPT_ORIGINAL,
            outputCbzPath = "",
            updatedAtUtcMs = System.currentTimeMillis(),
        )
    }

    private fun sha256Stream(input: java.io.InputStream): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(java.util.Locale.US, it) }
    }
}
