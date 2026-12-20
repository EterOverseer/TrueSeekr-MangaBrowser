package com.example.manga.enhancer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import com.example.manga.DetectedImageType
import com.example.manga.ImageInspector
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt

data class ProcessedImageOutput(
    val bytes: ByteArray,
    val extension: String,
    val width: Int,
    val height: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val tileCount: Int,
    val usedFormat: DetectedImageType,
    val preservedAlpha: Boolean,
)

/**
 * Memory-bounded offline image enhancement pipeline.
 *
 * Responsibilities:
 * - Detects source format and preserves EXIF orientation & alpha transparency.
 * - Splits large manga pages into overlapping tiles sized for available RAM.
 * - Blends overlapping tile margins linearly to eliminate visible seams.
 * - Never blindly converts lossless PNG to JPEG; honors explicit format configuration.
 * - Verifies output bytes by decoding bounds and validating scaled dimensions.
 */
object ImageProcessingPipeline {

    private const val MAX_OUTPUT_DIMENSION_PX = 8192

    fun processImageBytes(
        sourceBytes: ByteArray,
        adapter: EnhancementEngineAdapter,
        context: EnhancementExecutionContext,
        onTileProgress: (completedTiles: Int, totalTiles: Int) -> Unit = { _, _ -> },
    ): ProcessedImageOutput {
        val detectedType = ImageInspector.detectType(sourceBytes)
        require(detectedType.isValidImage) { "Unsupported or invalid image header" }

        val cfg = context.config.normalized()
        val availability = adapter.checkAvailability(context.capability, context.modelFile)
        check(availability.available) { availability.reason }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Failed to decode source image dimensions" }

        val orientationDegrees = readJpegOrientationDegrees(sourceBytes, detectedType)
        val rawBitmap = BitmapFactory.decodeByteArray(
            sourceBytes,
            0,
            sourceBytes.size,
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: throw IllegalStateException("Failed to decode source bitmap")

        val orientedBitmap = try {
            if (orientationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(orientationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                if (rotated !== rawBitmap) rawBitmap.recycle()
                rotated
            } else {
                rawBitmap
            }
        } catch (e: Throwable) {
            rawBitmap.recycle()
            throw e
        }

        val srcW = orientedBitmap.width
        val srcH = orientedBitmap.height
        val targetScale = if (srcW * cfg.scale > MAX_OUTPUT_DIMENSION_PX || srcH * cfg.scale > MAX_OUTPUT_DIMENSION_PX) {
            2
        } else {
            cfg.scale
        }
        val effectiveContext = if (targetScale != cfg.scale) {
            context.copy(config = cfg.copy(scale = targetScale))
        } else {
            context
        }

        val pixels = IntArray(srcW * srcH)
        orientedBitmap.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)
        val hasAlpha = orientedBitmap.hasAlpha()
        orientedBitmap.recycle()

        val sourceFrame = EnhancementFrame(srcW, srcH, pixels)
        val meaningfulAlpha = hasAlpha && cfg.preserveAlpha && sourceFrame.hasMeaningfulTransparency()

        val (enhancedFrame, tileCount) = processFrameTiled(
            source = sourceFrame,
            adapter = adapter,
            context = effectiveContext,
            onTileProgress = onTileProgress,
        )

        val outFormat = resolveOutputFormat(detectedType, cfg.outputFormat, meaningfulAlpha)
        val outBitmap = Bitmap.createBitmap(enhancedFrame.width, enhancedFrame.height, Bitmap.Config.ARGB_8888)
        outBitmap.setHasAlpha(meaningfulAlpha)
        outBitmap.setPixels(
            enhancedFrame.pixels,
            0,
            enhancedFrame.width,
            0,
            0,
            enhancedFrame.width,
            enhancedFrame.height,
        )

        val encodedBytes = try {
            encodeBitmap(outBitmap, outFormat, cfg.compressionQuality)
        } finally {
            outBitmap.recycle()
        }

        // Verify output image is genuinely decodable with expected dimensions
        val verifyBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, verifyBounds)
        check(verifyBounds.outWidth == enhancedFrame.width && verifyBounds.outHeight == enhancedFrame.height) {
            "Output image verification failed: expected ${enhancedFrame.width}x${enhancedFrame.height}, got ${verifyBounds.outWidth}x${verifyBounds.outHeight}"
        }

        return ProcessedImageOutput(
            bytes = encodedBytes,
            extension = outFormat.extension,
            width = enhancedFrame.width,
            height = enhancedFrame.height,
            sourceWidth = srcW,
            sourceHeight = srcH,
            tileCount = tileCount,
            usedFormat = outFormat,
            preservedAlpha = meaningfulAlpha,
        )
    }

