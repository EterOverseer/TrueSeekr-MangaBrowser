package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.repository.BrowserRepository
import com.example.process.GlobalProcessCenter
import com.example.process.JobLockMode
import com.example.process.JobPriority
import com.example.process.JobSubmissionRequest
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

enum class DuplicateCategory(val id: String, val label: String) {
    CONFIRMED_DUPLICATE("confirmed", "Confirmed Duplicate"),
    PROBABLE_DUPLICATE("probable", "Probable Duplicate"),
    SIMILAR_FILENAME_ONLY("similar_filename", "Similar Filename Only"),
    DIFFERENT_EDITION("different_edition", "Different Edition / Version"),
}

enum class DuplicateMatchMethod(
    val id: String,
    val label: String,
    val isPotentialOnly: Boolean,
    val category: DuplicateCategory,
) {
    EXACT_CONTENT(
        "exact_content",
        "Exact SHA-256 Content",
        isPotentialOnly = false,
        category = DuplicateCategory.CONFIRMED_DUPLICATE,
    ),
    PAGE_CONTENT(
        "page_content",
        "Matching Page Hashes & Sequence",
        isPotentialOnly = false,
        category = DuplicateCategory.CONFIRMED_DUPLICATE,
    ),
    EXACT_FILENAME(
        "exact_filename",
        "Exact Filename Only",
        isPotentialOnly = true,
        category = DuplicateCategory.SIMILAR_FILENAME_ONLY,
    ),
    VISUAL_SIMILARITY(
        "visual_similarity",
        "Perceptual Cover Similarity",
        isPotentialOnly = true,
        category = DuplicateCategory.PROBABLE_DUPLICATE,
    ),
    SIMILAR_FILENAME(
        "similar_filename",
        "Similar Filename Only",
        isPotentialOnly = true,
        category = DuplicateCategory.SIMILAR_FILENAME_ONLY,
    ),
    DIFFERENT_EDITION(
        "different_edition",
        "Different Edition / Resolution",
        isPotentialOnly = true,
        category = DuplicateCategory.DIFFERENT_EDITION,
    ),
}

enum class AutoSelectConfidence(val label: String) {
    HIGH("High Confidence"),
    MEDIUM("Medium Confidence"),
    LOW("Low Confidence"),
    MANUAL_REVIEW("Manual Review"),
}

data class AutoSelectConfig(
    val preferHigherResolution: Boolean = true,
    val preferCompleteMetadata: Boolean = true,
    val autoSkipUncertainGroups: Boolean = true,
    val filenameSimilarityThreshold: Double = 0.80,
) {
    fun encode(): String =
        "v1|res=${if (preferHigherResolution) 1 else 0}|meta=${if (preferCompleteMetadata) 1 else 0}|skip=${if (autoSkipUncertainGroups) 1 else 0}|sim=${filenameSimilarityThreshold.coerceIn(0.60, 0.98)}"

    companion object {
        fun decode(raw: String?): AutoSelectConfig {
            if (raw.isNullOrBlank()) return AutoSelectConfig()
            var res = true
            var meta = true
            var skip = true
            var sim = 0.80
            raw.trim().split("|").forEach { part ->
                when {
                    part.startsWith("res=") -> res = part.removePrefix("res=") != "0"
                    part.startsWith("meta=") -> meta = part.removePrefix("meta=") != "0"
                    part.startsWith("skip=") -> skip = part.removePrefix("skip=") != "0"
                    part.startsWith("sim=") -> part.removePrefix("sim=").toDoubleOrNull()?.let {
                        sim = it.coerceIn(0.60, 0.98)
                    }
                }
            }
            return AutoSelectConfig(res, meta, skip, sim)
        }
    }
}

data class AutoSelectCandidateScore(
    val entryId: String,
    val totalScore: Int,
    val integrityScore: Int,
    val completenessScore: Int,
    val resolutionScore: Int,
    val readabilityScore: Int,
    val metadataScore: Int,
    val sizeScore: Int,
    val reasons: List<String>,
    val isRecommendedKeep: Boolean,
)

data class AutoSelectGroupRecommendation(
    val groupId: String,
    val recommendedKeepId: String?,
    val proposedDeleteIds: Set<String>,
    val confidence: AutoSelectConfidence,
    val reason: String,
    val scores: Map<String, AutoSelectCandidateScore>,
    val requiresManualReview: Boolean,
)

data class ScannedCbzEntry(
    val id: String,
    val docUriString: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val pageCount: Int,
    val pageSequenceDigest: String,
    val coverDHash: Long?,
    val fileFormat: String = displayName.substringAfterLast('.', "cbz").uppercase(Locale.US),
    val parentFolderName: String = relativePath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { "Root" },
    val archiveNestingPath: String = "",
    val avgWidthPx: Int = 0,
    val avgHeightPx: Int = 0,
    val hasComicInfo: Boolean = false,
    val isReadable: Boolean = pageCount > 0,
    val corruptPageCount: Int = 0,
    val seriesName: String = "",
    val chapterNumber: String = "",
    val languageIso: String = "",
    val lastModifiedMs: Long = 0L,
    val pageHashes: List<String> = emptyList(),
) {
    val displayLocation: String
        get() {
            val base = relativePath.replace('\\', '/')
            return if (archiveNestingPath.isNotBlank()) {
                "CBZ Converter Path / $base ($archiveNestingPath)"
            } else {
                "CBZ Converter Path / $base"
            }
        }

    val pixelArea: Long
        get() = avgWidthPx.toLong() * avgHeightPx.toLong()

    val dimensionsLabel: String
        get() = if (avgWidthPx > 0 && avgHeightPx > 0) "${avgWidthPx}×${avgHeightPx}" else ""
}

data class DuplicateGroup(
    val id: String,
    val method: DuplicateMatchMethod,
    val reason: String,
    val items: List<ScannedCbzEntry>,
    val category: DuplicateCategory = method.category,
    val editionDifferenceSummary: String = "",
)

data class DuplicateDeleteSummary(
    val deletedCount: Int,
    val reclaimedBytes: Long,
    val failedCount: Int,
    val skippedReason: String = "",
)

enum class DuplicateManagerTab {
    DUPLICATES_IN_PATH,
    COMPARE_WITH_LIBRARY,
}

data class DuplicateScannerUiState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = false,
    val isDeleting: Boolean = false,
    val activeTab: DuplicateManagerTab = DuplicateManagerTab.DUPLICATES_IN_PATH,
    val rootDisplayName: String = "",
    val currentFolder: String = "",
    val currentStage: String = "",
    val currentFileName: String = "",
    val activeProcessJobId: String? = null,
    val scannedCount: Int = 0,
    val totalToScan: Int = 0,
    val reusedFromCacheCount: Int = 0,
    val groups: List<DuplicateGroup> = emptyList(),
    val selectedForDeletionIds: Set<String> = emptySet(),
    val manualKeepIds: Set<String> = emptySet(),
    val recommendations: Map<String, AutoSelectGroupRecommendation> = emptyMap(),
    val activeFilter: DuplicateMatchMethod? = null,
    val activeCategoryFilter: DuplicateCategory? = null,
    val previewGroup: DuplicateGroup? = null,
    val errorMessage: String? = null,
    val deleteSummary: DuplicateDeleteSummary? = null,
    val autoSelectStatusText: String = "",
    val autoSelectConfig: AutoSelectConfig = AutoSelectConfig(),
) {
    val isJobActiveInBackground: Boolean
        get() = (isScanning || isDeleting || !activeProcessJobId.isNullOrBlank()) && !isOpen

    val filteredGroups: List<DuplicateGroup>
        get() = groups.filter { g ->
            val matchesMethod = activeFilter == null || g.method == activeFilter
            val matchesCategory = activeCategoryFilter == null || g.category == activeCategoryFilter
            matchesMethod && matchesCategory
        }

    val confirmedGroupsCount: Int
        get() = groups.count { it.category == DuplicateCategory.CONFIRMED_DUPLICATE }

    val probableGroupsCount: Int
        get() = groups.count { it.category == DuplicateCategory.PROBABLE_DUPLICATE }

    val similarNameOnlyCount: Int
        get() = groups.count { it.category == DuplicateCategory.SIMILAR_FILENAME_ONLY }

    val differentEditionCount: Int
        get() = groups.count { it.category == DuplicateCategory.DIFFERENT_EDITION }
}

data class CasDuplicateHit(
    val fileName: String,
    val reason: String,
    val existingMatch: String? = null,
    val existingLocation: String = "",
    val isConfirmedContentMatch: Boolean = false,
)

/**
 * Weighted, explainable best-file selector for duplicate groups.
 * Never deletes any file — only generates KEEP/DELETE selection recommendations.
 */
object AutoSelectScorer {

