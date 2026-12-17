package com.example.manga

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class CbzPageInput(
    val file: File,
    val extension: String,
    val sha256: String,
)

data class CbzBuildResult(
    val tempFile: File,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val entryNames: List<String>,
)

object CbzBuilder {

    fun buildAndVerify(
        pages: List<CbzPageInput>,
        metadata: ComicInfoMetadata,
        tempFile: File,
        minimalQuickConverterXml: Boolean = false,
    ): CbzBuildResult {
        require(pages.isNotEmpty()) { "No pages provided for CBZ" }
        tempFile.parentFile?.mkdirs()
        if (tempFile.exists()) tempFile.delete()

        val updatedMeta = metadata.copy(pageCount = pages.size)
        val xmlString = if (minimalQuickConverterXml) {
            ComicInfoXmlBuilder.buildQuickConverterXml(
                series = updatedMeta.series,
                number = updatedMeta.number.takeIf { it.isNotBlank() },
                pageCount = pages.size,
                title = updatedMeta.title.takeIf { it.isNotBlank() },
            )
        } else {
            ComicInfoXmlBuilder.buildXml(updatedMeta)
        }
        val xmlBytes = xmlString.toByteArray(StandardCharsets.UTF_8)

        val expectedEntries = ArrayList<Pair<String, Long>>(pages.size)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(tempFile))).use { zipOut ->
            val xmlEntry = ZipEntry("ComicInfo.xml")
            zipOut.putNextEntry(xmlEntry)
            zipOut.write(xmlBytes)
            zipOut.closeEntry()

            val buffer = ByteArray(16 * 1024)
            pages.forEachIndexed { index, page ->
                require(page.file.exists() && page.file.length() > 0L) {
                    "Missing or empty page file at index $index"
                }
                val entryName = MangaMetadataUtils.formatPageEntryName(
                    indexZeroBased = index,
                    totalPages = pages.size,
                    extension = page.extension,
                )
                val size = page.file.length()
                val crc = computeCrc32(page.file, buffer)

                val entry = ZipEntry(entryName).apply {
                    method = ZipEntry.STORED
                    this.size = size
                    this.compressedSize = size
                    this.crc = crc
                }
                zipOut.putNextEntry(entry)
                BufferedInputStream(page.file.inputStream()).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zipOut.write(buffer, 0, read)
                    }
                }
                zipOut.closeEntry()
                expectedEntries.add(entryName to size)
            }
            zipOut.finish()
        }

        verifyArchive(tempFile, expectedEntries, pages)

        return CbzBuildResult(
            tempFile = tempFile,
            fileSizeBytes = tempFile.length(),
            pageCount = pages.size,
            entryNames = listOf("ComicInfo.xml") + expectedEntries.map { it.first },
        )
    }

    private fun verifyArchive(
        archiveFile: File,
        expectedEntries: List<Pair<String, Long>>,
        pages: List<CbzPageInput>,
    ) {
        check(archiveFile.exists() && archiveFile.length() > 0L) {
            "Temporary CBZ file is missing or empty"
        }
        ZipFile(archiveFile).use { zip ->
            val xmlEntry = zip.getEntry("ComicInfo.xml")
                ?: throw IllegalStateException("ComicInfo.xml missing from CBZ")
            val xmlBytes = zip.getInputStream(xmlEntry).use { it.readBytes() }
            check(xmlBytes.isNotEmpty()) { "ComicInfo.xml is empty" }
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xmlBytes.inputStream())
            check(doc.documentElement?.nodeName == "ComicInfo") {
                "ComicInfo.xml root element invalid"
            }

            val buf = ByteArray(16 * 1024)
            expectedEntries.forEachIndexed { idx, (name, expectedSize) ->
                val entry = zip.getEntry(name)
                    ?: throw IllegalStateException("Missing page entry $name in CBZ")
                var actualRead = 0L
                val md = java.security.MessageDigest.getInstance("SHA-256")
                zip.getInputStream(entry).use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        actualRead += n
                        md.update(buf, 0, n)
                    }
                }
                check(actualRead == expectedSize) {
                    "Page $name size mismatch: expected $expectedSize, got $actualRead"
                }
                val actualHash = md.digest().joinToString("") { "%02x".format(java.util.Locale.US, it) }
                check(actualHash == pages[idx].sha256) {
                    "Page $name hash mismatch after reopening CBZ"
                }
            }
        }
    }

    private fun computeCrc32(file: File, buffer: ByteArray): Long {
        val crc = CRC32()
        BufferedInputStream(file.inputStream()).use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                crc.update(buffer, 0, n)
            }
        }
        return crc.value
    }
}
