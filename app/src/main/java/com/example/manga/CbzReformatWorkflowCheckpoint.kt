package com.example.manga

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable Process Center checkpoint for Re-Formatted. It contains only SAF identifiers and
 * metadata needed to rebuild the review list; no CBZ bytes or private file contents are copied.
 */
data class CbzReformatWorkflowCheckpoint(
    val targetFolderUri: String,
    val targetFolderDisplay: String,
    val totalDiscoveredCbz: Int,
    val previewItems: List<CbzReformatPreviewEntry>,
)

object CbzReformatWorkflowCheckpointCodec {
    private const val KIND = "cbz_reformat"
    private const val VERSION = 1

    fun encode(
        targetFolderUri: String,
        targetFolderDisplay: String,
        totalDiscoveredCbz: Int,
        previewItems: List<CbzReformatPreviewEntry>,
    ): String = JSONObject().apply {
        put("kind", KIND)
        put("version", VERSION)
        put("targetFolderUri", targetFolderUri)
        put("targetFolderDisplay", targetFolderDisplay)
        put("totalDiscoveredCbz", totalDiscoveredCbz)
        put("previewItems", JSONArray().apply {
            previewItems.forEach { entry ->
                put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("selected", entry.selected)
                        put(
                            "safEntry",
                            JSONObject().apply {
                                put("documentUri", entry.safEntry.documentUri.toString())
                                put("parentDocUri", entry.safEntry.parentDocUri.toString())
                                put("parentFolderName", entry.safEntry.parentFolderName)
                                put("ancestorDirUris", JSONArray().apply {
                                    entry.safEntry.ancestorDirUris.forEach { put(it.toString()) }
                                })
                                put("fileName", entry.safEntry.fileName)
                                put("relativePath", entry.safEntry.relativePath)
                                put("sizeBytes", entry.safEntry.sizeBytes)
                                put("lastModifiedMs", entry.safEntry.lastModifiedMs)
                            },
                        )
                        put(
                            "plan",
                            JSONObject().apply {
                                put("targetSeriesFolder", entry.plan.targetSeriesFolder)
                                put("targetFileName", entry.plan.targetFileName)
                                put("targetRelativePath", entry.plan.targetRelativePath)
                                put("isMoveToOtherUnmodified", entry.plan.isMoveToOtherUnmodified)
                                put("sortChapterNumber", entry.plan.sortChapterNumber ?: JSONObject.NULL)
                                put(
                                    "input",
                                    JSONObject().apply {
                                        put("id", entry.plan.input.id)
                                        put("relativePath", entry.plan.input.relativePath)
                                        put("fileName", entry.plan.input.fileName)
                                        put("parentFolderName", entry.plan.input.parentFolderName)
                                        put("pageCount", entry.plan.input.pageCount)
                                        put("comicInfo", metadataToJson(entry.plan.input.comicInfo) ?: JSONObject.NULL)
                                    },
                                )
                                put("updatedMetadata", metadataToJson(entry.plan.updatedMetadata) ?: JSONObject.NULL)
                            },
                        )
                    },
                )
            }
        })
    }.toString()

    fun decode(raw: String): CbzReformatWorkflowCheckpoint? = runCatching {
        val root = JSONObject(raw)
        require(root.optString("kind") == KIND)
        require(root.optInt("version") == VERSION)
        val entriesJson = root.getJSONArray("previewItems")
        val entries = buildList {
            for (index in 0 until entriesJson.length()) {
                val item = entriesJson.getJSONObject(index)
                val saf = item.getJSONObject("safEntry")
                val planJson = item.getJSONObject("plan")
                val inputJson = planJson.getJSONObject("input")
                val documentUri = saf.optString("documentUri")
                val parentDocUri = saf.optString("parentDocUri")
                if (documentUri.isBlank() || parentDocUri.isBlank()) continue
                val ancestorUris = saf.optJSONArray("ancestorDirUris") ?: JSONArray()
                val safEntry = SafRecursiveCbzEntry(
                    documentUri = Uri.parse(documentUri),
                    parentDocUri = Uri.parse(parentDocUri),
                    parentFolderName = saf.optString("parentFolderName"),
                    ancestorDirUris = buildList {
                        for (ancestorIndex in 0 until ancestorUris.length()) {
                            ancestorUris.optString(ancestorIndex).takeIf { it.isNotBlank() }
                                ?.let { add(Uri.parse(it)) }
                        }
                    },
                    fileName = saf.optString("fileName"),
                    relativePath = saf.optString("relativePath"),
                    sizeBytes = saf.optLong("sizeBytes"),
                    lastModifiedMs = saf.optLong("lastModifiedMs"),
                )
                val inputMetaJson = inputJson.optJSONObject("comicInfo")
                val input = CbzReformatPlanInput(
                    id = inputJson.optString("id"),
                    relativePath = inputJson.optString("relativePath"),
                    fileName = inputJson.optString("fileName"),
                    parentFolderName = inputJson.optString("parentFolderName"),
                    comicInfo = inputMetaJson?.let(::metadataFromJson),
                    pageCount = inputJson.optInt("pageCount"),
                )
                val updatedMetaJson = planJson.optJSONObject("updatedMetadata")
                val sortNumberValue = planJson.opt("sortChapterNumber")
                val sortNumber = sortNumberValue?.takeUnless { it == JSONObject.NULL }?.toString()
                val plan = CbzReformatPlanItem(
                    input = input,
                    targetSeriesFolder = planJson.optString("targetSeriesFolder"),
                    targetFileName = planJson.optString("targetFileName"),
                    targetRelativePath = planJson.optString("targetRelativePath"),
                    isMoveToOtherUnmodified = planJson.optBoolean("isMoveToOtherUnmodified"),
                    updatedMetadata = updatedMetaJson?.let(::metadataFromJson),
                    sortChapterNumber = sortNumber,
                )
                add(
                    CbzReformatPreviewEntry(
                        id = item.optString("id", safEntry.documentUri.toString()),
                        safEntry = safEntry,
                        plan = plan,
                        selected = item.optBoolean("selected", true),
                    ),
                )
            }
        }
        CbzReformatWorkflowCheckpoint(
            targetFolderUri = root.optString("targetFolderUri"),
            targetFolderDisplay = root.optString("targetFolderDisplay"),
            totalDiscoveredCbz = root.optInt("totalDiscoveredCbz"),
            previewItems = entries,
        )
    }.getOrNull()

    private fun metadataToJson(metadata: ComicInfoMetadata?): JSONObject? {
        metadata ?: return null
        return JSONObject().apply {
            put("series", metadata.series)
            put("number", metadata.number)
            put("title", metadata.title)
            put("tags", metadata.tags)
            put("genre", metadata.genre)
            put("seriesGroup", metadata.seriesGroup)
            put("rightToLeft", metadata.rightToLeft)
            put("languageIso", metadata.languageIso)
            put("web", metadata.web)
            put("volume", metadata.volume)
            put("writer", metadata.writer)
            put("summary", metadata.summary)
            put("pageCount", metadata.pageCount)
            put("extraRawFields", JSONObject(metadata.extraRawFields))
        }
    }

    private fun metadataFromJson(json: JSONObject): ComicInfoMetadata {
        val extra = json.optJSONObject("extraRawFields") ?: JSONObject()
        val extraFields = buildMap {
            val keys = extra.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, extra.optString(key))
            }
        }
        return ComicInfoMetadata(
            series = json.optString("series"),
            number = json.optString("number"),
            title = json.optString("title"),
            tags = json.optString("tags"),
            genre = json.optString("genre"),
            seriesGroup = json.optString("seriesGroup"),
            rightToLeft = json.optBoolean("rightToLeft", true),
            languageIso = json.optString("languageIso", "th"),
            web = json.optString("web"),
            volume = json.optString("volume"),
            writer = json.optString("writer"),
            summary = json.optString("summary"),
            pageCount = json.optInt("pageCount"),
            extraRawFields = extraFields,
        )
    }
}
