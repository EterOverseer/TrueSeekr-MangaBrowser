package com.example

import com.example.manga.ArchiveContentFingerprint
import com.example.manga.ComicInfoXmlBuilder
import com.example.manga.ContentFingerprintEngine
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryManager
import com.example.manga.LibraryFileType
import com.example.manga.MatchClassification
import com.example.manga.PageFingerprint
import com.example.manga.QuickMoveFailedCoordinator
import com.example.manga.QuickMoveValidationStatus
import com.example.manga.SeriesMoveCasCoordinator
import com.example.manga.SeriesNameValidationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class AdvancedMangaManagementUnitTest {

    @Test
    fun compareFingerprints_identicalPixelsAndOrder_returnsExactMatch() {
        val p1 = PageFingerprint(0, "hash_a", 0b101010L, 800, 1200)
        val p2 = PageFingerprint(1, "hash_b", 0b010101L, 800, 1200)
        val src = ArchiveContentFingerprint(
            orderedSequenceSha256 = ContentFingerprintEngine.computeSequenceDigest(listOf(p1, p2)),
            pages = listOf(p1, p2),
            pageCount = 2,
            sourceType = LibraryFileType.ZIP,
        )
        val dst = ArchiveContentFingerprint(
            orderedSequenceSha256 = ContentFingerprintEngine.computeSequenceDigest(listOf(p1, p2)),
            pages = listOf(p1, p2),
            pageCount = 2,
            sourceType = LibraryFileType.CBZ,
        )
        val result = ContentFingerprintEngine.compareFingerprints(src, dst)
        assertEquals(MatchClassification.EXACT_MATCH, result.classification)
        assertEquals(1f, result.exactPageRatio, 0.001f)
        assertTrue(result.pageCountMatches)
    }

    @Test
    fun compareFingerprints_samePagesReordered_requiresInspectionNotExact() {
        val p1 = PageFingerprint(0, "hash_a", 0b101010L, 800, 1200)
        val p2 = PageFingerprint(1, "hash_b", 0b010101L, 800, 1200)
        val src = ArchiveContentFingerprint(
            orderedSequenceSha256 = ContentFingerprintEngine.computeSequenceDigest(listOf(p1, p2)),
            pages = listOf(p1, p2),
            pageCount = 2,
            sourceType = LibraryFileType.ZIP,
        )
        val dst = ArchiveContentFingerprint(
            orderedSequenceSha256 = ContentFingerprintEngine.computeSequenceDigest(listOf(p2, p1)),
            pages = listOf(p2, p1),
            pageCount = 2,
            sourceType = LibraryFileType.CBZ,
        )
        val result = ContentFingerprintEngine.compareFingerprints(src, dst)
        assertEquals(MatchClassification.INSPECTION_REQUIRED, result.classification)
    }

    @Test
    fun compareFingerprints_highPerceptualSimilarityDifferentPixelHash_returnsProbableMatch() {
        val baseHash = 0x0F0F0F0F0F0F0F0FL
        val nearHash = baseHash xor 0b11L // 2 bits diff => 62/64 = 96.875% similarity
        val src = ArchiveContentFingerprint(
            orderedSequenceSha256 = "src_seq",
            pages = listOf(
                PageFingerprint(0, "src_p0", baseHash, 800, 1200),
                PageFingerprint(1, "src_p1", baseHash, 800, 1200),
            ),
            pageCount = 2,
            sourceType = LibraryFileType.PDF,
        )
        val dst = ArchiveContentFingerprint(
            orderedSequenceSha256 = "dst_seq",
            pages = listOf(
                PageFingerprint(0, "dst_p0", nearHash, 800, 1200),
                PageFingerprint(1, "dst_p1", nearHash, 800, 1200),
            ),
            pageCount = 2,
            sourceType = LibraryFileType.CBZ,
        )
        val result = ContentFingerprintEngine.compareFingerprints(src, dst)
        assertEquals(MatchClassification.PROBABLE_MATCH, result.classification)
    }

    @Test
    fun compareFingerprints_completelyDifferent_returnsNoMatch() {
        val src = ArchiveContentFingerprint(
            orderedSequenceSha256 = "src_seq",
            pages = listOf(PageFingerprint(0, "s0", 0x0000000000000000L, 800, 1200)),
            pageCount = 1,
            sourceType = LibraryFileType.ZIP,
        )
        val dst = ArchiveContentFingerprint(
            orderedSequenceSha256 = "dst_seq",
            pages = listOf(PageFingerprint(0, "d0", -1L, 800, 1200)),
            pageCount = 1,
            sourceType = LibraryFileType.CBZ,
        )
        val result = ContentFingerprintEngine.compareFingerprints(src, dst)
        assertEquals(MatchClassification.NO_MATCH, result.classification)
    }

    @Test
    fun computeDHashFromLuma_andHammingDistance_workDeterministically() {
        val descending = IntArray(72) { idx -> 255 - (idx % 9) * 20 }
        val ascending = IntArray(72) { idx -> (idx % 9) * 20 }
        val h1 = ContentFingerprintEngine.computeDHashFromLuma(descending)
        val h2 = ContentFingerprintEngine.computeDHashFromLuma(ascending)
        assertEquals(0, ContentFingerprintEngine.hammingDistance(h1, h1))
        assertEquals(64, ContentFingerprintEngine.hammingDistance(h1, h2))
        assertEquals(0f, ContentFingerprintEngine.dHashSimilarity(h1, h2), 0.001f)
    }

    @Test
    fun validateSeriesName_handlesEmptyInvalidTraversalReservedAndDuplicate() {
        assertEquals(
            SeriesNameValidationError.EMPTY,
            SeriesMoveCasCoordinator.validateSeriesName("   ").error,
        )
        assertEquals(
            SeriesNameValidationError.INVALID_CHARS,
            SeriesMoveCasCoordinator.validateSeriesName("Bad/Name*").error,
        )
        assertEquals(
            SeriesNameValidationError.PATH_TRAVERSAL,
            SeriesMoveCasCoordinator.validateSeriesName("..").error,
        )
        assertEquals(
            SeriesNameValidationError.RESERVED_NAME,
            SeriesMoveCasCoordinator.validateSeriesName("CON").error,
        )
        assertEquals(
            SeriesNameValidationError.DUPLICATE_EXISTING,
            SeriesMoveCasCoordinator.validateSeriesName(
                rawName = "one piece",
                existingFolderNames = setOf("One Piece"),
            ).error,
        )
        val ok = SeriesMoveCasCoordinator.validateSeriesName(
            rawName = "Solo Leveling",
            existingFolderNames = setOf("One Piece"),
        )
        assertTrue(ok.isValid)
        assertNull(ok.error)
        assertEquals("Solo Leveling", ok.sanitizedFolderName)
        assertEquals("Solo Leveling", ok.displaySeriesName)
    }

    @Test
    fun buildUniqueConflictFileName_preservesCbzExtension() {
        val existing = setOf("chapter 1.cbz", "chapter 1 (2).cbz")
        assertEquals(
            "Chapter 1 (3).cbz",
            SeriesMoveCasCoordinator.buildUniqueConflictFileName("Chapter 1.cbz", existing),
        )
    }

    @Test
    fun updateSeriesInXml_existingMetadata_overwritesOnlySeriesAndPreservesAllOtherFields() {
        val originalXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <ComicInfo>
              <Series>Old Series</Series>
              <Title>Epic Start</Title>
              <Number>005</Number>
              <Volume>2</Volume>
              <Writer>Author X</Writer>
              <Summary>Hero awakens.</Summary>
              <Tags>action, fantasy</Tags>
              <Genre>Shonen</Genre>
              <LanguageISO>en</LanguageISO>
              <Manga>No</Manga>
              <CustomTrackerId>XYZ-999</CustomTrackerId>
              <PageCount>24</PageCount>
            </ComicInfo>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val updated = ComicInfoXmlBuilder.updateSeriesInXml(originalXml, "New Series Name")
        val parsed = ComicInfoXmlBuilder.parseXml(updated.toByteArray(StandardCharsets.UTF_8))!!

        assertEquals("New Series Name", parsed.series)
        assertEquals("Epic Start", parsed.title)
        assertEquals("005", parsed.number)
        assertEquals("2", parsed.volume)
        assertEquals("Author X", parsed.writer)
        assertEquals("Hero awakens.", parsed.summary)
        assertEquals("action, fantasy", parsed.tags)
        assertEquals("Shonen", parsed.genre)
        assertEquals("en", parsed.languageIso)
        assertFalse(parsed.rightToLeft)
        assertEquals(24, parsed.pageCount)
        assertEquals("XYZ-999", parsed.extraRawFields["CustomTrackerId"])
    }

    @Test
    fun buildSeriesOnlyXml_missingMetadata_writesOnlySeriesNoFabricatedFields() {
        val minimalXml = ComicInfoXmlBuilder.updateSeriesInXml(null, "Brand New Series")
        assertTrue(minimalXml.contains("<Series>Brand New Series</Series>"))
        assertFalse(minimalXml.contains("<LanguageISO>"))
        assertFalse(minimalXml.contains("<Manga>"))
        assertFalse(minimalXml.contains("<PageCount>"))
        assertFalse(minimalXml.contains("<Title>"))
        assertFalse(minimalXml.contains("<Number>"))
        val parsed = ComicInfoXmlBuilder.parseXml(minimalXml.toByteArray(StandardCharsets.UTF_8))!!
        assertEquals("Brand New Series", parsed.series)
    }

    @Test
    fun rebuildLocalCbzSeriesOnly_preservesImagesOrderAndUnrelatedEntries() {
        val src = File.createTempFile("src_cbz_", ".cbz")
        val dst = File.createTempFile("dst_cbz_", ".cbz")
        try {
            ZipOutputStream(src.outputStream()).use { zout ->
                zout.putNextEntry(ZipEntry("001.jpg"))
                zout.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3))
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("notes.txt"))
                zout.write("keep me".toByteArray(StandardCharsets.UTF_8))
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("ComicInfo.xml"))
                zout.write("<ComicInfo><Series>Old</Series><Writer>KeepWriter</Writer><CustomX>42</CustomX></ComicInfo>".toByteArray(StandardCharsets.UTF_8))
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("002.jpg"))
                zout.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 4, 5, 6))
                zout.closeEntry()
            }

            val (ok, err) = SeriesMoveCasCoordinator.rebuildLocalCbzSeriesOnly(src, dst, "Target Series")
            assertTrue("Rebuild failed: $err", ok)

            ZipFile(dst).use { zf ->
                val names = zf.entries().asSequence().map { it.name }.toList()
                assertEquals(listOf("001.jpg", "notes.txt", "ComicInfo.xml", "002.jpg"), names)
                val note = zf.getInputStream(zf.getEntry("notes.txt")).readBytes().toString(StandardCharsets.UTF_8)
                assertEquals("keep me", note)
                val parsed = ComicInfoXmlBuilder.parseXml(zf.getInputStream(zf.getEntry("ComicInfo.xml")).readBytes())!!
                assertEquals("Target Series", parsed.series)
                assertEquals("KeepWriter", parsed.writer)
                assertEquals("42", parsed.extraRawFields["CustomX"])
            }
        } finally {
            src.delete()
            dst.delete()
        }
    }

    @Test
    fun quickMoveClassifyError_doesNotTreatUnsupportedOrIoAsCorrupted() {
        assertEquals(
            QuickMoveValidationStatus.UNSUPPORTED,
            QuickMoveFailedCoordinator.classifyErrorForTest("readme.txt", isFormatCorruption = true).status,
        )
        assertEquals(
            QuickMoveValidationStatus.PERMISSION_OR_IO,
            QuickMoveFailedCoordinator.classifyErrorForTest("ch1.cbz", isPermissionError = true).status,
        )
        assertEquals(
            QuickMoveValidationStatus.PERMISSION_OR_IO,
            QuickMoveFailedCoordinator.classifyErrorForTest("ch1.pdf", isTransientIoError = true).status,
        )
        assertEquals(
            QuickMoveValidationStatus.CORRUPTED,
            QuickMoveFailedCoordinator.classifyErrorForTest("ch1.zip", isFormatCorruption = true).status,
        )
    }

    @Test
    fun libraryDirectoryDropdownIncludesExcluderAsThirdSystemFolder() {
        val config = LibraryDirectoryConfig(
            entries = listOf(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                    treeUri = "content://provider/tree/root/document/manga",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                    treeUri = "content://provider/tree/root/document/cbz",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                    treeUri = "content://provider/tree/root/document/excluder",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA,
                ),
            ),
            initialized = true,
        )

        val entries = LibraryDirectoryManager.browsableEntries(config)
        assertEquals(3, entries.size)
        assertTrue(entries.any { it.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA })
    }

    @Test
    fun compareAndDeleteVisibilityRule_strictlyDestinationKindOnly() {
        val entries = listOf(
            LibraryDirectoryEntry("1", "MangaFolder", "content://a", defaultKind = DefaultDirectoryKind.MANGA_LIBRARY),
            LibraryDirectoryEntry("2", "CBZ Converter Path", "content://b", defaultKind = DefaultDirectoryKind.DESTINATION),
            LibraryDirectoryEntry("3", "Excluder Manga", "content://c", defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA),
            LibraryDirectoryEntry("4", "Custom Folder", "content://d", defaultKind = null),
        )
        val visible = entries.filter { it.defaultKind == DefaultDirectoryKind.DESTINATION }
        assertEquals(1, visible.size)
        assertEquals("CBZ Converter Path", visible.first().displayName)
    }
}
