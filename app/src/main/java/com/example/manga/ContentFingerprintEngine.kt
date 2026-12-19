package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

data class PageFingerprint(
    val index: Int,
    val pixelSha256: String,
    val dHash: Long,
    val width: Int,
    val height: Int,
)

data class ArchiveContentFingerprint(
    val orderedSequenceSha256: String,
    val pages: List<PageFingerprint>,
    val pageCount: Int,
    val sourceType: LibraryFileType,
)

enum class MatchClassification {
    EXACT_MATCH,
    PROBABLE_MATCH,
    INSPECTION_REQUIRED,
    NO_MATCH,
}

data class FingerprintComparisonResult(
    val classification: MatchClassification,
    val exactPageRatio: Float,
    val avgSimilarity: Float,
    val pageCountMatches: Boolean,
    val detailReason: String,
)

object ContentFingerprintEngine {

    private const val MAX_IMAGE_ENTRY_BYTES = 24L * 1024L * 1024L
    private const val PDF_RENDER_MAX_DIMENSION = 1280
    private const val EXACT_PIXEL_MAX_DIMENSION = 2048

    const val PROBABLE_AVG_SIMILARITY_THRESHOLD = 0.90f
    const val PROBABLE_MIN_PAGE_SIMILARITY_THRESHOLD = 0.78f
    const val INSPECTION_AVG_SIMILARITY_THRESHOLD = 0.75f

    /**
     * Pure JVM comparison of two content fingerprints.
     * Ignores filenames, archive sizes, timestamps, compression, and ComicInfo.xml.
     */
    fun compareFingerprints(
        source: ArchiveContentFingerprint,
        destination: ArchiveContentFingerprint,
    ): FingerprintComparisonResult {
        if (source.pageCount <= 0 || destination.pageCount <= 0) {
            return FingerprintComparisonResult(
                classification = MatchClassification.INSPECTION_REQUIRED,
                exactPageRatio = 0f,
                avgSimilarity = 0f,
                pageCountMatches = source.pageCount == destination.pageCount,
                detailReason = "ไม่พบหน้าที่อ่านได้ครบทั้งสองไฟล์",
            )
        }

        if (source.pageCount == destination.pageCount) {
            if (source.orderedSequenceSha256 == destination.orderedSequenceSha256) {
                return FingerprintComparisonResult(
                    classification = MatchClassification.EXACT_MATCH,
                    exactPageRatio = 1f,
                    avgSimilarity = 1f,
                    pageCountMatches = true,
                    detailReason = "พิกเซลและลำดับหน้าตรงกัน 100% (${source.pageCount} หน้า)",
                )
            }

            val total = source.pageCount
            var exactPages = 0
            var sumSim = 0f
            var minSim = 1f
            for (i in 0 until total) {
                val sp = source.pages[i]
                val dp = destination.pages[i]
                val exact = sp.pixelSha256 == dp.pixelSha256
                val sim = if (exact) 1f else dHashSimilarity(sp.dHash, dp.dHash)
                if (exact) exactPages++
                sumSim += sim
                if (sim < minSim) minSim = sim
            }
            val exactRatio = exactPages.toFloat() / total.toFloat()
            val avgSim = sumSim / total.toFloat()

            if (exactPages == total) {
                return FingerprintComparisonResult(
                    classification = MatchClassification.EXACT_MATCH,
                    exactPageRatio = 1f,
                    avgSimilarity = 1f,
                    pageCountMatches = true,
                    detailReason = "พิกเซลและลำดับหน้าตรงกัน 100% ($total หน้า)",
                )
            }

            // Check if exact same pages exist but in a different order
            val srcCounts = source.pages.groupingBy { it.pixelSha256 }.eachCount()
            val dstCounts = destination.pages.groupingBy { it.pixelSha256 }.eachCount()
            if (srcCounts == dstCounts) {
                return FingerprintComparisonResult(
                    classification = MatchClassification.INSPECTION_REQUIRED,
                    exactPageRatio = exactRatio,
                    avgSimilarity = avgSim,
                    pageCountMatches = true,
                    detailReason = "เนื้อหาภาพตรงกันทั้งหมดแต่ลำดับหน้าต่างกัน ($total หน้า)",
                )
            }

            return when {
                avgSim >= PROBABLE_AVG_SIMILARITY_THRESHOLD &&
                    minSim >= PROBABLE_MIN_PAGE_SIMILARITY_THRESHOLD ->
                    FingerprintComparisonResult(
                        classification = MatchClassification.PROBABLE_MATCH,
                        exactPageRatio = exactRatio,
                        avgSimilarity = avgSim,
                        pageCountMatches = true,
                        detailReason = "ภาพใกล้เคียงสูงมาก (${(avgSim * 100).toInt()}%) แต่อาจมีการบีบอัด/เรนเดอร์ต่างกัน",
                    )

                avgSim >= INSPECTION_AVG_SIMILARITY_THRESHOLD || exactRatio >= 0.50f ->
                    FingerprintComparisonResult(
                        classification = MatchClassification.INSPECTION_REQUIRED,
                        exactPageRatio = exactRatio,
                        avgSimilarity = avgSim,
                        pageCountMatches = true,
                        detailReason = "ตรงกันบางส่วน (${exactPages}/$total หน้า, ความคล้าย ${(avgSim * 100).toInt()}%) ต้องตรวจสอบก่อน",
                    )

                else ->
                    FingerprintComparisonResult(
                        classification = MatchClassification.NO_MATCH,
                        exactPageRatio = exactRatio,
                        avgSimilarity = avgSim,
                        pageCountMatches = true,
                        detailReason = "เนื้อหาไม่ตรงกัน (ความคล้าย ${(avgSim * 100).toInt()}%)",
                    )
            }
        }

        // Different page counts: check exact hash overlap only (never exact match!)
        val destHashSet = destination.pages.map { it.pixelSha256 }.toSet()
        val matchedPages = source.pages.count { it.pixelSha256 in destHashSet }
        val overlapRatio = matchedPages.toFloat() / source.pageCount.toFloat()
        val perceptualHits = if (overlapRatio < 0.5f) {
            source.pages.count { sp ->
                destination.pages.any { dp -> dHashSimilarity(sp.dHash, dp.dHash) >= 0.92f }
            }
        } else {
            matchedPages
        }
        val perceptualRatio = perceptualHits.toFloat() / source.pageCount.toFloat()

        return if (overlapRatio >= 0.50f || perceptualRatio >= 0.70f) {
            FingerprintComparisonResult(
                classification = MatchClassification.INSPECTION_REQUIRED,
                exactPageRatio = overlapRatio,
                avgSimilarity = maxOf(overlapRatio, perceptualRatio),
                pageCountMatches = false,
                detailReason = "จำนวนหน้าต่างกัน (${source.pageCount} vs ${destination.pageCount}) แต่พบ $perceptualHits หน้าคล้าย/ตรงกัน",
            )
        } else {
            FingerprintComparisonResult(
                classification = MatchClassification.NO_MATCH,
                exactPageRatio = overlapRatio,
                avgSimilarity = perceptualRatio,
                pageCountMatches = false,
                detailReason = "จำนวนหน้าและเนื้อหาไม่ตรงกัน (${source.pageCount} vs ${destination.pageCount})",
            )
        }
    }

