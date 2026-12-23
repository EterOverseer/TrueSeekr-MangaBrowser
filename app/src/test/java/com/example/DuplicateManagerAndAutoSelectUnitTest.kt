package com.example

import com.example.manga.AutoSelectConfidence
import com.example.manga.AutoSelectConfig
import com.example.manga.AutoSelectScorer
import com.example.manga.CbzDuplicateEngine
import com.example.manga.DuplicateCategory
import com.example.manga.DuplicateMatchMethod
import com.example.manga.ScannedCbzEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateManagerAndAutoSelectUnitTest {

    private fun entry(
        id: String,
        name: String,
        relPath: String = name,
        size: Long = 1000L,
        sha: String = "sha_$id",
        pages: Int = 20,
        pageDigest: String = "pd_$id",
        coverDHash: Long? = null,
        width: Int = 1200,
        height: Int = 1800,
        hasComicInfo: Boolean = true,
        isReadable: Boolean = true,
        corruptPages: Int = 0,
        pageHashes: List<String> = emptyList(),
    ) = ScannedCbzEntry(
        id = id,
        docUriString = "content://tree/doc/$id",
        displayName = name,
        relativePath = relPath,
        sizeBytes = size,
        sha256 = sha,
        pageCount = pages,
        pageSequenceDigest = pageDigest,
        coverDHash = coverDHash,
        avgWidthPx = width,
        avgHeightPx = height,
        hasComicInfo = hasComicInfo,
        isReadable = isReadable,
        corruptPageCount = corruptPages,
        pageHashes = pageHashes,
    )

    @Test
    fun `exact SHA-256 duplicates are grouped as CONFIRMED_DUPLICATE`() {
        val a = entry("1", "OnePiece_001.cbz", relPath = "SeriesA/OnePiece_001.cbz", sha = "SAME_HASH")
        val b = entry("2", "OP_ch1_copy.cbz", relPath = "Inbox/OP_ch1_copy.cbz", sha = "SAME_HASH")
        val groups = CbzDuplicateEngine.detectGroups(listOf(a, b))
        val exact = groups.firstOrNull { it.method == DuplicateMatchMethod.EXACT_CONTENT }
        assertNotNull(exact)
        assertEquals(DuplicateCategory.CONFIRMED_DUPLICATE, exact!!.category)
        assertTrue(a.displayLocation.contains("CBZ Converter Path / SeriesA/OnePiece_001.cbz"))
        assertTrue(b.displayLocation.contains("CBZ Converter Path / Inbox/OP_ch1_copy.cbz"))
    }

    @Test
    fun `same filename with different contents is NOT exact content duplicate`() {
        val a = entry("1", "Naruto_001.cbz", relPath = "A/Naruto_001.cbz", sha = "HASH_A", pageDigest = "PD_A")
        val b = entry("2", "Naruto_001.cbz", relPath = "B/Naruto_001.cbz", sha = "HASH_B", pageDigest = "PD_B")
        val groups = CbzDuplicateEngine.detectGroups(listOf(a, b))
        assertTrue(groups.none { it.method == DuplicateMatchMethod.EXACT_CONTENT })
        assertTrue(groups.none { it.category == DuplicateCategory.CONFIRMED_DUPLICATE })
    }

    @Test
    fun `same page sequence with different filenames matches PAGE_CONTENT`() {
        val a = entry("1", "Alpha_01.cbz", sha = "HASH_1", pageDigest = "SAME_PAGES")
        val b = entry("2", "Beta_01_renamed.cbz", sha = "HASH_2", pageDigest = "SAME_PAGES")
        val groups = CbzDuplicateEngine.detectGroups(listOf(a, b))
        val pageMatch = groups.firstOrNull { it.method == DuplicateMatchMethod.PAGE_CONTENT }
        assertNotNull(pageMatch)
        assertEquals(DuplicateCategory.CONFIRMED_DUPLICATE, pageMatch!!.category)
    }

    @Test
    fun `different resolution versions are classified as DIFFERENT_EDITION`() {
        val low = entry(
            "1",
            "Bleach_001.cbz",
            sha = "H1",
            pageDigest = "P1",
            width = 800,
            height = 1200,
            pages = 20,
            size = 5_000_000L,
            pageHashes = (1..20).map { "same_$it" },
        )
        val high = entry(
            "2",
            "Bleach_001_HQ.cbz",
            sha = "H2",
            pageDigest = "P2",
            width = 2400,
            height = 3600,
            pages = 20,
            size = 20_000_000L,
            pageHashes = (1..20).map { "same_$it" },
        )
        val groups = CbzDuplicateEngine.detectGroups(listOf(low, high))
        val edition = groups.firstOrNull { it.category == DuplicateCategory.DIFFERENT_EDITION }
        assertNotNull(edition)
        assertEquals(DuplicateMatchMethod.DIFFERENT_EDITION, edition!!.method)
    }

    @Test
    fun `Auto Select picks readable complete higher-quality candidate for confirmed group`() {
        val bad = entry(
            "bad",
            "Ch1_broken.cbz",
            sha = "IDENTICAL",
            pages = 18,
            width = 900,
            height = 1300,
            hasComicInfo = false,
            isReadable = false,
            corruptPages = 2,
        )
        val good = entry(
            "good",
            "Ch1_clean.cbz",
            sha = "IDENTICAL",
            pages = 22,
            width = 1600,
            height = 2400,
            hasComicInfo = true,
            isReadable = true,
            corruptPages = 0,
        )
        val group = CbzDuplicateEngine.detectGroups(listOf(bad, good)).first()
        val rec = AutoSelectScorer.evaluateGroup(group, AutoSelectConfig())
        assertFalse(rec.requiresManualReview)
        assertEquals("good", rec.recommendedKeepId)
        assertEquals(setOf("bad"), rec.proposedDeleteIds)
        assertTrue(rec.scores["good"]!!.totalScore > rec.scores["bad"]!!.totalScore)
    }

    @Test
    fun `Auto Select skips similar-filename-only and different-edition groups for manual review`() {
        val a = entry("1", "MyHeroAcademia_001.cbz", sha = "H1", pageDigest = "P1", width = 800, height = 1200)
        val b = entry("2", "MyHeroAcademia_001b.cbz", sha = "H2", pageDigest = "P2", width = 1600, height = 2400)
        val groups = CbzDuplicateEngine.detectGroups(listOf(a, b))
        assertTrue(groups.isNotEmpty())
        groups.forEach { g ->
            val rec = AutoSelectScorer.evaluateGroup(g, AutoSelectConfig(autoSkipUncertainGroups = true))
            assertTrue(rec.requiresManualReview)
            assertEquals(AutoSelectConfidence.MANUAL_REVIEW, rec.confidence)
            assertNull(rec.recommendedKeepId)
            assertTrue(rec.proposedDeleteIds.isEmpty())
        }
    }

    @Test
    fun `CAS pre-check distinguishes confirmed SHA-256 hits from filename hits`() {
        val sel = listOf(
            entry("s1", "Renamed_Chapter.cbz", sha = "DUP_SHA"),
            entry("s2", "Similar_Chapter_1.cbz", sha = "UNIQUE_SHA"),
        )
        val existing = listOf(
            entry("e1", "Original_Chapter.cbz", relPath = "Manga/Original_Chapter.cbz", sha = "DUP_SHA"),
            entry("e2", "Similar_Chapter_1.cbz", relPath = "Other/Similar_Chapter_1.cbz", sha = "OTHER_SHA"),
        )
        val hits = CbzDuplicateEngine.checkCasSelectionDuplicates(
            selectedNames = sel.map { it.displayName },
            existingConverterNames = existing.map { it.displayName },
            selectedEntries = sel,
            existingEntries = existing,
        )
        val shaHit = hits.firstOrNull { it.isConfirmedContentMatch }
        assertNotNull(shaHit)
        assertTrue(shaHit!!.existingLocation.contains("Manga/Original_Chapter.cbz"))

        val nameHit = hits.firstOrNull { !it.isConfirmedContentMatch }
        assertNotNull(nameHit)
    }

    @Test
    fun `CAS pre-check does not treat a selected source file as its own destination duplicate`() {
        val selected = entry("selected", "Chapter_001.cbz", sha = "SAME_SOURCE")
        val hits = CbzDuplicateEngine.checkCasSelectionDuplicates(
            selectedNames = listOf(selected.displayName),
            existingConverterNames = listOf(selected.displayName),
            selectedEntries = listOf(selected),
            existingEntries = listOf(selected),
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun `CAS pre-check still detects another matching file beside the selected source`() {
        val selected = entry("selected", "Chapter_001.cbz", sha = "SOURCE_HASH")
        val other = entry(
            "other",
            "Chapter_001.cbz",
            relPath = "OtherSeries/Chapter_001.cbz",
            sha = "SOURCE_HASH",
        )
        val hits = CbzDuplicateEngine.checkCasSelectionDuplicates(
            selectedNames = listOf(selected.displayName),
            existingConverterNames = listOf(selected.displayName, other.displayName),
            selectedEntries = listOf(selected),
            existingEntries = listOf(selected, other),
        )
        assertTrue(
            hits.any {
                it.fileName == selected.displayName &&
                    it.existingMatch == other.displayName &&
                    it.isConfirmedContentMatch
            },
        )
    }

    @Test
    fun `AutoSelectConfig encode decode round trip`() {
        val cfg = AutoSelectConfig(
            preferHigherResolution = false,
            preferCompleteMetadata = true,
            autoSkipUncertainGroups = true,
            filenameSimilarityThreshold = 0.88,
        )
        val decoded = AutoSelectConfig.decode(cfg.encode())
        assertEquals(cfg, decoded)
    }
}