    /**
     * Pure-Kotlin overlapping tiled processing with linear feather blending along tile margins.
     * Directly unit-testable on JVM without Android Bitmap dependencies!
     */
    fun processFrameTiled(
        source: EnhancementFrame,
        adapter: EnhancementEngineAdapter,
        context: EnhancementExecutionContext,
        onTileProgress: (completedTiles: Int, totalTiles: Int) -> Unit = { _, _ -> },
    ): Pair<EnhancementFrame, Int> {
        val cfg = context.config.normalized()
        val scale = cfg.scale
        val safeTile = minOf(cfg.tileSize, context.capability.recommendedTileSize.coerceAtLeast(128))
        val overlap = cfg.tileOverlap.coerceIn(4, (safeTile / 4).coerceAtLeast(4))

        // Single-pass fast path when image already fits cleanly inside one tile
        if (source.width <= safeTile && source.height <= safeTile) {
            onTileProgress(0, 1)
            val result = adapter.enhanceFrame(source, context)
            onTileProgress(1, 1)
            return result to 1
        }

        val step = (safeTile - overlap * 2).coerceAtLeast(64)
        val cols = ceil(source.width.toDouble() / step.toDouble()).toInt().coerceAtLeast(1)
        val rows = ceil(source.height.toDouble() / step.toDouble()).toInt().coerceAtLeast(1)
        val totalTiles = cols * rows

        val outW = source.width * scale
        val outH = source.height * scale
        val accumA = FloatArray(outW * outH)
        val accumR = FloatArray(outW * outH)
        val accumG = FloatArray(outW * outH)
        val accumB = FloatArray(outW * outH)
        val accumW = FloatArray(outW * outH)

        var done = 0
        for (ry in 0 until rows) {
            val coreY0 = ry * step
            val coreY1 = minOf(coreY0 + step, source.height)
            val padY0 = (coreY0 - overlap).coerceAtLeast(0)
            val padY1 = (coreY1 + overlap).coerceAtMost(source.height)
            val tileH = padY1 - padY0

            for (cx in 0 until cols) {
                if (context.isCancelled()) throw InterruptedException("Enhancement cancelled")
                val coreX0 = cx * step
                val coreX1 = minOf(coreX0 + step, source.width)
                val padX0 = (coreX0 - overlap).coerceAtLeast(0)
                val padX1 = (coreX1 + overlap).coerceAtMost(source.width)
                val tileW = padX1 - padX0

                val sub = source.crop(padX0, padY0, tileW, tileH)
                val enhancedSub = adapter.enhanceFrame(sub, context)

                val dstX0 = padX0 * scale
                val dstY0 = padY0 * scale
                val ew = enhancedSub.width
                val eh = enhancedSub.height
                val featherPx = (overlap * scale).coerceAtLeast(1)
                val hasLeftMargin = padX0 > 0
                val hasRightMargin = padX1 < source.width
                val hasTopMargin = padY0 > 0
                val hasBottomMargin = padY1 < source.height

                for (ty in 0 until eh) {
                    val dy = dstY0 + ty
                    if (dy !in 0 until outH) continue
                    val wy = when {
                        hasTopMargin && ty < featherPx -> (ty + 0.5f) / featherPx
                        hasBottomMargin && ty >= eh - featherPx -> (eh - ty - 0.5f) / featherPx
                        else -> 1f
                    }.coerceIn(0.01f, 1f)
                    val dstRow = dy * outW
                    val srcRow = ty * ew

                    for (tx in 0 until ew) {
                        val dx = dstX0 + tx
                        if (dx !in 0 until outW) continue
                        val wx = when {
                            hasLeftMargin && tx < featherPx -> (tx + 0.5f) / featherPx
                            hasRightMargin && tx >= ew - featherPx -> (ew - tx - 0.5f) / featherPx
                            else -> 1f
                        }.coerceIn(0.01f, 1f)
                        val w = wx * wy
                        val p = enhancedSub.pixels[srcRow + tx]
                        val idx = dstRow + dx
                        accumA[idx] += ((p ushr 24) and 0xFF) * w
                        accumR[idx] += ((p ushr 16) and 0xFF) * w
                        accumG[idx] += ((p ushr 8) and 0xFF) * w
                        accumB[idx] += (p and 0xFF) * w
                        accumW[idx] += w
                    }
                }
                done++
                onTileProgress(done, totalTiles)
            }
        }

        val finalPixels = IntArray(outW * outH)
        for (i in finalPixels.indices) {
            val inv = if (accumW[i] > 0f) 1f / accumW[i] else 1f
            val a = (accumA[i] * inv).roundToInt().coerceIn(0, 255)
            val r = (accumR[i] * inv).roundToInt().coerceIn(0, 255)
            val g = (accumG[i] * inv).roundToInt().coerceIn(0, 255)
            val b = (accumB[i] * inv).roundToInt().coerceIn(0, 255)
            finalPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return EnhancementFrame(outW, outH, finalPixels) to totalTiles
    }

    fun resolveOutputFormat(
        sourceType: DetectedImageType,
        requested: EnhancementOutputFormat,
        hasMeaningfulAlpha: Boolean,
    ): DetectedImageType = when (requested) {
        EnhancementOutputFormat.PNG -> DetectedImageType.PNG
        EnhancementOutputFormat.JPEG ->
            if (hasMeaningfulAlpha) DetectedImageType.PNG else DetectedImageType.JPG
        EnhancementOutputFormat.WEBP -> DetectedImageType.WEBP
        EnhancementOutputFormat.PRESERVE -> when (sourceType) {
            DetectedImageType.PNG -> DetectedImageType.PNG
            DetectedImageType.WEBP -> DetectedImageType.WEBP
            DetectedImageType.JPG -> if (hasMeaningfulAlpha) DetectedImageType.PNG else DetectedImageType.JPG
            else -> DetectedImageType.PNG
        }
    }

    private fun encodeBitmap(
        bitmap: Bitmap,
        format: DetectedImageType,
        quality: Int,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val clampedQ = quality.coerceIn(60, 100)
        val ok = when (format) {
            DetectedImageType.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
            DetectedImageType.JPG -> bitmap.compress(Bitmap.CompressFormat.JPEG, clampedQ, baos)
            DetectedImageType.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(
                        if (clampedQ >= 98) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY,
                        clampedQ,
                        baos,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, clampedQ, baos)
                }
            }
            else -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        }
        check(ok) { "Failed to encode enhanced image as ${format.label}" }
        return baos.toByteArray()
    }

    private fun readJpegOrientationDegrees(bytes: ByteArray, type: DetectedImageType): Int {
        if (type != DetectedImageType.JPG) return 0
        return try {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Throwable) {
            0
        }
    }

    fun writePreviewPng(frame: EnhancementFrame, outFile: File): File {
        outFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(frame.pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        try {
            outFile.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
        return outFile
    }
}
