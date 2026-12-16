package com.example.manga

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class UnsafeZipPathException(val entryPath: String) :
    SecurityException("Unsafe path inside ZIP: $entryPath")

data class ZipExtractedImage(
    val entryName: String,
    val file: File,
    val type: DetectedImageType,
    val sha256: String,
    val byteSize: Long,
)

object NaturalSortComparator : Comparator<String> {

    override fun compare(a: String?, b: String?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1

        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isDigit() && cb.isDigit()) {
                val startA = ia
                while (ia < lenA && a[ia].isDigit()) ia++
                val startB = ib
                while (ib < lenB && b[ib].isDigit()) ib++

                val numCmp = compareNumericChunks(
                    a.substring(startA, ia),
                    b.substring(startB, ib),
                )
                if (numCmp != 0) return numCmp
            } else if (!ca.isDigit() && !cb.isDigit()) {
                val lowA = ca.lowercaseChar()
                val lowB = cb.lowercaseChar()
                if (lowA != lowB) return lowA.compareTo(lowB)
                ia++
                ib++
            } else {
                return ca.lowercaseChar().compareTo(cb.lowercaseChar())
            }
        }
        return (lenA - ia) - (lenB - ib)
    }

    private fun compareNumericChunks(numA: String, numB: String): Int {
        val trimA = numA.trimStart('0').ifEmpty { "0" }
        val trimB = numB.trimStart('0').ifEmpty { "0" }
        if (trimA.length != trimB.length) {
            return trimA.length.compareTo(trimB.length)
        }
        val valCmp = trimA.compareTo(trimB)
        if (valCmp != 0) return valCmp
        // Tie-break equal numeric values (e.g. "02" vs "2") by original digit length
        return numA.length.compareTo(numB.length)
    }
}

object ZipSafety {
    private const val MAX_ENTRIES = 5000
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024L * 1024L // 1 GB safety guard
    private val WINDOWS_DRIVE_REGEX = Regex("^[A-Za-z]:.*")

    fun isSafeEntryPath(rawPath: String): Boolean {
        if (rawPath.isBlank()) return false
        if (rawPath.indexOf('\u0000') >= 0) return false
        if (rawPath.startsWith("/") || rawPath.startsWith("\\")) return false
        if (WINDOWS_DRIVE_REGEX.matches(rawPath)) return false

        val normalized = rawPath.replace('\\', '/')
        val segments = normalized.split('/')
        for (segment in segments) {
            if (segment == "..") return false
        }
        return true
    }

    fun resolveSafeTargetFile(baseDir: File, entryName: String): File {
        if (!isSafeEntryPath(entryName)) {
            throw UnsafeZipPathException(entryName)
        }
        val cleanRelative = entryName.replace('\\', '/').trimEnd('/')
        if (cleanRelative.isEmpty()) {
            throw UnsafeZipPathException(entryName)
        }
        val baseCanonical = baseDir.canonicalFile
        val targetCanonical = File(baseCanonical, cleanRelative).canonicalFile
        val basePrefix = baseCanonical.path.let {
            if (it.endsWith(File.separator)) it else "$it${File.separator}"
        }
        if (!targetCanonical.path.startsWith(basePrefix)) {
            throw UnsafeZipPathException(entryName)
        }
        return targetCanonical
    }

    fun extractValidatedImagesFromZip(
        inputStream: InputStream,
        extractDir: File,
    ): List<ZipExtractedImage> {
        if (extractDir.exists()) extractDir.deleteRecursively()
        extractDir.mkdirs()

        val extracted = mutableListOf<ZipExtractedImage>()
        var entryCount = 0
        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)

        try {
            ZipInputStream(inputStream).use { zipIn ->
                while (true) {
                    val entry: ZipEntry = zipIn.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) {
                        throw IllegalStateException("ZIP contains too many entries (>$MAX_ENTRIES)")
                    }

                    val name = entry.name
                    if (!isSafeEntryPath(name)) {
                        throw UnsafeZipPathException(name)
                    }

                    if (entry.isDirectory) {
                        val safeDir = resolveSafeTargetFile(extractDir, name)
                        safeDir.mkdirs()
                        zipIn.closeEntry()
                        continue
                    }

                    // Ignore macOS AppleDouble resource fork files while still having verified path safety above
                    val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                    if (name.startsWith("__MACOSX/", ignoreCase = true) || fileNameOnly.startsWith("._")) {
                        zipIn.closeEntry()
                        continue
                    }

                    val targetFile = resolveSafeTargetFile(extractDir, name)
                    targetFile.parentFile?.mkdirs()

                    var entrySize = 0L
                    BufferedOutputStream(FileOutputStream(targetFile)).use { out ->
                        while (true) {
                            val read = zipIn.read(buffer)
                            if (read <= 0) break
                            entrySize += read
                            totalBytes += read
                            if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                throw IllegalStateException("ZIP uncompressed size exceeds limit")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                    zipIn.closeEntry()

                    if (entrySize <= 0L) {
                        targetFile.delete()
                        continue
                    }

                    val type = ImageInspector.detectTypeFromFile(targetFile)
                    if (!type.isValidImage) {
                        targetFile.delete()
                        continue
                    }

                    val sha = ImageInspector.sha256Hex(targetFile)
                    extracted.add(
                        ZipExtractedImage(
                            entryName = name,
                            file = targetFile,
                            type = type,
                            sha256 = sha,
                            byteSize = entrySize,
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            extractDir.deleteRecursively()
            throw e
        }

        return extracted.sortedWith(compareBy(NaturalSortComparator) { it.entryName })
    }
}

fun stripZipOrCbzExtension(fileName: String): String {
    val lower = fileName.lowercase(Locale.US)
    return when {
        lower.endsWith(".zip") -> fileName.dropLast(4)
        lower.endsWith(".cbz") -> fileName.dropLast(4)
        else -> fileName
    }
}
