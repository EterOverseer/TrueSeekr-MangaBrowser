package com.example.browser

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.example.data.db.CustomBlockRuleEntity
import com.example.manga.DetectedImageType
import com.example.manga.ImageInspector
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class UrlSchemeKind {
    HTTP_HTTPS,
    DATA,
    BLOB,
    JAVASCRIPT,
    OTHER,
}

data class WebLongPressTarget(
    val pageUrl: String,
    val linkUrl: String? = null,
    val imageUrl: String? = null,
    val linkTitle: String? = null,
) {
    val hasLink: Boolean
        get() = !linkUrl.isNullOrBlank()

    val hasImage: Boolean
        get() = !imageUrl.isNullOrBlank()

    val primaryDisplayUrl: String
        get() = when {
            !linkUrl.isNullOrBlank() -> linkUrl
            !imageUrl.isNullOrBlank() -> imageUrl
            else -> pageUrl
        }
}

data class WebLongPressLinkOptions(
    val url: String,
    val scheme: UrlSchemeKind,
    val canOpenInNewTab: Boolean,
    val canOpenInBackgroundTab: Boolean,
    val canCopyLink: Boolean,
    val canShareLink: Boolean,
    val canBookmark: Boolean,
    val limitationNote: String? = null,
)

data class WebLongPressImageOptions(
    val url: String,
    val scheme: UrlSchemeKind,
    val canOpenImageInNewTab: Boolean,
    val canDownloadImage: Boolean,
    val canCopyImageUrl: Boolean,
    val canCaptureManga: Boolean,
    val canBlockImage: Boolean,
    val canBlockEntireHost: Boolean,
    val imageHost: String,
    val limitationNote: String? = null,
)

data class WebLongPressMenuModel(
    val target: WebLongPressTarget,
    val linkOptions: WebLongPressLinkOptions?,
    val imageOptions: WebLongPressImageOptions?,
) {
    val showSectionHeadings: Boolean
        get() = linkOptions != null && imageOptions != null
}

object WebLongPressMenuSpec {