    fun evaluateAll(
        groups: List<DuplicateGroup>,
        config: AutoSelectConfig = AutoSelectConfig(),
    ): Map<String, AutoSelectGroupRecommendation> =
        groups.associate { it.id to evaluateGroup(it, config) }

    fun evaluateGroup(
        group: DuplicateGroup,
        config: AutoSelectConfig = AutoSelectConfig(),
    ): AutoSelectGroupRecommendation {
        val items = group.items
        if (items.size < 2) {
            return AutoSelectGroupRecommendation(
                groupId = group.id,
                recommendedKeepId = null,
                proposedDeleteIds = emptySet(),
                confidence = AutoSelectConfidence.MANUAL_REVIEW,
                reason = "Not enough candidates to compare",
                scores = emptyMap(),
                requiresManualReview = true,
            )
        }

        // Only auto-select for confirmed duplicate groups. Never force a selection on
        // filename-only, probable-only, or different-edition groups.
        val isConfirmed = group.category == DuplicateCategory.CONFIRMED_DUPLICATE
        if (!isConfirmed && config.autoSkipUncertainGroups) {
            val scored = scoreCandidates(items, config, recommendedKeepId = null)
            return AutoSelectGroupRecommendation(
                groupId = group.id,
                recommendedKeepId = null,
                proposedDeleteIds = emptySet(),
                confidence = AutoSelectConfidence.MANUAL_REVIEW,
                reason = when (group.category) {
                    DuplicateCategory.SIMILAR_FILENAME_ONLY ->
                        "Filename match only — content is not confirmed duplicate. Review manually."
                    DuplicateCategory.DIFFERENT_EDITION ->
                        "Different edition, resolution, translation, or page sequence. Review manually."
                    DuplicateCategory.PROBABLE_DUPLICATE ->
                        "Probable similarity only — compare pages before deleting anything."
                    DuplicateCategory.CONFIRMED_DUPLICATE -> ""
                },
                scores = scored,
                requiresManualReview = true,
            )
        }

        val rawScores = scoreCandidates(items, config, recommendedKeepId = null)
        val ranked = items.sortedWith(
            compareByDescending<ScannedCbzEntry> { rawScores[it.id]?.totalScore ?: 0 }
                .thenByDescending { it.isReadable }
                .thenByDescending { it.pageCount }
                .thenByDescending { it.pixelArea }
                .thenByDescending { if (it.hasComicInfo) 1 else 0 }
                .thenBy(NaturalSortComparator) { it.relativePath },
        )
        val best = ranked.first()
        val runnerUp = ranked.getOrNull(1)
        val bestScore = rawScores[best.id]?.totalScore ?: 0
        val secondScore = rawScores[runnerUp?.id]?.totalScore ?: 0
        val margin = bestScore - secondScore

        // If the best candidate itself is unreadable/corrupt, mark manual review!
        if (!best.isReadable || best.pageCount <= 0) {
            return AutoSelectGroupRecommendation(
                groupId = group.id,
                recommendedKeepId = null,
                proposedDeleteIds = emptySet(),
                confidence = AutoSelectConfidence.MANUAL_REVIEW,
                reason = "No readable candidate found — manual review required.",
                scores = rawScores,
                requiresManualReview = true,
            )
        }

        val identicalHashes = items.map { it.sha256 }.filter { it.isNotBlank() }.toSet().size == 1 &&
            items.all { it.sha256.isNotBlank() }

        val confidence = when {
            margin >= 12 -> AutoSelectConfidence.HIGH
            margin >= 4 -> AutoSelectConfidence.MEDIUM
            identicalHashes && isConfirmed -> AutoSelectConfidence.HIGH
            isConfirmed -> AutoSelectConfidence.MEDIUM
            else -> AutoSelectConfidence.LOW
        }

        val bestReasons = rawScores[best.id]?.reasons.orEmpty()
        val keepReason = when {
            identicalHashes && margin == 0 ->
                "Identical SHA-256 copy; keeping canonical path (${best.parentFolderName})"
            bestReasons.isNotEmpty() ->
                "Recommended KEEP (${bestScore} pts): ${bestReasons.joinToString(", ")}"
            else ->
                "Recommended KEEP (${bestScore} pts)"
        }

        val finalScores = scoreCandidates(items, config, recommendedKeepId = best.id)
        val deleteIds = items.filter { it.id != best.id }.map { it.id }.toSet()

        return AutoSelectGroupRecommendation(
            groupId = group.id,
            recommendedKeepId = best.id,
            proposedDeleteIds = deleteIds,
            confidence = confidence,
            reason = keepReason,
            scores = finalScores,
            requiresManualReview = false,
        )
    }

    private fun scoreCandidates(
        items: List<ScannedCbzEntry>,
        config: AutoSelectConfig,
        recommendedKeepId: String?,
    ): Map<String, AutoSelectCandidateScore> {
        val maxPages = items.maxOfOrNull { it.pageCount }?.coerceAtLeast(1) ?: 1
        val maxArea = items.maxOfOrNull { it.pixelArea }?.coerceAtLeast(1L) ?: 1L
        val maxSize = items.maxOfOrNull { it.sizeBytes }?.coerceAtLeast(1L) ?: 1L

        return items.associate { item ->
            val reasons = mutableListOf<String>()

            // 1. Archive integrity & readability (0-30 pts)
            val integrity = when {
                item.isReadable && item.corruptPageCount == 0 && item.pageCount > 0 -> {
                    reasons.add("Readable archive")
                    30
                }
                item.isReadable && item.pageCount > 0 -> 18
                else -> 0
            }

            // 2. Complete page count & sequence (0-25 pts)
            val completeness = if (item.pageCount > 0) {
                val ratio = item.pageCount.toDouble() / maxPages.toDouble()
                val pts = (ratio * 25.0).toInt().coerceIn(0, 25)
                if (item.pageCount == maxPages && items.any { it.pageCount < maxPages }) {
                    reasons.add("Complete pages ($maxPages)")
                }
                pts
            } else {
                0
            }

            // 3. Resolution & visual quality (0-20 pts)
            val resMaxPts = if (config.preferHigherResolution) 20 else 10
            val resolution = if (item.pixelArea > 0L && maxArea > 0L) {
                val pts = ((item.pixelArea.toDouble() / maxArea.toDouble()) * resMaxPts).toInt().coerceIn(1, resMaxPts)
                if (item.pixelArea == maxArea && items.any { it.pixelArea in 1L until maxArea }) {
                    reasons.add("Highest resolution (${item.dimensionsLabel})")
                }
                pts
            } else {
                resMaxPts / 2
            }

            // 4. Image readability & corruption absence (0-15 pts)
            val readability = (15 - item.corruptPageCount * 5).coerceIn(0, 15)

            // 5. Metadata completeness incl. ComicInfo.xml (0-10 pts)
            val metaMax = if (config.preferCompleteMetadata) 10 else 5
            var metadata = 0
            if (item.hasComicInfo) {
                metadata += (metaMax * 0.5).toInt()
                reasons.add("Has ComicInfo.xml")
            }
            if (item.seriesName.isNotBlank()) metadata += 2
            if (item.chapterNumber.isNotBlank()) metadata += 2
            if (item.languageIso.isNotBlank()) metadata += 1
            metadata = metadata.coerceIn(0, metaMax)

            // 6. File size as secondary tie-breaker ONLY (0-5 pts — never sole criterion)
            val sizeScore = if (item.isReadable && maxSize > 0L) {
                ((item.sizeBytes.toDouble() / maxSize.toDouble()) * 5.0).toInt().coerceIn(0, 5)
            } else {
                0
            }

            val total = integrity + completeness + resolution + readability + metadata + sizeScore
            item.id to AutoSelectCandidateScore(
                entryId = item.id,
                totalScore = total,
                integrityScore = integrity,
                completenessScore = completeness,
                resolutionScore = resolution,
                readabilityScore = readability,
                metadataScore = metadata,
                sizeScore = sizeScore,
                reasons = reasons,
                isRecommendedKeep = item.id == recommendedKeepId,
            )
        }
    }
}

/**
 * Pure-Kotlin, JVM-testable duplicate detection, edition differentiation, and canonical boundary engine.
 */
object CbzDuplicateEngine {

    private val duplicateSuffixRegex = Regex(
        """(?:\s*\(\d+\)|\s*-\s*copy(?:\s*\d+)?|\s+copy(?:\s*\d+)?|_copy(?:\d+)?)+$""",
        RegexOption.IGNORE_CASE,
    )

    fun normalizeFileNameBase(fileName: String): String {
        val noExt = fileName.trim()
            .removeSuffix(".cbz")
            .removeSuffix(".CBZ")
            .substringBeforeLast('.')
        val stripped = noExt.replace(duplicateSuffixRegex, "").trim()
        return stripped
            .lowercase(Locale.ROOT)
            .replace(Regex("""[\s_\-]+"""), " ")
            .trim()
    }

