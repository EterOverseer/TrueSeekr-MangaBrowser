package com.example.manga

import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

enum class DetectedImageType(
    val extension: String,
    val label: String,
    val isValidImage: Boolean,
) {
    JPG("jpg", "JPG", true),
    PNG("png", "PNG", true),
    GIF("gif", "GIF", true),
    WEBP("webp", "WEBP", true),
    BMP("bmp", "BMP", true),
    TIFF("tif", "TIFF", true),
    AVIF("avif", "AVIF", true),
    HEIC("heic", "HEIC", true),
    OTHER("bin", "อื่นๆ", false),
}

object ImageInspector {

    fun detectType(bytes: ByteArray): DetectedImageType {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return DetectedImageType.JPG
        }

        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return DetectedImageType.PNG
        }

        if (bytes.size >= 6) {
            val header6 = String(bytes, 0, 6, StandardCharsets.US_ASCII)
            if (header6 == "GIF87a" || header6 == "GIF89a") {
                return DetectedImageType.GIF
            }
        }

        if (bytes.size >= 12) {
            val riff = String(bytes, 0, 4, StandardCharsets.US_ASCII)
            val webp = String(bytes, 8, 4, StandardCharsets.US_ASCII)
            if (riff == "RIFF" && webp == "WEBP") {
                return DetectedImageType.WEBP
            }
        }

        // BMP: "BM"
        if (bytes.size >= 2 &&
            bytes[0] == 'B'.code.toByte() &&
            bytes[1] == 'M'.code.toByte()
        ) {
            return DetectedImageType.BMP
        }

        // TIFF: "II*\0" (little-endian) or "MM\0*" (big-endian)
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if ((b0 == 0x49 && b1 == 0x49 && b2 == 0x2A && b3 == 0x00) ||
                (b0 == 0x4D && b1 == 0x4D && b2 == 0x00 && b3 == 0x2A)
            ) {
                return DetectedImageType.TIFF
            }
        }

        // ISO BMFF (AVIF / HEIC / HEIF)
        if (bytes.size >= 12) {
            val ftyp = String(bytes, 4, 4, StandardCharsets.US_ASCII)
            if (ftyp == "ftyp") {
                val boxSize = readInt32BE(bytes, 0).coerceIn(12, bytes.size)
                val majorBrand = String(bytes, 8, 4, StandardCharsets.US_ASCII)
                val avifBrands = setOf("avif", "avis")
                val heicBrands = setOf("heic", "heix", "hevc", "hevx", "heif", "heim", "heis", "hevm", "hevs")
                if (majorBrand in avifBrands) {
                    return DetectedImageType.AVIF
                }
                if (majorBrand in heicBrands) {
                    return DetectedImageType.HEIC
                }
                if (majorBrand == "mif1" || majorBrand == "msf1") {
                    var offset = 16
                    var foundHeic = false
                    while (offset + 4 <= boxSize) {
                        val brand = String(bytes, offset, 4, StandardCharsets.US_ASCII)
                        if (brand in avifBrands) {
                            return DetectedImageType.AVIF
                        }
                        if (brand in heicBrands) {
                            foundHeic = true
                        }
                        offset += 4
                    }
                    if (foundHeic) return DetectedImageType.HEIC
                }
            }
        }

        return DetectedImageType.OTHER
    }

    val SUPPORTED_IMAGE_EXTENSIONS: Set<String> = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "avif", "heic", "heif",
    )

    val SUPPORTED_IMAGE_MIMES: Set<String> = setOf(
        "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif",
        "image/bmp", "image/x-ms-bmp", "image/tiff", "image/avif",
        "image/heic", "image/heif",
    )

    fun isSupportedImageExtension(fileNameOrExt: String): Boolean {
        val clean = fileNameOrExt.trim().lowercase(Locale.US)
        val ext = if (clean.contains('.')) clean.substringAfterLast('.') else clean
        return ext in SUPPORTED_IMAGE_EXTENSIONS
    }

    fun isSupportedImageMime(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return false
        return mimeType.trim().lowercase(Locale.US).substringBefore(';') in SUPPORTED_IMAGE_MIMES
    }

    fun detectTypeFromFile(file: File): DetectedImageType {
        if (!file.exists() || !file.isFile || file.length() == 0L) {
            return DetectedImageType.OTHER
        }
        val header = ByteArray(128)
        val read = file.inputStream().use { input -> readUpTo(input, header) }
        if (read <= 0) return DetectedImageType.OTHER
        return detectType(header.copyOf(read))
    }

    fun parseDimensions(bytes: ByteArray, type: DetectedImageType): Pair<Int, Int>? {
        return when (type) {
            DetectedImageType.PNG -> parsePngDimensions(bytes)
            DetectedImageType.GIF -> parseGifDimensions(bytes)
            DetectedImageType.WEBP -> parseWebpDimensions(bytes)
            DetectedImageType.JPG -> parseJpegDimensions(bytes)
            DetectedImageType.BMP -> parseBmpDimensions(bytes)
            DetectedImageType.AVIF,
            DetectedImageType.HEIC,
            -> parseAvifDimensions(bytes)
            DetectedImageType.TIFF,
            DetectedImageType.OTHER,
            -> null
        }
    }

    fun hasNoFileExtension(url: String): Boolean {
        val path = try {
            URI(url).path.orEmpty()
        } catch (_: Exception) {
            url.substringAfter("://", url).substringAfter('/', "").substringBefore('?').substringBefore('#')
        }
        val lastSegment = path.trimEnd('/').substringAfterLast('/', "")
        if (lastSegment.isEmpty()) return true
        return !Regex(".*\\.[a-zA-Z0-9]{1,6}$").matches(lastSegment)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun parsePngDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 24) return null
        val ihdr = String(bytes, 12, 4, StandardCharsets.US_ASCII)
        if (ihdr != "IHDR") return null
        val width = readInt32BE(bytes, 16)
        val height = readInt32BE(bytes, 20)
        return if (width > 0 && height > 0) width to height else null
    }

    private fun parseGifDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 10) return null
        val width = readUInt16LE(bytes, 6)
        val height = readUInt16LE(bytes, 8)
        return if (width > 0 && height > 0) width to height else null
    }

    private fun parseWebpDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 20) return null
        val chunk = String(bytes, 12, 4, StandardCharsets.US_ASCII)
        return when (chunk) {
            "VP8X" -> {
                if (bytes.size < 30) return null
                val width = 1 + readUInt24LE(bytes, 24)
                val height = 1 + readUInt24LE(bytes, 27)
                if (width > 0 && height > 0) width to height else null
            }

            "VP8L" -> {
                if (bytes.size < 25) return null
                val b0 = bytes[21].toInt() and 0xFF
                val b1 = bytes[22].toInt() and 0xFF
                val b2 = bytes[23].toInt() and 0xFF
                val b3 = bytes[24].toInt() and 0xFF
                val bits = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                val width = (bits and 0x3FFF) + 1
                val height = ((bits shr 14) and 0x3FFF) + 1
                if (width > 0 && height > 0) width to height else null
            }

            "VP8 " -> {
                if (bytes.size < 30) return null
                if ((bytes[23].toInt() and 0xFF) == 0x9D &&
                    (bytes[24].toInt() and 0xFF) == 0x01 &&
                    (bytes[25].toInt() and 0xFF) == 0x2A
                ) {
                    val width = readUInt16LE(bytes, 26) and 0x3FFF
                    val height = readUInt16LE(bytes, 28) and 0x3FFF
                    if (width > 0 && height > 0) width to height else null
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun parseJpegDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 4) return null
        var i = 2
        while (i + 3 < bytes.size) {
            if ((bytes[i].toInt() and 0xFF) != 0xFF) {
                i++
                continue
            }
            while (i < bytes.size && (bytes[i].toInt() and 0xFF) == 0xFF) i++
            if (i >= bytes.size) break
            val marker = bytes[i].toInt() and 0xFF
            i++
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x00 || (marker in 0xD0..0xD7)) {
                continue
            }
            if (i + 1 >= bytes.size) break
            val segmentLength = readUInt16BE(bytes, i)
            if (segmentLength < 2) break
            val isSof = marker in 0xC0..0xCF &&
                marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isSof) {
                if (i + 6 >= bytes.size) return null
                val height = readUInt16BE(bytes, i + 3)
                val width = readUInt16BE(bytes, i + 5)
                return if (width > 0 && height > 0) width to height else null
            }
            i += segmentLength
        }
        return null
    }

    private fun parseBmpDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 26) return null
        val w = readInt32LE(bytes, 18)
        val hRaw = readInt32LE(bytes, 22)
        val h = kotlin.math.abs(hRaw)
        return if (w > 0 && h > 0) w to h else null
    }

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun parseAvifDimensions(bytes: ByteArray): Pair<Int, Int>? {
        // Look for ISO BMFF 'ispe' box: 4-byte size, 'ispe', 4-byte version/flags, 4-byte width, 4-byte height
        for (i in 0..bytes.size - 20) {
            if (bytes[i + 4] == 'i'.code.toByte() &&
                bytes[i + 5] == 's'.code.toByte() &&
                bytes[i + 6] == 'p'.code.toByte() &&
                bytes[i + 7] == 'e'.code.toByte()
            ) {
                val boxSize = readInt32BE(bytes, i)
                if (boxSize >= 20) {
                    val width = readInt32BE(bytes, i + 12)
                    val height = readInt32BE(bytes, i + 16)
                    if (width in 1..30000 && height in 1..30000) {
                        return width to height
                    }
                }
            }
        }
        return null
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readInt32BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun readUInt16BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or
            (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt24LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
    }
}
