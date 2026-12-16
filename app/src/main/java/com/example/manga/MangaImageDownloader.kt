package com.example.manga

import android.graphics.BitmapFactory
import android.webkit.CookieManager
import com.example.browser.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class FetchedImageResult(
    val file: File,
    val type: DetectedImageType,
    val width: Int?,
    val height: Int?,
    val sha256: String,
    val byteSize: Long,
)

class HttpFetchException(message: String) : Exception(message)

object MangaImageDownloader {

    suspend fun fetchImage(
        imageUrl: String,
        pageRefererUrl: String,
        userAgent: String,
        targetFile: File,
        cookieProvider: (String) -> String? = { url ->
            try {
                CookieManager.getInstance().getCookie(url)
            } catch (_: Throwable) {
                null
            }
        },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): FetchedImageResult = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.part")
        if (tmpFile.exists()) tmpFile.delete()

        var currentUrl = imageUrl
        var redirects = 0
        var connection: HttpURLConnection? = null

        try {
            while (true) {
                coroutineContext.ensureActive()
                if (!UrlUtils.isHttpOrHttps(currentUrl)) {
                    throw HttpFetchException("Unsupported URL scheme")
                }

                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 25_000
                    requestMethod = "GET"
                    if (userAgent.isNotBlank()) {
                        setRequestProperty("User-Agent", userAgent)
                    }
                    if (UrlUtils.isHttpOrHttps(pageRefererUrl)) {
                        setRequestProperty("Referer", pageRefererUrl)
                    }
                    setRequestProperty(
                        "Accept",
                        "image/avif,image/webp,image/png,image/jpeg,image/gif,*/*;q=0.8",
                    )
                    // Attach ONLY cookies belonging to this exact image URL
                    val cookie = cookieProvider(currentUrl)
                    if (!cookie.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookie)
                    }
                }
                connection = conn

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    connection = null
                    if (location.isNullOrBlank() || redirects >= 6) {
                        throw HttpFetchException("HTTP $code")
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }

                if (code !in 200..299) {
                    conn.disconnect()
                    throw HttpFetchException("HTTP $code")
                }

                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                val md = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(16 * 1024)
                val headerCapture = ByteArray(4096)
                var headerCapturedLen = 0

                conn.inputStream.use { input ->
                    BufferedOutputStream(FileOutputStream(tmpFile)).use { output ->
                        var lastNotifyBytes = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            output.write(buffer, 0, n)
                            md.update(buffer, 0, n)
                            if (headerCapturedLen < headerCapture.size) {
                                val copyCount = minOf(n, headerCapture.size - headerCapturedLen)
                                System.arraycopy(buffer, 0, headerCapture, headerCapturedLen, copyCount)
                                headerCapturedLen += copyCount
                            }
                            downloaded += n
                            if (downloaded - lastNotifyBytes >= 24 * 1024 || downloaded == totalBytes) {
                                lastNotifyBytes = downloaded
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(downloaded, totalBytes)

                if (downloaded <= 0L) {
                    throw HttpFetchException("Empty response")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }

                val headerBytes = headerCapture.copyOf(headerCapturedLen)
                val detectedType = ImageInspector.detectType(headerBytes)
                var dims = ImageInspector.parseDimensions(headerBytes, detectedType)
                if (dims == null && detectedType.isValidImage) {
                    // Fallback to full-file byte parse or Android BitmapFactory bounds
                    dims = if (targetFile.length() <= 256 * 1024) {
                        ImageInspector.parseDimensions(targetFile.readBytes(), detectedType)
                    } else null
                }
                if (dims == null && detectedType.isValidImage) {
                    dims = decodeBoundsWithAndroid(targetFile)
                }

                val sha256 = md.digest().joinToString("") { "%02x".format(Locale.US, it) }

                return@withContext FetchedImageResult(
                    file = targetFile,
                    type = detectedType,
                    width = dims?.first,
                    height = dims?.second,
                    sha256 = sha256,
                    byteSize = targetFile.length(),
                )
            }
            @Suppress("UNREACHABLE_CODE")
            throw HttpFetchException("Unreachable")
        } finally {
            connection?.disconnect()
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    private fun decodeBoundsWithAndroid(file: File): Pair<Int, Int>? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                opts.outWidth to opts.outHeight
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