    fun isCanonicalPathWithinRoot(rootDir: File, candidate: File): Boolean {
        return try {
            val rootCanonical = rootDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            val candCanonical = candidate.canonicalPath
            candCanonical.startsWith(rootCanonical) || candCanonical == rootDir.canonicalPath
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafUriWithinTree(rootTreeUriString: String, docUriString: String): Boolean {
        if (rootTreeUriString.isBlank() || docUriString.isBlank()) return false
        return try {
            val rootPrefix = rootTreeUriString.substringBefore("/document/").trimEnd('/')
            docUriString.startsWith(rootPrefix) &&
                !docUriString.contains("..") &&
                !docUriString.contains("%2e%2e", ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    fun computeDHashFromLuminance9x8(luminance9x8: IntArray): Long {
        if (luminance9x8.size < 72) return 0L
        var hash = 0L
        var bit = 0
        for (row in 0 until 8) {
            val rowOffset = row * 9
            for (col in 0 until 8) {
                val left = luminance9x8[rowOffset + col]
                val right = luminance9x8[rowOffset + col + 1]
                if (left < right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun filenameSimilarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val dist = levenshteinDistance(a, b)
        val maxLen = maxOf(a.length, b.length)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    private fun describeEditionDifference(items: List<ScannedCbzEntry>): String {
        val diffs = mutableListOf<String>()
        val counts = items.map { it.pageCount }.filter { it > 0 }.toSet()
        if (counts.size > 1) diffs.add("page count (${counts.sorted().joinToString("/")})")
        val dims = items.map { it.dimensionsLabel }.filter { it.isNotBlank() }.toSet()
        if (dims.size > 1) diffs.add("resolution (${dims.joinToString(" vs ")})")
        val langs = items.map { it.languageIso.uppercase(Locale.US) }.filter { it.isNotBlank() }.toSet()
        if (langs.size > 1) diffs.add("language (${langs.joinToString(" vs ")})")
        val digests = items.map { it.pageSequenceDigest }.filter { it.isNotBlank() }.toSet()
        if (digests.size > 1 && diffs.isEmpty()) diffs.add("different page content/sequence")
        return diffs.joinToString(", ")
    }

    private fun pageHashOverlapRatio(a: ScannedCbzEntry, b: ScannedCbzEntry): Double {
        if (a.pageHashes.isEmpty() || b.pageHashes.isEmpty()) return 0.0
        val setA = a.pageHashes.toSet()
        val setB = b.pageHashes.toSet()
        val intersection = setA.intersect(setB).size
        val denom = minOf(setA.size, setB.size).coerceAtLeast(1)
        return intersection.toDouble() / denom.toDouble()
    }

    /**
     * Groups scanned archives using all 6 detection methods while clearly separating:
     * - Confirmed duplicates (exact SHA-256 / exact page-hash sequence)
     * - Probable duplicates (perceptual cover dHash / strong partial page overlap)
     * - Different editions (different resolution, page count, translation, or sequence)
     * - Similar filenames only (NEVER treated as proof of duplicate content)
     */
    fun detectGroups(
        entries: List<ScannedCbzEntry>,
        config: AutoSelectConfig = AutoSelectConfig(),
    ): List<DuplicateGroup> {
        if (entries.size < 2) return emptyList()
        val result = mutableListOf<DuplicateGroup>()
        val exactContentGroupKeys = HashSet<String>()
        val confirmedPairKeys = HashSet<String>()

        fun pairKey(a: String, b: String): String = if (a < b) "$a||$b" else "$b||$a"

        // 1. Confirmed: Exact File Content (size + SHA-256)
        entries.filter { it.sha256.isNotBlank() }
            .groupBy { "${it.sizeBytes}|${it.sha256}" }
            .filterValues { it.size >= 2 }
            .forEach { (key, list) ->
                exactContentGroupKeys.add(key)
                for (i in list.indices) for (j in i + 1 until list.size) {
                    confirmedPairKeys.add(pairKey(list[i].id, list[j].id))
                }
                result.add(
                    DuplicateGroup(
                        id = "exact_content_${key.hashCode()}",
                        method = DuplicateMatchMethod.EXACT_CONTENT,
                        reason = "Confirmed identical file size (${formatBytes(list.first().sizeBytes)}) and SHA-256",
                        items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                        category = DuplicateCategory.CONFIRMED_DUPLICATE,
                    ),
                )
            }

        // 2. Confirmed: Matching Page Content & Sequence (page count + normalized page SHA-256 order)
        entries.filter { it.pageCount > 0 && it.pageSequenceDigest.isNotBlank() }
            .groupBy { "${it.pageCount}|${it.pageSequenceDigest}" }
            .filterValues { it.size >= 2 }
            .forEach { (key, list) ->
                val sameExact = list.all { "${it.sizeBytes}|${it.sha256}" in exactContentGroupKeys } &&
                    list.map { it.sha256 }.toSet().size == 1
                if (!sameExact) {
                    for (i in list.indices) for (j in i + 1 until list.size) {
                        confirmedPairKeys.add(pairKey(list[i].id, list[j].id))
                    }
                    result.add(
                        DuplicateGroup(
                            id = "page_content_${key.hashCode()}",
                            method = DuplicateMatchMethod.PAGE_CONTENT,
                            reason = "Confirmed: all ${list.first().pageCount} page image hash(es) match in natural order",
                            items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                            category = DuplicateCategory.CONFIRMED_DUPLICATE,
                        ),
                    )
                }
            }

        // 3. Exact Filename Pattern (NEVER proof of duplicate content! Classify DIFFERENT_EDITION if content differs!)
        entries.groupBy { normalizeFileNameBase(it.displayName) }
            .filter { (base, list) -> base.isNotEmpty() && list.size >= 2 }
            .forEach { (base, list) ->
                val allConfirmedSame = list.zipWithNext().all { (a, b) -> pairKey(a.id, b.id) in confirmedPairKeys }
                if (!allConfirmedSame) {
                    val diffSummary = describeEditionDifference(list)
                    if (diffSummary.isNotBlank()) {
                        result.add(
                            DuplicateGroup(
                                id = "edition_name_${base.hashCode()}",
                                method = DuplicateMatchMethod.DIFFERENT_EDITION,
                                reason = "Same name \"$base\", but different content: $diffSummary",
                                items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                                category = DuplicateCategory.DIFFERENT_EDITION,
                                editionDifferenceSummary = diffSummary,
                            ),
                        )
                    } else {
                        result.add(
                            DuplicateGroup(
                                id = "exact_name_${base.hashCode()}",
                                method = DuplicateMatchMethod.EXACT_FILENAME,
                                reason = "Same normalized filename \"$base\" — filename alone does not prove duplicate content",
                                items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                                category = DuplicateCategory.SIMILAR_FILENAME_ONLY,
                            ),
                        )
                    }
                }
            }

        // 4. Visual Similarity / Partial Page Overlap (probable duplicate OR different edition!)
        val visualVisited = HashSet<String>()
        for (i in entries.indices) {
            val a = entries[i]
            if (a.id in visualVisited) continue
            val matches = mutableListOf(a)
            for (j in i + 1 until entries.size) {
                val b = entries[j]
                if (b.id in visualVisited) continue
                if (pairKey(a.id, b.id) in confirmedPairKeys) continue
                val dHashMatch = a.coverDHash != null && b.coverDHash != null &&
                    hammingDistance(a.coverDHash, b.coverDHash) <= 6
                val pageOverlap = pageHashOverlapRatio(a, b) >= 0.70
                if (dHashMatch || pageOverlap) {
                    matches.add(b)
                }
            }
            if (matches.size >= 2) {
                matches.forEach { visualVisited.add(it.id) }
                val diffSummary = describeEditionDifference(matches)
                val isDifferentResOrTranslation = diffSummary.contains("resolution") ||
                    diffSummary.contains("language") ||
                    diffSummary.contains("page count")
                if (isDifferentResOrTranslation) {
                    result.add(
                        DuplicateGroup(
                            id = "edition_vis_${a.id.hashCode()}",
                            method = DuplicateMatchMethod.DIFFERENT_EDITION,
                            reason = "Similar visuals, but different edition: $diffSummary",
                            items = matches.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                            category = DuplicateCategory.DIFFERENT_EDITION,
                            editionDifferenceSummary = diffSummary,
                        ),
                    )
                } else {
                    result.add(
                        DuplicateGroup(
                            id = "visual_${a.id.hashCode()}",
                            method = DuplicateMatchMethod.VISUAL_SIMILARITY,
                            reason = "Probable duplicate (perceptual similarity / overlapping pages — review before deleting)",
                            items = matches.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                            category = DuplicateCategory.PROBABLE_DUPLICATE,
                        ),
                    )
                }
            }
        }

        // 5. Similar Filename (normalized Levenshtein >= threshold — filename only!)
        val nameVisited = HashSet<String>()
        val normalizedList = entries.map { it to normalizeFileNameBase(it.displayName) }
        for (i in normalizedList.indices) {
            val (a, baseA) = normalizedList[i]
            if (baseA.length < 4 || a.id in nameVisited) continue
            val cluster = mutableListOf(a)
            for (j in i + 1 until normalizedList.size) {
                val (b, baseB) = normalizedList[j]
                if (baseB.length < 4 || baseA == baseB || b.id in nameVisited) continue
                val sim = filenameSimilarity(baseA, baseB)
                if (sim >= config.filenameSimilarityThreshold && abs(baseA.length - baseB.length) <= 6) {
                    cluster.add(b)
                }
            }
            if (cluster.size >= 2) {
                cluster.forEach { nameVisited.add(it.id) }
                result.add(
                    DuplicateGroup(
                        id = "sim_name_${a.id.hashCode()}",
                        method = DuplicateMatchMethod.SIMILAR_FILENAME,
                        reason = "Similar manga/volume/chapter naming only — never proof of duplicate content",
                        items = cluster.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                        category = DuplicateCategory.SIMILAR_FILENAME_ONLY,
                    ),
                )
            }
        }

        return result.sortedWith(
            compareBy<DuplicateGroup> { it.category.ordinal }
                .thenBy { it.method.ordinal },
        )
    }

    /**
     * Checks a CAS selection for both confirmed content duplicates (SHA-256) and filename-pattern
     * duplicates within the selection and against existing CBZ files in CBZ Converter Path.
     * Never discards or deletes any file.
     */
    fun checkCasSelectionDuplicates(
        selectedNames: List<String>,
        existingConverterNames: List<String>,
        selectedEntries: List<ScannedCbzEntry> = emptyList(),
        existingEntries: List<ScannedCbzEntry> = emptyList(),
    ): List<CasDuplicateHit> {
        val hits = mutableListOf<CasDuplicateHit>()
        val seenKeys = HashSet<String>()
        val selectedSourceUris = selectedEntries
            .map { it.docUriString }
            .filter { it.isNotBlank() }
            .toSet()

        // Confirmed content matches via SHA-256 if entry fingerprints are provided.
        // Exclude selected source documents so they cannot mask a real external match.
        if (selectedEntries.isNotEmpty()) {
            val seenSelectionHash = mutableMapOf<String, ScannedCbzEntry>()
            val existingByHash = existingEntries
                .filter { it.sha256.isNotBlank() && it.docUriString !in selectedSourceUris }
                .associateBy { it.sha256 }
            selectedEntries.forEach { sel ->
                if (sel.sha256.isNotBlank()) {
                    val dupSel = seenSelectionHash[sel.sha256]
                    if (dupSel != null) {
                        if (seenKeys.add("sel_hash_${sel.displayName}_${dupSel.displayName}")) {
                            hits.add(
                                CasDuplicateHit(
                                    fileName = sel.displayName,
                                    reason = "Confirmed identical SHA-256 content in selected items",
                                    existingMatch = dupSel.displayName,
                                    existingLocation = dupSel.displayLocation,
                                    isConfirmedContentMatch = true,
                                ),
                            )
                        }
                    } else {
                        seenSelectionHash[sel.sha256] = sel
                    }
                    val existing = existingByHash[sel.sha256]
                    if (existing != null && existing.docUriString != sel.docUriString) {
                        if (seenKeys.add("ext_hash_${sel.displayName}_${existing.relativePath}")) {
                            hits.add(
                                CasDuplicateHit(
                                    fileName = sel.displayName,
                                    reason = "Confirmed duplicate content already in CBZ Converter Path",
                                    existingMatch = existing.displayName,
                                    existingLocation = existing.displayLocation,
                                    isConfirmedContentMatch = true,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // The destination root may also be the source root. Exclude the exact selected
        // documents from the destination candidates so a file is never reported as a
        // duplicate of itself when creating a series in-place.
        val destinationNamesForComparison = if (selectedSourceUris.isNotEmpty() && existingEntries.isNotEmpty()) {
            existingEntries
                .filterNot { it.docUriString in selectedSourceUris }
                .map { it.displayName }
        } else {
            existingConverterNames
        }

        // Potential filename-pattern matches (existing behavior preserved)
        val seenInSelection = mutableMapOf<String, String>()
        val existingNormalized = destinationNamesForComparison.associateBy { normalizeFileNameBase(it) }
        selectedNames.forEach { rawName ->
            val norm = normalizeFileNameBase(rawName)
            if (norm.isEmpty()) return@forEach
            val dupInSelection = seenInSelection[norm]
            if (dupInSelection != null) {
                if (seenKeys.add("sel_name_${rawName}_$dupInSelection")) {
                    hits.add(
                        CasDuplicateHit(
                            fileName = rawName,
                            reason = "Similar filename pattern inside selected items",
                            existingMatch = dupInSelection,
                            isConfirmedContentMatch = false,
                        ),
                    )
                }
            } else {
                seenInSelection[norm] = rawName
            }

            val existingMatch = existingNormalized[norm]
            if (existingMatch != null) {
                val confirmedAlready = hits.any {
                    it.isConfirmedContentMatch &&
                        it.fileName.equals(rawName, ignoreCase = true) &&
                        it.existingMatch?.equals(existingMatch, ignoreCase = true) == true
                }
                if (!confirmedAlready && seenKeys.add("ext_name_${rawName}_$existingMatch")) {
                    hits.add(
                        CasDuplicateHit(
                            fileName = rawName,
                            reason = "Potential filename match in CBZ Converter Path",
                            existingMatch = existingMatch,
                            existingLocation = "CBZ Converter Path / $existingMatch",
                            isConfirmedContentMatch = false,
                        ),
                    )
                }
            }
        }
        return hits
    }

    fun formatBytes(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }
}

/**
 * Unified Duplicate Manager Coordinator backed by GlobalProcessCenter (DUPLICATE_MANAGER_SCAN).
 * Continues scanning in background when the user navigates away / minimizes the dialog.
 */
class CbzDuplicateScannerCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val processCenter: GlobalProcessCenter? = null,
    private val onCompletedRefresh: () -> Unit = {},
) {
    private val _state = MutableStateFlow(DuplicateScannerUiState())
    val state: StateFlow<DuplicateScannerUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var deleteJob: Job? = null
    private var lastScannedEntries: Map<String, ScannedCbzEntry> = emptyMap()
    private val fingerprintCache = ConcurrentHashMap<String, ScannedCbzEntry>()
    private var lastRootUri: String = ""

    @Volatile
    private var activeProcessJobId: String? = null

    fun reopen() {
        _state.update { it.copy(isOpen = true) }
    }

    /** Opens Duplicate Manager without starting a scan; each mode is activated explicitly by the user. */
    fun open(initialTab: DuplicateManagerTab = DuplicateManagerTab.DUPLICATES_IN_PATH) {
        val current = _state.value
        if (current.isScanning || current.isDeleting || !current.activeProcessJobId.isNullOrBlank()) {
            _state.update { it.copy(isOpen = true, activeTab = initialTab) }
            return
        }
        if (current.groups.isEmpty() && restoreWaitingWorkflow(isOpen = true)) {
            selectTab(initialTab)
            return
        }
        _state.update {
            it.copy(
                isOpen = true,
                activeTab = initialTab,
                currentStage = it.currentStage.takeIf { stage -> stage == "Completed" }.orEmpty(),
                errorMessage = null,
            )
        }
    }

    fun restoreWaitingWorkflowOnStartup() {
        restoreWaitingWorkflow(isOpen = false)
    }

    private fun restoreWaitingWorkflow(isOpen: Boolean): Boolean {
        val waitingJob = processCenter?.uiState?.value?.jobs?.firstOrNull { job ->
            job.type == ProcessJobType.DUPLICATE_MANAGER_SCAN &&
                job.status == ProcessJobStatus.WAITING_FOR_USER &&
                runCatching { JSONObject(job.checkpointJson).optString("kind") == "duplicate_manager" }.getOrDefault(false)
        } ?: return false
        return try {
            val json = JSONObject(waitingJob.checkpointJson)
            val config = AutoSelectConfig.decode(json.optString("autoSelectConfig"))
            val entriesJson = json.getJSONArray("entries")
            val entries = buildList {
                for (index in 0 until entriesJson.length()) {
                    val item = entriesJson.getJSONObject(index)
                    val pageHashesJson = item.optJSONArray("pageHashes") ?: JSONArray()
                    val pageHashes = buildList {
                        for (hashIndex in 0 until pageHashesJson.length()) {
                            add(pageHashesJson.optString(hashIndex))
                        }
                    }
                    val uri = item.optString("docUriString")
                    if (uri.isBlank()) continue
                    add(
                        ScannedCbzEntry(
                            id = item.optString("id"),
                            docUriString = uri,
                            displayName = item.optString("displayName"),
                            relativePath = item.optString("relativePath"),
                            sizeBytes = item.optLong("sizeBytes"),
                            sha256 = item.optString("sha256"),
                            pageCount = item.optInt("pageCount"),
                            pageSequenceDigest = item.optString("pageSequenceDigest"),
                            coverDHash = if (item.isNull("coverDHash")) null else item.optLong("coverDHash"),
                            fileFormat = item.optString("fileFormat"),
                            parentFolderName = item.optString("parentFolderName"),
                            archiveNestingPath = item.optString("archiveNestingPath"),
                            avgWidthPx = item.optInt("avgWidthPx"),
                            avgHeightPx = item.optInt("avgHeightPx"),
                            hasComicInfo = item.optBoolean("hasComicInfo"),
                            isReadable = item.optBoolean("isReadable"),
                            corruptPageCount = item.optInt("corruptPageCount"),
                            seriesName = item.optString("seriesName"),
                            chapterNumber = item.optString("chapterNumber"),
                            languageIso = item.optString("languageIso"),
                            lastModifiedMs = item.optLong("lastModifiedMs"),
                            pageHashes = pageHashes,
                        ),
                    )
                }
            }
            if (entries.isEmpty()) return false
            lastRootUri = json.optString("rootTreeUri")
            lastScannedEntries = entries.associateBy { it.id }
            val groups = CbzDuplicateEngine.detectGroups(entries, config)
            val recommendations = AutoSelectScorer.evaluateAll(groups, config)
            val selected = buildSet {
                val ids = json.optJSONArray("selectedForDeletionIds") ?: JSONArray()
                for (index in 0 until ids.length()) add(ids.optString(index))
            }.filter { id -> entries.any { it.id == id } }.toSet()
            val kept = buildSet {
                val ids = json.optJSONArray("manualKeepIds") ?: JSONArray()
                for (index in 0 until ids.length()) add(ids.optString(index))
            }.filter { id -> entries.any { it.id == id } }.toSet()
            _state.value = DuplicateScannerUiState(
                isOpen = isOpen,
                activeTab = DuplicateManagerTab.entries.firstOrNull { it.name == json.optString("activeTab") }
                    ?: DuplicateManagerTab.DUPLICATES_IN_PATH,
                rootDisplayName = json.optString("rootDisplayName"),
                activeProcessJobId = waitingJob.jobId,
                scannedCount = entries.size,
                totalToScan = entries.size,
                groups = groups,
                selectedForDeletionIds = selected,
                manualKeepIds = kept,
                recommendations = recommendations,
                activeFilter = DuplicateMatchMethod.entries.firstOrNull { it.name == json.optString("activeFilter") },
                activeCategoryFilter = DuplicateCategory.entries.firstOrNull { it.name == json.optString("activeCategoryFilter") },
                autoSelectStatusText = json.optString("autoSelectStatusText"),
                autoSelectConfig = config,
                currentStage = "Review duplicate groups",
            )
            activeProcessJobId = waitingJob.jobId
            processCenter.registerWorkflowContinueHandler(waitingJob.jobId) {
                _state.update { it.copy(isOpen = true) }
            }
            processCenter.registerCancelCallback(waitingJob.jobId) {
                _state.update { it.copy(activeProcessJobId = null, isOpen = false) }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildWorkflowCheckpoint(state: DuplicateScannerUiState): String =
        JSONObject().apply {
            put("kind", "duplicate_manager")
            put("version", 1)
            put("rootTreeUri", lastRootUri)
            put("rootDisplayName", state.rootDisplayName)
            put("autoSelectConfig", state.autoSelectConfig.encode())
            put("activeTab", state.activeTab.name)
            put("activeFilter", state.activeFilter?.name.orEmpty())
            put("activeCategoryFilter", state.activeCategoryFilter?.name.orEmpty())
            put("autoSelectStatusText", state.autoSelectStatusText)
            put("selectedForDeletionIds", JSONArray().apply { state.selectedForDeletionIds.forEach(::put) })
            put("manualKeepIds", JSONArray().apply { state.manualKeepIds.forEach(::put) })
            put("entries", JSONArray().apply {
                lastScannedEntries.values.forEach { entry ->
                    put(
                        JSONObject().apply {
                            put("id", entry.id)
                            put("docUriString", entry.docUriString)
                            put("displayName", entry.displayName)
                            put("relativePath", entry.relativePath)
                            put("sizeBytes", entry.sizeBytes)
                            put("sha256", entry.sha256)
                            put("pageCount", entry.pageCount)
                            put("pageSequenceDigest", entry.pageSequenceDigest)
                            if (entry.coverDHash == null) put("coverDHash", JSONObject.NULL) else put("coverDHash", entry.coverDHash)
                            put("fileFormat", entry.fileFormat)
                            put("parentFolderName", entry.parentFolderName)
                            put("archiveNestingPath", entry.archiveNestingPath)
                            put("avgWidthPx", entry.avgWidthPx)
                            put("avgHeightPx", entry.avgHeightPx)
                            put("hasComicInfo", entry.hasComicInfo)
                            put("isReadable", entry.isReadable)
                            put("corruptPageCount", entry.corruptPageCount)
                            put("seriesName", entry.seriesName)
                            put("chapterNumber", entry.chapterNumber)
                            put("languageIso", entry.languageIso)
                            put("lastModifiedMs", entry.lastModifiedMs)
                            put("pageHashes", JSONArray().apply { entry.pageHashes.forEach(::put) })
                        },
                    )
                }
            })
        }.toString()

    private fun persistReviewCheckpoint() {
        val snapshot = _state.value
        val jobId = snapshot.activeProcessJobId ?: return
        val checkpoint = runCatching { buildWorkflowCheckpoint(snapshot) }.getOrNull() ?: return
        scope.launch(Dispatchers.IO) {
            val status = processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == jobId }?.status
            if (status == ProcessJobStatus.WAITING_FOR_USER) {
                processCenter?.updateProgress(
                    jobId = jobId,
                    checkpointJson = checkpoint,
                )
            }
        }
    }

    fun selectTab(tab: DuplicateManagerTab) {
        _state.update { it.copy(activeTab = tab) }
        persistReviewCheckpoint()
    }

    fun openAndScan(
        initialTab: DuplicateManagerTab = DuplicateManagerTab.DUPLICATES_IN_PATH,
        forceRescan: Boolean = false,
    ) {
        val cur = _state.value
        val activeWorkflowJob = cur.activeProcessJobId?.let { id ->
            processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == id && it.status.isActive }
        }
        if (cur.isScanning || cur.isDeleting || activeWorkflowJob != null) {
            _state.update { it.copy(isOpen = true, activeTab = initialTab) }
            return
        }
        if (!forceRescan && cur.activeProcessJobId != null && cur.groups.isNotEmpty()) {
            _state.update { it.copy(isOpen = true, activeTab = initialTab) }
            return
        }
        if (!forceRescan && cur.groups.isEmpty() && restoreWaitingWorkflow(isOpen = true)) return
        if (!forceRescan && (cur.isScanning || cur.isDeleting)) {
            _state.update { it.copy(isOpen = true, activeTab = initialTab) }
            return
        }
        scanJob?.cancel()
        if (forceRescan) {
            fingerprintCache.clear()
        }
        _state.update {
            DuplicateScannerUiState(
                isOpen = true,
                isScanning = true,
                activeTab = initialTab,
                currentStage = "Preparing scan…",
                autoSelectConfig = it.autoSelectConfig,
            )
        }
        scanJob = scope.launch {
            val settings = repository.settings.first()
            val converterUriStr = settings.converterOutputUri.trim()
            val autoConfig = AutoSelectConfig.decode(settings.duplicateAutoSelectConfigEncoded)
            if (converterUriStr.isBlank() || !SafLibrarySaver.hasValidTreePermission(context, converterUriStr)) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = "CBZ Converter Path is not configured or lacks permission.",
                    )
                }
                return@launch
            }
            lastRootUri = converterUriStr
            val displayName = SafLibrarySaver.formatTreeDisplayName(context, converterUriStr)
            _state.update {
                it.copy(
                    rootDisplayName = displayName,
                    autoSelectConfig = autoConfig,
                    currentStage = "Discovering files in $displayName…",
                )
            }

            val pcJob = processCenter?.startJobOrNull(
                JobSubmissionRequest(
                    type = ProcessJobType.DUPLICATE_MANAGER_SCAN,
                    displayName = "Duplicate Manager Scan",
                    sourceLocation = displayName,
                    destinationLocation = displayName,
                    totalItems = 0,
                    supportsPause = true,
                    isDestructive = false,
                    dedupeKey = "dup_manager_scan_${converterUriStr.hashCode()}",
                    resourceKeys = setOf(converterUriStr),
                    lockMode = JobLockMode.READ,
                    priority = JobPriority.LOW,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            if (processCenter != null && pcJob == null) {
                _state.update { it.copy(isScanning = false, errorMessage = "Process Center could not start Duplicate Manager scan.") }
                return@launch
            }
            pcJob?.let { job ->
                processCenter?.defineWorkflow(
                    jobId = job.jobId,
                    steps = listOf(
                        com.example.process.ProcessWorkflowStepSpec("scan", "Scan and fingerprint CBZ files"),
                        com.example.process.ProcessWorkflowStepSpec("select", "Review duplicate groups and KEEP/DELETE selection", requiresUserAction = true),
                        com.example.process.ProcessWorkflowStepSpec("delete", "Revalidate and delete selected duplicates"),
                        com.example.process.ProcessWorkflowStepSpec("report", "Deletion report"),
                    ),
                )
            }
            activeProcessJobId = pcJob?.jobId
            _state.update { it.copy(activeProcessJobId = pcJob?.jobId) }

            try {
                var reusedCount = 0
                val scanned = scanConverterPathRecursively(
                    rootTreeUriStr = converterUriStr,
                    onProgress = { done, total, folder, fileName ->
                        _state.update {
                            it.copy(
                                scannedCount = done,
                                totalToScan = total,
                                currentFolder = folder,
                                currentFileName = fileName,
                                currentStage = "Fingerprinting archives ($done/$total)",
                            )
                        }
                        pcJob?.let {
                            processCenter?.awaitIfPaused(it.jobId)
                            if (processCenter?.isCancelRequested(it.jobId) == true) {
                                throw CancellationException("Duplicate Manager scan cancelled")
                            }
                            processCenter?.updateProgress(
                                jobId = it.jobId,
                                completedItems = done,
                                failedItems = 0,
                                totalItems = total,
                                currentStage = "Scanning $folder",
                                currentFile = fileName,
                            )
                        }
                    },
                    onCacheReused = { reusedCount++ },
                )
                lastScannedEntries = scanned.associateBy { it.id }
                _state.update { it.copy(currentStage = "Comparing hashes & editions…") }
                val groups = withContext(Dispatchers.Default) {
                    CbzDuplicateEngine.detectGroups(scanned, autoConfig)
                }
                val recs = withContext(Dispatchers.Default) {
                    AutoSelectScorer.evaluateAll(groups, autoConfig)
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        currentStage = "Completed",
                        currentFileName = "",
                        groups = groups,
                        recommendations = recs,
                        scannedCount = scanned.size,
                        totalToScan = scanned.size,
                        reusedFromCacheCount = reusedCount,
                    )
                }
                pcJob?.let { job ->
                    if (groups.isNotEmpty()) {
                        val checkpoint = buildWorkflowCheckpoint(_state.value.copy(activeProcessJobId = job.jobId))
                        val parked = processCenter?.waitForUser(
                            jobId = job.jobId,
                            completedStepKey = "scan",
                            waitingStepKey = "select",
                            stageLabel = "Review ${groups.size} duplicate group(s); choose KEEP/DELETE before executing",
                            checkpointJson = checkpoint,
                        ) == true
                        if (!parked) error("Could not persist Duplicate Manager review checkpoint")
                        processCenter?.registerWorkflowContinueHandler(job.jobId) {
                            _state.update { state -> state.copy(isOpen = true) }
                        }
                        processCenter?.registerCancelCallback(job.jobId) {
                            _state.update { state -> state.copy(activeProcessJobId = null, isOpen = false) }
                        }
                        _state.update { it.copy(activeProcessJobId = job.jobId) }
                    } else {
                        processCenter?.finishWorkflowStep(job.jobId, "scan")
                        processCenter?.finishWorkflowStep(job.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED, "No duplicate groups found")
                        processCenter?.finishWorkflowStep(job.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.finishWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.completeJob(
                            jobId = job.jobId,
                            finalStatus = ProcessJobStatus.COMPLETED,
                            completedItems = scanned.size,
                            totalItems = scanned.size,
                            summaryMessage = "Duplicate Manager: scanned ${scanned.size} files ($reusedCount cached), no duplicate groups found",
                        )
                        _state.update { it.copy(activeProcessJobId = null) }
                        _state.update { it.copy(activeProcessJobId = null) }
                    }
                }
            } catch (e: CancellationException) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(it.jobId, "scan", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = ProcessJobStatus.CANCELLED,
                        summaryMessage = "Duplicate Manager scan cancelled",
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        currentStage = "Cancelled",
                        activeProcessJobId = null,
                    )
                }
                throw e
            } catch (e: Throwable) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = ProcessJobStatus.FAILED,
                        summaryMessage = "Duplicate Manager scan failed: ${e.message}",
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = e.message ?: "Scan error",
                        activeProcessJobId = null,
                    )
                }
            } finally {
                activeProcessJobId = null
            }
        }
    }

    /**
     * Minimizes the UI WITHOUT cancelling any active background scan or delete job.
     * The scan continues inside GlobalProcessCenter and the user can return at any time.
     */
    fun dismiss() {
        val running = _state.value.isScanning || _state.value.isDeleting
        if (running) {
            _state.update { it.copy(isOpen = false, previewGroup = null) }
        } else {
            _state.update { it.copy(isOpen = false, previewGroup = null) }
        }
    }

    fun cancelActiveScan() {
        val jobId = activeProcessJobId
        if (!jobId.isNullOrBlank() && processCenter != null) {
            processCenter.requestCancel(jobId)
        } else {
            scanJob?.cancel()
        }
    }

    fun setFilter(method: DuplicateMatchMethod?) {
        _state.update { it.copy(activeFilter = method) }
        persistReviewCheckpoint()
    }

    fun setCategoryFilter(category: DuplicateCategory?) {
        _state.update { it.copy(activeCategoryFilter = category) }
        persistReviewCheckpoint()
    }

    fun openPreview(group: DuplicateGroup) {
        _state.update { it.copy(previewGroup = group) }
    }

    fun dismissPreview() {
        _state.update { it.copy(previewGroup = null) }
    }

    /**
     * Applies explainable best-file scoring recommendations across confirmed duplicate groups.
     * Leaves ambiguous/filename-only/different-edition groups for manual review.
     * NEVER deletes any file!
     */
    fun runAutoSelect() {
        _state.update { cur ->
            val recs = AutoSelectScorer.evaluateAll(cur.groups, cur.autoSelectConfig)
            val newDeleteIds = LinkedHashSet<String>()
            val newKeepIds = LinkedHashSet<String>()
            var autoSelectedGroups = 0
            var manualReviewGroups = 0
            recs.values.forEach { rec ->
                if (rec.requiresManualReview || rec.recommendedKeepId == null) {
                    manualReviewGroups++
                } else {
                    autoSelectedGroups++
                    newKeepIds.add(rec.recommendedKeepId)
                    newDeleteIds.addAll(rec.proposedDeleteIds)
                }
            }
            cur.copy(
                recommendations = recs,
                selectedForDeletionIds = newDeleteIds,
                manualKeepIds = newKeepIds,
                autoSelectStatusText = "Auto-selected $autoSelectedGroups confirmed group(s); $manualReviewGroups left for manual review. Nothing was deleted.",
            )
        }
        persistReviewCheckpoint()
    }

    fun clearSelection() {
        _state.update {
            it.copy(
                selectedForDeletionIds = emptySet(),
                manualKeepIds = emptySet(),
                autoSelectStatusText = "",
            )
        }
        persistReviewCheckpoint()
    }

    /**
     * Marks a specific item as KEEP inside a group, removing it from delete selection
     * (never deletes anything).
     */
    fun keepOnlyInGroup(keepEntryId: String, group: DuplicateGroup) {
        _state.update { cur ->
            val otherIds = group.items.map { it.id }.filter { it != keepEntryId }.toSet()
            val updatedKeep = (cur.manualKeepIds - otherIds) + keepEntryId
            val updatedDelete = if (group.category == DuplicateCategory.CONFIRMED_DUPLICATE) {
                (cur.selectedForDeletionIds - keepEntryId) + otherIds
            } else {
                cur.selectedForDeletionIds - keepEntryId
            }
            cur.copy(
                manualKeepIds = updatedKeep,
                selectedForDeletionIds = updatedDelete,
            )
        }
        persistReviewCheckpoint()
    }

    fun toggleDeleteSelection(entryId: String, group: DuplicateGroup) {
        _state.update { cur ->
            val currentSet = cur.selectedForDeletionIds
            if (entryId in currentSet) {
                cur.copy(
                    selectedForDeletionIds = currentSet - entryId,
                    manualKeepIds = cur.manualKeepIds + entryId,
                )
            } else {
                // Safety guard: never allow selecting every copy in a duplicate group!
                val selectedInGroup = group.items.count { it.id in currentSet }
                if (selectedInGroup >= group.items.size - 1) {
                    cur
                } else {
                    cur.copy(
                        selectedForDeletionIds = currentSet + entryId,
                        manualKeepIds = cur.manualKeepIds - entryId,
                    )
                }
            }
        }
        persistReviewCheckpoint()
    }

    fun clearDeleteSummary() {
        _state.update { it.copy(deleteSummary = null) }
    }

    fun deleteSelectedDuplicates() {
        val cur = _state.value
        val toDeleteIds = cur.selectedForDeletionIds
        if (toDeleteIds.isEmpty() || lastRootUri.isBlank()) return
        val entriesToDelete = toDeleteIds.mapNotNull { lastScannedEntries[it] }
        if (entriesToDelete.isEmpty()) {
            _state.update { it.copy(errorMessage = "ไม่พบข้อมูลไฟล์ที่เลือก กรุณาสแกนใหม่") }
            return
        }

        _state.update { it.copy(isDeleting = true, currentStage = "Revalidating selected files…") }
        deleteJob = scope.launch(Dispatchers.IO) {
            var deleted = 0
            var reclaimed = 0L
            var failed = 0
            var cancelled = false
            val deletedIds = HashSet<String>()
            val existingJob = cur.activeProcessJobId?.let { id ->
                processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == id }
            }
            val resumed = existingJob?.status == ProcessJobStatus.WAITING_FOR_USER &&
                processCenter?.resumeWorkflowStep(
                    jobId = existingJob.jobId,
                    stepKey = "delete",
                    stageLabel = "Revalidating and deleting selected duplicates",
                    resourceKeys = entriesToDelete.map { it.docUriString }.toSet() + lastRootUri,
                    lockMode = JobLockMode.WRITE,
                    supportsPause = true,
                    isDestructive = true,
                ) == true
            if (processCenter != null && !resumed) {
                _state.update {
                    it.copy(
                        isDeleting = false,
                        currentStage = "Review",
                        errorMessage = "Process Center ไม่สามารถเริ่มขั้น Delete ได้ กรุณาลองใหม่",
                    )
                }
                return@launch
            }
            val pcJob = existingJob?.takeIf { resumed }
            if (pcJob != null) {
                processCenter?.registerCancelCallback(pcJob.jobId) { deleteJob?.cancel() }
                processCenter?.updateProgress(
                    jobId = pcJob.jobId,
                    completedItems = 0,
                    failedItems = 0,
                    totalItems = entriesToDelete.size,
                    currentStage = "Revalidating selected duplicates",
                )
            }

            try {
                withContext(Dispatchers.IO) {
                    for (id in toDeleteIds) {
                        if (pcJob != null) {
                            processCenter?.awaitIfPaused(pcJob.jobId)
                            if (processCenter?.isCancelRequested(pcJob.jobId) == true) {
                                cancelled = true
                                break
                            }
                        }
                        val entry = lastScannedEntries[id]
                        if (entry == null) {
                            failed++
                            continue
                        }
                        if (!CbzDuplicateEngine.isSafUriWithinTree(lastRootUri, entry.docUriString)) {
                            failed++
                            continue
                        }
                        val docUri = Uri.parse(entry.docUriString)
                        pcJob?.let {
                            processCenter?.updateProgress(
                                jobId = it.jobId,
                                completedItems = deleted,
                                failedItems = failed,
                                totalItems = entriesToDelete.size,
                                currentStage = "Revalidating duplicate content",
                                currentFile = entry.displayName,
                            )
                        }
                        val stillValid = try {
                            val tmp = File.createTempFile("dup_reval_", ".cbz", context.cacheDir)
                            try {
                                val copied = context.contentResolver.openInputStream(docUri)?.use { input ->
                                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                                    true
                                } ?: false
                                copied && tmp.length() == entry.sizeBytes &&
                                    ImageInspector.sha256Hex(tmp) == entry.sha256
                            } finally {
                                tmp.delete()
                            }
                        } catch (_: Throwable) {
                            false
                        }
                        if (!stillValid) {
                            failed++
                            pcJob?.let {
                                processCenter?.logEvent(
                                    jobId = it.jobId,
                                    severity = com.example.process.ProcessLogSeverity.WARNING,
                                    sourceRef = entry.relativePath,
                                    fileName = entry.displayName,
                                    description = "Skipped changed or unreadable duplicate: ${entry.displayName}",
                                    result = "Source no longer matches the scan fingerprint",
                                )
                            }
                            continue
                        }
                        val removed = try {
                            DocumentsContract.deleteDocument(context.contentResolver, docUri)
                        } catch (_: Throwable) {
                            false
                        }
                        if (removed) {
                            deleted++
                            reclaimed += entry.sizeBytes
                            deletedIds.add(id)
                            fingerprintCache.entries.removeIf { it.value.id == id }
                            pcJob?.let {
                                processCenter?.logEvent(
                                    jobId = it.jobId,
                                    severity = com.example.process.ProcessLogSeverity.SUCCESS,
                                    sourceRef = entry.relativePath,
                                    fileName = entry.displayName,
                                    description = "Deleted verified duplicate: ${entry.displayName}",
                                    result = "SHA-256 fingerprint matched the scanned file",
                                )
                            }
                        } else {
                            failed++
                        }
                    }
                }

                pcJob?.let { job ->
                    processCenter?.finishWorkflowStep(
                        job.jobId,
                        "delete",
                        when {
                            cancelled -> com.example.process.ProcessWorkflowStepStatus.SKIPPED
                            failed > 0 && deleted == 0 -> com.example.process.ProcessWorkflowStepStatus.FAILED
                            else -> com.example.process.ProcessWorkflowStepStatus.COMPLETED
                        },
                        description = "$deleted deleted, $failed failed",
                    )
                    if (cancelled) {
                        processCenter?.finishWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    } else {
                        processCenter?.updateWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.CURRENT)
                        processCenter?.finishWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.COMPLETED)
                    }
                    processCenter?.completeJob(
                        jobId = job.jobId,
                        finalStatus = when {
                            cancelled -> ProcessJobStatus.CANCELLED
                            failed > 0 && deleted == 0 -> ProcessJobStatus.FAILED
                            failed > 0 -> ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> ProcessJobStatus.COMPLETED
                        },
                        completedItems = deleted,
                        totalItems = entriesToDelete.size,
                        failedItems = failed,
                        summaryMessage = if (cancelled) {
                            "Duplicate Manager deletion cancelled after $deleted file(s)"
                        } else {
                            "Deleted $deleted duplicate(s), reclaimed ${CbzDuplicateEngine.formatBytes(reclaimed)}, failed $failed"
                        },
                    )
                }
            } catch (e: CancellationException) {
                pcJob?.let { job ->
                    processCenter?.finishWorkflowStep(job.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED, "Cancelled by user")
                    processCenter?.finishWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = job.jobId,
                        finalStatus = ProcessJobStatus.CANCELLED,
                        completedItems = deleted,
                        totalItems = entriesToDelete.size,
                        failedItems = failed,
                        summaryMessage = "Duplicate Manager deletion cancelled",
                    )
                }
                _state.update { it.copy(isDeleting = false, activeProcessJobId = null, currentStage = "Cancelled") }
                return@launch
            } catch (e: Throwable) {
                pcJob?.let { job ->
                    processCenter?.finishWorkflowStep(
                        job.jobId,
                        "delete",
                        com.example.process.ProcessWorkflowStepStatus.FAILED,
                        e.message ?: "Unexpected duplicate deletion error",
                    )
                    processCenter?.finishWorkflowStep(
                        job.jobId,
                        "report",
                        com.example.process.ProcessWorkflowStepStatus.COMPLETED,
                        description = "Report created with an unexpected deletion error",
                    )
                    processCenter?.completeJob(
                        jobId = job.jobId,
                        finalStatus = ProcessJobStatus.FAILED,
                        completedItems = deleted,
                        totalItems = entriesToDelete.size,
                        failedItems = failed + 1,
                        summaryMessage = "Duplicate Manager deletion failed unexpectedly",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update { it.copy(isDeleting = false, activeProcessJobId = null, errorMessage = e.message ?: "Deletion failed") }
                return@launch
            }

            _state.update {
                it.copy(
                    isDeleting = false,
                    activeProcessJobId = null,
                    currentStage = if (cancelled) "Cancelled" else "Completed",
                    selectedForDeletionIds = emptySet(),
                    manualKeepIds = it.manualKeepIds - deletedIds,
                    deleteSummary = DuplicateDeleteSummary(deleted, reclaimed, failed),
                )
            }
            if (deleted > 0) {
                onCompletedRefresh()
                openAndScan(forceRescan = false)
            }
        }
    }

    private suspend fun scanConverterPathRecursively(
        rootTreeUriStr: String,
        onProgress: suspend (done: Int, total: Int, folder: String, fileName: String) -> Unit,
        onCacheReused: () -> Unit,
    ): List<ScannedCbzEntry> = withContext(Dispatchers.IO) {
        val rootTreeUri = Uri.parse(rootTreeUriStr)
        val rootDocId = SafLibrarySaver.directoryDocumentId(rootTreeUri)
        val visited = HashSet<String>()
        data class Target(val uri: Uri, val name: String, val relPath: String, val size: Long, val lastMod: Long)
        val targets = mutableListOf<Target>()

        fun walk(docId: String, prefix: String) {
            if (!visited.add(docId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                    val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(childId, rel)
                    } else if (name.lowercase(Locale.US).endsWith(".cbz")) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                        if (CbzDuplicateEngine.isSafUriWithinTree(rootTreeUriStr, docUri.toString())) {
                            targets.add(Target(docUri, name, rel, size, lastMod))
                        }
                    }
                }
            }
        }

        walk(rootDocId, "")
        onProgress(0, targets.size, "CBZ Converter Path", "")

        val entries = mutableListOf<ScannedCbzEntry>()
        for ((idx, t) in targets.withIndex()) {
            coroutineContext.ensureActive()
            val folder = t.relPath.substringBeforeLast('/', "").ifBlank { "Root" }
            val cacheKey = "${t.uri}|${t.size}|${t.lastMod}"
            val cached = if (t.size > 0L && t.lastMod > 0L) fingerprintCache[cacheKey] else null
            if (cached != null) {
                entries.add(cached)
                onCacheReused()
                onProgress(idx + 1, targets.size, folder, t.name)
                continue
            }

            val tmp = File.createTempFile("cbz_dup_", ".cbz", context.cacheDir)
            try {
                val copied = context.contentResolver.openInputStream(t.uri)?.use { input ->
                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                    true
                } ?: false
                if (copied && tmp.length() > 0L) {
                    val fileHash = ImageInspector.sha256Hex(tmp)
                    val meta = inspectArchiveDetails(tmp)
                    val entry = ScannedCbzEntry(
                        id = t.uri.toString(),
                        docUriString = t.uri.toString(),
                        displayName = t.name,
                        relativePath = t.relPath,
                        sizeBytes = tmp.length(),
                        sha256 = fileHash,
                        pageCount = meta.pageCount,
                        pageSequenceDigest = meta.pageSequenceDigest,
                        coverDHash = meta.coverDHash,
                        fileFormat = t.name.substringAfterLast('.', "cbz").uppercase(Locale.US),
                        parentFolderName = folder.substringAfterLast('/').ifBlank { "Root" },
                        avgWidthPx = meta.avgWidthPx,
                        avgHeightPx = meta.avgHeightPx,
                        hasComicInfo = meta.hasComicInfo,
                        isReadable = meta.isReadable,
                        corruptPageCount = meta.corruptPageCount,
                        seriesName = meta.seriesName,
                        chapterNumber = meta.chapterNumber,
                        languageIso = meta.languageIso,
                        lastModifiedMs = t.lastMod,
                        pageHashes = meta.pageHashes,
                    )
                    entries.add(entry)
                    if (t.size > 0L && t.lastMod > 0L) {
                        fingerprintCache[cacheKey] = entry
                    }
                }
            } catch (_: Throwable) {
            } finally {
                tmp.delete()
            }
            onProgress(idx + 1, targets.size, folder, t.name)
        }
        entries
    }

    private data class ArchiveInspectionDetail(
        val pageCount: Int,
        val pageSequenceDigest: String,
        val coverDHash: Long?,
        val avgWidthPx: Int,
        val avgHeightPx: Int,
        val hasComicInfo: Boolean,
        val isReadable: Boolean,
        val corruptPageCount: Int,
        val seriesName: String,
        val chapterNumber: String,
        val languageIso: String,
        val pageHashes: List<String>,
    )

    private fun inspectArchiveDetails(file: File): ArchiveInspectionDetail {
        val pageHashes = mutableListOf<Pair<String, String>>()
        var coverDHash: Long? = null
        var widthSum = 0L
        var heightSum = 0L
        var dimSamples = 0
        var corruptPages = 0
        var hasComicInfo = false
        var seriesName = ""
        var chapterNumber = ""
        var languageIso = ""

        try {
            ZipInputStream(BufferedInputStream(file.inputStream())).use { zis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    if (entry.isDirectory || !ZipSafety.isSafeEntryPath(name)) {
                        zis.closeEntry()
                        continue
                    }
                    val leaf = name.replace('\\', '/').substringAfterLast('/')
                    if (leaf.equals("ComicInfo.xml", ignoreCase = true)) {
                        hasComicInfo = true
                        val xmlOut = ByteArrayOutputStream()
                        while (xmlOut.size() < 512 * 1024) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            xmlOut.write(buf, 0, n)
                        }
                        try {
                            val info = ComicInfoXmlBuilder.parseXml(xmlOut.toByteArray())
                            if (info != null) {
                                seriesName = info.series
                                chapterNumber = info.number
                                languageIso = info.languageIso
                            }
                        } catch (_: Throwable) {
                        }
                        zis.closeEntry()
                        continue
                    }
                    if (!RecursiveArchiveScanner.isIgnoredMetadataFile(name) &&
                        ImageInspector.isSupportedImageExtension(name)
                    ) {
                        val md = MessageDigest.getInstance("SHA-256")
                        val headerBuf = ByteArrayOutputStream()
                        val coverOut = if (coverDHash == null) ByteArrayOutputStream() else null
                        var byteCount = 0L
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            byteCount += n
                            md.update(buf, 0, n)
                            if (headerBuf.size() < 64 * 1024) {
                                val take = minOf(n, 64 * 1024 - headerBuf.size())
                                headerBuf.write(buf, 0, take)
                            }
                            if (coverOut != null && coverOut.size() < 4 * 1024 * 1024) {
                                coverOut.write(buf, 0, n)
                            }
                        }
                        if (byteCount == 0L) {
                            corruptPages++
                        } else {
                            val hBytes = headerBuf.toByteArray()
                            val detected = ImageInspector.detectType(hBytes)
                            if (!detected.isValidImage) {
                                corruptPages++
                            } else {
                                val dims = ImageInspector.parseDimensions(hBytes, detected)
                                if (dims != null) {
                                    widthSum += dims.first
                                    heightSum += dims.second
                                    dimSamples++
                                }
                                val hex = md.digest().joinToString("") { "%02x".format(Locale.US, it) }
                                pageHashes.add(name to hex)
                                if (coverDHash == null && coverOut != null) {
                                    coverDHash = computeBitmapDHash(coverOut.toByteArray())
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (_: Throwable) {
            return ArchiveInspectionDetail(0, "", null, 0, 0, hasComicInfo, false, corruptPages + 1, seriesName, chapterNumber, languageIso, emptyList())
        }

        if (pageHashes.isEmpty()) {
            return ArchiveInspectionDetail(0, "", coverDHash, 0, 0, hasComicInfo, false, corruptPages, seriesName, chapterNumber, languageIso, emptyList())
        }
        val sorted = pageHashes.sortedWith(compareBy(NaturalSortComparator) { it.first })
        val seqMd = MessageDigest.getInstance("SHA-256")
        sorted.forEach { (_, h) -> seqMd.update(h.toByteArray(Charsets.UTF_8)) }
        val seqDigest = seqMd.digest().joinToString("") { "%02x".format(Locale.US, it) }
        val avgW = if (dimSamples > 0) (widthSum / dimSamples).toInt() else 0
        val avgH = if (dimSamples > 0) (heightSum / dimSamples).toInt() else 0
        return ArchiveInspectionDetail(
            pageCount = sorted.size,
            pageSequenceDigest = seqDigest,
            coverDHash = coverDHash,
            avgWidthPx = avgW,
            avgHeightPx = avgH,
            hasComicInfo = hasComicInfo,
            isReadable = sorted.isNotEmpty(),
            corruptPageCount = corruptPages,
            seriesName = seriesName,
            chapterNumber = chapterNumber,
            languageIso = languageIso,
            pageHashes = sorted.map { it.second },
        )
    }

    private fun computeBitmapDHash(bytes: ByteArray): Long? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 128).coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(decoded, 9, 8, true)
            if (scaled !== decoded) decoded.recycle()
            val lum = IntArray(72)
            for (y in 0 until 8) {
                for (x in 0 until 9) {
                    val px = scaled.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    lum[y * 9 + x] = (r * 299 + g * 587 + b * 114) / 1000
                }
            }
            scaled.recycle()
            CbzDuplicateEngine.computeDHashFromLuminance9x8(lum)
        } catch (_: Throwable) {
            null
        }
    }
}
