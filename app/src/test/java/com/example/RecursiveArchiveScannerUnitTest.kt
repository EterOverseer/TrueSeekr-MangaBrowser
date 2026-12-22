package com.example

import com.example.manga.DiscoveredMediaKind
import com.example.manga.RecursiveArchiveScanner
import com.example.manga.RecursiveScanLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.Random
import java.util.zip.ZipOutputStream

class RecursiveArchiveScannerUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // Minimal valid 1x1 PNG bytes (passes magic-byte detection)
    private fun fakePngBytes(tag: Int = 1): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), tag.toByte(),
    )

    // Minimal valid JPEG SOI header
    private fun fakeJpgBytes(tag: Int = 1): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0x00,
        tag.toByte(), 0xFF.toByte(), 0xD9.toByte(),
    )

    // Minimal valid WEBP RIFF header
    private fun fakeWebpBytes(tag: Int = 1): ByteArray = byteArrayOf(
        'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
        0x14, 0x00, 0x00, 0x00,
        'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
        'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte(),
        tag.toByte(), 0x00, 0x00, 0x00,
    )

    private fun fakePdfBytes(): ByteArray = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray()

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, data) ->
                val e = ZipEntry(name)
                zos.putNextEntry(e)
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun writeZip(file: File, entries: List<Pair<String, ByteArray>>) {
        file.parentFile?.mkdirs()
        file.writeBytes(buildZipBytes(entries))
    }

    @Test
    fun `01 normal folder with PNG JPG WEBP images`() {
        val src = tempFolder.newFolder("ch01")
        File(src, "001.png").writeBytes(fakePngBytes(1))
        File(src, "002.jpg").writeBytes(fakeJpgBytes(2))
        File(src, "003.webp").writeBytes(fakeWebpBytes(3))

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage1"))
        val images = res.mediaEntries.filter { it.kind == DiscoveredMediaKind.IMAGE }
        val pdfs = res.mediaEntries.filter { it.kind == DiscoveredMediaKind.PDF }
        assertEquals(3, images.size)
        assertEquals(0, pdfs.size)
        assertEquals(listOf("001.png", "002.jpg", "003.webp"), images.map { it.displayName })
    }

    @Test
    fun `02 folder containing ZIP with images`() {
        val src = tempFolder.newFolder("ch02")
        writeZip(
            File(src, "001.zip"),
            listOf("001.png" to fakePngBytes(1), "002.jpg" to fakeJpgBytes(2)),
        )

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage2"))
        assertEquals(2, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertEquals(1, res.diagnostics.archivesInspected)
        assertTrue(res.diagnostics.formatSummaryLine().contains("Archives: 1"))
    }

    @Test
    fun `02b entry method mismatch falls back to Reader compatible streaming ZIP path`() {
        val source = tempFolder.newFolder("zip_stream_fallback")
        val bytes = buildZipBytes(
            listOf(
                "001.png" to fakePngBytes(7),
                "002.png" to fakePngBytes(11),
            ),
        )
        val centralDirectoryOffsets = bytes.indices.filter { index ->
            index + 12 < bytes.size &&
                bytes[index] == 0x50.toByte() &&
                bytes[index + 1] == 0x4B.toByte() &&
                bytes[index + 2] == 0x01.toByte() &&
                bytes[index + 3] == 0x02.toByte()
        }
        assertEquals("Both ZIP central directory entries must be present", 2, centralDirectoryOffsets.size)

        // Keep the first page readable from ZipFile, but advertise an unsupported
        // method for the second. ZipInputStream can still read both local headers.
        val centralOffset = centralDirectoryOffsets.last()
        bytes[centralOffset + 10] = 99.toByte()
        bytes[centralOffset + 11] = 0
        File(source, "chapter.cbz").writeBytes(bytes)

        val result = RecursiveArchiveScanner.scanDirectory(
            source,
            tempFolder.newFolder("stage_zip_stream_fallback"),
        )

        assertEquals(2, result.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertEquals(2, result.mediaEntries.map { it.sha256 }.distinct().size)
        assertTrue(
            result.diagnostics.archiveErrors.any {
                it.contains("ZipInputStream fallback", ignoreCase = true)
            },
        )
    }

    @Test
    fun `03 folder containing ZIP with nested folder and images (ExcluderManga repro)`() {
        val src = tempFolder.newFolder("001")
        writeZip(
            File(src, "001.zip"),
            listOf(
                "001/001.png" to fakePngBytes(1),
                "001/002.jpg" to fakeJpgBytes(2),
                "001/003.webp" to fakeWebpBytes(3),
            ),
        )

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage3"))
        val images = res.mediaEntries.filter { it.kind == DiscoveredMediaKind.IMAGE }
        assertEquals(3, images.size)
        assertEquals(1, res.diagnostics.archivesInspected)
        assertTrue(images.all { it.archiveNestingPath.contains("001.zip") || it.logicalPath.contains("001.zip") })
    }

    @Test
    fun `04 nested ZIP inside ZIP with images`() {
        val innerZip = buildZipBytes(
            listOf("inner/001.png" to fakePngBytes(10), "inner/002.png" to fakePngBytes(11)),
        )
        val src = tempFolder.newFolder("nested_zip")
        writeZip(File(src, "outer.zip"), listOf("sub/inner.zip" to innerZip))

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage4"))
        assertEquals(2, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertTrue(res.diagnostics.archivesInspected >= 2)
        assertTrue(res.diagnostics.maxDepthReached >= 2)
    }

    @Test
    fun `05 mixed images and TXT or ComicInfo metadata ignores metadata safely`() {
        val src = tempFolder.newFolder("mixed")
        File(src, "readme.txt").writeText("notes")
        File(src, "ComicInfo.xml").writeText("<ComicInfo/>")
        File(src, "meta.json").writeText("{}")
        writeZip(
            File(src, "pages.zip"),
            listOf(
                "001.png" to fakePngBytes(1),
                "ComicInfo.xml" to "<ComicInfo/>".toByteArray(),
                "credits.txt" to "hi".toByteArray(),
            ),
        )

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage5"))
        assertEquals(1, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertTrue(res.diagnostics.unsupportedFilesIgnored >= 2)
        assertEquals(0, res.diagnostics.corruptEntries)
    }

    @Test
    fun `06 PDF-only source is detected and reported distinctly`() {
        val src = tempFolder.newFolder("pdf_only")
        File(src, "chapter1.pdf").writeBytes(fakePdfBytes())

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage6"))
        assertEquals(0, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertEquals(1, res.mediaEntries.count { it.kind == DiscoveredMediaKind.PDF })
        assertEquals(1, res.diagnostics.pdfsDiscovered)
    }

    @Test
    fun `07 multiple chapter folders remain separated`() {
        val root = tempFolder.newFolder("ExcluderManga")
        val ch1 = File(root, "001").apply { mkdirs() }
        val ch2 = File(root, "002").apply { mkdirs() }
        File(ch1, "001.png").writeBytes(fakePngBytes(1))
        File(ch2, "001.png").writeBytes(fakePngBytes(2))

        val folders = RecursiveArchiveScanner.discoverChapterFolders(root)
        assertEquals(2, folders.size)
        assertEquals(listOf("001", "002"), folders.map { it.name })
    }

    @Test
    fun `08 corrupt nested ZIP is reported without crashing`() {
        val src = tempFolder.newFolder("corrupt")
        val badZip = "not a real zip archive".toByteArray()
        writeZip(File(src, "outer.zip"), listOf("broken.zip" to badZip, "001.png" to fakePngBytes(1)))

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage8"))
        assertEquals(1, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertTrue(res.diagnostics.corruptEntries >= 1 || res.diagnostics.archiveErrors.isNotEmpty())
    }

    @Test
    fun `09 unsupported or invalid archive stream reports diagnostic`() {
        val src = tempFolder.newFolder("bad_stream")
        val bogus = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00, 0x00, 0x00, 0x63, 0x00, 0x01, 0x02)
        File(src, "weird.zip").writeBytes(bogus)

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage9"))
        assertEquals(0, res.mediaEntries.size)
        assertTrue(
            res.diagnostics.corruptEntries > 0 ||
                res.diagnostics.unsupportedCompressionEntries > 0 ||
                res.diagnostics.primaryNoMediaReason().isNotBlank(),
        )
    }

    @Test
    fun `10 empty archive produces specific empty diagnostic`() {
        val src = tempFolder.newFolder("empty_arch")
        writeZip(File(src, "empty.zip"), emptyList())

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage10"))
        assertEquals(0, res.mediaEntries.size)
        assertEquals(1, res.diagnostics.archivesInspected)
        assertEquals(1, res.diagnostics.emptyArchives)
        assertTrue(res.diagnostics.primaryNoMediaReason().isNotBlank())
    }

    @Test
    fun `11 deeply nested archive exceeding maxDepth is stopped safely`() {
        var payload = buildZipBytes(listOf("leaf.png" to fakePngBytes(1)))
        repeat(4) { i ->
            payload = buildZipBytes(listOf("level$i.zip" to payload))
        }
        val src = tempFolder.newFolder("deep")
        File(src, "top.zip").writeBytes(payload)

        val limits = RecursiveScanLimits(maxDepth = 2)
        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage11"), limits)
        assertEquals(0, res.mediaEntries.size)
        assertTrue(res.diagnostics.limitHitReasons.isNotEmpty())
    }

    @Test
    fun `12 malicious zip-slip path entries are blocked`() {
        assertFalse(RecursiveArchiveScanner.isSafeNestedPath("../evil.png"))
        assertFalse(RecursiveArchiveScanner.isSafeNestedPath("sub/../../evil.png"))
        assertFalse(RecursiveArchiveScanner.isSafeNestedPath("/etc/passwd"))
        assertTrue(RecursiveArchiveScanner.isSafeNestedPath("001/001.png"))

        val src = tempFolder.newFolder("zipslip")
        writeZip(
            File(src, "evil.zip"),
            listOf("../escape.png" to fakePngBytes(1), "safe/001.png" to fakePngBytes(2)),
        )
        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage12"))
        assertEquals(1, res.mediaEntries.count { it.kind == DiscoveredMediaKind.IMAGE })
        assertTrue(res.diagnostics.suspiciousPathEntries >= 1)
    }

    @Test
    fun `13 zip bomb expansion ratio limit aborts extraction safely`() {
        val src = tempFolder.newFolder("bomb")
        val bombFile = File(src, "bomb.zip")
        // 512 KB of highly compressible zeros compresses to <1 KB (>500x ratio)
        val bigZeros = ByteArray(512 * 1024)
        ZipOutputStream(FileOutputStream(bombFile)).use { zos ->
            zos.setLevel(Deflater.BEST_COMPRESSION)
            zos.putNextEntry(ZipEntry("zeros.png"))
            zos.write(bigZeros)
            zos.closeEntry()
        }
        val limits = RecursiveScanLimits(maxCompressionRatio = 10, maxSingleEntryBytes = 1024 * 1024)
        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage13"), limits)
        assertEquals(0, res.mediaEntries.size)
        assertTrue(res.diagnostics.limitHitReasons.isNotEmpty())
    }

    @Test
    fun `14 duplicate image names in separate folders are both preserved`() {
        val src = tempFolder.newFolder("dup_names")
        File(src, "partA").mkdirs()
        File(src, "partB").mkdirs()
        File(src, "partA/001.png").writeBytes(fakePngBytes(1))
        File(src, "partB/001.png").writeBytes(fakePngBytes(2))

        val res = RecursiveArchiveScanner.scanDirectory(src, tempFolder.newFolder("stage14"))
        val images = res.mediaEntries.filter { it.kind == DiscoveredMediaKind.IMAGE }
        assertEquals(2, images.size)
        val stagedPaths = images.map { it.file.absolutePath }.toSet()
        assertEquals(2, stagedPaths.size)
    }

    @Test
    fun `archive size options round trip and respect the one gigabyte safety ceiling`() {
        assertEquals(listOf(250L, 500L, 750L, 1_024L), RecursiveScanLimits.ARCHIVE_SIZE_OPTIONS_MB)
        assertEquals(1_024L * 1024L * 1024L, RecursiveScanLimits().maxNestedArchiveBytes)
        assertEquals(1_024L * 1024L * 1024L, RecursiveScanLimits.decode(null).maxNestedArchiveBytes)

        RecursiveScanLimits.ARCHIVE_SIZE_OPTIONS_MB.forEach { megabytes ->
            val expectedBytes = megabytes * 1024L * 1024L
            val encoded = RecursiveScanLimits.encode(
                RecursiveScanLimits(maxNestedArchiveBytes = expectedBytes),
            )
            assertEquals(expectedBytes, RecursiveScanLimits.decode(encoded).maxNestedArchiveBytes)
        }

        val overLimit = RecursiveScanLimits(
            maxNestedArchiveBytes = 2L * 1024L * 1024L * 1024L,
        ).sanitized()
        assertEquals(1_024L * 1024L * 1024L, overLimit.maxNestedArchiveBytes)
    }

    @Test
    fun `selected archive size limit blocks larger CBZ or ZIP files`() {
        val source = tempFolder.newFolder("archive_size_limit")
        val archive = File(source, "large.zip")
        val payload = ByteArray(1_100 * 1024)
        Random(1234L).nextBytes(payload)
        writeZip(archive, listOf("payload.bin" to payload))
        assertTrue("Test archive must exceed 1 MiB", archive.length() > 1024L * 1024L)

        val result = RecursiveArchiveScanner.scanDirectory(
            source,
            tempFolder.newFolder("archive_size_limit_stage"),
            RecursiveScanLimits(maxNestedArchiveBytes = 1024L * 1024L),
        )

        assertTrue(result.mediaEntries.isEmpty())
        assertTrue(
            result.diagnostics.limitHitReasons.any {
                it.contains("Archive exceeds size limit", ignoreCase = true)
            },
        )
    }

    @Test
    fun `RecursiveScanLimits encode decode round trip`() {
        val original = RecursiveScanLimits(maxDepth = 9, maxEntries = 5000, maxCompressionRatio = 80)
        val decoded = RecursiveScanLimits.decode(RecursiveScanLimits.encode(original))
        assertEquals(9, decoded.maxDepth)
        assertEquals(5000, decoded.maxEntries)
        assertEquals(80, decoded.maxCompressionRatio)
    }
}
