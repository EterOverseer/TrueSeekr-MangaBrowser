package com.example.manga

import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

data class ComicInfoMetadata(
    val series: String,
    val number: String,
    val title: String = "",
    val tags: String = "",
    val genre: String = "",
    val seriesGroup: String = "",
    val rightToLeft: Boolean = true,
    val languageIso: String = "th",
    val web: String = "",
    val volume: String = "",
    val writer: String = "",
    val summary: String = "",
    val pageCount: Int = 0,
    val extraRawFields: Map<String, String> = emptyMap(),
)

object ComicInfoXmlBuilder {

    private val KNOWN_TAGS = setOf(
        "Title",
        "Series",
        "Number",
        "Volume",
        "Summary",
        "Writer",
        "Genre",
        "Tags",
        "SeriesGroup",
        "Web",
        "LanguageISO",
        "PageCount",
        "Manga",
    )

    private val KNOWN_TAGS_LOWER = KNOWN_TAGS.map { it.lowercase() }.toSet()

    fun buildXml(meta: ComicInfoMetadata): String {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument()

        val root = doc.createElement("ComicInfo")
        doc.appendChild(root)

        fun appendIfNotBlank(tagName: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) {
                val el = doc.createElement(tagName)
                el.appendChild(doc.createTextNode(trimmed))
                root.appendChild(el)
            }
        }

        appendIfNotBlank("Title", meta.title)
        appendIfNotBlank("Series", meta.series)
        appendIfNotBlank("Number", meta.number)
        appendIfNotBlank("Volume", meta.volume)
        appendIfNotBlank("Summary", meta.summary)
        appendIfNotBlank("Writer", meta.writer)
        appendIfNotBlank("Genre", MangaMetadataUtils.normalizeCommaSeparated(meta.genre))
        appendIfNotBlank("Tags", MangaMetadataUtils.normalizeCommaSeparated(meta.tags))
        appendIfNotBlank(
            "SeriesGroup",
            MangaMetadataUtils.normalizeCommaSeparated(meta.seriesGroup),
        )
        appendIfNotBlank("Web", meta.web)
        appendIfNotBlank("LanguageISO", meta.languageIso)
        if (meta.pageCount > 0) {
            appendIfNotBlank("PageCount", meta.pageCount.toString())
        }
        appendIfNotBlank(
            "Manga",
            if (meta.rightToLeft) "YesAndRightToLeft" else "Yes",
        )
        meta.extraRawFields.forEach { (rawTag, rawValue) ->
            val safeTag = rawTag.trim()
            val safeVal = rawValue.trim()
            if (safeTag.isNotEmpty() &&
                safeVal.isNotEmpty() &&
                safeTag.lowercase() !in KNOWN_TAGS_LOWER &&
                isValidXmlTagName(safeTag)
            ) {
                try {
                    val el = doc.createElement(safeTag)
                    el.appendChild(doc.createTextNode(safeVal))
                    root.appendChild(el)
                } catch (_: Exception) {
                    // Skip invalid tag names defensively
                }
            }
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    private fun isValidXmlTagName(tag: String): Boolean {
        if (tag.isEmpty()) return false
        val first = tag[0]
        if (!first.isLetter() && first != '_') return false
        return tag.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
    }

    fun buildQuickConverterXml(
        series: String,
        number: String?,
        pageCount: Int,
        title: String? = null,
    ): String {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument()

        val root = doc.createElement("ComicInfo")
        doc.appendChild(root)

        fun appendIfNotBlank(tagName: String, value: String?) {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isNotEmpty()) {
                val el = doc.createElement(tagName)
                el.appendChild(doc.createTextNode(trimmed))
                root.appendChild(el)
            }
        }

        appendIfNotBlank("Title", title)
        appendIfNotBlank("Series", series)
        appendIfNotBlank("Number", number)
        if (pageCount > 0) {
            appendIfNotBlank("PageCount", pageCount.toString())
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    /**
     * Creates a minimal valid ComicInfo.xml containing ONLY the Series element,
     * with no fabricated default fields (no LanguageISO, Manga, PageCount, etc.).
     */
    fun buildSeriesOnlyXml(series: String): String {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument()
        val root = doc.createElement("ComicInfo")
        doc.appendChild(root)

        val trimmedSeries = series.trim()
        if (trimmedSeries.isNotEmpty()) {
            val seriesEl = doc.createElement("Series")
            seriesEl.appendChild(doc.createTextNode(trimmedSeries))
            root.appendChild(seriesEl)
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    /**
     * Updates ONLY the <Series> element in an existing ComicInfo.xml byte array,
     * preserving every other element (known, unknown, nested, attributes, whitespace) verbatim.
     * If existingXmlBytes is null, empty, or invalid XML, returns minimal XML with only <Series>.
     */
    fun updateSeriesInXml(existingXmlBytes: ByteArray?, newSeries: String): String {
        val trimmedSeries = newSeries.trim()
        if (existingXmlBytes == null || existingXmlBytes.isEmpty()) {
            return buildSeriesOnlyXml(trimmedSeries)
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                trySetFeature("http://xml.org/sax/features/external-general-entities", false)
                trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
                isExpandEntityReferences = false
            }
            val doc = factory.newDocumentBuilder().parse(existingXmlBytes.inputStream())
            val root = doc.documentElement ?: return buildSeriesOnlyXml(trimmedSeries)
            if (!root.nodeName.equals("ComicInfo", ignoreCase = true)) {
                return buildSeriesOnlyXml(trimmedSeries)
            }

            var updated = false
            val children = root.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i) ?: continue
                if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE &&
                    node.nodeName.equals("Series", ignoreCase = true)
                ) {
                    if (!updated) {
                        node.textContent = trimmedSeries
                        updated = true
                    }
                }
            }
            if (!updated && trimmedSeries.isNotEmpty()) {
                val seriesEl = doc.createElement("Series")
                seriesEl.appendChild(doc.createTextNode(trimmedSeries))
                root.appendChild(seriesEl)
            }

            val transformer = TransformerFactory.newInstance().newTransformer().apply {
                setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                setOutputProperty(OutputKeys.INDENT, "yes")
                setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
            }
            val writer = StringWriter()
            transformer.transform(DOMSource(doc), StreamResult(writer))
            writer.toString()
        } catch (_: Exception) {
            buildSeriesOnlyXml(trimmedSeries)
        }
    }