    fun classifyScheme(rawUrl: String?): UrlSchemeKind {
        val trimmed = rawUrl?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> UrlSchemeKind.HTTP_HTTPS
            trimmed.startsWith("data:") -> UrlSchemeKind.DATA
            trimmed.startsWith("blob:") -> UrlSchemeKind.BLOB
            trimmed.startsWith("javascript:") -> UrlSchemeKind.JAVASCRIPT
            else -> UrlSchemeKind.OTHER
        }
    }

    fun buildMenuModel(target: WebLongPressTarget): WebLongPressMenuModel {
        val linkOptions = target.linkUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
            val scheme = classifyScheme(url)
            when (scheme) {
                UrlSchemeKind.HTTP_HTTPS -> WebLongPressLinkOptions(
                    url = url,
                    scheme = scheme,
                    canOpenInNewTab = true,
                    canOpenInBackgroundTab = true,
                    canCopyLink = true,
                    canShareLink = true,
                    canBookmark = true,
                    limitationNote = null,
                )

                UrlSchemeKind.JAVASCRIPT -> WebLongPressLinkOptions(
                    url = url,
                    scheme = scheme,
                    canOpenInNewTab = false,
                    canOpenInBackgroundTab = false,
                    canCopyLink = true,
                    canShareLink = false,
                    canBookmark = false,
                    limitationNote = "ลิงก์ javascript: ไม่สามารถเปิดในแท็บใหม่ แชร์ หรือบันทึกบุ๊กมาร์กได้",
                )

                UrlSchemeKind.DATA -> WebLongPressLinkOptions(
                    url = url,
                    scheme = scheme,
                    canOpenInNewTab = false,
                    canOpenInBackgroundTab = false,
                    canCopyLink = true,
                    canShareLink = false,
                    canBookmark = false,
                    limitationNote = "ลิงก์ data: เป็นข้อมูลฝังในหน้าเว็บ จึงไม่สามารถเปิดแท็บใหม่ แชร์ หรือบันทึกบุ๊กมาร์กได้",
                )

                UrlSchemeKind.BLOB -> WebLongPressLinkOptions(
                    url = url,
                    scheme = scheme,
                    canOpenInNewTab = false,
                    canOpenInBackgroundTab = false,
                    canCopyLink = true,
                    canShareLink = false,
                    canBookmark = false,
                    limitationNote = "ลิงก์ blob: ผูกอยู่กับแท็บนี้เท่านั้น ไม่สามารถเปิดในแท็บอื่น แชร์ หรือบันทึกบุ๊กมาร์กได้",
                )

                UrlSchemeKind.OTHER -> WebLongPressLinkOptions(
                    url = url,
                    scheme = scheme,
                    canOpenInNewTab = false,
                    canOpenInBackgroundTab = false,
                    canCopyLink = true,
                    canShareLink = true,
                    canBookmark = false,
                    limitationNote = "ลิงก์ประเภทนี้ไม่ใช่หน้าเว็บ HTTP/HTTPS จึงไม่สามารถเปิดในแท็บใหม่หรือบันทึกบุ๊กมาร์กได้",
                )
            }
        }

        val imageOptions = target.imageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
            val scheme = classifyScheme(url)
            val pageCanBlock = UrlUtils.isHttpOrHttps(target.pageUrl) &&
                AdBlockEngine.normalizeSiteKey(target.pageUrl).isNotEmpty()
            val pageCanScan = UrlUtils.isHttpOrHttps(target.pageUrl)
            val imgHost = if (scheme == UrlSchemeKind.HTTP_HTTPS) {
                UrlUtils.extractHost(url)
            } else {
                ""
            }
            when (scheme) {
                UrlSchemeKind.HTTP_HTTPS -> WebLongPressImageOptions(
                    url = url,
                    scheme = scheme,
                    canOpenImageInNewTab = true,
                    canDownloadImage = true,
                    canCopyImageUrl = true,
                    canCaptureManga = pageCanScan,
                    canBlockImage = pageCanBlock,
                    canBlockEntireHost = pageCanBlock && imgHost.isNotEmpty(),
                    imageHost = imgHost,
                    limitationNote = null,
                )

                UrlSchemeKind.DATA -> WebLongPressImageOptions(
                    url = url,
                    scheme = scheme,
                    canOpenImageInNewTab = false,
                    canDownloadImage = true,
                    canCopyImageUrl = true,
                    canCaptureManga = pageCanScan,
                    canBlockImage = pageCanBlock,
                    canBlockEntireHost = false,
                    imageHost = "",
                    limitationNote = "รูปภาพแบบ data: ไม่มีที่อยู่เว็บปลายทาง จึงไม่สามารถเปิดในแท็บใหม่ได้",
                )

                UrlSchemeKind.BLOB -> WebLongPressImageOptions(
                    url = url,
                    scheme = scheme,
                    canOpenImageInNewTab = false,
                    canDownloadImage = false,
                    canCopyImageUrl = true,
                    canCaptureManga = pageCanScan,
                    canBlockImage = pageCanBlock,
                    canBlockEntireHost = false,
                    imageHost = "",
                    limitationNote = "รูปภาพแบบ blob: อยู่ในหน่วยความจำชั่วคราวของแท็บนี้ จึงไม่สามารถเปิดในแท็บใหม่หรือดาวน์โหลดตรงได้",
                )

                UrlSchemeKind.JAVASCRIPT,
                UrlSchemeKind.OTHER -> WebLongPressImageOptions(
                    url = url,
                    scheme = scheme,
                    canOpenImageInNewTab = false,
                    canDownloadImage = false,
                    canCopyImageUrl = true,
                    canCaptureManga = pageCanScan,
                    canBlockImage = false,
                    canBlockEntireHost = false,
                    imageHost = "",
                    limitationNote = "ไม่รองรับการเปิดหรือดาวน์โหลดรูปภาพจากสกีมนี้",
                )
            }
        }

        return WebLongPressMenuModel(
            target = target,
            linkOptions = linkOptions,
            imageOptions = imageOptions,
        )
    }

    fun decodeDataUriImageBytes(dataUri: String): ByteArray? {
        if (!dataUri.trim().lowercase(Locale.ROOT).startsWith("data:")) return null
        val commaIdx = dataUri.indexOf(',')
        if (commaIdx <= 5 || commaIdx >= dataUri.length - 1) return null
        val meta = dataUri.substring(5, commaIdx).lowercase(Locale.ROOT)
        val payload = dataUri.substring(commaIdx + 1)
        return try {
            if (meta.split(';').any { it.trim() == "base64" }) {
                val sanitized = payload.replace("\\s".toRegex(), "")
                Base64.decode(sanitized, Base64.DEFAULT)
            } else {
                URLDecoder.decode(payload, StandardCharsets.UTF_8.name())
                    .toByteArray(StandardCharsets.ISO_8859_1)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun buildDownloadFileName(
        imageUrl: String,
        detectedType: DetectedImageType,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val ext = if (detectedType.isValidImage) detectedType.extension else "img"
        val rawTail = if (classifyScheme(imageUrl) == UrlSchemeKind.HTTP_HTTPS) {
            imageUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('/', "")
                .substringBeforeLast('.')
        } else {
            ""
        }
        val safeBase = rawTail
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_', '.')
            .take(40)
            .ifBlank { "image" }
        return "${safeBase}_$nowMs.$ext"
    }

    fun mimeTypeForImageType(type: DetectedImageType): String = when (type) {
        DetectedImageType.JPG -> "image/jpeg"
        DetectedImageType.PNG -> "image/png"
        DetectedImageType.GIF -> "image/gif"
        DetectedImageType.WEBP -> "image/webp"
        DetectedImageType.AVIF -> "image/avif"
        DetectedImageType.BMP -> "image/bmp"
        DetectedImageType.TIFF -> "image/tiff"
        DetectedImageType.HEIC -> "image/heic"
        DetectedImageType.OTHER -> "application/octet-stream"
    }

    fun saveDownloadedImageBytesToDownloads(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
    ): Boolean {
        if (bytes.isEmpty()) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: run {
                        resolver.delete(itemUri, null, null)
                        return false
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    true
                } catch (_: Throwable) {
                    resolver.delete(itemUri, null, null)
                    false
                }
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS,
                )
                downloadsDir.mkdirs()
                var outFile = File(downloadsDir, fileName)
                var suffix = 1
                val base = fileName.substringBeforeLast('.')
                val ext = fileName.substringAfterLast('.', "")
                while (outFile.exists() && suffix < 100) {
                    val candidate = if (ext.isNotEmpty()) "${base}_$suffix.$ext" else "${base}_$suffix"
                    outFile = File(downloadsDir, candidate)
                    suffix++
                }
                FileOutputStream(outFile).use { out ->
                    out.write(bytes)
                    out.flush()
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun buildHideBlockedAssetsJs(rules: List<CustomBlockRuleEntity>): String {
        if (rules.isEmpty()) return ""
        val rulesJson = JSONArray()
        rules.forEach { rule ->
            rulesJson.put(
                JSONObject().apply {
                    put("id", rule.id.toString())
                    put("pattern", rule.pattern)
                    put("isHost", rule.isHostRule)
                },
            )
        }
        return """
            (function() {
              try {
                var rules = $rulesJson;
                if (!rules || !rules.length) return;
                function normUrl(u) {
                  if (!u) return '';
                  var hash = u.indexOf('#');
                  return (hash >= 0 ? u.substring(0, hash) : u).trim();
                }
                function normHost(h) {
                  if (!h) return '';
                  h = h.toLowerCase().replace(/\.+$/, '');
                  return h.indexOf('www.') === 0 ? h.substring(4) : h;
                }
                function matchHost(urlStr, hostPattern) {
                  try {
                    var parsed = new URL(urlStr, window.location.href);
                    var rawH = (parsed.hostname || '').toLowerCase().replace(/\.+$/, '');
                    var normH = normHost(rawH);
                    var rawP = (hostPattern || '').toLowerCase().replace(/\.+$/, '');
                    var normP = normHost(rawP);
                    if (!rawP) return false;
                    return rawH === rawP || rawH.endsWith('.' + rawP) ||
                           normH === normP || normH.endsWith('.' + normP);
                  } catch (e) {
                    return false;
                  }
                }
                function hideEl(el, ruleId) {
                  if (!el || !el.style) return;
                  if (!el.hasAttribute('data-ts-prev-display')) {
                    el.setAttribute('data-ts-prev-display', el.style.display || '');
                  }
                  el.setAttribute('data-ts-blocked', ruleId);
                  el.style.setProperty('display', 'none', 'important');
                }
                var imgs = document.querySelectorAll('img');
                for (var i = 0; i < imgs.length; i++) {
                  var img = imgs[i];
                  var cand = [
                    img.currentSrc || '',
                    img.getAttribute('src') || '',
                    img.src || '',
                    img.getAttribute('data-src') || ''
                  ];
                  for (var r = 0; r < rules.length; r++) {
                    var rule = rules[r];
                    var matched = false;
                    for (var c = 0; c < cand.length; c++) {
                      var u = cand[c];
                      if (!u) continue;
                      if (rule.isHost) {
                        if (matchHost(u, rule.pattern)) { matched = true; break; }
                      } else {
                        var absU = u;
                        try { absU = new URL(u, window.location.href).href; } catch (e) {}
                        if (normUrl(u) === normUrl(rule.pattern) || normUrl(absU) === normUrl(rule.pattern)) {
                          matched = true;
                          break;
                        }
                      }
                    }
                    if (matched) {
                      hideEl(img, rule.id);
                      break;
                    }
                  }
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun buildUnhideRuleJs(ruleId: Long): String {
        return """
            (function() {
              try {
                var nodes = document.querySelectorAll('[data-ts-blocked="${ruleId}"]');
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  var prev = el.getAttribute('data-ts-prev-display') || '';
                  el.style.display = prev;
                  el.removeAttribute('data-ts-prev-display');
                  el.removeAttribute('data-ts-blocked');
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }
}
