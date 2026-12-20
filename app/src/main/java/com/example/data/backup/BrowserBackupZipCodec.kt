package com.example.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin ZIP backup archive codec producing and verifying:
 * - `manifest.json` (format, schema version, app version, timestamp, SHA-256 checksums, real counts)
 * - `data/app-data.json` (history, activeTabId, tabs [no WebView blobs], tabGroups, bookmarks,
 *   readingProgress, seriesPresets, mangaTags, siteSettings, customBlockRules)
 * - `data/settings.json` (non-sensitive preferences via BackupSettingsRegistry, directories config,
 *   and ad filter list URLs/states)
 *
 * Also supports auto-detecting legacy v1 `.json` files via [decodeAuto].
 */
object BrowserBackupZipCodec {

    const val ENTRY_MANIFEST = "manifest.json"
    const val ENTRY_APP_DATA = "data/app-data.json"
    const val ENTRY_SETTINGS = "data/settings.json"

    private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024 // 32 MiB defensive limit

    fun encodeToZipBytes(snapshot: BrowserBackupSnapshot): ByteArray {
        val appDataBytes = encodeAppDataJson(snapshot).toByteArray(Charsets.UTF_8)
        val settingsBytes = encodeSettingsJson(snapshot).toByteArray(Charsets.UTF_8)
        val appDataSha = sha256Hex(appDataBytes)
        val settingsSha = sha256Hex(settingsBytes)
        val manifestBytes = encodeManifestJson(
            snapshot = snapshot,
            appDataSha256 = appDataSha,
            settingsSha256 = settingsSha,
        ).toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream(appDataBytes.size + settingsBytes.size + manifestBytes.size + 512)
        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, ENTRY_MANIFEST, manifestBytes)
            writeZipEntry(zos, ENTRY_APP_DATA, appDataBytes)
            writeZipEntry(zos, ENTRY_SETTINGS, settingsBytes)
        }
        return baos.toByteArray()
    }

    fun decodeAuto(rawBytes: ByteArray): BackupParseResult {
        if (rawBytes.isEmpty()) {
            return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)
        }
        return if (looksLikeZip(rawBytes)) {
            decodeZip(rawBytes)
        } else {
            val text = try {
                rawBytes.toString(Charsets.UTF_8)
            } catch (_: Throwable) {
                return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)
            }
            BrowserDataBackupCodec.decode(text)
        }
    }

    fun decodeZip(zipBytes: ByteArray): BackupParseResult {
        if (zipBytes.size < 4 || !looksLikeZip(zipBytes)) {
            return BackupParseResult.Invalid(BackupInvalidReason.CORRUPT_ARCHIVE)
        }

        val entries = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var sawAnyEntry = false
                while (true) {
                    val entry = zis.nextEntry ?: break
                    sawAnyEntry = true
                    val normalizedName = entry.name
                        .replace('\\', '/')
                        .trimStart('/')
                    if (!entry.isDirectory &&
                        !normalizedName.contains("..") &&
                        (normalizedName == ENTRY_MANIFEST ||
                            normalizedName == ENTRY_APP_DATA ||
                            normalizedName == ENTRY_SETTINGS)
                    ) {
                        val buffer = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = zis.read(chunk)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_ENTRY_BYTES) {
                                return BackupParseResult.Invalid(BackupInvalidReason.CORRUPT_ARCHIVE)
                            }
                            buffer.write(chunk, 0, read)
                        }
                        entries[normalizedName] = buffer.toByteArray()
                    }
                    zis.closeEntry()
                }
                if (!sawAnyEntry) {
                    return BackupParseResult.Invalid(BackupInvalidReason.CORRUPT_ARCHIVE)
                }
            }
        } catch (_: Throwable) {
            return BackupParseResult.Invalid(BackupInvalidReason.CORRUPT_ARCHIVE)
        }

        val manifestBytes = entries[ENTRY_MANIFEST]
        val appDataBytes = entries[ENTRY_APP_DATA]
        val settingsBytes = entries[ENTRY_SETTINGS]
        if (manifestBytes == null || appDataBytes == null || settingsBytes == null) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE)
        }

        val manifestObj = parseJsonObjectOrNull(manifestBytes)
            ?: return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)

        val format = manifestObj.stringOrNull("format")?.trim().orEmpty()
        if (format != BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT &&
            format != BrowserBackupSnapshot.CURRENT_FORMAT
        ) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE)
        }

        val versionRaw = manifestObj.map["backupSchemaVersion"] ?: manifestObj.map["version"]
        val schemaVersion = when (versionRaw) {
            null -> BrowserBackupSnapshot.CURRENT_VERSION
            is Number -> {
                val asDouble = versionRaw.toDouble()
                val asInt = versionRaw.toInt()
                if (asDouble != asInt.toDouble() || asInt < 1) {
                    return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
                }
                asInt
            }

            else -> return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
        }
        if (schemaVersion > BrowserBackupSnapshot.CURRENT_VERSION) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
        }

        val checksumsObj = manifestObj.objectOrNull("checksums")
            ?: return BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE)
        val expectedAppDataSha = checksumsObj.stringOrNull(ENTRY_APP_DATA)?.trim()?.lowercase().orEmpty()
        val expectedSettingsSha = checksumsObj.stringOrNull(ENTRY_SETTINGS)?.trim()?.lowercase().orEmpty()
        if (expectedAppDataSha.isEmpty() || expectedSettingsSha.isEmpty()) {
            return BackupParseResult.Invalid(BackupInvalidReason.CHECKSUM_MISMATCH)
        }

        val actualAppDataSha = sha256Hex(appDataBytes)
        val actualSettingsSha = sha256Hex(settingsBytes)
        if (actualAppDataSha != expectedAppDataSha || actualSettingsSha != expectedSettingsSha) {
            return BackupParseResult.Invalid(BackupInvalidReason.CHECKSUM_MISMATCH)
        }

        val appDataObj = parseJsonObjectOrNull(appDataBytes)
            ?: return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)
        val settingsRootObj = parseJsonObjectOrNull(settingsBytes)
            ?: return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)

        val bookmarks = BrowserDataBackupCodec.parseBookmarks(appDataObj)
        val history = BrowserDataBackupCodec.parseHistory(appDataObj)
        val tabGroups = BrowserDataBackupCodec.parseTabGroups(appDataObj)
        val validGroupIds = tabGroups.map { it.id }.toSet()
        val tabs = BrowserDataBackupCodec.parseTabs(appDataObj, validGroupIds)
        val siteSettings = BrowserDataBackupCodec.parseSiteSettings(appDataObj)
        val customBlockRules = BrowserDataBackupCodec.parseCustomBlockRules(appDataObj)
        val seriesPresets = BrowserDataBackupCodec.parseSeriesPresets(appDataObj)
        val mangaTags = BrowserDataBackupCodec.parseMangaTags(appDataObj)
        val readingProgress = BrowserDataBackupCodec.parseReadingProgress(appDataObj)
        val activeTabId = appDataObj.longOrNull("activeTabId")

        val settingsRecord = settingsRootObj.objectOrNull("settings")?.let {
            BrowserDataBackupCodec.parseSettings(it)
        }
        val directories = BrowserDataBackupCodec.parseDirectories(settingsRootObj)
        val adFilterLists = BrowserDataBackupCodec.parseAdFilterLists(settingsRootObj)

        val compatibilityWarnings = buildList {
            if (schemaVersion < BrowserBackupSnapshot.CURRENT_VERSION) {
                add("Backup schema v$schemaVersion migrated safely to v${BrowserBackupSnapshot.CURRENT_VERSION} defaults.")
            }
            val rawLayout = settingsRecord?.customLayoutConfigEncoded
            if (!rawLayout.isNullOrBlank()) {
                val report = com.example.browser.BrowserCustomLayoutConfig.decodeWithReport(rawLayout)
                addAll(report.warnings)
            }
        }

        return BackupParseResult.Success(
            BrowserBackupSnapshot(
                format = BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT,
                version = schemaVersion,
                exportedAtMs = manifestObj.longOrDefault("createdAtMs", 0L),
                appVersionName = manifestObj.stringOrNull("appVersionName").orEmpty(),
                appVersionCode = manifestObj.intOrDefault("appVersionCode", 0),
                activeTabId = activeTabId,
                settings = settingsRecord,
                bookmarks = bookmarks,
                history = history,
                tabGroups = tabGroups,
                tabs = tabs,
                siteSettings = siteSettings,
                customBlockRules = customBlockRules,
                seriesPresets = seriesPresets,
                mangaTags = mangaTags,
                readingProgress = readingProgress,
                directories = directories,
                adFilterLists = adFilterLists,
                compatibilityWarnings = compatibilityWarnings,
            ),
        )
    }

    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        digest.forEach { b ->
            val v = b.toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4])
            sb.append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    private fun encodeManifestJson(
        snapshot: BrowserBackupSnapshot,
        appDataSha256: String,
        settingsSha256: String,
    ): String {
        val counts = snapshot.countsSummary()
        val sb = StringBuilder(512)
        val writer = BrowserDataBackupCodec.JsonWriter(sb)
        writer.beginObject()
        writer.keyString("format", BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT)
        writer.keyInt("backupSchemaVersion", snapshot.version.coerceAtLeast(BrowserBackupSnapshot.CURRENT_VERSION))
        writer.keyString("appVersionName", snapshot.appVersionName)
        writer.keyInt("appVersionCode", snapshot.appVersionCode)
        writer.keyLong("createdAtMs", snapshot.exportedAtMs)

        writer.key("checksums")
        writer.beginObject()
        writer.keyString(ENTRY_APP_DATA, appDataSha256)
        writer.keyString(ENTRY_SETTINGS, settingsSha256)
        writer.endObject()

        writer.key("counts")
        writer.beginObject()
        writer.keyInt("bookmarksCount", counts.bookmarksCount)
        writer.keyInt("historyCount", counts.historyCount)
        writer.keyInt("tabsCount", counts.tabsCount)
        writer.keyInt("tabGroupsCount", counts.tabGroupsCount)
        writer.keyInt("readingProgressCount", counts.readingProgressCount)
        writer.keyInt("seriesPresetsCount", counts.seriesPresetsCount)
        writer.keyInt("mangaTagsCount", counts.mangaTagsCount)
        writer.keyInt("siteSettingsCount", counts.siteSettingsCount)
        writer.keyInt("customBlockRulesCount", counts.customBlockRulesCount)
        writer.keyInt("directoriesCount", counts.directoriesCount)
        writer.keyInt("adFilterListsCount", counts.adFilterListsCount)
        writer.keyInt("settingsCount", counts.settingsCount)
        writer.endObject()

        writer.endObject()
        return sb.toString()
    }

    private fun encodeAppDataJson(snapshot: BrowserBackupSnapshot): String {
        val sb = StringBuilder(2048)
        val writer = BrowserDataBackupCodec.JsonWriter(sb)
        writer.beginObject()
        snapshot.activeTabId?.let { writer.keyLong("activeTabId", it) }
        BrowserDataBackupCodec.writeAppDataArrays(writer, snapshot)
        writer.endObject()
        return sb.toString()
    }

    private fun encodeSettingsJson(snapshot: BrowserBackupSnapshot): String {
        val sb = StringBuilder(1024)
        val writer = BrowserDataBackupCodec.JsonWriter(sb)
        writer.beginObject()
        if (snapshot.settings != null) {
            writer.key("settings")
            BrowserDataBackupCodec.writeSettings(writer, snapshot.settings)
        }
        BrowserDataBackupCodec.writeDirectoriesArray(writer, snapshot.directories)
        BrowserDataBackupCodec.writeAdFilterListsArray(writer, snapshot.adFilterLists)
        writer.endObject()
        return sb.toString()
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()))

    private fun parseJsonObjectOrNull(bytes: ByteArray): BrowserDataBackupCodec.JsonObj? {
        return try {
            val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
            if (text.isEmpty()) null else BrowserDataBackupCodec.JsonParser(text).parseRootObject()
        } catch (_: Throwable) {
            null
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