    /**
     * Computes ordered sequence SHA-256 over page pixel hashes.
     */
    fun computeSequenceDigest(pages: List<PageFingerprint>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        pages.forEachIndexed { idx, p ->
            digest.update("$idx:${p.pixelSha256}\n".toByteArray(StandardCharsets.UTF_8))
        }
        return digest.digest().toHex()
    }

    /**
     * Pure JVM 64-bit difference hash (dHash) from 9x8 grayscale luminance array (length 72).
     */
    fun computeDHashFromLuma(luma9x8: IntArray): Long {
        if (luma9x8.size < 72) return 0L
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                if (luma9x8[rowOffset + x] > luma9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun dHashSimilarity(a: Long, b: Long): Float {
        val dist = hammingDistance(a, b)
        return (64 - dist).toFloat() / 64f
    }

    suspend fun computeFingerprint(
        context: Context,
        docUri: Uri,
        fileType: LibraryFileType,
        tempDir: File,
    ): ArchiveContentFingerprint? = withContext(Dispatchers.IO) {
        when (fileType) {
            LibraryFileType.CBZ, LibraryFileType.ZIP ->
                computeArchiveFingerprint(context, docUri, fileType)
            LibraryFileType.PDF ->
                computePdfFingerprint(context, docUri, tempDir)
        }
    }

    suspend fun computeArchiveFingerprint(
        context: Context,
        docUri: Uri,
        fileType: LibraryFileType,
    ): ArchiveContentFingerprint? = withContext(Dispatchers.IO) {
        val rawPages = mutableListOf<Pair<String, ByteArray>>()
        try {
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        if (!ZipSafety.isSafeEntryPath(name) || entry.isDirectory) {
                            zipIn.closeEntry()
                            continue
                        }
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            zipIn.closeEntry()
                            continue
                        }
                        val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                        if (name.startsWith("__MACOSX/", ignoreCase = true) ||
                            fileNameOnly.startsWith("._")
                        ) {
                            zipIn.closeEntry()
                            continue
                        }
                        val bytes = readBoundedBytes(zipIn, MAX_IMAGE_ENTRY_BYTES)
                        zipIn.closeEntry()
                        if (bytes == null || bytes.isEmpty()) continue
                        if (!ImageInspector.detectType(bytes).isValidImage) continue
                        rawPages.add(name to bytes)
                    }
                }
            } ?: return@withContext null
        } catch (_: Throwable) {
            return@withContext null
        }

        if (rawPages.isEmpty()) return@withContext null
        val sorted = rawPages.sortedWith { a, b -> NaturalSortComparator.compare(a.first, b.first) }
        val fingerprints = mutableListOf<PageFingerprint>()
        for ((idx, pair) in sorted.withIndex()) {
            val fp = fingerprintImageBytes(idx, pair.second) ?: return@withContext null
            fingerprints.add(fp)
        }
        ArchiveContentFingerprint(
            orderedSequenceSha256 = computeSequenceDigest(fingerprints),
            pages = fingerprints,
            pageCount = fingerprints.size,
            sourceType = fileType,
        )
    }

    suspend fun computePdfFingerprint(
        context: Context,
        docUri: Uri,
        tempDir: File,
    ): ArchiveContentFingerprint? = withContext(Dispatchers.IO) {
        tempDir.mkdirs()
        val tempPdf = File(tempDir, "fp_${System.nanoTime()}.pdf")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            context.contentResolver.openInputStream(docUri)?.use { input ->
                BufferedOutputStream(FileOutputStream(tempPdf)).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } ?: return@withContext null

            if (!tempPdf.exists() || tempPdf.length() <= 0L) return@withContext null
            pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            if (count <= 0) return@withContext null

            val fingerprints = mutableListOf<PageFingerprint>()
            for (i in 0 until count) {
                val page = renderer.openPage(i)
                try {
                    val maxSide = maxOf(page.width, page.height).coerceAtLeast(1)
                    val scale = (PDF_RENDER_MAX_DIMENSION.toFloat() / maxSide.toFloat())
                        .coerceIn(0.25f, 2f)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        fingerprints.add(fingerprintBitmap(i, bmp))
                    } finally {
                        bmp.recycle()
                    }
                } finally {
                    page.close()
                }
            }
            ArchiveContentFingerprint(
                orderedSequenceSha256 = computeSequenceDigest(fingerprints),
                pages = fingerprints,
                pageCount = fingerprints.size,
                sourceType = LibraryFileType.PDF,
            )
        } catch (_: Throwable) {
            null
        } finally {
            try {
                renderer?.close()
            } catch (_: Throwable) {
            }
            try {
                pfd?.close()
            } catch (_: Throwable) {
            }
            tempPdf.delete()
        }
    }

    private fun fingerprintImageBytes(index: Int, bytes: ByteArray): PageFingerprint? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null

            var sample = 1
            while (maxOf(w / sample, h / sample) > EXACT_PIXEL_MAX_DIMENSION) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            try {
                fingerprintBitmap(index, bmp)
            } finally {
                bmp.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun fingerprintBitmap(index: Int, bmp: Bitmap): PageFingerprint {
        val w = bmp.width
        val h = bmp.height
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("${w}x${h}:".toByteArray(StandardCharsets.UTF_8))

        val rowPixels = IntArray(w)
        val rowBytes = ByteArray(w * 4)
        for (y in 0 until h) {
            bmp.getPixels(rowPixels, 0, w, 0, y, w, 1)
            var b = 0
            for (x in 0 until w) {
                val c = rowPixels[x]
                rowBytes[b++] = ((c ushr 24) and 0xFF).toByte()
                rowBytes[b++] = ((c ushr 16) and 0xFF).toByte()
                rowBytes[b++] = ((c ushr 8) and 0xFF).toByte()
                rowBytes[b++] = (c and 0xFF).toByte()
            }
            digest.update(rowBytes)
        }
        val pixelHash = digest.digest().toHex()

        val scaled = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        val luma = IntArray(72)
        try {
            val px = IntArray(72)
            scaled.getPixels(px, 0, 9, 0, 0, 9, 8)
            for (i in 0 until 72) {
                val c = px[i]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val bl = c and 0xFF
                luma[i] = (r * 299 + g * 587 + bl * 114) / 1000
            }
        } finally {
            if (scaled !== bmp) scaled.recycle()
        }
        val dHash = computeDHashFromLuma(luma)

        return PageFingerprint(
            index = index,
            pixelSha256 = pixelHash,
            dHash = dHash,
            width = w,
            height = h,
        )
    }

    private fun readBoundedBytes(zipIn: ZipInputStream, maxBytes: Long): ByteArray? {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = zipIn.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            baos.write(buf, 0, n)
        }
        return baos.toByteArray()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(Locale.US, it) }
}