    fun parseXml(xmlBytes: ByteArray): ComicInfoMetadata? {
        if (xmlBytes.isEmpty()) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                trySetFeature("http://xml.org/sax/features/external-general-entities", false)
                trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
                isExpandEntityReferences = false
            }
            val doc = factory.newDocumentBuilder().parse(xmlBytes.inputStream())
            val root = doc.documentElement ?: return null
            if (!root.nodeName.equals("ComicInfo", ignoreCase = true)) return null

            fun childText(tagName: String): String {
                val nodes = root.getElementsByTagName(tagName)
                if (nodes.length <= 0) return ""
                return nodes.item(0)?.textContent?.trim().orEmpty()
            }

            val extraFields = linkedMapOf<String, String>()
            val children = root.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i) ?: continue
                if (node.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
                val tag = node.nodeName?.trim().orEmpty()
                if (tag.isEmpty() || tag.lowercase() in KNOWN_TAGS_LOWER) continue
                // Preserve leaf text elements only (avoid flattening nested Pages/etc.)
                var hasElementChild = false
                val sub = node.childNodes
                for (j in 0 until sub.length) {
                    if (sub.item(j)?.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
                        hasElementChild = true
                        break
                    }
                }
                if (!hasElementChild) {
                    val text = node.textContent?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        extraFields[tag] = text
                    }
                }
            }

            val mangaTag = childText("Manga")
            val rtl = when {
                mangaTag.equals("YesAndRightToLeft", ignoreCase = true) -> true
                mangaTag.equals("Yes", ignoreCase = true) -> false
                mangaTag.equals("No", ignoreCase = true) -> false
                else -> true
            }

            ComicInfoMetadata(
                series = childText("Series"),
                number = childText("Number"),
                title = childText("Title"),
                tags = childText("Tags"),
                genre = childText("Genre"),
                seriesGroup = childText("SeriesGroup"),
                rightToLeft = rtl,
                languageIso = childText("LanguageISO").ifBlank { "th" },
                web = childText("Web"),
                volume = childText("Volume"),
                writer = childText("Writer"),
                summary = childText("Summary"),
                pageCount = childText("PageCount").toIntOrNull() ?: 0,
                extraRawFields = extraFields,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun DocumentBuilderFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Some Android XML parsers don't implement every Xerces feature
        }
    }
}
