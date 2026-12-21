package com.example

import com.example.manga.ComicInfoMetadata
import com.example.manga.ComicInfoXmlBuilder
import com.example.manga.ConverterSourceKind
import com.example.manga.DefaultDirectoryKind
import com.example.manga.ExcluderItemStatus
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryDirectoryManager
import com.example.manga.LibraryFileType
import com.example.manga.MangaRepairTagger
import com.example.manga.classifyExcluderStatus
import com.example.manga.parseFailureInfoTxt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowRefinementUnitTest {

    @Test
    fun `LibraryFileType recognizes cbz zip pdf case-insensitively and rejects others`() {
        assertEquals(LibraryFileType.CBZ, LibraryFileType.fromFileName("OnePiece_001.CBZ"))
        assertEquals(LibraryFileType.ZIP, LibraryFileType.fromFileName("Chapter 2.zip"))
        assertEquals(LibraryFileType.PDF, LibraryFileType.fromFileName("Volume 1.Pdf"))
        assertNull(LibraryFileType.fromFileName("notes.txt"))
        assertNull(LibraryFileType.fromFileName("archive.rar"))
        assertNull(LibraryFileType.fromFileName("page.jpg"))
    }

    @Test
    fun `ConverterSourceKind recognizes zip pdf cbz and rejects unsupported extensions`() {
        assertEquals(ConverterSourceKind.ZIP, ConverterSourceKind.fromFileName("ch1.zip"))
        assertEquals(ConverterSourceKind.PDF, ConverterSourceKind.fromFileName("ch2.PDF"))
        assertEquals(ConverterSourceKind.CBZ, ConverterSourceKind.fromFileName("ch3.Cbz"))
        assertNull(ConverterSourceKind.fromFileName("readme.md"))
        assertNull(ConverterSourceKind.fromFileName("comic.cbr"))
    }

    @Test
    fun `ComicInfoXmlBuilder creates valid XML and preserves extra unknown fields`() {
        val existingXml = """
            <?xml version='1.0' encoding='utf-8'?>
            <ComicInfo>
              <Series>Solo Leveling</Series>
              <Number>012</Number>
              <Title>Arise</Title>
              <Publisher>D&amp;C Media</Publisher>
              <Year>2021</Year>
              <AgeRating>Teen</AgeRating>
              <Custom_Tag>Hello &lt;World&gt;</Custom_Tag>
            </ComicInfo>
        """.trimIndent()

        val parsed = ComicInfoXmlBuilder.parseXml(existingXml.toByteArray(Charsets.UTF_8))
        assertNotNull(parsed)
        assertEquals("Solo Leveling", parsed!!.series)
        assertEquals("D&C Media", parsed.extraRawFields["Publisher"])
        assertEquals("2021", parsed.extraRawFields["Year"])
        assertEquals("Teen", parsed.extraRawFields["AgeRating"])
        assertEquals("Hello <World>", parsed.extraRawFields["Custom_Tag"])

        val rebuilt = ComicInfoXmlBuilder.buildXml(
            parsed.copy(title = "Arise Updated"),
        )
        assertTrue(rebuilt.contains("<Title>Arise Updated</Title>"))
        assertTrue(rebuilt.contains("<Publisher>D&amp;C Media</Publisher>"))
        assertTrue(rebuilt.contains("<Year>2021</Year>"))
        assertTrue(rebuilt.contains("<AgeRating>Teen</AgeRating>"))
        assertTrue(rebuilt.contains("<Custom_Tag>Hello &lt;World&gt;</Custom_Tag>"))

        // Creating XML from scratch when missing
        val fresh = ComicInfoXmlBuilder.buildXml(
            ComicInfoMetadata(series = "New Series", number = "001", title = "Pilot"),
        )
        assertTrue(fresh.contains("<Series>New Series</Series>"))
        assertTrue(fresh.contains("<Number>001</Number>"))
        assertTrue(fresh.contains("<Title>Pilot</Title>"))
    }

    @Test
    fun `converterSourceEntries auto-includes MangaFolder first and custom folders without destination or excluder`() {
        val config = LibraryDirectoryConfig(
            initialized = true,
            entries = listOf(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                    treeUri = "content://auth/tree/primary%3AMangaFolder",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
                    isLocked = true,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                    treeUri = "content://auth/tree/primary%3ACbzOut",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                    isLocked = true,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                    treeUri = "content://auth/tree/primary%3AExcluder",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA,
                    isLocked = true,
                ),
                LibraryDirectoryEntry(
                    id = "custom_1",
                    displayName = "Downloads Manga",
                    treeUri = "content://auth/tree/primary%3ADownload",
                    isDefault = false,
                    defaultKind = null,
                    isLocked = false,
                ),
            ),
        )

        val sources = LibraryDirectoryManager.converterSourceEntries(config)
        assertEquals(2, sources.size)
        assertEquals(DefaultDirectoryKind.MANGA_LIBRARY, sources[0].defaultKind)
        assertEquals("custom_1", sources[1].id)
    }

    @Test
    fun `Re-Fix provenance tag is added once while preserving existing ComicInfo tags`() {
        assertEquals(
            "Action, Fantasy, RE-Fix",
            MangaRepairTagger.addTag("Action, Fantasy"),
        )
        assertEquals(
            "Action, RE-Fix",
            MangaRepairTagger.addTag("Action; re-fix"),
        )
        assertEquals(
            "RE-Fix",
            MangaRepairTagger.addTag(""),
        )
    }

    @Test
    fun `parseFailureInfoTxt extracts full provenance and status classification works accurately`() {
        val raw = """
            Item: BrokenVol1
            Timestamp: 20261219_120000
            Reason: Corrupt ZIP header
            RecoveredReadableImages: 5
            RecoveryStatus: PARTIAL_RECOVERY
            OriginalFileName: BrokenVol1.zip
            OriginalSourceFolder: MangaFolder
            OriginalRelativePath: Action/BrokenVol1.zip
            OriginalSourceUri: content://com.android.externalstorage.documents/tree/primary%3AMangaFolder/document/123
            FileType: ZIP
        """.trimIndent()

        val meta = parseFailureInfoTxt(raw)
        assertEquals("BrokenVol1", meta.itemName)
        assertEquals("Corrupt ZIP header", meta.reason)
        assertEquals(5, meta.recoveredReadableImages)
        assertEquals("PARTIAL_RECOVERY", meta.recoveryStatusRaw)
        assertEquals("BrokenVol1.zip", meta.originalFileName)
        assertEquals("MangaFolder", meta.originalSourceFolder)
        assertEquals("Action/BrokenVol1.zip", meta.originalRelativePath)
        assertEquals("ZIP", meta.fileTypeLabel)

        assertEquals(
            ExcluderItemStatus.READY_FOR_REFIX,
            classifyExcluderStatus(
                isDirectory = true,
                extension = "",
                recoverableImageCount = 5,
                hasReadablePdfOrArchive = false,
                metadata = meta,
                isTopLevelFolder = true,
            ),
        )
        assertEquals(
            ExcluderItemStatus.PARTIAL_RECOVERY,
            classifyExcluderStatus(
                isDirectory = true,
                extension = "",
                recoverableImageCount = 5,
                hasReadablePdfOrArchive = false,
                metadata = meta,
                isTopLevelFolder = false,
            ),
        )
        assertEquals(
            ExcluderItemStatus.FAILED,
            classifyExcluderStatus(
                isDirectory = true,
                extension = "",
                recoverableImageCount = 0,
                hasReadablePdfOrArchive = false,
                metadata = null,
                isTopLevelFolder = true,
            ),
        )
        assertEquals(
            ExcluderItemStatus.RECOVERABLE,
            classifyExcluderStatus(
                isDirectory = false,
                extension = "jpg",
                recoverableImageCount = 1,
                hasReadablePdfOrArchive = false,
                metadata = null,
            ),
        )
    }
}
