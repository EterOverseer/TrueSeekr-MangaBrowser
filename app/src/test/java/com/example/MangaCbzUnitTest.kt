package com.example

import com.example.manga.CbzBuilder
import com.example.manga.CbzPageInput
import com.example.manga.CbzReformatPlanInput
import com.example.manga.ComicInfoMetadata
import com.example.manga.ComicInfoXmlBuilder
import com.example.manga.DetectedImageType
import com.example.manga.ImageInspector
import com.example.manga.MangaMetadataUtils
import com.example.manga.SeriesMetadataPatch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets
import com.example.manga.NaturalSortComparator
import com.example.manga.UnsafeZipPathException
import com.example.manga.ZipSafety
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class MangaCbzUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `detectType identifies JPG, PNG, GIF, WEBP, AVIF, and non-image bytes`() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x03, 0x20, // width = 800
            0x00, 0x00, 0x04, 0xB0.toByte(), // height = 1200
        )
        val gif = "GIF89a\u0020\u0003\u0000\u0004".toByteArray(StandardCharsets.ISO_8859_1)
        val webpVp8x = "RIFF\u0024\u0000\u0000\u0000WEBPVP8X\u000A\u0000\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(
            StandardCharsets.ISO_8859_1,
        ) + byteArrayOf(
            0x83.toByte(), 0x02, 0x00, // width - 1 = 643 -> 644
            0xE7.toByte(), 0x03, 0x00, // height - 1 = 999 -> 1000
        )
        val avifDirect = byteArrayOf(0x00, 0x00, 0x00, 0x18) +
            "ftypavif\u0000\u0000\u0000\u0000avifmif1".toByteArray(StandardCharsets.US_ASCII)
        val avifMif1 = byteArrayOf(0x00, 0x00, 0x00, 0x1C) +
            "ftypmif1\u0000\u0000\u0000\u0000miafavif".toByteArray(StandardCharsets.US_ASCII)
        val htmlPage = "<!DOCTYPE html><html><body>Login required</body></html>".toByteArray(
            StandardCharsets.UTF_8,
        )

        assertEquals(DetectedImageType.JPG, ImageInspector.detectType(jpg))
        assertEquals(DetectedImageType.PNG, ImageInspector.detectType(png))
        assertEquals(800 to 1200, ImageInspector.parseDimensions(png, DetectedImageType.PNG))
        assertEquals(DetectedImageType.GIF, ImageInspector.detectType(gif))
        assertEquals(DetectedImageType.WEBP, ImageInspector.detectType(webpVp8x))
        assertEquals(644 to 1000, ImageInspector.parseDimensions(webpVp8x, DetectedImageType.WEBP))
        assertEquals(DetectedImageType.AVIF, ImageInspector.detectType(avifDirect))
        assertEquals(DetectedImageType.AVIF, ImageInspector.detectType(avifMif1))
        assertEquals(DetectedImageType.OTHER, ImageInspector.detectType(htmlPage))
        assertFalse(ImageInspector.detectType(htmlPage).isValidImage)
    }

    @Test
    fun `hasNoFileExtension detects extensionless endpoints accurately`() {
        assertTrue(ImageInspector.hasNoFileExtension("https://cdn.example.com/chapter/12/page/4"))
        assertTrue(ImageInspector.hasNoFileExtension("https://cdn.example.com/v2.1/image?id=99"))
        assertFalse(ImageInspector.hasNoFileExtension("https://cdn.example.com/pages/001.jpg?token=abc"))
        assertFalse(ImageInspector.hasNoFileExtension("https://cdn.example.com/pages/001.webp"))
    }

    @Test
    fun `chapter number guessing, padding, and filename sanitization work properly`() {
        assertEquals("25", MangaMetadataUtils.guessChapterNumber("อ่านการ์ตูน ตอนที่ 25 ภาษาไทย"))
        assertEquals("12.5", MangaMetadataUtils.guessChapterNumber("My Series Ch. 12.5 - Bonus"))
        assertEquals("025", MangaMetadataUtils.padChapterNumber("25"))
        assertEquals("025.5", MangaMetadataUtils.padChapterNumber("25.5"))
        assertEquals("007", MangaMetadataUtils.padChapterNumber("7"))
        assertEquals("1024", MangaMetadataUtils.padChapterNumber("1024"))
        assertEquals(
            "Solo Leveling Re - 025.5.cbz",
            MangaMetadataUtils.buildChapterFileName("Solo: Leveling / Re?", "25.5"),
        )
    }

    @Test
    fun `ComicInfoXmlBuilder escapes special XML characters, omits empty fields, and round-trips via parseXml`() {
        val meta = ComicInfoMetadata(
            series = "Sword & Magic <Reborn>",
            number = "025",
            title = "Chapter 25: A > B & C",
            tags = "action, fantasy,  action ,isekai",
            genre = "Action, Adventure",
            seriesGroup = "Favorites, Main Collection",
            rightToLeft = true,
            languageIso = "th",
            web = "https://example.com/read?s=1&c=25",
            volume = "",
            writer = "   ",
            summary = "",
            pageCount = 14,
        )

        val xml = ComicInfoXmlBuilder.buildXml(meta)

        assertTrue(xml.contains("&amp;"))
        assertTrue(xml.contains("&lt;Reborn&gt;"))
        assertTrue(xml.contains("YesAndRightToLeft"))
        assertTrue(xml.contains("<PageCount>14</PageCount>"))
        assertTrue(xml.contains("<Tags>action, fantasy, isekai</Tags>"))
        assertFalse(xml.contains("<Volume>"))
        assertFalse(xml.contains("<Writer>"))
        assertFalse(xml.contains("<Summary>"))

        val parsed = ComicInfoXmlBuilder.parseXml(xml.toByteArray(StandardCharsets.UTF_8))
        assertNotNull(parsed)
        assertEquals("Sword & Magic <Reborn>", parsed!!.series)
        assertEquals("025", parsed.number)
        assertEquals("Chapter 25: A > B & C", parsed.title)
        assertEquals("action, fantasy, isekai", parsed.tags)
        assertEquals("Action, Adventure", parsed.genre)
        assertEquals("Favorites, Main Collection", parsed.seriesGroup)
        assertTrue(parsed.rightToLeft)
        assertEquals("th", parsed.languageIso)
        assertEquals("https://example.com/read?s=1&c=25", parsed.web)
        assertEquals(14, parsed.pageCount)

        // When rightToLeft is false, Manga should be Yes and parseXml should read rightToLeft = false
        val ltrXml = ComicInfoXmlBuilder.buildXml(meta.copy(rightToLeft = false))
        assertTrue(ltrXml.contains("<Manga>Yes</Manga>"))
        val parsedLtr = ComicInfoXmlBuilder.parseXml(ltrXml.toByteArray(StandardCharsets.UTF_8))
        assertFalse(parsedLtr!!.rightToLeft)
    }

    @Test
    fun `CbzBuilder writes ComicInfo and zero-padded original page bytes and verifies archive`() {
        val p1Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val p2Bytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            9, 10, 11, 12,
        )
        val p3Bytes = "RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".toByteArray(StandardCharsets.ISO_8859_1)

        val f1 = tempFolder.newFile("p1.raw").apply { writeBytes(p1Bytes) }
        val f2 = tempFolder.newFile("p2.raw").apply { writeBytes(p2Bytes) }
        val f3 = tempFolder.newFile("p3.raw").apply { writeBytes(p3Bytes) }
        val outCbz = tempFolder.newFile("out.cbz")

        val pages = listOf(
            CbzPageInput(f1, "jpg", ImageInspector.sha256Hex(p1Bytes)),
            CbzPageInput(f2, "png", ImageInspector.sha256Hex(p2Bytes)),
            CbzPageInput(f3, "webp", ImageInspector.sha256Hex(p3Bytes)),
        )

        val result = CbzBuilder.buildAndVerify(
            pages = pages,
            metadata = ComicInfoMetadata(
                series = "Test & Manga",
                number = "005",
                title = "Ch 5",
                tags = "sci-fi, mecha",
                genre = "Action",
                seriesGroup = "Collection A",
                rightToLeft = true,
                languageIso = "th",
                web = "https://manga.example/5",
            ),
            tempFile = outCbz,
        )

        assertEquals(3, result.pageCount)
        assertEquals(listOf("ComicInfo.xml", "001.jpg", "002.png", "003.webp"), result.entryNames)

        ZipFile(outCbz).use { zip ->
            val comicInfoEntry = zip.getEntry("ComicInfo.xml")
            assertNotNull(comicInfoEntry)
            val xmlText = zip.getInputStream(comicInfoEntry).readBytes().toString(StandardCharsets.UTF_8)
            assertTrue(xmlText.contains("<PageCount>3</PageCount>"))
            assertTrue(xmlText.contains("Test &amp; Manga"))

            assertArrayEquals(p1Bytes, zip.getInputStream(zip.getEntry("001.jpg")).readBytes())
            assertArrayEquals(p2Bytes, zip.getInputStream(zip.getEntry("002.png")).readBytes())
            assertArrayEquals(p3Bytes, zip.getInputStream(zip.getEntry("003.webp")).readBytes())
            assertNull(zip.getEntry("004.jpg"))
        }
    }

    @Test
    fun `NaturalSortComparator orders 2 before 10 and handles nested chapter paths`() {
        val unsorted = listOf("10.jpg", "2.jpg", "1.jpg", "20.jpg", "3.jpg")
        val sorted = unsorted.sortedWith(NaturalSortComparator)
        assertEquals(listOf("1.jpg", "2.jpg", "3.jpg", "10.jpg", "20.jpg"), sorted)

        val nested = listOf("ch10/page1.png", "ch2/page10.png", "ch2/page2.png", "ch2/page1.png")
        assertEquals(
            listOf("ch2/page1.png", "ch2/page2.png", "ch2/page10.png", "ch10/page1.png"),
            nested.sortedWith(NaturalSortComparator),
        )
    }

    @Test
    fun `ZipSafety validates safe paths and rejects traversal and absolute paths`() {
        assertTrue(ZipSafety.isSafeEntryPath("001.jpg"))
        assertTrue(ZipSafety.isSafeEntryPath("chapter_1/page 2.png"))

        assertFalse(ZipSafety.isSafeEntryPath("../evil.jpg"))
        assertFalse(ZipSafety.isSafeEntryPath("folder/../../evil.jpg"))
        assertFalse(ZipSafety.isSafeEntryPath("folder\\..\\evil.jpg"))
        assertFalse(ZipSafety.isSafeEntryPath("/etc/passwd"))
        assertFalse(ZipSafety.isSafeEntryPath("\\Windows\\System32\\evil.png"))
        assertFalse(ZipSafety.isSafeEntryPath("C:evil.jpg"))
        assertFalse(ZipSafety.isSafeEntryPath("bad\u0000name.jpg"))
    }

    @Test
    fun `ZipSafety extractValidatedImagesFromZip orders naturally and aborts on unsafe ZIP path`() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 3, 4)

        val goodZipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zout ->
                zout.putNextEntry(ZipEntry("10.jpg"))
                zout.write(jpg)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("2.png"))
                zout.write(png)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("readme.txt"))
                zout.write("ignore non-image".toByteArray(StandardCharsets.UTF_8))
                zout.closeEntry()
            }
        }.toByteArray()

        val extractGoodDir = tempFolder.newFolder("zip_good")
        val extracted = ZipSafety.extractValidatedImagesFromZip(
            goodZipBytes.inputStream(),
            extractGoodDir,
        )
        assertEquals(listOf("2.png", "10.jpg"), extracted.map { it.entryName })
        assertEquals(DetectedImageType.PNG, extracted[0].type)
        assertEquals(DetectedImageType.JPG, extracted[1].type)

        val evilZipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zout ->
                zout.putNextEntry(ZipEntry("1.jpg"))
                zout.write(jpg)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("../../escape.jpg"))
                zout.write(jpg)
                zout.closeEntry()
            }
        }.toByteArray()

        val extractEvilDir = tempFolder.newFolder("zip_evil")
        var caughtUnsafe: UnsafeZipPathException? = null
        try {
            ZipSafety.extractValidatedImagesFromZip(evilZipBytes.inputStream(), extractEvilDir)
        } catch (e: UnsafeZipPathException) {
            caughtUnsafe = e
        }
        assertNotNull(caughtUnsafe)
        assertEquals("../../escape.jpg", caughtUnsafe!!.entryPath)
        assertFalse(extractEvilDir.exists())
    }

    @Test
    fun `Quick Converter name parsing supports underscore and space chapters and series key normalization`() {
        val hisHomeUnderscore = MangaMetadataUtils.parseQuickConverterZipName("His Home_2.zip")
        assertEquals("His Home", hisHomeUnderscore.seriesName)
        assertEquals("2", hisHomeUnderscore.chapterNumber)
        assertEquals("002", hisHomeUnderscore.paddedNumber)
        assertTrue(hisHomeUnderscore.isChapter)

        val hisHomeSpace = MangaMetadataUtils.parseQuickConverterZipName("His Home 2.zip")
        assertEquals("His Home", hisHomeSpace.seriesName)
        assertEquals("2", hisHomeSpace.chapterNumber)
        assertEquals("002", hisHomeSpace.paddedNumber)
        assertTrue(hisHomeSpace.isChapter)

        val hisHome10 = MangaMetadataUtils.parseQuickConverterZipName("His Home_10.zip")
        assertEquals("His Home", hisHome10.seriesName)
        assertEquals("10", hisHome10.chapterNumber)
        assertEquals("010", hisHome10.paddedNumber)
        assertTrue(hisHome10.isChapter)

        val room13 = MangaMetadataUtils.parseQuickConverterZipName("Room 13 1.zip")
        assertEquals("Room 13", room13.seriesName)
        assertEquals("1", room13.chapterNumber)
        assertEquals("001", room13.paddedNumber)
        assertTrue(room13.isChapter)

        val solo = MangaMetadataUtils.parseQuickConverterZipName("Solo.zip")
        assertEquals("Solo", solo.seriesName)
        assertNull(solo.chapterNumber)
        assertNull(solo.paddedNumber)
        assertFalse(solo.isChapter)

        // Ignored letter case & extra spaces map to same series key
        assertEquals(
            MangaMetadataUtils.normalizeSeriesKey(hisHomeUnderscore.seriesName),
            MangaMetadataUtils.normalizeSeriesKey(hisHomeSpace.seriesName),
        )
        assertEquals(
            MangaMetadataUtils.normalizeSeriesKey("  his   HOME "),
            MangaMetadataUtils.normalizeSeriesKey("His Home"),
        )
        assertEquals(hisHomeUnderscore.paddedNumber, hisHomeSpace.paddedNumber)

        val single = MangaMetadataUtils.parseQuickConverterZipName("My_Cool_Manga.zip")
        assertEquals("My_Cool_Manga", single.seriesName)
        assertNull(single.chapterNumber)
        assertNull(single.paddedNumber)
        assertFalse(single.isChapter)

        val ch12 = MangaMetadataUtils.parseQuickConverterZipName("Solo_Leveling_12.ZIP")
        assertEquals("Solo_Leveling", ch12.seriesName)
        assertEquals("12", ch12.chapterNumber)
        assertEquals("012", ch12.paddedNumber)
        assertTrue(ch12.isChapter)

        val innerDigits = MangaMetadataUtils.parseQuickConverterZipName("Series_2_Extra.zip")
        assertEquals("Series_2_Extra", innerDigits.seriesName)
        assertNull(innerDigits.chapterNumber)
        assertFalse(innerDigits.isChapter)

        val leadingUnderscore = MangaMetadataUtils.parseQuickConverterZipName("_5.zip", parentFolderName = "ParentManga")
        assertEquals("ParentManga", leadingUnderscore.seriesName)
        assertEquals("5", leadingUnderscore.chapterNumber)
        assertEquals("005", leadingUnderscore.paddedNumber)

        val trailingEmpty = MangaMetadataUtils.parseQuickConverterZipName("Manga_.zip")
        assertEquals("Manga_", trailingEmpty.seriesName)
        assertNull(trailingEmpty.chapterNumber)
    }

    @Test
    fun `shared parseChapterName handles markers, decimals, rightmost priority, parent fallback, and trailing text`() {
        val thaiCh = MangaMetadataUtils.parseChapterName("Solo Leveling ตอนที่ 12.5")
        assertEquals("Solo Leveling", thaiCh.seriesName)
        assertEquals("12.5", thaiCh.chapterNumber)
        assertEquals("012.5", thaiCh.paddedNumber)
        assertNull(thaiCh.titleFromTrailingText)

        val jojoCh = MangaMetadataUtils.parseChapterName("JoJo Part 5 Ch 3")
        assertEquals("JoJo Part 5", jojoCh.seriesName)
        assertEquals("3", jojoCh.chapterNumber)
        assertEquals("003", jojoCh.paddedNumber)

        val jojoUnderscore = MangaMetadataUtils.parseChapterName("JoJo Part 5_3")
        assertEquals("JoJo Part 5", jojoUnderscore.seriesName)
        assertEquals("3", jojoUnderscore.chapterNumber)

        val matchWord = MangaMetadataUtils.parseChapterName("Match 3 Special")
        assertEquals("Match 3 Special", matchWord.seriesName)
        assertNull(matchWord.chapterNumber)

        val dotAndUnderscore = MangaMetadataUtils.parseChapterName("One Piece chapter.10.5")
        assertEquals("One Piece", dotAndUnderscore.seriesName)
        assertEquals("10.5", dotAndUnderscore.chapterNumber)
        assertEquals("010.5", dotAndUnderscore.paddedNumber)

        val parentFallback = MangaMetadataUtils.parseChapterName("ตอนที่ 5", parentFolderName = "Berserk")
        assertEquals("Berserk", parentFallback.seriesName)
        assertEquals("5", parentFallback.chapterNumber)
        assertTrue(parentFallback.usedParentFolderFallback)

        val trailingText = MangaMetadataUtils.parseChapterName("ตอนที่ 5 จบ", parentFolderName = "Berserk")
        assertEquals("Berserk", trailingText.seriesName)
        assertEquals("5", trailingText.chapterNumber)
        assertEquals("ตอนที่ 5 จบ", trailingText.titleFromTrailingText)

        assertTrue(MangaMetadataUtils.doesFileNameEqualTitle("Special Side Story.cbz", "Special Side Story"))
        assertTrue(MangaMetadataUtils.doesFileNameEqualTitle("Part 1 Final.cbz", "Part 1: Final"))
        assertFalse(MangaMetadataUtils.doesFileNameEqualTitle("Berserk - 005.cbz", "Special"))
    }

    @Test
    fun `planCbzReformat separates empty Series to Other unmodified, fixes markers, preserves Title filenames, and sorts numerically`() {
        val noXml = CbzReformatPlanInput(
            id = "1",
            relativePath = "random/no_xml.cbz",
            fileName = "no_xml.cbz",
            parentFolderName = "random",
            comicInfo = null,
            pageCount = 10,
        )
        val emptySeries = CbzReformatPlanInput(
            id = "2",
            relativePath = "empty_series.cbz",
            fileName = "empty_series.cbz",
            parentFolderName = "",
            comicInfo = ComicInfoMetadata(series = "   ", number = "1", title = "T1"),
            pageCount = 8,
        )
        val markerInSeriesCh10 = CbzReformatPlanInput(
            id = "3",
            relativePath = "dump/Berserk ตอนที่ 10.5.cbz",
            fileName = "Berserk ตอนที่ 10.5.cbz",
            parentFolderName = "dump",
            comicInfo = ComicInfoMetadata(series = "Berserk ตอนที่ 10.5", number = ""),
            pageCount = 20,
        )
        val markerInSeriesCh2 = CbzReformatPlanInput(
            id = "4",
            relativePath = "dump/berserk ch.2.cbz",
            fileName = "berserk ch.2.cbz",
            parentFolderName = "dump",
            comicInfo = ComicInfoMetadata(series = "berserk ch.2", number = ""),
            pageCount = 18,
        )
        val titleMatchedFile = CbzReformatPlanInput(
            id = "5",
            relativePath = "dump/My Custom Title.cbz",
            fileName = "My Custom Title.cbz",
            parentFolderName = "dump",
            comicInfo = ComicInfoMetadata(
                series = "Berserk",
                number = "003",
                title = "My Custom Title",
            ),
            pageCount = 15,
        )
        val numberAlreadySetLeavesSeries = CbzReformatPlanInput(
            id = "6",
            relativePath = "dump/room13.cbz",
            fileName = "room13.cbz",
            parentFolderName = "dump",
            comicInfo = ComicInfoMetadata(series = "Room Part 13", number = "4"),
            pageCount = 12,
        )

        val plan = MangaMetadataUtils.planCbzReformat(
            inputs = listOf(noXml, emptySeries, markerInSeriesCh10, markerInSeriesCh2, titleMatchedFile, numberAlreadySetLeavesSeries),
            existingRootSubfoldersByKey = mapOf("berserk" to "Berserk"),
        )

        val byId = plan.associateBy { it.input.id }
        assertTrue(byId["1"]!!.isMoveToOtherUnmodified)
        assertEquals("Other/no_xml.cbz", byId["1"]!!.targetRelativePath)
        assertTrue(byId["2"]!!.isMoveToOtherUnmodified)
        assertEquals("Other/empty_series.cbz", byId["2"]!!.targetRelativePath)

        // Case-insensitive series matched existing "Berserk" folder, extracted number, sorted ch 2 before 3 before 10.5
        assertFalse(byId["4"]!!.isMoveToOtherUnmodified)
        assertEquals("Berserk/Berserk - 002.cbz", byId["4"]!!.targetRelativePath)
        assertEquals("002", byId["4"]!!.updatedMetadata!!.number)

        assertEquals("Berserk/Berserk - 010.5.cbz", byId["3"]!!.targetRelativePath)
        assertEquals("010.5", byId["3"]!!.updatedMetadata!!.number)

        // Preserves filename equal to Title
        assertEquals("Berserk/My Custom Title.cbz", byId["5"]!!.targetRelativePath)

        // Existing Number kept Series untouched ("Room Part 13")
        assertEquals("Room Part 13", byId["6"]!!.updatedMetadata!!.series)
        assertEquals("Room Part 13/Room Part 13 - 004.cbz", byId["6"]!!.targetRelativePath)

        // Verify numeric order inside Berserk (2 -> 3 -> 10.5)
        val berserkPlanOrder = plan.filter { it.targetSeriesFolder == "Berserk" }.map { it.sortChapterNumber }
        assertEquals(listOf("2", "3", "10.5"), berserkPlanOrder)
    }

    @Test
    fun `series metadata edit applies only edited fields and keeps chapter number, title, and volume`() {
        val ch1Original = ComicInfoMetadata(
            series = "His Home",
            number = "001",
            title = "Prologue",
            tags = "drama",
            genre = "Romance",
            seriesGroup = "Group A",
            rightToLeft = true,
            languageIso = "th",
            web = "https://example.com/1",
            volume = "1",
            writer = "Author A",
            summary = "Summary 1",
            pageCount = 12,
        )
        val ch2Original = ComicInfoMetadata(
            series = "His Home",
            number = "002",
            title = "Meeting",
            tags = "slice of life",
            genre = "Romance",
            seriesGroup = "Group A",
            rightToLeft = false,
            languageIso = "th",
            web = "https://example.com/2",
            volume = "1",
            writer = "Author B",
            summary = "Summary 2",
            pageCount = 18,
        )

        // Only Series and Genre were edited; mixed Tags, RTL, Writer, Summary stay per-file!
        val patch = SeriesMetadataPatch(
            series = "His Home Reboot",
            genre = "Romance, Comedy",
        )

        val ch1Updated = MangaMetadataUtils.mergeSeriesEditMetadata(
            existing = ch1Original,
            fallbackSeries = "His Home",
            pageCount = 12,
            patch = patch,
        )
        val ch2Updated = MangaMetadataUtils.mergeSeriesEditMetadata(
            existing = ch2Original,
            fallbackSeries = "His Home",
            pageCount = 18,
            patch = patch,
        )

        assertEquals("His Home Reboot", ch1Updated.series)
        assertEquals("001", ch1Updated.number)
        assertEquals("Prologue", ch1Updated.title)
        assertEquals("1", ch1Updated.volume)
        assertEquals("https://example.com/1", ch1Updated.web)
        assertEquals("drama", ch1Updated.tags)
        assertEquals("Romance, Comedy", ch1Updated.genre)
        assertEquals("Group A", ch1Updated.seriesGroup)
        assertTrue(ch1Updated.rightToLeft)
        assertEquals("Author A", ch1Updated.writer)
        assertEquals("Summary 1", ch1Updated.summary)

        assertEquals("His Home Reboot", ch2Updated.series)
        assertEquals("002", ch2Updated.number)
        assertEquals("Meeting", ch2Updated.title)
        assertEquals("1", ch2Updated.volume)
        assertEquals("https://example.com/2", ch2Updated.web)
        assertEquals("slice of life", ch2Updated.tags)
        assertEquals("Romance, Comedy", ch2Updated.genre)
        assertFalse(ch2Updated.rightToLeft)
        assertEquals("Author B", ch2Updated.writer)
        assertEquals("Summary 2", ch2Updated.summary)
    }

    @Test
    fun `optional chapter filenames, CBZ chapter detection, and numeric chapter comparison work accurately`() {
        assertEquals(
            "Mob_Psycho_100.cbz",
            MangaMetadataUtils.buildOptionalChapterFileName("Mob_Psycho_100", null),
        )
        assertEquals(
            "Solo_Leveling - 012.cbz",
            MangaMetadataUtils.buildOptionalChapterFileName("Solo_Leveling", "12"),
        )

        assertEquals("100", MangaMetadataUtils.extractChapterNumberFromCbzFileName("Mob Psycho 100.cbz"))
        assertEquals("2", MangaMetadataUtils.extractChapterNumberFromCbzFileName("His Home - 002.cbz"))
        assertEquals("2", MangaMetadataUtils.extractChapterNumberFromCbzFileName("His Home 2.cbz"))
        assertEquals("12.5", MangaMetadataUtils.extractChapterNumberFromCbzFileName("Name - 012.5.cbz"))
        assertNull(MangaMetadataUtils.extractChapterNumberFromCbzFileName("Solo.cbz"))

        val unsortedNums = listOf("10", "2", null, "10.5", "1", "100")
        val sortedNums = unsortedNums.sortedWith { a, b ->
            MangaMetadataUtils.compareChapterNumbers(a, b)
        }
        assertEquals(listOf("1", "2", "10", "10.5", "100", null), sortedNums)
    }

    @Test
    fun `Quick Converter minimal ComicInfo XML and CBZ preserve natural page order and minimal metadata`() {
        val minimalChapterXml = ComicInfoXmlBuilder.buildQuickConverterXml(
            series = "A & B <Manga>",
            number = "002",
            pageCount = 12,
        )
        assertTrue(minimalChapterXml.contains("<Series>A &amp; B &lt;Manga&gt;</Series>"))
        assertTrue(minimalChapterXml.contains("<Number>002</Number>"))
        assertTrue(minimalChapterXml.contains("<PageCount>12</PageCount>"))
        assertFalse(minimalChapterXml.contains("<Title>"))
        assertFalse(minimalChapterXml.contains("<LanguageISO>"))
        assertFalse(minimalChapterXml.contains("<Manga>"))
        assertFalse(minimalChapterXml.contains("<Web>"))

        val standaloneXml = ComicInfoXmlBuilder.buildQuickConverterXml(
            series = "OneShot_Work",
            number = null,
            pageCount = 5,
        )
        assertTrue(standaloneXml.contains("<Series>OneShot_Work</Series>"))
        assertFalse(standaloneXml.contains("<Number>"))
        assertTrue(standaloneXml.contains("<PageCount>5</PageCount>"))

        // End-to-end ZIP extraction -> minimal CBZ build with __MACOSX and non-image skipping
        val p2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 2, 2)
        val p10 = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 10, 10)
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zout ->
                zout.putNextEntry(ZipEntry("__MACOSX/._2.jpg"))
                zout.write(byteArrayOf(0, 1, 2))
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("10.bin"))
                zout.write(p10)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("2.bin"))
                zout.write(p2)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("notes.txt"))
                zout.write("text".toByteArray(StandardCharsets.UTF_8))
                zout.closeEntry()
            }
        }.toByteArray()

        val extractDir = tempFolder.newFolder("qc_extract")
        val extracted = ZipSafety.extractValidatedImagesFromZip(zipBytes.inputStream(), extractDir)
        assertEquals(listOf("2.bin", "10.bin"), extracted.map { it.entryName })

        val outCbz = tempFolder.newFile("qc_out.cbz")
        val buildRes = CbzBuilder.buildAndVerify(
            pages = extracted.map { CbzPageInput(it.file, it.type.extension, it.sha256) },
            metadata = ComicInfoMetadata(series = "Series_X", number = "", pageCount = extracted.size),
            tempFile = outCbz,
            minimalQuickConverterXml = true,
        )
        assertEquals(listOf("ComicInfo.xml", "001.jpg", "002.png"), buildRes.entryNames)

        ZipFile(outCbz).use { zip ->
            val xmlText = zip.getInputStream(zip.getEntry("ComicInfo.xml")).readBytes()
                .toString(StandardCharsets.UTF_8)
            assertTrue(xmlText.contains("<Series>Series_X</Series>"))
            assertFalse(xmlText.contains("<Number>"))
            assertTrue(xmlText.contains("<PageCount>2</PageCount>"))
            assertArrayEquals(p2, zip.getInputStream(zip.getEntry("001.jpg")).readBytes())
            assertArrayEquals(p10, zip.getInputStream(zip.getEntry("002.png")).readBytes())
        }
    }
}
